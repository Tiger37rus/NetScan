package ru.treenota.netscan;
import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;
import static ru.treenota.netscan.Dhcp.word;

public class LanPathTest {
    byte[] mac={(byte)0x9c,0x69,(byte)0xd3,(byte)0xd0,(byte)0xa1,0x24};
    byte[] local={(byte)192,(byte)168,1,(byte)205};
    byte[] mask={(byte)255,(byte)255,(byte)255,0};
    byte[] gw={(byte)192,(byte)168,1,1};
    byte[] dns={(byte)192,(byte)168,1,1};
    byte[] router={0x02,0,0,0,0,1};
    LanPath path(){return new LanPath(mac,local,mask,gw,dns,new byte[4],1500);}

    @Test public void prefixAndNextHop(){
        LanPath path=path();
        assertEquals(24,path.prefix);
        assertTrue(path.onLink(new byte[]{(byte)192,(byte)168,1,10}));
        assertFalse(path.onLink(new byte[]{1,1,1,1}));
        assertArrayEquals(gw,path.nextHop(new byte[]{1,1,1,1}));
        assertArrayEquals(new byte[]{(byte)192,(byte)168,1,10},path.nextHop(new byte[]{(byte)192,(byte)168,1,10}));
    }
    @Test public void arpCacheAndFrames(){
        LanPath path=path();
        byte[] ask=path.arp(gw,false,null);
        assertEquals(0x0806,word(ask,12));
        assertEquals(1,word(ask,20));
        path.learn(gw,router,1000);
        assertNotNull(path.cached(gw,1000));
        assertNull(path.cached(gw,1000+61_000_000_000L));
        byte[] ip=new byte[20];
        ip[0]=0x45;Dhcp.put(ip,2,20);System.arraycopy(local,0,ip,12,4);System.arraycopy(gw,0,ip,16,4);
        assertNull(path.wrap(ip,20,1000+61_000_000_000L));
        path.learn(gw,router,2000);
        byte[] frame=path.wrap(ip,20,2000);
        assertNotNull(frame);
        assertEquals(0x0800,word(frame,12));
        assertArrayEquals(router,Arrays.copyOf(frame,6));
    }
    @Test public void inboundIpv4AndNoBypass(){
        LanPath path=path();
        byte[] ip=new byte[20];
        ip[0]=0x45;Dhcp.put(ip,2,20);System.arraycopy(gw,0,ip,12,4);System.arraycopy(local,0,ip,16,4);
        byte[] frame=new byte[34];
        System.arraycopy(mac,0,frame,0,6);System.arraycopy(router,0,frame,6,6);
        Dhcp.put(frame,12,0x0800);System.arraycopy(ip,0,frame,14,20);
        byte[] out=path.unwrap(frame,34,1);
        assertNotNull(out);
        assertEquals(1,path.ipv4In);
        path.delivered();
        assertEquals(1,path.tunOut);
        byte[] v6=new byte[]{0x60,0,0,0,0,0,0,0};
        assertNull(path.wrap(v6,8,1));
        RoutePlan plan=RoutePlan.dhcp("192.168.1.205",24,1500,"192.168.1.1","");
        assertFalse(plan.allows(v6,8));
        assertTrue(plan.captureIpv6);
        assertTrue(plan.dropIpv6);
    }
    @Test public void answersArpForLease(){
        LanPath path=path();
        byte[] ask=new byte[60];
        Arrays.fill(ask,0,6,(byte)-1);
        System.arraycopy(router,0,ask,6,6);
        Dhcp.put(ask,12,0x0806);Dhcp.put(ask,14,1);Dhcp.put(ask,16,0x0800);
        ask[18]=6;ask[19]=4;Dhcp.put(ask,20,1);
        System.arraycopy(router,0,ask,22,6);System.arraycopy(gw,0,ask,28,4);
        System.arraycopy(local,0,ask,38,4);
        assertTrue(path.asksUs(ask,60));
        byte[] reply=path.arp(gw,true,router);
        assertEquals(2,word(reply,20));
        assertArrayEquals(router,java.util.Arrays.copyOf(reply,6));
    }
    @Test public void icmpAndDnsFrames(){
        LanPath path=path();
        byte[] ping=path.echo(gw,0x4e53,1);
        assertEquals(1,ping[9]);
        assertEquals(8,ping[20]);
        assertEquals(0xffff,Dhcp.sum(ping,0,20,0));
        assertEquals(0xffff,Dhcp.sum(ping,20,8,0));
        byte[] reply=ping.clone();
        System.arraycopy(gw,0,reply,12,4);System.arraycopy(local,0,reply,16,4);reply[20]=0;
        Dhcp.put(reply,22,0);Dhcp.put(reply,22,~Dhcp.sum(reply,20,8,0));
        assertTrue(path.echoReply(reply,reply.length,0x4e53,1,gw));
        assertFalse(path.echoReply(reply,reply.length,0x4e53,2,gw));
        assertFalse(path.echoReply(reply,reply.length,0x4e53,1,local));
        byte[] bad=reply.clone();bad[22]^=1;
        assertFalse(path.echoReply(bad,bad.length,0x4e53,1,gw));
        byte[] query=path.dns(dns,0x4e53);
        assertEquals(17,query[9]);
        assertEquals(53,word(query,22));
        byte[] answer=query.clone();
        System.arraycopy(dns,0,answer,12,4);System.arraycopy(local,0,answer,16,4);
        Dhcp.put(answer,20,53);Dhcp.put(answer,22,12000);
        assertTrue(path.dnsReply(answer,answer.length,0x4e53,dns));
        assertFalse(path.dnsReply(answer,answer.length,0x4e54,dns));
        assertFalse(path.dnsReply(answer,answer.length,0x4e53,local));
        path.learn(gw,router,1);
        assertNotNull(path.wrap(ping,ping.length,1));
        assertEquals(0,path.tunIn);
        path.clearArp();
        assertNull(path.cached(gw,1));
        assertTrue(path.stats().contains("DNS TX"));
    }
    @Test public void tcpUdpAndMtuStayOnPath(){
        LanPath path=path();
        path.learn(gw,router,1);
        byte[] tcp=new byte[40];
        tcp[0]=0x45;Dhcp.put(tcp,2,40);tcp[9]=6;
        System.arraycopy(local,0,tcp,12,4);System.arraycopy(new byte[]{1,1,1,1},0,tcp,16,4);
        assertNotNull(path.wrap(tcp,40,1));
        byte[] udp=tcp.clone();udp[9]=17;
        assertNotNull(path.wrap(udp,40,1));
        byte[] big=new byte[1600];
        big[0]=0x45;Dhcp.put(big,2,1600);big[9]=6;
        System.arraycopy(local,0,big,12,4);System.arraycopy(gw,0,big,16,4);
        assertNull(path.wrap(big,1600,1));
        RoutePlan plan=RoutePlan.dhcp("192.168.1.205",24,1500,"192.168.1.1","");
        assertTrue(plan.allows(tcp,40));
        assertTrue(plan.allows(udp,40));
        assertFalse(plan.allows(big,1600));
    }
    @Test public void usbFailureIsNotDelivery(){
        LanPath path=path();
        path.sent(false);
        assertEquals(1,path.usbFail);
        assertEquals(0,path.usbOk);
        assertTrue(path.stats().contains("первая ошибка USB"));
    }
}
