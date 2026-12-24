package ru.treenota.netscan;

import org.junit.Test;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.ArrayList;
import static org.junit.Assert.*;
import static ru.treenota.netscan.Dhcp.*;

public class GatewayTest {
    private static final byte[] CLIENT={2,11,22,33,44,55}, ROUTER={2,1,2,3,4,5};
    private static final byte[] LOCAL={10,0,0,88}, IP={10,0,0,1}, MASK={-1,-1,-1,0};

    private static void set(byte[] b, int i, byte[] bytes) {
        System.arraycopy(bytes,0,b,i,bytes.length);
    }

    private static void checksum(byte[] b,int i,int length,int field) {
        put(b,field,0);
        put(b,field,~sum(b,i,length,0));
    }

    private static byte[] arp(int op,byte[] from,byte[] to) {
        byte[] b=new byte[60];
        set(b,0,CLIENT);set(b,6,ROUTER);
        put(b,12,0x806);put(b,14,1);put(b,16,0x800);
        b[18]=6;b[19]=4;put(b,20,op);
        set(b,22,ROUTER);set(b,28,from);set(b,32,CLIENT);set(b,38,to);
        return b;
    }

    private static byte[] response(byte[] request) {
        byte[] b=request.clone();
        set(b,0,CLIENT);set(b,6,ROUTER);
        b[22]=64;set(b,26,IP);set(b,30,LOCAL);
        checksum(b,14,20,24);
        b[34]=0;
        checksum(b,34,b.length-34,36);
        return b;
    }

    private static byte[] dhcpReply(byte[] q,int kind){
        byte[] b=q.clone();
        set(b,6,ROUTER);
        set(b,26,IP);
        checksum(b,14,20,24);
        put(b,34,67);put(b,36,68);
        b[42]=2;set(b,58,LOCAL);
        byte[] options={53,1,(byte)kind,54,4,10,0,0,1,1,4,-1,-1,-1,0,3,4,10,0,0,1,6,4,1,1,1,1,
                51,4,0,0,0,60,-1};
        set(b,282,options);
        return b;
    }

    static class Wire implements EcmTrial.Input, LanMarker.Output {
        final ArrayDeque<byte[]> queued=new ArrayDeque<>();
        final ArrayList<String> events=new ArrayList<>();
        final CableRun run=new CableRun(CableRun.Mode.GATEWAY,events::add);
        long time;
        int released, probes, lookups, pings, replies, ackLease=60;
        boolean arpLost, conflict, omitGateway, crash, partial, stopOnPing, stopAfterRequest, failRelease;
        int replyBits=7;
        public int send(byte[] q){
            assertArrayEquals(CLIENT,Arrays.copyOfRange(q,6,12));
            if(word(q,12)==0x0806){
                assertEquals(60,q.length);
                assertArrayEquals(CLIENT,Arrays.copyOfRange(q,22,28));
                if(word(q,20)==2){
                    replies++;
                    assertArrayEquals(ROUTER,Arrays.copyOfRange(q,0,6));
                    assertArrayEquals(ROUTER,Arrays.copyOfRange(q,32,38));
                    return q.length;
                }
                assertEquals(1,word(q,20));
                if(q[28]==0){
                    probes++;
                    assertArrayEquals(new byte[4],Arrays.copyOfRange(q,28,32));
                    assertArrayEquals(LOCAL,Arrays.copyOfRange(q,38,42));
                    if(conflict)queued.add(arp(2,LOCAL,IP));
                }else{
                    lookups++;
                    assertEquals(3,probes);
                    assertTrue(time>=4000000000L && time<=10000000000L);
                    assertArrayEquals(LOCAL,Arrays.copyOfRange(q,28,32));
                    assertArrayEquals(IP,Arrays.copyOfRange(q,38,42));
                    if(!arpLost)queued.add(arp(2,IP,LOCAL));
                }
            } else if(q[23]==17){
                assertArrayEquals(CLIENT,Arrays.copyOfRange(q,70,76));
                if(q[284]==1)queued.add(dhcpReply(q,2));
                else if(q[284]==3){
                    byte[] b=dhcpReply(q,5);
                    b[314]=(byte)ackLease;
                    if(omitGateway)b[297]=99;
                    queued.add(b);
                    if(stopAfterRequest)run.cancel();
                } else {
                    assertEquals(7,q[284]);
                    assertArrayEquals(LOCAL,Arrays.copyOfRange(q,54,58));
                    assertArrayEquals(ROUTER,Arrays.copyOfRange(q,0,6));
                    released++;
                    if(failRelease)return -1;
                }
            } else {
                assertEquals(1,q[23]);
                assertEquals(1,q[22]);
                assertEquals(8,q[34]);
                assertEquals(65535,sum(q,14,20,0));
                assertEquals(65535,sum(q,34,q.length-34,0));
                assertArrayEquals(IP,Arrays.copyOfRange(q,30,34));
                assertArrayEquals(ROUTER,Arrays.copyOfRange(q,0,6));
                assertEquals(1+(pings++ % 3),word(q,40));
                if(crash)throw new IllegalStateException();
                if(partial)return q.length-1;
                if(stopOnPing)run.cancel();
                if(pings==1)queued.add(arp(1,IP,LOCAL));
                if((replyBits & (1<<(pings-1)))!=0)queued.add(response(q));
            }
            return q.length;
        }

        public int read(byte[] b,int timeout){
            assertTrue(timeout>0);
            if(queued.isEmpty()){time+=timeout*1000000L;return -1;}
            time+=1000000;
            byte[] frame=queued.remove();
            set(b,0,frame);
            return frame.length;
        }

        String test(){
            Dhcp d=new Dhcp(this,this,run,CLIENT,()->time);
            EcmTrialTest.Fake port=new EcmTrialTest.Fake();
            StringBuilder log=new StringBuilder();
            String result=EcmTrial.run(port,log,d);
            assertEquals(0,port.alt);
            assertEquals(1,port.releases);
            assertEquals(1,released);
            assertTrue(log.toString().contains("after=0 · release OK"));
            return result;
        }
    }

    @Test public void grantProbeResolvePingAndRelease(){
        Wire w=new Wire();
        String report=w.test();
        assertTrue(report,report.contains("3 из 3") && report.contains("1.33 мс"));
        assertEquals(1,w.replies);
        assertTrue(report.contains("DHCPRELEASE"));
        assertEquals(3,w.pings);
    }
    @Test public void lossIsNotNoLink(){
        Wire w=new Wire(); w.replyBits=5;
        assertTrue(w.test().contains("2 из 3"));
        w=new Wire(); w.replyBits=0;
        String result=w.test();
        assertTrue(result.contains("0 из 3") && result.contains("шлюз ответил"));
    }
    @Test public void noArpNoPing(){
        Wire w=new Wire(); w.arpLost=true;
        assertTrue(w.test().contains("нет ответа шлюза"));
        assertEquals(0,w.pings);assertEquals(2,w.lookups);
    }
    @Test public void noFallbackWhenAckMissingGateway(){
        Wire w=new Wire(); w.omitGateway=true;
        assertTrue(w.test().contains("Шлюз не указан"));
        assertEquals(0,w.probes);assertEquals(0,w.pings);
    }
    @Test public void conflictStopsBeforeUse(){
        Wire w=new Wire();w.conflict=true;
        assertTrue(w.test().contains("конфликт"));
        assertEquals(0,w.lookups);assertEquals(0,w.pings);
    }
    @Test public void shortLease(){
        Wire w=new Wire();w.ackLease=15;
        assertTrue(w.test().contains("короче"));
        assertEquals(0,w.probes);
    }
    @Test public void cancellationRestores(){
        Wire w=new Wire();w.stopOnPing=true;
        assertTrue(w.test().contains("остановлена"));
        assertEquals(1,w.pings);
        w=new Wire();w.stopAfterRequest=true;
        assertTrue(w.test().contains("остановлена"));
        assertEquals(0,w.probes);
    }
    @Test public void failureStillReleases(){
        Wire w=new Wire();w.crash=true;
        assertTrue(w.test().contains("прервалась"));
        w=new Wire();w.partial=true;
        assertTrue(w.test().contains("передать кадр"));
        w=new Wire();w.failRelease=true;
        assertTrue(w.test().contains("Не удалось отправить DHCPRELEASE"));
    }
    @Test public void invalidTargets(){
        assertTrue(GatewayFrames.onLink(LOCAL,MASK,IP));
        for(byte[] address:new byte[][]{null,LOCAL,{10,0,0,-1},{10,0,0,0},{11,0,0,1},{127,0,0,1},{-32,0,0,1}})
            assertFalse(GatewayFrames.onLink(LOCAL,MASK,address));
        for(byte[] mask:new byte[][]{null,{0,0,0,0},{-1,-1,-1,-1},{-1,-1,-1,127}})
            assertFalse(GatewayFrames.onLink(LOCAL,mask,IP));
    }
    @Test public void onlyMatchingArp(){
        GatewayFrames frames=new GatewayFrames(CLIENT,LOCAL,IP);
        byte[] b=arp(2,IP,LOCAL);
        for(int n=0;n<42;n++)assertEquals(GatewayFrames.Arp.IGNORE,frames.receiveArp(b,n,true));
        for(int index:new int[]{0,6,12,15,17,19,20,22,28,32,38}){
            b[index]^=1;
            assertEquals(GatewayFrames.Arp.IGNORE,frames.receiveArp(b,b.length,true));
            b[index]^=1;
        }
        assertEquals(GatewayFrames.Arp.IGNORE,frames.receiveArp(b,b.length,false));
        assertEquals(GatewayFrames.Arp.CONFLICT,frames.receiveArp(arp(1,new byte[4],LOCAL),60,false));
        assertEquals(GatewayFrames.Arp.RESOLVED,frames.receiveArp(b,b.length,true));
    }
    @Test public void rejectOtherEchoAndCorruption(){
        GatewayFrames frames=new GatewayFrames(CLIENT,LOCAL,IP);
        frames.receiveArp(arp(2,IP,LOCAL),60,true);
        byte[] q=frames.echo(1,new byte[24]),r=response(q);
        assertTrue(frames.isEchoReply(r,r.length,q));
        for(int n=0;n<r.length;n++)assertFalse(frames.isEchoReply(r,n,q));
        for(int at:new int[]{0,6,12,14,16,20,23,26,30,34,35,38,40,42,65}){
            byte[] bad=r.clone();
            bad[at]^=1;
            checksum(bad,14,20,24);
            checksum(bad,34,bad.length-34,36);
            assertFalse("byte "+at,frames.isEchoReply(bad,bad.length,q));
        }
        r[36]^=1;
        assertFalse(frames.isEchoReply(r,r.length,q));
    }

    private String session(Wire wire,int scenario){
        CableRun run=new CableRun(CableRun.Mode.STATIC,wire.events::add,
            new StaticProfile("Дом","10.0.0.88;255.255.255.0;10.0.0.1;;"));
        int[] idle={0};
        EcmTrial.Input input=(buffer,timeout)->{
            if(run.ready){
                assertTrue(++idle[0]<10);
                if(scenario==1)wire.queued.add(arp(2,LOCAL,IP));
                else if(scenario==2)return -1;
                else if(idle[0]==1){
                    wire.queued.add(arp(1,IP,LOCAL));
                    run.requestPing();
                }else if(wire.pings==6)run.cancel();
            }
            return wire.read(buffer,timeout);
        };
        String result=new GatewayCheck(input,wire,run,new GatewayFrames(CLIENT,LOCAL,IP),
            ()->wire.time).test(new byte[2048]);
        assertFalse(run.ready);
        assertEquals(0,wire.released);
        return result;
    }

    @Test public void repeatWithoutReopening(){
        Wire w=new Wire();w.replyBits=63;
        assertTrue(session(w,0).contains("Сеанс завершён"));
        assertEquals(3,w.probes);
        assertEquals(2,w.lookups);
        assertEquals(6,w.pings);
        assertEquals(2,w.replies);
    }
    @Test public void conflictWhileIdle(){assertTrue(session(new Wire(),1).contains("конфликт"));}
    @Test public void usbFailureWhileIdle(){assertTrue(session(new Wire(),2).contains("USB"));}
}
