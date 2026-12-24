package ru.treenota.netscan;
public class LanMarkerTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    @org.junit.Test public void marker(){
        byte[] frame=new byte[62];
        java.util.Arrays.fill(frame,0,6,(byte)-1);
        java.util.Arrays.fill(frame,30,34,(byte)-1);
        frame[12]=8;frame[14]=69;frame[17]=48;frame[23]=17;
        frame[36]=(byte)192;frame[37]=21;frame[39]=28;
        System.arraycopy("NETSCAN-RX-13/512345".getBytes(java.nio.charset.StandardCharsets.US_ASCII),0,frame,42,20);
        check("512345".equals(LanMarker.parse(frame,62)));
        for(int i=0;i<62;i++)check(LanMarker.parse(frame,i)==null);
        for(int j:new int[]{0,12,14,17,20,23,30,36,39,42,61}){
            byte old=frame[j];frame[j]=0x21;check(LanMarker.parse(frame,62)==null);frame[j]=old;
        }
        int[] reads={0};
        LanMarker m=new LanMarker((b,time)->{
            if(++reads[0]==2)System.arraycopy(frame,0,b,0,62);
            return 62;
        });
        check(m.read(new byte[2048],5000)==62 && reads[0]==2 && m.summary().contains("512345"));
        EcmTrial.Input valid=(b,time)->{System.arraycopy(frame,0,b,0,62);return 62;};
        int[] sent={0};
        LanMarker both=new LanMarker(valid,b->{
            sent[0]++;
            check(b.length==69 && (b[6]&3)==2 && b[37]==22 && b[39]==35);
            int sum=0;
            for(int i=14;i<34;i+=2)sum+=((b[i]&255)<<8)+(b[i+1]&255);
            check(sum%65535==0);
            check(new String(b,42,27,java.nio.charset.StandardCharsets.US_ASCII).matches("NETSCAN-TX-14/512345/[0-9]{6}"));
            return b.length;
        });
        both.read(new byte[2048],5000);
        check(sent[0]==1 && both.summary().contains("Код телефона"));
        LanMarker partial=new LanMarker(valid,b->3);
        partial.read(new byte[2048],5000);
        check(partial.summary().contains("TX=3/69"));
        frame[42]=0;
        LanMarker unrelated=new LanMarker(valid,b->{throw new AssertionError();});
        unrelated.read(new byte[2048],5000);
        check(unrelated.summary().contains("не найдена"));
        LanMarker empty=new LanMarker((b,time)->-1);
        check(empty.read(new byte[2048],5000)==-1 && empty.summary().contains("не найдена"));
    }
}
