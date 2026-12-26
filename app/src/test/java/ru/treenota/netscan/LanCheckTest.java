package ru.treenota.netscan;
import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

public class LanCheckTest {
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
    private String run(boolean cancel,boolean silent){
        List<byte[]> sent=new ArrayList<>();
        long[] time={0};
        CableRun run=new CableRun(CableRun.Mode.CHECK,stage->{});
        Dhcp dhcp=new Dhcp((buf,t)->{
            time[0]+=Math.max(t,1)*1000000L;
            if(sent.isEmpty())return -1;
            byte[] last=sent.get(sent.size()-1);
            if(sent.size()<=2){
                byte[] b=reply(sent.get(0));
                b[6]=2;
                if(sent.size()==2){
                    b[284]=5;
                    b[309]=51;b[310]=4;b[314]=60;b[315]=-1;
                }
                System.arraycopy(b,0,buf,0,b.length);
                return b.length;
            }
            if(cancel)run.cancel();
            if(silent)return -1;
            return -1;
        },q->{sent.add(q.clone());return q.length;},run,new byte[]{2,1,2,3,4,5},()->time[0]);
        dhcp.read(new byte[2048],5000);
        return dhcp.summary();
    }
    @Test public void finishesWithoutReplies(){
        String text=run(false,true);
        assertTrue(text.contains("ответ не получен") || text.contains("пределу 60"));
        assertTrue(text.contains("DHCPRELEASE"));
        assertTrue(text.contains("Проверка завершена") || text.contains("пределу 60"));
    }
    @Test public void cancelStopsCheck(){
        String text=run(true,true);
        assertTrue(text.contains("отменена"));
        assertTrue(text.contains("DHCPRELEASE"));
    }
    @Test public void silenceStillEnds(){
        String text=run(false,true);
        assertFalse(text.contains("Продлений"));
        assertTrue(text.contains("Время"));
    }
}
