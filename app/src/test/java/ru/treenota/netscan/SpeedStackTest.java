package ru.treenota.netscan;

import org.junit.Test;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Random;
import static org.junit.Assert.*;
import static ru.treenota.netscan.Dhcp.put;
import static ru.treenota.netscan.Dhcp.sum;
import static ru.treenota.netscan.Dhcp.word;

public class SpeedStackTest {
    @Test public void catalogKeepsPublicServersAndDropsBadRows() throws Exception{
        File file=new File("src/main/assets/iperf3_ru.yml");
        if(!file.isFile())file=new File("app/src/main/assets/iperf3_ru.yml");
        String text=new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);
        List<IperfCatalog.Server> servers=IperfCatalog.parse(text);
        assertTrue(servers.size()>=40);
        assertEquals("st.barnaul.ertelecom.ru",servers.get(0).host);
        assertEquals(5201,servers.get(0).ports[0]);
        assertEquals(5209,servers.get(0).ports[servers.get(0).ports.length-1]);
        boolean mts=false,hostkey=false;
        for(IperfCatalog.Server server:servers){
            if("mskst.st.mtsws.net".equals(server.host) && server.ports[0]==3333)mts=true;
            if("spd-rudp.hostkey.ru".equals(server.host))hostkey=true;
        }
        assertTrue(mts);assertTrue(hostkey);
        List<IperfCatalog.Server> dirty=IperfCatalog.parse("- Name: Bad\n  City: X\n  address: not a host\n  port: 5201\n"
            +"- Name: Dup\n  City: Moscow\n  address: speed.vtt.net\n  port: 5201\n"
            +"- Name: Dup2\n  City: Moscow\n  address: speed.vtt.net\n  port: 5201\n");
        assertEquals(1,dirty.size());
        assertEquals("Moscow",IperfCatalog.autoOrder(servers).get(0).city);
        assertTrue(IperfCatalog.hostOk("192.0.2.10"));
        assertFalse(IperfCatalog.hostOk("wifi"));
    }

    @Test public void iperfCookieAndParametersMatchPublicClients(){
        byte[] cookie=Iperf3.cookie(new Random(1));
        assertEquals(37,cookie.length);
        assertEquals(0,cookie[36]);
        byte[] params=Iperf3.params(8,4,true);
        int len=Iperf3.length(params);
        assertEquals(params.length-4,len);
        String json=new String(params,4,len,StandardCharsets.UTF_8);
        assertTrue(json.contains("\"tcp\":true"));
        assertTrue(json.contains("\"reverse\":true"));
        assertTrue(json.contains("\"parallel\":4"));
        assertEquals("сервер занят",Iperf3.stateName(Iperf3.ACCESS_DENIED));
        assertEquals(9,Iperf3.PARAM_EXCHANGE);
    }

    @Test public void tcpHandshakeUsesChecksumAndDoesNotNeedAndroidSockets(){
        byte[] local={10,0,0,8},remote={10,0,0,1};
        TcpFlow flow=new TcpFlow(local,remote,40000,5201,1500);
        flow.connect(1_000_000L,1000);
        byte[] syn=flow.tick(1_000_000L).get(0);
        assertEquals(0xffff,TcpFlow.checksum(syn,20,syn.length-20));
        assertEquals(0x02,syn[33]&255);
        byte[] synAck=synAck(syn,local,remote,77);
        flow.input(synAck,synAck.length,3_000_000L);
        assertEquals(TcpFlow.OPEN,flow.state);
        assertTrue(flow.rttNs>0);
        byte[] ack=flow.ackPacket();
        assertNotNull(ack);
        assertEquals(0xffff,TcpFlow.checksum(ack,20,ack.length-20));
        assertFalse(NetLink.usesAndroidSockets());
        SpeedJob job=new SpeedJob();
        job.finish("Остановлено");
        assertTrue(job.keepSession);
        assertTrue(job.done);
    }

    @Test public void dnsQueryStaysOnSessionAddresses(){
        byte[] local={10,0,0,8},dns={10,0,0,1};
        byte[] query=DnsQuery.packet(local,dns,14000,77,"speed.vtt.net");
        assertNotNull(query);
        assertEquals(17,query[9]);
        assertEquals(14000,word(query,20));
        assertEquals(53,word(query,22));
        assertArrayEquals(local,java.util.Arrays.copyOfRange(query,12,16));
        assertArrayEquals(dns,java.util.Arrays.copyOfRange(query,16,20));
        assertNull(DnsQuery.packet(local,dns,14000,77,"192.0.2.1"));
    }

    @Test public void missingSessionDoesNotLookLikeInternetReady(){
        CableRun run=new CableRun(CableRun.Mode.CONNECT,stage->{});
        run.ipv4="10.0.0.8";
        LinkState idle=LinkState.idle();
        assertFalse(NetLink.ready(run,idle));
        assertFalse(NetLink.ready(null,idle));
        assertEquals("Автоматический IP (DHCP)",NetLink.kind(new LinkState(
            LinkState.Phase.CONNECTED,LinkState.Kind.DHCP,"","","10.0.0.8","","","",1500,0,0,0,
            true,true,true,false,false)));
        assertEquals("Автономный режим без VPN",NetLink.pathNote(new LinkState(
            LinkState.Phase.CONNECTED,LinkState.Kind.PPPOE,"Дом","","10.0.0.8","","","",1492,0,0,0,
            true,true,true,false,false)));
    }

    private static byte[] synAck(byte[] syn,byte[] local,byte[] remote,long seq){
        byte[] ip=new byte[40];
        ip[0]=0x45;put(ip,2,40);ip[8]=64;ip[9]=6;
        System.arraycopy(remote,0,ip,12,4);System.arraycopy(local,0,ip,16,4);
        put(ip,10,0);put(ip,10,~sum(ip,0,20,0)&0xffff);
        put(ip,20,word(syn,22));put(ip,22,word(syn,20));
        ip[24]=(byte)(seq>>>24);ip[25]=(byte)(seq>>>16);ip[26]=(byte)(seq>>>8);ip[27]=(byte)seq;
        long ack=((syn[24]&255L)<<24)|((syn[25]&255L)<<16)|((syn[26]&255L)<<8)|(syn[27]&255L);
        ack=(ack+1)&0xffffffffL;
        ip[28]=(byte)(ack>>>24);ip[29]=(byte)(ack>>>16);ip[30]=(byte)(ack>>>8);ip[31]=(byte)ack;
        ip[32]=0x50;ip[33]=0x12;put(ip,34,65535);
        put(ip,36,0);put(ip,36,~TcpFlow.checksum(ip,20,20)&0xffff);
        return ip;
    }
}
