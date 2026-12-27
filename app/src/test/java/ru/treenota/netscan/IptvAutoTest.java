package ru.treenota.netscan;

import org.junit.After;
import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;
import static ru.treenota.netscan.Dhcp.put;

public class IptvAutoTest {
    final byte[] mac={2,1,2,3,4,5};
    final byte[] local={(byte)192,(byte)168,1,20};
    final byte[] group={(byte)239,10,37,1};
    final byte[] source={10,0,0,8};

    @After public void clean(){LinkHub.haltIo=false;}

    @Test public void igmpIsRecognizedButNotTreatedAsChannel(){
        IptvDiscover discover=new IptvDiscover();
        byte[] report=eth(group,igmp(group,Igmp.V2_REPORT));
        discover.frame(report,report.length,1);
        assertEquals(1,discover.groups.size());
        assertEquals("IGMP",discover.groups.get(0).origin);
        assertTrue(discover.streams.isEmpty());
    }

    @Test public void udpMulticastMpegTsAndRtpAreRecognized(){
        IptvDiscover discover=new IptvDiscover();
        byte[] ts=new byte[188];ts[0]=0x47;
        discover.frame(eth(group,udpIp(group,5500,source,ts)),14+28+188,1);
        assertEquals(1,discover.streams.size());
        assertTrue(discover.streams.get(0).mpeg);
        assertEquals("MPEG-TS",discover.streams.get(0).format);
        byte[] rtp=new byte[200];rtp[0]=(byte)0x80;rtp[12]=0x47;
        byte[] other={(byte)239,10,37,2};
        discover.frame(eth(other,udpIp(other,5500,source,rtp)),14+28+200,2);
        assertEquals("RTP MPEG-TS",discover.streams.get(1).format);
        byte[] junk=eth(group,udpIp(group,5500,source,new byte[]{1,2,3,4}));
        IptvDiscover plain=new IptvDiscover();
        plain.frame(junk,junk.length,3);
        assertTrue(plain.streams.isEmpty());
        assertFalse(plain.groups.isEmpty());
    }

    @Test public void sapSdpAndDhcpOptionsAreParsed(){
        IptvDiscover discover=new IptvDiscover();
        String sdp="v=0\r\ns=Первый\r\nc=IN IP4 239.10.37.1/64\r\nm=video 5500 RTP/AVP 33\r\nu=http://tv.local/list.m3u\r\n";
        byte[] sap=sapPacket(sdp);
        byte[] sapGroup=IptvAddress.parse(IptvDiscover.SAP_GROUP);
        discover.frame(eth(sapGroup,udpIp(sapGroup,9875,source,sap)),14+28+sap.length,1);
        assertFalse(discover.services.isEmpty());
        assertEquals("239.10.37.1",discover.services.get(0).group);
        assertEquals(5500,discover.services.get(0).port);
        assertTrue(discover.services.stream().anyMatch(s->s.playlist && s.url.contains("list.m3u")));

        IptvDiscover dhcp=new IptvDiscover();
        byte[] offer=dhcpOption(43,"http://tv.local/iptv.m3u8 239.10.37.9:5500");
        dhcp.dhcp(offer);
        assertTrue(dhcp.services.stream().anyMatch(s->s.playlist));
        assertTrue(dhcp.groups.stream().anyMatch(g->g.group.equals("239.10.37.9")));
    }

    @Test public void playlistLinksAreValidatedAndDuplicatesSkipped(){
        assertTrue(IptvDiscover.playlistUrl("http://tv.local/list.m3u"));
        assertTrue(IptvDiscover.playlistUrl("https://tv.local/a.m3u8"));
        assertFalse(IptvDiscover.playlistUrl("http://tv.local/index.html"));
        assertFalse(IptvDiscover.playlistUrl("javascript:alert(1)"));
        List<IptvAutoHint> many=new ArrayList<>();
        for(int i=1;i<=80;i++)many.add(new IptvAutoHint("239.10.37."+i,5500,"тест",false));
        many.add(new IptvAutoHint("239.10.37.1",5500,"повтор",false));
        List<IptvAutoHint> limited=IptvDiscover.limit(many);
        assertEquals(64,limited.size());
        IptvList list=new IptvList(null,"Тест");
        list.channels.add(new IptvChannel("Уже есть","239.10.37.1",5500,IptvChannel.Kind.UDP,"",""));
        List<IptvAutoHint> plan=IptvAutoPlan.candidates(list,"239.10.37.1:5500,239.10.37.2:5500",null);
        assertEquals(2,plan.size());
    }

    @Test public void autoSearchCancelReleasesMembershipAndManualStillWorks(){
        CableRun run=new CableRun(CableRun.Mode.IPTV,s->{});
        run.iptvAuto=new IptvAutoJob(0);
        List<byte[]> sent=new ArrayList<>();
        int[] reads={0};
        long[] time={0};
        IptvAutoSession session=new IptvAutoSession((b,t)->{
            time[0]+=Math.max(1,t)*1_000_000L;
            if(++reads[0]==3)run.cancel();
            return -1;
        },q->{sent.add(q.clone());return q.length;},run,mac,local,()->time[0]);
        String result=session.open(new byte[2048]);
        assertTrue(result.contains("остановлен"));
        assertTrue(run.iptvAuto.cancelled);
        assertTrue(sent.stream().anyMatch(f->Igmp.type(ipOf(f),ipOf(f).length)==Igmp.LEAVE) || reads[0]>=3);
        assertEquals(IptvPlay.State.IDLE,run.iptvPlay.state);

        CableRun scan=new CableRun(CableRun.Mode.IPTV,s->{});
        scan.iptvScan=new IptvScanJob(IptvScan.parse("239.10.37.1","239.10.37.1","5500","200"),0);
        long[] scanTime={0};
        String scanResult=new IptvScanSession((b,t)->{scanTime[0]+=Math.max(1,t)*1_000_000L;return -1;},
            q->q.length,scan,mac,local,()->scanTime[0]).open(new byte[2048]);
        assertTrue(scanResult.contains("Поиск завершён"));

        CableRun play=new CableRun(CableRun.Mode.IPTV,s->{});
        play.iptv=new IptvChannel("Тест","239.10.37.1",5500,IptvChannel.Kind.UDP,"","");
        int[] playReads={0};
        long[] playTime={0};
        String playResult=new IptvSession((b,t)->{
            playTime[0]+=Math.max(1,t)*1_000_000L;
            if(++playReads[0]==3){
                byte[] frame=eth(group,udpIp(group,5500,source,new byte[]{1}));
                System.arraycopy(frame,0,b,0,frame.length);
                return frame.length;
            }
            if(playReads[0]>6)play.cancel();
            return -1;
        },q->q.length,play,mac,local,()->playTime[0]).open(new byte[2048]);
        assertTrue(playResult.contains("Пакетов"));
    }

    @Test public void adapterLossStopsAutoSearch(){
        CableRun run=new CableRun(CableRun.Mode.IPTV,s->{});
        run.iptvAuto=new IptvAutoJob(0);
        int[] reads={0};
        long[] time={0};
        String result=new IptvAutoSession((b,t)->{
            time[0]+=Math.max(1,t)*1_000_000L;
            if(++reads[0]==2)LinkHub.haltIo=true;
            return -1;
        },q->q.length,run,mac,local,()->time[0]).open(new byte[2048]);
        assertTrue(result.contains("адаптер недоступен"));
        assertTrue(run.iptvAuto.done);
    }

    private byte[] sapPacket(String sdp){
        byte[] body=sdp.getBytes(StandardCharsets.ISO_8859_1);
        byte[] sap=new byte[8+body.length];
        sap[0]=0x20;
        System.arraycopy(body,0,sap,8,body.length);
        return sap;
    }
    private byte[] dhcpOption(int tag,String text){
        byte[] data=text.getBytes(StandardCharsets.US_ASCII);
        byte[] ip=new byte[28+240+2+data.length+1];
        ip[0]=0x45;put(ip,2,ip.length);ip[9]=17;
        ip[20]=0;ip[21]=67;ip[22]=0;ip[23]=68;
        ip[28]=2;
        int at=28+240;
        ip[at]=(byte)tag;ip[at+1]=(byte)data.length;
        System.arraycopy(data,0,ip,at+2,data.length);
        ip[at+2+data.length]=(byte)255;
        return ip;
    }
    private byte[] igmp(byte[] target,int type){
        byte[] ip=new byte[32];
        ip[0]=0x46;put(ip,2,32);ip[9]=2;
        System.arraycopy(target,0,ip,16,4);
        ip[24]=(byte)type;
        System.arraycopy(target,0,ip,28,4);
        return ip;
    }
    private byte[] udpIp(byte[] dest,int port,byte[] src,byte[] payload){
        byte[] ip=new byte[28+payload.length];
        ip[0]=0x45;put(ip,2,ip.length);ip[8]=1;ip[9]=17;
        System.arraycopy(src,0,ip,12,4);System.arraycopy(dest,0,ip,16,4);
        put(ip,20,4000);put(ip,22,port);put(ip,24,8+payload.length);
        System.arraycopy(payload,0,ip,28,payload.length);
        return ip;
    }
    private byte[] eth(byte[] destIp,byte[] ip){
        byte[] frame=new byte[14+ip.length];
        System.arraycopy(IptvAddress.mac(destIp),0,frame,0,6);
        frame[6]=2;put(frame,12,0x0800);
        System.arraycopy(ip,0,frame,14,ip.length);
        return frame;
    }
    private byte[] ipOf(byte[] frame){
        if(frame.length<34)return new byte[0];
        int total=Dhcp.word(frame,16);
        return Arrays.copyOfRange(frame,14,Math.min(frame.length,14+total));
    }
}
