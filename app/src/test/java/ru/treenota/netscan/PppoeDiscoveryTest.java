package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;
import static ru.treenota.netscan.Dhcp.put;
import static ru.treenota.netscan.Dhcp.word;
import static ru.treenota.netscan.PppoeDiscovery.*;

public class PppoeDiscoveryTest {
    final byte[] mac={2,1,2,3,4,5};
    final CableRun run=new CableRun(CableRun.Mode.PPPOE,s->{});
    private byte[] answer(byte[] q){
        byte[] b=q.clone();
        System.arraycopy(mac,0,b,0,6);
        b[11]=9;b[15]=7;
        put(b,18,30);
        byte[] tags={1,2,0,3,65,67,49,1,1,0,3,78,69,84};
        System.arraycopy(tags,0,b,36,tags.length);
        return b;
    }
    @Test public void packet(){
        byte[] q=request(mac),b=answer(q);
        assertEquals(0x8863,word(q,12));
        assertEquals(0x1109,word(q,14));
        assertEquals(16,word(q,18));
        assertTrue(offer(b,60,q).contains("AC1"));
        assertTrue(offer(b,60,q).contains("NET"));
        for(int i=0;i<50;i++)assertNull(offer(b,i,q));
        for(int i:new int[]{0,6,12,14,15,16,18,22,26,28,37,38}){
            b[i]^=1;assertNull("offset "+i,offer(b,60,q));b[i]^=1;
        }
    }
    @Test public void retryAndReceive(){
        long[] time={0};int[] count={0};byte[][] sent={null};
        PppoeDiscovery p=new PppoeDiscovery((b,t)->{
            time[0]+=t*1000000L;
            if(count[0]<2)return -1;
            System.arraycopy(answer(sent[0]),0,b,0,60);return 60;
        },q->{assertEquals(9,q[15]);count[0]++;sent[0]=q;return q.length;},run,mac,()->time[0]);
        assertEquals(60,p.read(new byte[2048],5000));
        assertEquals(2,count[0]);assertTrue(p.summary().contains("AC1"));
        assertTrue(p.summary().contains("Сеанс не открывался"));
        assertEquals(1,p.concentrators().size());
        assertTrue(p.concentrators().get(0).count>1);
    }

    @Test public void sameNameDifferentMac(){
        long[] time={0};int[] n={0};byte[][] sent={null};
        PppoeDiscovery p=new PppoeDiscovery((b,t)->{
            time[0]+=t*1000000L;
            if(sent[0]==null)return -1;
            byte[] answer=answer(sent[0]);
            answer[11]=(byte)(9+(n[0]++%2));
            System.arraycopy(answer,0,b,0,60);return 60;
        },q->{sent[0]=q;return q.length;},run,mac,()->time[0]);
        p.read(new byte[2048],5000);
        assertEquals(2,p.concentrators().size());
        assertTrue(p.summary().contains("обнаружено концентраторов 2"));
        assertNotEquals(p.concentrators().get(0).mac,p.concentrators().get(1).mac);
    }

    @Test public void unknownConcentratorKept(){
        long[] time={0};byte[][] sent={null};
        PppoeDiscovery p=new PppoeDiscovery((b,t)->{
            time[0]+=t*1000000L;
            if(sent[0]==null)return -1;
            System.arraycopy(answer(sent[0]),0,b,0,60);return 60;
        },q->{sent[0]=q;return q.length;},run,mac,()->time[0]);
        p.read(new byte[2048],5000);
        assertTrue(p.summary().contains("AC1"));
        assertTrue(p.summary().contains("отсутствует в справочнике") || p.summary().contains("Нет совпадения"));
    }
    @Test public void timeout(){
        long[] time={0};int[] sends={0};
        PppoeDiscovery p=new PppoeDiscovery((b,t)->{time[0]+=t*1000000L;return -1;},
            q->{sends[0]++;return q.length;},run,mac,()->time[0]);
        assertEquals(0,p.read(new byte[2048],5000));
        assertEquals(2,sends[0]);assertTrue(p.summary().contains("не получен"));
    }
    @Test public void manualMissDoesNotOpenSession(){
        long[] time={0};byte[][] sent={null};int[] padr={0};
        CableRun online=new CableRun(CableRun.Mode.ONLINE,s->{});
        online.target=new PppTarget(PppTarget.Mode.MANUAL,"AC1","02:01:02:03:04:08");
        PppoeDiscovery p=new PppoeDiscovery((b,t)->{
            time[0]+=t*1000000L;
            if(sent[0]==null)return -1;
            System.arraycopy(answer(sent[0]),0,b,0,60);return 60;
        },q->{
            if((q[15]&255)==0x19)padr[0]++;
            sent[0]=q;return q.length;
        },online,mac,()->time[0]);
        p.read(new byte[2048],5000);
        assertEquals(0,padr[0]);
        assertTrue(p.summary().contains("Автоматическая замена не выполнялась"));
        assertTrue(p.summary().contains("Сеанс не открывался"));
    }
    @Test public void preferredMissNotifiesAndKeepsWindow(){
        long[] time={0};byte[][] sent={null};
        CableRun online=new CableRun(CableRun.Mode.ONLINE,s->{});
        online.login=new PppLogin("a","b",false);
        online.target=new PppTarget(PppTarget.Mode.PREFERRED,"OTHER","02:01:02:03:04:09");
        PppoeDiscovery p=new PppoeDiscovery((b,t)->{
            time[0]+=t*1000000L;
            if(sent[0]==null)return -1;
            if((sent[0][15]&255)==9){
                System.arraycopy(answer(sent[0]),0,b,0,60);return 60;
            }
            return -1;
        },q->{sent[0]=q;return q.length;},online,mac,()->time[0]);
        p.read(new byte[2048],5000);
        assertTrue(p.summary().contains("Предпочтительный концентратор не ответил"));
        assertTrue(time[0]>=2500000000L);
    }
    @Test public void cancel(){
        run.cancel();
        PppoeDiscovery p=new PppoeDiscovery((b,t)->{throw new AssertionError();},
            q->{throw new AssertionError();},run,mac,System::nanoTime);
        assertEquals(0,p.read(new byte[2048],5000));
        assertTrue(p.summary().contains("остановлена"));
    }
}
