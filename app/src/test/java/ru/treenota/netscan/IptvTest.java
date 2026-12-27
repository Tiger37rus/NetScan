package ru.treenota.netscan;

import org.junit.After;
import org.junit.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;
import static ru.treenota.netscan.Dhcp.put;

public class IptvTest {
    final byte[] mac={2,1,2,3,4,5};
    final byte[] local={(byte)192,(byte)168,1,20};
    final byte[] group={(byte)239,10,10,1};
    final byte[] source={10,0,0,8};

    @After public void clean(){LinkHub.haltIo=false;}

    IptvChannel udp(){return new IptvChannel("Тест", "239.10.10.1",1234,IptvChannel.Kind.UDP,"","");}
    IptvChannel rtp(){return new IptvChannel("RTP","239.10.10.2",5000,IptvChannel.Kind.RTP,"","");}

    @Test public void listsValidateAndSurviveRestart(){
        IptvList list=new IptvList(null,"МТС · Иваново");
        list.operator="МТС";list.city="Иваново";
        list.channels.add(udp());
        String saved=IptvStore.encode(List.of(list));
        List<IptvList> loaded=IptvStore.decode(saved);
        assertEquals(1,loaded.size());
        assertEquals("МТС · Иваново",loaded.get(0).name);
        assertEquals("Иваново",loaded.get(0).city);
        assertEquals("239.10.10.1",loaded.get(0).channels.get(0).group);
        loaded.get(0).name="Дом";
        loaded.get(0).channels.set(0,new IptvChannel("Другой","239.10.10.1",1234,IptvChannel.Kind.UDP,"10.0.0.8","заметка"));
        List<IptvList> again=IptvStore.decode(IptvStore.encode(loaded));
        assertEquals("Дом",again.get(0).name);
        assertEquals("10.0.0.8",again.get(0).channels.get(0).source);
        assertEquals(IptvCatalog.Origin.USER,IptvCatalog.local(again.get(0)).origin);
        try{new IptvChannel("Плохой","192.168.1.1",1234,IptvChannel.Kind.UDP,"","");fail();}
        catch(IllegalArgumentException expected){}
        try{new IptvChannel("Порт","239.1.1.1",0,IptvChannel.Kind.UDP,"","");fail();}
        catch(IllegalArgumentException expected){}
        assertFalse(IptvAddress.multicast("192.168.1.1"));
        assertTrue(IptvAddress.multicast("239.10.10.1"));
        assertFalse(IptvAddress.port(0));
        IptvList first=new IptvList("a","Один");
        first.channels.add(udp());
        IptvList second=new IptvList("b","Два");
        second.channels.add(udp());
        second.channels.add(rtp());
        IptvList merged=IptvStore.merge(List.of(first,second));
        assertEquals(2,merged.channels.size());
        assertEquals("239.10.10.1",merged.channels.get(0).group);
        assertEquals("239.10.10.2",merged.channels.get(1).group);
        List<IptvList> againOne=IptvStore.decode(IptvStore.encode(List.of(merged)));
        assertEquals(1,againOne.size());
        assertEquals(2,againOne.get(0).channels.size());
        IptvChannel fromUdp=IptvM3u.parseAddress("Эфир","udp://@239.10.10.1:1234");
        IptvChannel fromRtp=IptvM3u.parseAddress("Эфир RTP","rtp://@239.10.10.2:5000");
        assertEquals(IptvChannel.Kind.UDP,fromUdp.kind);
        assertEquals(IptvChannel.Kind.RTP,fromRtp.kind);
        assertNull(IptvM3u.parseAddress("Плохой","192.168.1.1:1234"));
    }

    @Test public void m3uImportExportKeepsMulticastOnly(){
        IptvList list=new IptvList("id1","Эфир");
        list.channels.add(udp());
        list.channels.add(rtp());
        String text=IptvM3u.export(list);
        assertTrue(text.contains("udp://@239.10.10.1:1234"));
        assertTrue(text.contains("rtp://@239.10.10.2:5000"));
        List<IptvChannel> parsed=IptvM3u.parse(text+"\n#EXTINF:-1,Чужой\nudp://@192.168.1.1:1234\n");
        assertEquals(2,parsed.size());
        assertEquals(IptvChannel.Kind.RTP,parsed.get(1).kind);
        assertTrue(IptvM3u.parse("udp://@8.8.8.8:53").isEmpty());
    }

    @Test public void igmpPacketsAndQueries(){
        byte[] report=Igmp.v2(local,group,false);
        assertEquals(Igmp.V2_REPORT,Igmp.type(report,report.length));
        assertEquals(0x46,report[0]&255);
        assertEquals(0x94,report[20]&255);
        assertEquals(65535,Dhcp.sum(report,24,8,0));
        assertArrayEquals(group,Arrays.copyOfRange(report,16,20));
        byte[] leave=Igmp.v2(local,group,true);
        assertEquals(Igmp.LEAVE,Igmp.type(leave,leave.length));
        assertEquals(224,leave[16]&255);
        assertEquals(2,leave[19]&255);
        byte[] v3=Igmp.v3(local,group,source);
        assertEquals(Igmp.V3_REPORT,Igmp.type(v3,v3.length));
        byte[] query=query(group);
        assertTrue(Igmp.asks(query,query.length,group));
        assertTrue(Igmp.asks(query(new byte[4]),query(new byte[4]).length,group));
        assertEquals("IGMPv2",Igmp.version(Igmp.V2_REPORT));
        assertEquals("IGMPv2",Igmp.queryVersion(query,query.length));
        assertEquals(1,report[8]&255);
        assertEquals(0,report[25]&255);
        assertEquals(4,report[21]&255);
        assertEquals(0,report[22]|report[23]);
        assertEquals(65535,Dhcp.sum(report,0,24,0));
        byte[] mac=IptvAddress.mac(group);
        assertEquals(1,mac[0]&255);
        assertEquals(0,mac[1]&255);
        assertEquals(0x5e,mac[2]&255);
        assertEquals(group[1]&0x7f,mac[3]&255);
        assertEquals(group[2],mac[4]);
        assertEquals(group[3],mac[5]);
    }

    @Test public void uriAndUdpFilterUseDestinationAddressAndPort(){
        IptvChannel channel=IptvM3u.parseAddress("Эфир","udp://@239.10.37.1:5000");
        assertEquals("239.10.37.1",channel.group);
        assertEquals(5000,channel.port);
        byte[] dest={(byte)239,10,37,1};
        byte[] other={(byte)239,10,37,2};
        byte[] from={10,0,0,8};
        IptvMeter meter=new IptvMeter(channel,0);
        byte[] match=eth(dest,udpIp(dest,5000,from,new byte[]{1,2,3,4}));
        meter.frame(match,match.length,1_000_000_000L);
        assertEquals(1,meter.packets);
        assertEquals(1,meter.selected);
        byte[] wrongPort=eth(dest,udpIp(dest,5001,from,new byte[]{1}));
        meter.frame(wrongPort,wrongPort.length,1_100_000_000L);
        byte[] wrongGroup=eth(other,udpIp(other,5000,from,new byte[]{1}));
        meter.frame(wrongGroup,wrongGroup.length,1_200_000_000L);
        byte[] sourcePort=udpIp(dest,5000,from,new byte[]{9});
        put(sourcePort,20,5000);
        put(sourcePort,22,4000);
        byte[] swapped=eth(dest,sourcePort);
        meter.frame(swapped,swapped.length,1_300_000_000L);
        assertEquals(1,meter.packets);
        assertEquals(3,meter.dropped);
        assertTrue(meter.report().contains("порт назначения не совпал") || meter.lastDrop.contains("порт"));
        assertTrue(meter.report().contains("Обнаруженные UDP-потоки"));
        IptvParse.Udp parsed=IptvParse.udp(IptvParse.ipv4(match,match.length),IptvParse.ipv4(match,match.length).length);
        assertEquals(5000,parsed.dstPort);
        assertArrayEquals(dest,parsed.dst);
        assertEquals(4,parsed.payload);
    }

    @Test public void ipv4OptionsKeepUdpPortsAfterHeader(){
        IptvChannel channel=IptvM3u.parseAddress("Эфир","udp://@239.10.37.1:5000");
        byte[] dest={(byte)239,10,37,1};
        byte[] ip=new byte[32];
        ip[0]=0x46;put(ip,2,32);ip[8]=1;ip[9]=17;
        ip[12]=10;ip[16]=(byte)239;ip[17]=10;ip[18]=37;ip[19]=1;
        ip[20]=(byte)0x94;ip[21]=4;
        put(ip,24,4000);put(ip,26,5000);put(ip,28,12);
        ip[32-4]=1;ip[31]=2;ip[30]=3;ip[29]=4;
        byte[] frame=eth(dest,ip);
        IptvMeter meter=new IptvMeter(channel,0);
        meter.frame(frame,frame.length,1_000_000_000L);
        assertEquals(1,meter.packets);
        byte[] parsed=IptvParse.ipv4(frame,frame.length);
        assertEquals(24,(parsed[0]&15)*4);
        assertEquals(5000,IptvParse.udp(parsed,parsed.length).dstPort);
        assertEquals(4000,IptvParse.udp(parsed,parsed.length).srcPort);
    }

    @Test public void repeatedMismatchedUdpDoesNotFloodJournal(){
        LinkHub.lastJournal="";
        CableRun run=new CableRun(CableRun.Mode.IPTV,s->{});
        run.iptv=udp();
        int[] reads={0};
        long[] time={0};
        byte[] other={(byte)239,10,10,9};
        IptvSession session=new IptvSession((b,t)->{
            time[0]+=Math.max(1,t)*1_000_000L;
            if(++reads[0]<=5){
                byte[] frame=eth(other,udpIp(other,9999,source,new byte[]{1}));
                System.arraycopy(frame,0,b,0,frame.length);
                return frame.length;
            }
            run.cancel();
            return -1;
        },q->q.length,run,mac,local,()->time[0]);
        String result=session.open(new byte[2048]);
        assertEquals(1,count(LinkHub.lastJournal,"UDP не выбранный поток"));
        assertTrue(result.contains("Отброшено"));
        assertTrue(result.contains("UDP-пакетов"));
        assertFalse(result.contains("Поток принимается"));
    }

    private static int count(String text,String part){
        int n=0,at=0;
        while(text!=null && (at=text.indexOf(part,at))>=0){n++;at+=part.length();}
        return n;
    }

    @Test public void continuityCounterTracksEachPidAndAllPackets(){
        IptvTs ts=new IptvTs();
        byte[] burst=new byte[188*7];
        for(int i=0;i<7;i++)System.arraycopy(tsPacket(256,i),0,burst,i*188,188);
        ts.feed(burst);
        byte[] next=new byte[188*7];
        for(int i=0;i<7;i++)System.arraycopy(tsPacket(256,7+i),0,next,i*188,188);
        ts.feed(next);
        assertEquals(14,ts.packets);
        assertEquals(0,ts.errors);
        IptvTs wrap=new IptvTs();
        wrap.feed(tsPacket(100,15));
        wrap.feed(tsPacket(100,0));
        wrap.feed(tsPacket(200,1));
        wrap.feed(tsPacket(200,2));
        assertEquals(0,wrap.errors);
        wrap.feed(tsPacket(100,3));
        assertEquals(1,wrap.errors);
        IptvTs special=new IptvTs();
        special.feed(tsPacket(300,4));
        special.feed(adaptOnly(300,4));
        special.feed(tsPacket(300,4));
        special.feed(nullPacket());
        byte[] disc=tsPacket(300,9);
        disc[3]=(byte)(0x30|9);
        disc[4]=1;disc[5]=(byte)0x80;
        special.feed(disc);
        special.feed(tsPacket(300,10));
        assertEquals(0,special.errors);
        IptvMeter meter=new IptvMeter(udp(),0);
        IptvPipe pipe=new IptvPipe();
        pipe.open();
        meter.tap=pipe;
        meter.packet(udpIp(group,1234,source,burst),28+burst.length,1);
        assertEquals(188*7,pipe.available());
        pipe.clear();
        assertEquals(0,pipe.available());
        pipe.close();
        IptvPlay play=new IptvPlay();
        play.start(0);
        play.decodeError();
        meter.packet(udpIp(group,1234,source,next),28+next.length,2);
        assertEquals(2,meter.packets);
        assertEquals(IptvPlay.State.DECODE,play.state);
        play.unsupported();
        assertEquals(IptvPlay.State.UNSUPPORTED,play.state);
        play.stop();
        assertEquals(IptvPlay.State.IDLE,play.state);
        pipe.open();
        pipe.payload(burst,3);
        pipe.clear();
        assertEquals(0,pipe.available());
        pipe.close();
        assertTrue(pipe.closed());
    }

    @Test public void pipeKeepsMpegAlignmentAndPlaybackWaitsForOutput() throws Exception {
        IptvPipe pipe=new IptvPipe();
        pipe.open();
        byte[] burst=new byte[188*7];
        for(int i=0;i<7;i++)System.arraycopy(tsPacket(256,i),0,burst,i*188,188);
        pipe.payload(burst,1);
        byte[] out=new byte[188];
        assertEquals(188,pipe.read(out,0,188));
        while(pipe.available()+188<=2*1024*1024)pipe.payload(tsPacket(256,1),2);
        pipe.payload(burst,3);
        assertEquals(0,pipe.available()%188);
        assertTrue(pipe.droppedBytes>0);
        assertEquals(0,pipe.droppedBytes%188);
        pipe.close();
        assertEquals(-1,pipe.read(out,0,188));
        IptvPipe live=new IptvPipe();
        live.open();
        live.payload(burst,4);
        IptvInput input=new IptvInput(live);
        byte[] copied=new byte[188*7];
        assertEquals(188*7,input.read(copied,0,copied.length));
        live.close();
        assertEquals(-1,input.read(copied,0,copied.length));
        IptvPlay play=new IptvPlay();
        play.start(0);
        play.receiving();
        assertEquals(IptvPlay.State.RECEIVING,play.state);
        play.rendered(1_202_000_000L);
        assertEquals(IptvPlay.State.BUFFERING,play.state);
        play.output(2_000_000_000L,100,true);
        assertEquals(IptvPlay.State.BUFFERING,play.state);
        play.output(3_000_000_000L,500,true);
        assertEquals(IptvPlay.State.PLAYING,play.state);
        IptvTs ts=new IptvTs();
        ts.feed(pat(80));
        ts.feed(pmt(80,0,0x1b,0x03));
        ts.feed(pmt(80,1,0x02,0x11,0x87));
        assertTrue(ts.video().contains("H.264 / AVC"));
        assertTrue(ts.video().contains("MPEG-2 Video"));
        assertTrue(ts.audio().contains("MPEG Audio"));
        assertTrue(ts.audio().contains("AAC LATM"));
        assertTrue(ts.audio().contains("E-AC-3"));
        ts.reset();
        assertEquals("",ts.video());
        assertEquals("",ts.audio());
    }

    @Test public void patPmtDescriptorsAndAspectStaySeparate(){
        IptvTs stray=new IptvTs();
        stray.feed(pmt(80,0,0x24,0x0f));
        assertEquals("",stray.video());
        assertEquals("",stray.audio());
        IptvTs ts=new IptvTs();
        ts.feed(pat(80,90));
        ts.feed(pmt(80,0,0x1b,0x03));
        ts.feed(pmtProgram(90,1,2,0x24,0x0f));
        assertTrue(ts.video().contains("H.264 / AVC"));
        assertFalse(ts.video().contains("H.265 / HEVC"));
        assertTrue(ts.allVideo().contains("H.265 / HEVC"));
        assertTrue(ts.audio().contains("MPEG Audio"));
        assertTrue(ts.allAudio().contains("AAC"));
        IptvTs priv=new IptvTs();
        priv.feed(pat(80));
        priv.feed(pmtPrivate(80,0,0x1b,0x06,0x6a));
        assertTrue(priv.audio().contains("AC-3"));
        IptvAspect square=IptvAspect.fit(1600,900,720,576,1f);
        assertEquals(900,square.height);
        assertTrue(square.width<1600);
        IptvAspect pal=IptvAspect.fit(1600,900,720,576,16f/15f);
        assertEquals(1200,pal.width);
        assertEquals(900,pal.height);
        IptvAspect wide=IptvAspect.fit(1600,900,720,576,64f/45f);
        assertEquals(1600,wide.width);
        assertEquals(900,wide.height);
        IptvAspect hd=IptvAspect.fit(1600,900,1280,720,1f);
        assertEquals(1600,hd.width);
        assertEquals(900,hd.height);
        IptvAspect portrait=IptvAspect.fit(1080,1920,720,576,16f/15f);
        assertEquals(1080,portrait.width);
        assertTrue(portrait.height<1920);
    }

    @Test public void meterCountsUdpRtpAndMpegWithoutInventingLoss(){
        IptvMeter udpMeter=new IptvMeter(udp(),0);
        udpMeter.packet(udpIp(group,1234,source,new byte[]{1,2,3,4}),32,1_000_000_000L);
        udpMeter.tick(2_000_000_000L,false,false,false);
        String udpReport=udpMeter.report();
        assertTrue(udpReport.contains("Поток принимается"));
        assertTrue(udpReport.contains("Потери UDP не измеряются"));
        assertFalse(udpReport.contains("RTP потери"));
        IptvMeter rtpMeter=new IptvMeter(rtp(),0);
        byte[] first=rtpPayload(10,1000,tsPacket(0,1));
        byte[] second=rtpPayload(12,2000,tsPacket(0,3));
        rtpMeter.packet(udpIp(new byte[]{(byte)239,10,10,2},5000,source,first),28+first.length,1_000_000_000L);
        rtpMeter.packet(udpIp(new byte[]{(byte)239,10,10,2},5000,source,second),28+second.length,1_100_000_000L);
        rtpMeter.tick(2_000_000_000L,false,false,false);
        String rtpReport=rtpMeter.report();
        assertTrue(rtpReport.contains("MPEG-TS есть"));
        assertTrue(rtpReport.contains("RTP потери 1"));
        assertTrue(rtpMeter.tsErrors>=1);
        IptvMeter wait=new IptvMeter(udp(),0);
        wait.tick(10_000_000_000L,false,false,false);
        assertEquals(IptvMeter.State.TIMEOUT,wait.state);
        wait.tick(11_000_000_000L,false,false,true);
        assertEquals(IptvMeter.State.WAITING,wait.state);
        wait.tick(12_000_000_000L,true,false,true);
        wait.packet(udpIp(group,1234,source,new byte[]{9}),29,12_100_000_000L);
        wait.tick(12_200_000_000L,true,false,true);
        assertEquals(IptvMeter.State.INTERRUPTED,wait.state);
        wait.tick(12_300_000_000L,false,true,true);
        assertEquals(IptvMeter.State.STOPPED,wait.state);
    }

    @Test public void activeStaticSessionCarriesIptvWithoutSecondReader(){
        StaticProfile profile=new StaticProfile("Тест","192.168.1.20;255.255.255.0;;;");
        CableRun run=new CableRun(CableRun.Mode.STATIC,s->{},profile);
        run.iptv=udp();
        java.util.List<byte[]> sent=new java.util.ArrayList<>();
        int[] reads={0};
        long[] time={1_000_000_000L};
        StaticSession session=new StaticSession((b,t)->{
            time[0]+=Math.max(1,t)*1_000_000L;
            if(++reads[0]==50){
                byte[] frame=eth(group,udpIp(group,1234,source,new byte[]{1}));
                System.arraycopy(frame,0,b,0,frame.length);
                return frame.length;
            }
            if(reads[0]>55)run.cancel();
            return -1;
        },q->{sent.add(q.clone());return q.length;},run,profile,mac,()->time[0]);
        session.open(new byte[2048]);
        assertTrue(sent.stream().anyMatch(f->f.length>30 && Igmp.type(Arrays.copyOfRange(f,14,f.length),f.length-14)==Igmp.V2_REPORT));
        assertTrue(sent.stream().anyMatch(f->f.length>30 && Igmp.type(Arrays.copyOfRange(f,14,f.length),f.length-14)==Igmp.LEAVE));
        assertTrue(run.iptvReport.contains("Пакетов"));
        assertFalse(sent.stream().anyMatch(f->f.length>36 && Dhcp.word(f,36)==67));
    }

    @Test public void standaloneStaticIptvDoesNotUseDhcpOrVpn(){
        StaticProfile profile=new StaticProfile("Тест","192.168.1.20;255.255.255.0;;;");
        CableRun run=new CableRun(CableRun.Mode.IPTV,s->{},profile);
        run.iptv=udp();
        List<byte[]> sent=new ArrayList<>();
        int[] reads={0};
        long[] time={0};
        IptvSession session=new IptvSession((b,t)->{
            time[0]+=Math.max(1,t)*1_000_000L;
            if(++reads[0]==3){
                byte[] frame=eth(group,udpIp(group,1234,source,new byte[]{1}));
                System.arraycopy(frame,0,b,0,frame.length);
                return frame.length;
            }
            if(reads[0]>6)run.cancel();
            return -1;
        },q->{sent.add(q.clone());return q.length;},run,mac,profile.local,()->time[0]);
        String result=session.open(new byte[2048]);
        assertTrue(result.contains("Пакетов"));
        assertFalse(result.contains("VPN"));
        assertTrue(sent.stream().anyMatch(f->Igmp.type(ipOf(f),ipOf(f).length)==Igmp.V2_REPORT));
        assertTrue(sent.stream().anyMatch(f->Igmp.type(ipOf(f),ipOf(f).length)==Igmp.LEAVE));
        assertFalse(sent.stream().anyMatch(f->f.length>36 && Dhcp.word(f,36)==67));
        assertEquals(0x46,ipOf(sent.get(0))[0]&255);
        assertEquals(0x94,ipOf(sent.get(0))[20]&255);
    }

    @Test public void sessionJoinsReceivesSwitchesAndLeaves(){
        CableRun run=new CableRun(CableRun.Mode.IPTV,s->{});
        run.iptv=udp();
        List<byte[]> sent=new ArrayList<>();
        int[] reads={0};
        long[] time={0};
        IptvChannel next=new IptvChannel("Второй","239.10.10.3",1234,IptvChannel.Kind.UDP,"","");
        IptvSession session=new IptvSession((b,t)->{
            time[0]+=Math.max(1,t)*1_000_000L;
            reads[0]++;
            if(reads[0]==2){
                byte[] frame=eth(group,udpIp(group,1234,source,new byte[]{1,2,3}));
                System.arraycopy(frame,0,b,0,frame.length);
                return frame.length;
            }
            if(reads[0]==4)run.iptv=next;
            if(reads[0]==6){
                byte[] frame=eth(new byte[]{(byte)239,10,10,3},udpIp(new byte[]{(byte)239,10,10,3},1234,source,new byte[]{4}));
                System.arraycopy(frame,0,b,0,frame.length);
                return frame.length;
            }
            if(reads[0]>10)run.cancel();
            return -1;
        },q->{sent.add(q.clone());return q.length;},run,mac,local,()->time[0]);
        String result=session.open(new byte[2048]);
        assertTrue(sent.stream().anyMatch(f->Igmp.type(ipOf(f),ipOf(f).length)==Igmp.V2_REPORT));
        assertTrue(sent.stream().anyMatch(f->Igmp.type(ipOf(f),ipOf(f).length)==Igmp.LEAVE));
        assertTrue(result.contains("Поток остановлен") || result.contains("239.10.10.3"));
        assertTrue(result.contains("Пакетов"));
    }

    @Test public void timeoutAndLinkLossStayHonest(){
        CableRun run=new CableRun(CableRun.Mode.IPTV,s->{});
        run.iptv=udp();
        long[] time={0};
        IptvSession session=new IptvSession((b,t)->{
            time[0]+=Math.max(1,t)*1_000_000L;
            if(time[0]>12_000_000_000L)run.cancel();
            return -1;
        },q->q.length,run,mac,local,()->time[0]);
        String result=session.open(new byte[2048]);
        assertTrue(result.contains("Поток не обнаружен за 10 с") || result.contains("Поток остановлен"));
        assertFalse(result.contains("IPTV отсутствует"));
        CableRun lost=new CableRun(CableRun.Mode.IPTV,s->{});
        lost.iptv=udp();
        lost.link=RtlLink.DOWN;
        int[] n={0};
        long[] clock={0};
        IptvSession down=new IptvSession((b,t)->{
            clock[0]+=Math.max(1,t)*1_000_000L;
            if(++n[0]==2){
                byte[] frame=eth(group,udpIp(group,1234,source,new byte[]{7}));
                System.arraycopy(frame,0,b,0,frame.length);
                return frame.length;
            }
            if(n[0]>6)lost.cancel();
            return -1;
        },q->q.length,lost,mac,local,()->clock[0]);
        String interrupted=down.open(new byte[2048]);
        assertTrue(interrupted.contains("Поток прервался") || interrupted.contains("Поток остановлен"));
    }

    @Test public void dhcpStillWorksAndIptvUsesLeaseWithoutVpn(){
        assertEquals(IptvPath.Kind.RTL,IptvPath.choose(true,false,false,false,false));
        assertEquals(IptvPath.Kind.SYSTEM,IptvPath.choose(false,true,false,true,false));
        assertEquals(IptvPath.Kind.CLASSIC_USB,IptvPath.choose(false,true,false,true,true));
        assertEquals(IptvPath.Kind.UNAVAILABLE,IptvPath.choose(false,false,true,false,false));
        assertFalse(CompatPolicy.allowed(CompatPolicy.Mode.DIAGNOSTIC,"IPTV"));
        assertEquals(ResultBoard.CHECKS,ResultBoard.origin("IPTV",false));
        long[] time={0};
        List<byte[]> packets=new ArrayList<>();
        CableRun run=new CableRun(CableRun.Mode.IPTV,s->{});
        run.iptv=udp();
        Dhcp dhcp=new Dhcp((buf,t)->{
            time[0]+=Math.max(1,t)*1_000_000L;
            int count=packets.size();
            if(count==0)return -1;
            if(count>=3){
                run.cancel();
                return -1;
            }
            byte[] frame=reply(packets.get(count-1));
            frame[6]=2;
            if(count>=2){
                frame[284]=5;
                frame[309]=51;frame[310]=4;frame[314]=8;frame[315]=-1;
            }
            System.arraycopy(frame,0,buf,0,frame.length);
            return frame.length;
        },q->{packets.add(q.clone());return q.length;},run,mac,()->time[0]);
        dhcp.read(new byte[2048],5000);
        String result=dhcp.summary();
        assertTrue(result,result.contains("Ожидание потока") || result.contains("Поток остановлен") || result.contains("239.10.10.1"));
        assertFalse(result.contains("VPN"));
        assertTrue(packets.stream().anyMatch(q->q.length>284 && q[284]==7));
        assertTrue(LinkHub.lastJournal.contains("аренда DHCP получена"));
        assertTrue(LinkHub.lastJournal.contains("аренда удерживается до остановки проверки"));
        assertTrue(LinkHub.lastJournal.contains("DHCPRELEASE после остановки проверки"));
        assertTrue(LinkHub.lastJournal.contains("не подтверждает приём подписки"));
    }

    private byte[] reply(byte[] request){
        byte[] b=request.clone();
        b[29]=1; b[26]=10;
        Dhcp.put(b,24,0);
        Dhcp.put(b,24,~Dhcp.sum(b,14,20,0));
        Dhcp.put(b,34,67);
        Dhcp.put(b,36,68);
        b[42]=2; b[58]=10; b[61]=88;
        byte[] options={53,1,2,54,4,10,0,0,1,1,4,-1,-1,-1,0,3,4,10,0,0,1,6,4,1,1,1,1,-1};
        System.arraycopy(options,0,b,282,options.length);
        return b;
    }
    private byte[] query(byte[] target){
        byte[] ip=new byte[28];
        ip[0]=0x45;put(ip,2,28);ip[8]=1;ip[9]=2;
        ip[12]=10;ip[16]=(byte)224;
        ip[20]=0x11;System.arraycopy(target,0,ip,24,4);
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
    private byte[] rtpPayload(int seq,int ts,byte[] body){
        byte[] rtp=new byte[12+body.length];
        rtp[0]=(byte)0x80;rtp[1]=33;
        put(rtp,2,seq);put(rtp,4,ts>>>16);put(rtp,6,ts);
        System.arraycopy(body,0,rtp,12,body.length);
        return rtp;
    }
    private byte[] pat(int... pmtPids){
        byte[] ts=new byte[188];
        ts[0]=0x47;ts[1]=0x40;ts[2]=0;ts[3]=0x10;
        ts[4]=0;
        ts[5]=0;
        int section=9+pmtPids.length*4;
        ts[6]=(byte)(0xb0|((section>>8)&0x0f));
        ts[7]=(byte)section;
        int at=13;
        for(int i=0;i<pmtPids.length;i++){
            ts[at]=0;ts[at+1]=(byte)(i+1);
            ts[at+2]=(byte)(0xe0|((pmtPids[i]>>8)&0x1f));
            ts[at+3]=(byte)pmtPids[i];
            at+=4;
        }
        return ts;
    }
    private byte[] pmt(int pid,int cc,int... types){
        return pmtProgram(pid,cc,1,types);
    }
    private byte[] pmtProgram(int pid,int cc,int program,int... types){
        byte[] ts=new byte[188];
        ts[0]=0x47;ts[1]=(byte)(0x40|((pid>>8)&0x1f));ts[2]=(byte)pid;ts[3]=(byte)(0x10|cc);
        ts[4]=0;
        ts[5]=2;
        int section=13+types.length*5;
        ts[6]=(byte)(0xb0|((section>>8)&0x0f));
        ts[7]=(byte)section;
        ts[8]=(byte)(program>>8);ts[9]=(byte)program;
        int at=17;
        for(int type:types){
            ts[at]=(byte)type;
            ts[at+1]=(byte)0xe1;
            ts[at+2]=0x00;
            ts[at+3]=(byte)0xf0;
            ts[at+4]=0;
            at+=5;
        }
        return ts;
    }
    private byte[] pmtPrivate(int pid,int cc,int video,int audio,int descriptor){
        byte[] ts=pmtProgram(pid,cc,1,video,audio);
        ts[7]=(byte)(ts[7]+2);
        ts[25]=(byte)0xf0;
        ts[26]=2;
        ts[27]=(byte)descriptor;
        ts[28]=0;
        return ts;
    }
    private byte[] tsPacket(int pid,int cc){
        byte[] ts=new byte[188];
        ts[0]=0x47;ts[1]=(byte)((pid>>8)&0x1f);ts[2]=(byte)pid;ts[3]=(byte)(0x10|cc);
        return ts;
    }
    private byte[] adaptOnly(int pid,int cc){
        byte[] ts=new byte[188];
        ts[0]=0x47;ts[1]=(byte)((pid>>8)&0x1f);ts[2]=(byte)pid;ts[3]=(byte)(0x20|cc);
        ts[4]=1;ts[5]=0;
        return ts;
    }
    private byte[] nullPacket(){
        byte[] ts=new byte[188];
        ts[0]=0x47;ts[1]=0x1f;ts[2]=(byte)0xff;ts[3]=0x10;
        return ts;
    }
}
