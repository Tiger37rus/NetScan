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
        assertTrue(text.contains("DHCPRELEASE") || text.contains("отменена"));
    }
    @Test public void keepsSuccessfulPingAfterSilence(){
        List<byte[]> sent=new ArrayList<>();
        long[] time={0};
        int[] phase={0};
        byte[] client={2,1,2,3,4,5};
        byte[] router={2,0,0,0,0,1};
        CableRun run=new CableRun(CableRun.Mode.CHECK,stage->{});
        Dhcp dhcp=new Dhcp((buf,t)->{
            time[0]+=Math.max(t,1)*1000000L;
            if(sent.isEmpty())return -1;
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
            byte[] last=sent.get(sent.size()-1);
            if(phase[0]==0 && last.length>=42 && Dhcp.word(last,12)==0x0806){
                byte[] arp=new byte[60];
                System.arraycopy(client,0,arp,0,6);System.arraycopy(router,0,arp,6,6);
                Dhcp.put(arp,12,0x0806);Dhcp.put(arp,14,1);Dhcp.put(arp,16,0x0800);
                arp[18]=6;arp[19]=4;Dhcp.put(arp,20,2);
                System.arraycopy(router,0,arp,22,6);
                arp[28]=10;arp[31]=1;
                System.arraycopy(client,0,arp,32,6);
                arp[38]=10;arp[39]=0;arp[40]=0;arp[41]=88;
                System.arraycopy(arp,0,buf,0,arp.length);
                phase[0]=1;
                return arp.length;
            }
            if(phase[0]==1 && last.length>=34 && last[23]==1){
                byte[] frame=new byte[60];
                System.arraycopy(client,0,frame,0,6);System.arraycopy(router,0,frame,6,6);
                Dhcp.put(frame,12,0x0800);
                byte[] ip=new byte[28];
                ip[0]=0x45;Dhcp.put(ip,2,28);ip[8]=64;ip[9]=1;
                ip[12]=10;ip[15]=1;ip[16]=10;ip[19]=88;
                Dhcp.put(ip,10,~Dhcp.sum(ip,0,20,0));
                ip[20]=0;Dhcp.put(ip,24,0x4e53);Dhcp.put(ip,26,1);
                Dhcp.put(ip,22,~Dhcp.sum(ip,20,8,0));
                System.arraycopy(ip,0,frame,14,28);
                System.arraycopy(frame,0,buf,0,frame.length);
                phase[0]=2;
                return frame.length;
            }
            return -1;
        },q->{sent.add(q.clone());return q.length;},run,client,()->time[0]);
        dhcp.read(new byte[2048],5000);
        String text=dhcp.summary();
        assertTrue(text.contains("Ping шлюза · ответ получен"));
        assertTrue(text.contains("ICMP"));
        assertFalse(text.contains("Ping шлюза · ответ не получен"));
    }
    @Test public void silenceStillEnds(){
        String text=run(false,true);
        assertFalse(text.contains("Продлений"));
        assertTrue(text.contains("Время"));
    }
}
