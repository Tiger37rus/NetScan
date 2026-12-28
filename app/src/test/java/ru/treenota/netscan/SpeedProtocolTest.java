package ru.treenota.netscan;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;
import static ru.treenota.netscan.Dhcp.*;

/** Synthetic Ethernet peer. No DNS, TCP sockets, USB or external servers are needed. */
public class SpeedProtocolTest {
    private static final byte[] LOCAL={10,0,0,7},DNS={10,0,0,1},OTHER={10,0,0,2};
    private static final byte[] SERVER={(byte)192,0,2,1},MAC={2,0,0,0,0,1};
    private static final String HOST="test.example";
    private static final long SECOND=1_000_000_000L;
    private long now=SECOND;
    private final ArrayDeque<byte[]> sent=new ArrayDeque<>();
    private final SpeedJob job=new SpeedJob();
    private final LanPath path=new LanPath(MAC,LOCAL,LanPath.parse("255.255.255.0"),DNS,DNS,OTHER,1500);
    private final SpeedPort port=new SpeedPort(path,frame->{
        sent.add(Arrays.copyOfRange(frame,14,14+word(frame,16)));
        return frame.length;
    });
    private SpeedEngine engine;
    private void start(String host,boolean auto){
        path.learn(DNS,MAC,now);path.learn(OTHER,MAC,now);
        job.host=host;job.port=5201;job.auto=auto;
        engine=new SpeedEngine(job,port,List.of(
            new IperfCatalog.Server("One","Moscow",host,new int[]{5201,5202,5203}),
            new IperfCatalog.Server("Two","Moscow","other.example",new int[]{3333})));
        tick();
    }
    private void tick(){engine.pump(now+=1_000_000L);}
    private byte[] answer(byte[] query){
        byte[] ip=Arrays.copyOf(query,query.length+16);
        System.arraycopy(query,16,ip,12,4);System.arraycopy(LOCAL,0,ip,16,4);
        put(ip,2,ip.length);put(ip,20,53);put(ip,22,word(query,20));put(ip,24,ip.length-20);
        put(ip,26,0);put(ip,30,0x8180);put(ip,34,1);
        int a=query.length;
        put(ip,a,0xc00c);put(ip,a+2,1);put(ip,a+4,1);put(ip,a+10,4);
        System.arraycopy(SERVER,0,ip,a+12,4);
        put(ip,10,0);put(ip,10,~sum(ip,0,20,0));
        return ip;
    }
    @Test public void dnsQuestionIsOneNot256AndRepliesAreBoundToRequest(){
        start(HOST,false);
        byte[] q=sent.remove();
        assertEquals(1,word(q,32));assertEquals(1,word(path.dns(DNS,123),32));
        assertEquals(0x100,word(q,30));assertEquals(0,word(q,34));
        assertEquals(0xffff,sum(q,20,q.length-20,sum(q,12,8,17+q.length-20)));
        byte[] reply=answer(q);
        for(int i=0;i<reply.length;i++)assertFalse(engine.input(reply,i,now));
        for(int index:new int[]{12,16,20,22,28,32,41,26}){
            byte[] wrong=reply.clone();wrong[index]^=1;
            assertFalse(engine.input(wrong,wrong.length,now));
        }
        assertTrue(engine.input(reply,reply.length,now));
        assertFalse(engine.input(reply,reply.length,now));
        tick();
        byte[] syn=sent.remove();
        assertEquals(6,syn[9]);assertEquals(5201,word(syn,22));assertEquals(2,syn[33]);
        assertArrayEquals(SERVER,Arrays.copyOfRange(syn,16,20));
    }
    @Test public void timeoutTriesSecondaryDnsAndSkipsAllPortsOfFailedHost(){
        start(HOST,true);
        sent.clear();now+=3*SECOND;tick();tick();
        byte[] backup=sent.remove();
        assertArrayEquals(OTHER,Arrays.copyOfRange(backup,16,20));
        now+=3*SECOND;tick();tick();
        assertEquals("other.example",job.host);assertEquals(3333,job.port);
        assertEquals(17,sent.remove()[9]);
        now+=30*SECOND;tick();
        assertTrue(job.done);assertFalse(job.reason.isEmpty());
    }
    @Test public void manualDnsTimeoutNeverChangesServer(){
        start(HOST,false);
        now+=3*SECOND;tick();tick();now+=3*SECOND;tick();
        assertTrue(job.done);assertEquals(HOST,job.host);assertEquals(5201,job.port);
        assertTrue(job.reason.contains("DNS"));
    }
    @Test public void pppUsesNegotiatedDnsAndExistingSession(){
        SpeedPort ppp=new SpeedPort(frame->{sent.add(frame);return frame.length;},
            new byte[12],27,LOCAL,DNS,OTHER,1492);
        job.host=HOST;job.port=5201;
        engine=new SpeedEngine(job,ppp,List.of());tick();
        byte[] frame=sent.remove();
        assertEquals(0x8864,word(frame,12));assertEquals(27,word(frame,16));
        assertEquals(1,word(frame,54));assertArrayEquals(DNS,Arrays.copyOfRange(frame,38,42));
        job.stop=true;tick();assertTrue(job.done);assertTrue(job.keepSession);
    }
    private final class Peer {
        final byte[] syn;
        int seq=700,ack;
        Peer(byte[] s){
            syn=s;assertEquals(2,syn[33]);
            ack=ByteBuffer.wrap(syn).getInt(24)+1;
            send(0x12,new byte[0]);
        }
        void send(int flags,byte... bytes){
            byte[] ip=new byte[40+bytes.length];
            ip[0]=0x45;put(ip,2,ip.length);ip[8]=64;ip[9]=6;
            System.arraycopy(SERVER,0,ip,12,4);System.arraycopy(LOCAL,0,ip,16,4);
            put(ip,10,~sum(ip,0,20,0));put(ip,20,word(syn,22));put(ip,22,word(syn,20));
            ByteBuffer.wrap(ip).putInt(24,seq).putInt(28,ack);
            ip[32]=0x50;ip[33]=(byte)flags;put(ip,34,65535);
            System.arraycopy(bytes,0,ip,40,bytes.length);
            put(ip,36,~TcpFlow.checksum(ip,20,ip.length-20));
            seq+=bytes.length+((flags&3)!=0?1:0);
            assertTrue(engine.input(ip,ip.length,now));
        }
        byte[] consume(byte[] packet){
            assertEquals(0xffff,TcpFlow.checksum(packet,20,packet.length-20));
            assertEquals(word(syn,20),word(packet,20));assertEquals(ack,ByteBuffer.wrap(packet).getInt(24));
            byte[] bytes=Arrays.copyOfRange(packet,40,packet.length);ack+=bytes.length;
            return bytes;
        }
        void state(int state){send(0x18,(byte)state);}
        void confirm(){send(0x10);}
    }
    private byte[] payload(){
        while(!sent.isEmpty()){
            byte[] p=sent.remove();
            if(p.length>40 || p[33]==2)return p;
        }
        throw new AssertionError("Missing TCP payload at "+job.stage);
    }
    private Peer control(){
        Peer c=new Peer(payload());tick();
        assertEquals(37,c.consume(payload()).length);
        return c;
    }
    @Test public void nonBusyErrorReusesAddressForNextPort(){
        start(HOST,true);
        byte[] reply=answer(sent.remove());
        engine.input(reply,reply.length,now);tick();
        Peer c=control();c.state(Iperf3.SERVER_ERROR);tick();tick();
        byte[] syn=payload();
        assertEquals(6,syn[9]);assertEquals(5202,word(syn,22));
        assertEquals(1,path.dnsTx);
    }
    @Test public void autoBusyMovesToAnotherHostBeforeMeasurement(){
        start("192.0.2.1",true);
        control().state(Iperf3.ACCESS_DENIED);tick();tick();
        assertFalse(job.done);assertEquals("other.example",job.host);
        assertEquals(3333,job.port);assertEquals(1,path.dnsTx);
    }
    @Test public void manualBusyRetriesOnceAfterTwoSecondsOnSameEndpoint(){
        start("192.0.2.1",false);
        control().state(Iperf3.ACCESS_DENIED);tick();
        assertFalse(job.done);sent.clear();
        now+=SECOND;tick();assertTrue(sent.isEmpty());
        now+=SECOND;tick();
        Peer retry=control();
        assertEquals(5201,word(retry.syn,22));
        assertArrayEquals(SERVER,Arrays.copyOfRange(retry.syn,16,20));
        retry.state(Iperf3.ACCESS_DENIED);tick();
        assertTrue(job.done);assertTrue(job.reason.contains("занят"));
        assertTrue(job.keepSession);assertEquals(0,job.downBytes);
    }
    @Test public void stopDuringBusyWaitNeverReconnects(){
        start("192.0.2.1",false);
        control().state(Iperf3.ACCESS_DENIED);tick();sent.clear();
        job.stop=true;tick();now+=3*SECOND;tick();
        assertTrue(job.done);assertEquals("Остановлено",job.reason);
        assertTrue(sent.isEmpty());assertTrue(job.keepSession);
    }
    @Test public void manualRetryCanFinishBothDirections(){
        start("192.0.2.1",false);job.manual=true;
        control().state(Iperf3.ACCESS_DENIED);tick();
        now+=2*SECOND;tick();
        direction(true);tick();direction(false);
        assertTrue(job.done);assertEquals("",job.reason);
        assertEquals(4000,job.downBytes);assertEquals(23360,job.upBytes);
        assertEquals(0,job.chart().length);
    }
    @Test public void busyUploadDoesNotSwitchAutoServerOrEraseDownload(){
        start("192.0.2.1",true);direction(true);tick();
        control().state(Iperf3.ACCESS_DENIED);tick();
        assertTrue(job.done);assertEquals("192.0.2.1",job.host);
        assertEquals(5201,job.port);assertEquals(4000,job.downBytes);
        assertEquals(0,job.upBytes);assertEquals(0,job.chart().length);
    }
    @Test public void busyUploadRetriesOnlyUploadOnSelectedServer(){
        start("192.0.2.1",false);direction(true);tick();
        control().state(Iperf3.ACCESS_DENIED);tick();
        assertFalse(job.done);assertEquals(4000,job.downBytes);
        now+=2*SECOND;tick();direction(false);
        assertEquals("",job.reason);assertTrue(job.done);
        assertEquals(4000,job.downBytes);assertEquals(23360,job.upBytes);
    }
    @Test public void traceKeepsTimeAxisAndSeparatesDirections(){
        job.sample(SECOND,50,false);
        SpeedJob.Point first=job.chart()[0];
        job.sample(4*SECOND,75,false);
        assertEquals(first,job.chart()[0]);
        assertEquals(0.125,first.progress,0.0001);
        assertEquals(0.5,job.chart()[1].progress,0.0001);
        job.sample(SECOND,12,true);
        assertEquals(1,job.chart().length);assertTrue(job.chart()[0].upload);
        job.sample(9*SECOND,14,true);
        assertEquals(1,job.chart()[1].progress,0.0001);
        job.stop=true;assertEquals(0,job.chart().length);
    }
    @Test public void terminalStatesHideTraceWithoutChangingMeasuredRate(){
        for(String reason:new String[]{"","Остановлено","Отказ сервера"}){
            SpeedJob run=new SpeedJob();
            run.downMbps=51.1;run.sample(SECOND,20,true);
            run.finish(reason);run.sample(2*SECOND,5,true);
            assertEquals(0,run.chart().length);
            assertEquals(51.1,run.downMbps,0.0001);
        }
    }
    @Test public void catalogSupportsLocalAndOriginalSearch(){
        IperfCatalog.Server s=new IperfCatalog.Server("MTS Moscow","Moscow",HOST,new int[]{3333});
        assertEquals("МТС · Москва",s.title());
        assertTrue(s.matches("  мОсК  мтс "));assertTrue(s.matches("Mts Mos"));
        assertTrue(s.matches("example:3333"));assertTrue(s.matches(""));
        assertFalse(s.matches("Барнаул"));
        IperfCatalog.Server b=new IperfCatalog.Server("Ertelecom Saint Petersburg","Saint Petersburg",HOST,new int[]{5201});
        assertEquals("Санкт-Петербург",b.cityName());assertTrue(b.matches("эртелеком петер"));
        assertEquals("Unknown",new IperfCatalog.Server("ISP","Unknown",HOST,new int[]{5201}).cityName());
    }
    @Test public void silentControlTimesOutWithoutInventingSpeed(){
        start("192.0.2.1",false);control();
        now+=6*SECOND;tick();assertFalse(job.done);
        assertTrue(job.stage.contains("повтор"));
        now+=2*SECOND;tick();control();
        now+=6*SECOND;tick();assertTrue(job.done);
        assertTrue(job.reason.contains("iPerf3"));assertEquals(0,job.downBytes);
    }
    private String json(byte[] framed){
        assertEquals(framed.length-4,Iperf3.length(framed));
        return new String(framed,4,framed.length-4,StandardCharsets.UTF_8);
    }
    private final Peer[] peers=new Peer[4];
    private Peer beginDirection(boolean reverse){
        Peer c=control();
        c.state(9);tick();
        String params=json(c.consume(payload()));
        assertEquals(reverse,params.contains("reverse"));
        c.state(10);tick();
        for(int i=0;i<4;i++)peers[i]=new Peer(payload());
        tick();
        for(Peer peer:peers){
            assertEquals(37,peer.consume(payload()).length);
            peer.confirm();
        }
        tick();tick();assertTrue(sent.isEmpty());
        c.state(1);checkAck(c);tick();assertFalse("Загрузка".equals(job.stage));
        c.state(2);checkAck(c);tick();
        assertEquals(reverse?"Загрузка":"Отдача",job.stage);
        return c;
    }
    private Peer transfer(boolean reverse){
        Peer c=beginDirection(reverse);
        if(reverse){
            for(Peer peer:peers)peer.send(0x18,new byte[1000]);
        }else{
            for(Peer peer:peers){
                for(int i=0;i<4;i++)assertEquals(1460,peer.consume(payload()).length);
                peer.confirm();
            }
        }
        now+=8*SECOND;tick();
        assertArrayEquals(new byte[]{4},c.consume(payload()));
        return c;
    }
    private void direction(boolean reverse){report(transfer(reverse),reverse);}
    private void report(Peer c,boolean reverse){
        c.state(13);tick();
        String result=json(c.consume(payload()));
        assertTrue(result.contains("\"id\":5"));
        assertTrue(result.contains("\"bytes\":"+(reverse?1000:5840)));
        c.send(0x18,(byte)0,(byte)0);tick();
        c.send(0x18,(byte)0,(byte)2,(byte)'{');tick();tick();
        c.send(0x18,(byte)'}',(byte)14);tick();tick();
        assertArrayEquals(new byte[]{16},c.consume(payload()));
        c.confirm();tick();
    }
    @Test public void silentSelectedHostCanRecoverWithoutSwitching(){
        start("192.0.2.1",false);control().confirm();
        now+=6*SECOND;tick();assertFalse(job.done);
        now+=2*SECOND;tick();direction(true);tick();direction(false);
        assertTrue(job.done);assertEquals("",job.reason);
        assertEquals(5201,job.port);assertEquals("192.0.2.1",job.host);
    }
    @Test public void autoSilenceTriesNextPortWithoutWaitingForManualRetry(){
        start("192.0.2.1",true);control().confirm();
        now+=6*SECOND;tick();tick();
        assertEquals(5202,word(payload(),22));
        assertEquals(0,job.downBytes);
    }
    @Test public void delayedUploadReportFinishesWithoutSecondTransfer(){
        start("192.0.2.1",false);
        direction(true);tick();Peer c=transfer(false);c.confirm();
        now+=6*SECOND;tick();
        assertFalse(job.done);assertEquals("Обмен результатами",job.stage);
        report(c,false);assertTrue(job.done);assertEquals("",job.reason);
        assertEquals(4000,job.downBytes);assertEquals(23360,job.upBytes);
    }
    @Test public void missingFinalReportPreservesLocalRatesAndEndsOnSameHost(){
        start("192.0.2.1",true);direction(true);tick();
        transfer(false).confirm();
        now+=11*SECOND;tick();
        assertTrue(job.done);assertTrue(job.reason.contains("локальные"));
        assertEquals(5201,job.port);assertEquals("192.0.2.1",job.host);
        assertEquals(0.004,job.downMbps,0.00001);
        assertEquals(0.02336,job.upMbps,0.00001);
    }
    @Test public void stopDuringReportWaitKeepsSession(){
        start("192.0.2.1",false);transfer(true).confirm();
        now+=6*SECOND;tick();assertFalse(job.done);
        job.stop=true;tick();assertEquals("Остановлено",job.reason);
        assertTrue(job.keepSession);assertEquals(0,job.upBytes);
    }
    private void checkAck(Peer p){
        byte[] ack=sent.remove();
        assertEquals(40,ack.length);assertEquals(0x10,ack[33]);
        assertEquals(word(p.syn,20),word(ack,20));
        assertEquals(p.seq,ByteBuffer.wrap(ack).getInt(28));
        assertEquals(0xffff,TcpFlow.checksum(ack,20,20));
    }
    @Test public void consecutivePacketsUseOneCumulativeAckPerPair(){
        start("192.0.2.1",false);beginDirection(true);
        assertTrue(sent.isEmpty());byte[] packet=new byte[1460];
        for(int i=0;i<100;i++){
            for(Peer peer:peers)peer.send(0x18,packet);
            assertTrue(sent.isEmpty());
            for(Peer peer:peers)peer.send(0x18,packet);
            assertEquals(4,sent.size());
            for(Peer peer:peers)checkAck(peer);
        }
        now+=8*SECOND;tick();
        assertEquals(800L*1460,job.downBytes);
    }
    @Test public void singleSegmentAckIsFlushedWithoutAnotherPacket(){
        start("192.0.2.1",false);beginDirection(true);
        peers[1].send(0x18,new byte[100]);
        tick();assertTrue(sent.isEmpty());tick();checkAck(peers[1]);
        tick();assertTrue(sent.isEmpty());
    }
    @Test public void gapAndRepairAreAcknowledgedImmediatelyWithoutDoubleCounting(){
        start("192.0.2.1",false);beginDirection(true);
        Peer peer=peers[0];int first=peer.seq;
        peer.seq+=100;peer.send(0x18,new byte[100]);
        peer.seq=first;checkAck(peer);
        peer.send(0x18,new byte[100]);peer.seq+=100;checkAck(peer);
        peer.seq=first;peer.send(0x18,new byte[200]);checkAck(peer);
        now+=8*SECOND;tick();assertEquals(200,job.downBytes);
    }
    @Test public void uploadRefillsWithVerifiedChecksumsAndOnlyCountsConfirmedBytes(){
        start("192.0.2.1",false);direction(true);tick();beginDirection(false);
        CableRun run=new CableRun(CableRun.Mode.CONNECT,stage->{});
        assertEquals(16,SpeedAttach.readBatch(run));
        run.speedEngine=engine;assertEquals(4,SpeedAttach.readBatch(run));
        for(Peer peer:peers){
            for(int i=0;i<4;i++)assertEquals(1460,peer.consume(payload()).length);
            peer.confirm();
        }
        tick();
        for(Peer peer:peers){
            for(int i=0;i<8;i++)assertArrayEquals(new byte[1460],peer.consume(payload()));
        }
        peers[0].confirm();
        now+=8*SECOND;tick();
        assertEquals(1460L*(4*4+8),job.upBytes);
        assertEquals(16,SpeedAttach.readBatch(run));
    }
    @Test public void sessionReaderPreservesFramesTimeoutAndIdlePath(){
        CableRun run=new CableRun(CableRun.Mode.CONNECT,stage->{});
        byte[] buffer=new byte[128];
        EcmTrial.Input input=(bytes,timeout)->{
            assertTrue(bytes==buffer);bytes[0]=42;
            return timeout==1?-1:timeout;
        };
        assertEquals(200,SpeedAttach.read(run,input,buffer,200));
        assertEquals(42,buffer[0]);
        start("192.0.2.1",false);beginDirection(true);run.speedEngine=engine;
        assertEquals(4,SpeedAttach.read(run,input,buffer,4));
        assertEquals(-1,SpeedAttach.read(run,input,buffer,1));
        assertEquals(16,SpeedAttach.readBatch(run));
    }
    @Test public void failedUsbWriteDoesNotTriggerBlindRetry(){
        start("192.0.2.1",false);control();
        port.usbFail++;now+=6*SECOND;tick();
        assertTrue(job.done);assertEquals(1,job.usbFail);
    }
    @Test public void partialAckOnUploadKeepsRemainingPayloadAndChecksum(){
        start("192.0.2.1",false);direction(true);tick();beginDirection(false);
        Peer peer=peers[0];byte[] first=payload();
        int seq=peer.ack;
        assertEquals(1460,peer.consume(first).length);
        peer.ack=seq+350;peer.confirm();sent.clear();
        now+=SECOND;tick();
        byte[] retry=payload();
        assertArrayEquals(new byte[1110],peer.consume(retry));
        assertEquals(0,job.upBytes);
    }
    @Test public void bothDirectionsFinishAndCountOnlyUsefulConfirmedBytes(){
        start("192.0.2.1",false);
        direction(true);assertFalse(job.done);assertEquals(4000,job.downBytes);
        tick();direction(false);
        assertTrue(job.done);assertEquals("",job.reason);assertEquals(23360,job.upBytes);
        assertEquals(0.004,job.downMbps,0.00001);
        assertEquals(0.02336,job.upMbps,0.00001);
    }
    @Test public void compactLabelsRetainServerAndLocale(){
        assertEquals("Hostkey · Москва",new IperfCatalog.Server("Hostkey Moscow","Moscow",HOST,new int[]{5201}).title());
        assertEquals("24,5",SpeedJob.number(24.5));assertEquals("—",SpeedJob.number(0));
    }
    @Test public void changingConnectionStopsTestWithoutWritingToOldPath(){
        CableRun run=new CableRun(CableRun.Mode.CONNECT,stage->{});
        job.host=HOST;job.port=5201;run.speed=job;run.speedPort=port;path.learn(DNS,MAC,now);
        SpeedAttach.pump(run,now);
        assertEquals(1,sent.size());
        run.speedPort=new SpeedPort(path,frame->frame.length);
        SpeedAttach.pump(run,now+SECOND);
        assertTrue(job.done);assertEquals("Подключение изменилось",job.reason);
        assertNull(run.speedEngine);assertEquals(1,sent.size());assertFalse(run.cancelled());
    }
    @Test public void cableLossBeforeFirstPacketStillEndsJob(){
        CableRun run=new CableRun(CableRun.Mode.STATIC,stage->{});
        run.speed=job;run.speedPort=port;run.waitLink=true;
        SpeedAttach.pump(run,now);
        assertTrue(job.done);assertEquals("Кабель отключён",job.reason);assertTrue(sent.isEmpty());
    }
    @Test public void dnsNegativeResponseCanUseSecondResolverImmediately(){
        start(HOST,false);
        byte[] response=answer(sent.remove());
        put(response,30,0x8183);
        assertTrue(engine.input(response,response.length,now));tick();
        byte[] backup=sent.remove();
        assertArrayEquals(OTHER,Arrays.copyOfRange(backup,16,20));
        byte[] ok=answer(backup);
        assertTrue(engine.input(ok,ok.length,now));tick();
        assertEquals(6,sent.remove()[9]);
    }
    @Test public void tcpRetransmitAndPartialAckDoNotInflateUpload(){
        start("192.0.2.1",false);
        Peer c=new Peer(payload());tick();
        byte[] cookie=payload();assertEquals(77,cookie.length);
        int start=c.ack;
        c.ack+=10;c.confirm();tick();
        assertTrue(sent.isEmpty());
        now+=SECOND;tick();
        byte[] retry=payload();
        assertEquals(start+10,ByteBuffer.wrap(retry).getInt(24));
        assertEquals(27,c.consume(retry).length);
        c.confirm();tick();
        assertTrue(sent.isEmpty());
        assertEquals(0,job.upBytes);
    }
}
