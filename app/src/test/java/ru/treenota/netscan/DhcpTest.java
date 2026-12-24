package ru.treenota.netscan;

import org.junit.Test;
import static org.junit.Assert.*;

public class DhcpTest {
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

    @Test public void validation(){
        byte[] q=Dhcp.discover(), b=reply(q);
        assertEquals(65535,Dhcp.sum(q,14,20,0));
        assertEquals(0x8000,Dhcp.word(q,52));
        assertEquals(1,q[284]);
        assertEquals(68,Dhcp.word(q,34));
        assertEquals(67,Dhcp.word(q,36));
        for(String field:new String[]{"10.0.0.88","255.255.255.0","Шлюз 10.0.0.1","DNS 1.1.1.1"})
            assertTrue(Dhcp.offer(b,b.length,q).contains(field));
        for(int i=0;i<b.length;i++)assertNull(Dhcp.offer(b,i,q));
        for(int offset:new int[]{24,34,36,40,46,70,278,284,286,309}){
            b[offset]^=1;
            assertNull(Dhcp.offer(b,b.length,q));
            b[offset]^=1;
        }
    }

    @Test public void roundTrip(){
        byte[][] sent=new byte[1][];
        Dhcp probe=new Dhcp((buf,t)->{
            byte[] b=reply(sent[0]);
            System.arraycopy(b,0,buf,0,b.length);
            return b.length;
        },q->{sent[0]=q;return q.length;});
        StringBuilder log=new StringBuilder();
        String result=EcmTrial.run(new EcmTrial.Port(){
            int alt;
            public boolean claim(){return true;}
            public int current(){return alt;}
            public boolean select(int a){alt=a;return true;}
            public boolean release(){return alt==0;}
        },log,probe);
        assertTrue(result.contains("10.0.0.88"));
        assertTrue(log.toString().contains("after=0 · release OK"));
    }

    @Test public void shortWrite(){
        Dhcp probe=new Dhcp((b,t)->{throw new AssertionError();},q->q.length-1);
        assertEquals(-1,probe.read(new byte[2048],5000));
    }
}
