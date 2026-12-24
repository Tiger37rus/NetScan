package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;
import static ru.treenota.netscan.Dhcp.*;
import java.util.*;

public class PppoeTrialTest {
    final byte[] q=PppoeDiscovery.request(new byte[]{2,1,1,1,1,1});
    byte[] incoming(int code,int id){
        byte[] b=q.clone();
        System.arraycopy(q,6,b,0,6);b[11]=9;b[15]=(byte)code;put(b,16,id);
        return b;
    }
    byte[] offer(){
        byte[] b=incoming(7,0);
        byte[] tags={1,2,0,1,65,1,4,0,1,77,1,16,0,1,88};
        System.arraycopy(tags,0,b,36,tags.length);put(b,18,31);
        return b;
    }
    byte[] lcp(){
        byte[] b=incoming(0,123);
        put(b,12,0x8864);put(b,18,11);put(b,20,0xc021);
        b[22]=1;put(b,24,9);b[26]=3;b[27]=5;put(b,28,0xc223);b[30]=5;
        return b;
    }
    @Test public void copyTagsAndMatch(){
        byte[] r=PppoeTrial.select(q,offer(),60);
        assertEquals(0x19,r[15]);assertEquals(26,word(r,18));
        assertEquals(77,r[40]);assertEquals(88,r[45]);
        byte[] b=incoming(0x65,123);
        assertEquals(123,PppoeTrial.confirmation(b,60,r));
        for(int i:new int[]{0,6,12,14,15,18,26,28}){
            b[i]^=1;assertEquals(0,PppoeTrial.confirmation(b,60,r));b[i]^=1;
        }
        for(int i=0;i<36;i++)assertEquals(0,PppoeTrial.confirmation(b,i,r));
        put(b,16,0);put(b,20,0x201);
        assertEquals(-1,PppoeTrial.confirmation(b,60,r));
    }
    @Test public void authMethods(){
        byte[] r=PppoeTrial.select(q,offer(),60),b=lcp();
        assertNull(PppoeTrial.auth(b,60,r,124));
        assertEquals("CHAP-MD5",PppoeTrial.auth(b,60,r,123));
        put(b,28,0xc023);b[27]=4;put(b,24,8);
        assertEquals("PAP",PppoeTrial.auth(b,60,r,123));
        b[27]=0;assertNull(PppoeTrial.auth(b,60,r,123));
    }
    String trial(int scenario){
        List<byte[]> sent=new ArrayList<>();
        CableRun run=new CableRun(CableRun.Mode.SESSION,x->{});
        int[] reads={0};long[] time={0};
        PppoeTrial t=new PppoeTrial((b,ms)->{
            time[0]+=ms*1000000L;
            if(scenario==3)return -1;
            if(scenario==1)run.cancel();
            if(scenario==2 && reads[0]>0)throw new IllegalStateException();
            byte[] frame=reads[0]++==0?incoming(0x65,123):lcp();
            System.arraycopy(frame,0,b,0,60);return 60;
        },p->{sent.add(p);return p.length;},run,()->time[0]);
        String s=t.test(offer(),60,q);
        assertEquals(scenario==3?1:2,sent.size());
        if(scenario!=3){
            assertEquals(0xa7,sent.get(1)[15]&255);
            assertEquals(123,word(sent.get(1),16));
            assertEquals(0,word(sent.get(1),18));
        }
        return s;
    }
    @Test public void normal(){assertTrue(trial(0).contains("CHAP-MD5"));}
    @Test public void cancel(){assertTrue(trial(1).contains("остановлена"));}
    @Test public void error(){assertTrue(trial(2).contains("прерван"));}
    @Test public void timeout(){assertTrue(trial(3).contains("не подтверждено"));}
}
