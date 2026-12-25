package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;
import static ru.treenota.netscan.Dhcp.*;

public class PppDnsTest {
    final byte[] peer={2,0,0,0,0,9,2,0,0,0,0,1};
    @Test public void queryStaysInsidePpp(){
        Ipcp ip=new Ipcp();
        ip.local=new byte[]{10,0,0,9};
        ip.dns1=new byte[]{1,1,1,1};
        PppDns dns=new PppDns(peer,123,ip);
        byte[] q=dns.query();
        assertEquals(0x8864,word(q,12));
        assertEquals(0x0021,word(q,20));
        assertEquals(17,q[31]);
        assertEquals(53,word(q,44));
        assertEquals(7,q[PppDns.NAME]);
        assertEquals('e',q[PppDns.NAME+1]);
        assertEquals(3,q[PppDns.NAME+8]);
        assertEquals(65535,sum(q,22,20,0));
        long[] now={0};
        byte[][] sent={null};
        assertFalse(dns.tick(now[0],b->{sent[0]=b.clone();return b.length;}));
        byte[] reply=sent[0].clone();
        System.arraycopy(peer,0,reply,6,6);System.arraycopy(peer,6,reply,0,6);
        System.arraycopy(q,38,reply,34,4);System.arraycopy(q,34,reply,38,4);
        put(reply,42,53);put(reply,44,12000);
        reply[PppDns.DNS+2]=(byte)0x81;reply[PppDns.DNS+3]=0;
        put(reply,PppDns.DNS+6,1);
        dns.receive(reply,reply.length);
        assertTrue(dns.tick(now[0],b->b.length));
        assertEquals("DNS через PPPoE ответил.",dns.report());
    }
    @Test public void timeoutDoesNotUseAndroid(){
        Ipcp ip=new Ipcp();
        ip.local=new byte[]{10,0,0,9};
        ip.dns1=new byte[]{8,8,8,8};
        PppDns dns=new PppDns(peer,7,ip);
        dns.tick(0,b->b.length);
        assertTrue(dns.tick(2000000000L,b->b.length));
        assertTrue(dns.report().contains("не ответил через PPPoE"));
    }
}
