package ru.treenota.netscan;
import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

public class UsbRateCheckTest {
    private static final byte[] CLIENT={0x02,0,0,0,0,1};
    private static final byte[] GWMAC={(byte)0xdc,(byte)0x8e,(byte)0x8d,(byte)0xb2,0x1a,0x17};
    @Test public void sendsThreeRatesAndCountsReplies(){
        List<byte[]> sent=new ArrayList<>();
        long[] time={0};
        CableRun run=new CableRun(CableRun.Mode.RATE,stage->{});
        byte[][] last={null};
        UsbRateCheck check=new UsbRateCheck((buf,timeout)->{
            time[0]+=Math.max(timeout,1)*1_000_000L;
            if(last[0]==null)return -1;
            byte[] reply=reply(last[0]);
            if(reply==null)return -1;
            System.arraycopy(reply,0,buf,0,reply.length);
            return reply.length;
        },frame->{sent.add(frame);last[0]=frame;return frame.length;},run,()->time[0],new int[]{1,1,1},new int[]{1,5,20});
        String text=check.open(new byte[2048],request(),ack(),CLIENT,0);
        assertTrue(text.contains("Испытание USB успешно"));
        assertTrue(text.contains("Успешных отправок 26"));
        assertTrue(text.contains("ответов 26"));
        assertTrue(text.contains("потерь 0"));
        assertEquals(1+1+5+20+1,sent.size());
    }
    @Test public void firstBulkOutErrorStopsFurtherSends(){
        List<byte[]> sent=new ArrayList<>();
        long[] time={0};
        CableRun run=new CableRun(CableRun.Mode.RATE,stage->{});
        byte[][] last={null};
        int[] icmp={0};
        UsbRateCheck check=new UsbRateCheck((buf,timeout)->{
            time[0]+=Math.max(timeout,1)*1_000_000L;
            if(last[0]==null)return -1;
            byte[] reply=reply(last[0]);
            if(reply==null)return -1;
            System.arraycopy(reply,0,buf,0,reply.length);
            return reply.length;
        },frame->{
            sent.add(frame);
            last[0]=frame;
            if(frame.length>=34 && Dhcp.word(frame,12)==0x0800 && frame[23]==1){
                icmp[0]++;
                if(icmp[0]==1)return -1;
            }
            return frame.length;
        },run,()->time[0],new int[]{2,2,2},new int[]{1,5,20});
        String text=check.open(new byte[2048],request(),ack(),CLIENT,0);
        assertTrue(text.contains("первой ошибки Bulk OUT"));
        assertEquals(1,icmp[0]);
        assertTrue(text.contains("Успешных отправок 0"));
    }
    @Test public void timeEndWithLossIsNotSuccess(){
        long[] time={0};
        CableRun run=new CableRun(CableRun.Mode.RATE,stage->{});
        byte[][] last={null};
        UsbRateCheck check=new UsbRateCheck((buf,timeout)->{
            time[0]+=Math.max(timeout,1)*1_000_000L;
            if(last[0]==null)return -1;
            byte[] reply=reply(last[0]);
            if(reply==null || (last[0].length>=34 && Dhcp.word(last[0],12)==0x0800))return -1;
            System.arraycopy(reply,0,buf,0,reply.length);
            return reply.length;
        },frame->{last[0]=frame;return frame.length;},run,()->time[0],new int[]{1,1,1},new int[]{1,5,20});
        String text=check.open(new byte[2048],request(),ack(),CLIENT,0);
        assertTrue(text.contains("Передача данных неуспешна"));
        assertFalse(text.contains("Испытание USB успешно"));
        assertTrue(text.contains("ответов 0"));
        assertEquals("Испытание закончено по времени. Передача данных неуспешна · потери 469 из 479.",
            UsbRateCheck.verdict(false,479,10,null));
        assertEquals(979,UsbRateCheck.lossPercentTenths(479,10));
    }
    @Test public void duplicateRepliesAreNotCountedAsNew(){
        List<byte[]> sent=new ArrayList<>();
        long[] time={0};
        CableRun run=new CableRun(CableRun.Mode.RATE,stage->{});
        byte[][] last={null};
        int[] copies={0};
        UsbRateCheck check=new UsbRateCheck((buf,timeout)->{
            time[0]+=Math.max(timeout,1)*1_000_000L;
            if(last[0]==null)return -1;
            byte[] reply=reply(last[0]);
            if(reply==null)return -1;
            System.arraycopy(reply,0,buf,0,reply.length);
            if(copies[0]<1 && last[0].length>=34 && Dhcp.word(last[0],12)==0x0800){
                copies[0]++;
                last[0]=last[0];
                return reply.length;
            }
            last[0]=null;
            return reply.length;
        },frame->{sent.add(frame);last[0]=frame;return frame.length;},run,()->time[0],new int[]{1,1,1},new int[]{1,5,20});
        String text=check.open(new byte[2048],request(),ack(),CLIENT,0);
        assertTrue(text.contains("ответов 26"));
        assertTrue(LinkHub.lastJournal.contains("Секунда"));
        assertTrue(LinkHub.lastJournal.contains("новых ответов"));
    }
    @Test public void recoveryRunsOnlyAfterConfirmedSilence(){
        long[] time={0};
        CableRun run=new CableRun(CableRun.Mode.RATE,stage->{});
        byte[][] last={null};
        int[] recovered={0};
        LinkHub.asyncRx=true;
        LinkHub.rxRecover=true;
        LinkHub.pulse=new UsbPulse(){
            public int frames(){return 0;}
            public int usbDone(){return 0;}
            public int active(){return 4;}
            public int queueErrors(){return 0;}
            public int timeouts(){return 12;}
            public int waitCalls(){return 12;}
            public long waitMs(){return 240;}
            public int earlyTimeouts(){return 0;}
            public long queueDwellMs(){return 0;}
            public long lastRxAgoMs(){return 5000;}
            public int txErrors(){return 0;}
            public boolean usbPresent(){return true;}
            public boolean recoverEnabled(){return LinkHub.rxRecover;}
            public boolean recovering(){return false;}
            public String tryRecover(String reason){recovered[0]++;return "Восстановление очереди · проверка";}
        };
        try{
            UsbRateCheck check=new UsbRateCheck((buf,timeout)->{
                time[0]+=Math.max(timeout,1)*1_000_000L;
                if(last[0]==null)return -1;
                byte[] reply=reply(last[0]);
                if(reply==null || (last[0].length>=34 && Dhcp.word(last[0],12)==0x0800))return -1;
                System.arraycopy(reply,0,buf,0,reply.length);
                return reply.length;
            },frame->{last[0]=frame;return frame.length;},run,()->time[0],new int[]{4,1,1},new int[]{1,5,20});
            check.open(new byte[2048],request(),ack(),CLIENT,0);
            assertTrue(recovered[0]>=1);
            assertTrue(LinkHub.lastJournal.contains("Восстановление очереди"));
        }finally{
            LinkHub.asyncRx=false;
            LinkHub.rxRecover=false;
            LinkHub.pulse=null;
        }
    }
    private static byte[] request(){
        byte[] b=new byte[300];
        System.arraycopy(CLIENT,0,b,6,6);
        return b;
    }
    private static Dhcp.Reply ack(){
        Dhcp.Reply r=new Dhcp.Reply();
        r.address=new byte[]{10,0,0,88};
        r.mask=new byte[]{(byte)255,(byte)255,(byte)255,0};
        r.router=new byte[]{10,0,0,1};
        r.server=new byte[]{10,0,0,1};
        r.mac=GWMAC.clone();
        r.dns="10.0.0.1";
        r.duration=3600;
        return r;
    }
    private static byte[] reply(byte[] frame){
        if(frame==null || frame.length<42)return null;
        if(Dhcp.word(frame,12)==0x0806){
            byte[] b=frame.clone();
            System.arraycopy(CLIENT,0,b,0,6);
            System.arraycopy(GWMAC,0,b,6,6);
            b[21]=2;
            System.arraycopy(GWMAC,0,b,22,6);
            System.arraycopy(frame,38,b,28,4);
            System.arraycopy(CLIENT,0,b,32,6);
            System.arraycopy(frame,28,b,38,4);
            return b;
        }
        if(frame.length>=34 && Dhcp.word(frame,12)==0x0800 && frame[23]==1 && frame[34]==8){
            byte[] b=frame.clone();
            System.arraycopy(frame,6,b,0,6);
            System.arraycopy(GWMAC,0,b,6,6);
            System.arraycopy(frame,30,b,26,4);
            System.arraycopy(frame,26,b,30,4);
            b[34]=0;
            Dhcp.put(b,24,0);
            Dhcp.put(b,24,~Dhcp.sum(b,14,20,0));
            Dhcp.put(b,36,0);
            Dhcp.put(b,36,~Dhcp.sum(b,34,8,0));
            return b;
        }
        return null;
    }
}
