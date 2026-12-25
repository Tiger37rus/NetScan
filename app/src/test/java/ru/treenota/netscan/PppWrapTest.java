package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;
import static ru.treenota.netscan.Dhcp.*;

public class PppWrapTest {
    final byte[] peer={2,0,0,0,0,9,2,0,0,0,0,1};
    private byte[] ipv4(){
        byte[] ip=new byte[20];
        ip[0]=0x45;put(ip,2,20);ip[8]=64;ip[9]=1;
        ip[12]=10;ip[15]=9;ip[16]=1;ip[17]=1;ip[18]=1;ip[19]=1;
        return ip;
    }
    @Test public void roundTripIpv4(){
        byte[] frame=PppWrap.session(peer,123,ipv4(),20,1492);
        assertNotNull(frame);
        assertEquals(0x8864,word(frame,12));
        assertEquals(0x0021,word(frame,20));
        byte[] incoming=frame.clone();
        System.arraycopy(peer,0,incoming,6,6);System.arraycopy(peer,6,incoming,0,6);
        byte[] out=new byte[64];
        assertEquals(20,PppWrap.ipv4(incoming,incoming.length,peer,123,out));
        assertEquals(10,out[12]);
    }
    @Test public void rejectsOverMtu(){
        byte[] ip=new byte[1500];
        ip[0]=0x45;put(ip,2,1500);
        assertNull(PppWrap.session(peer,1,ip,1500,1492));
    }
    @Test public void ipv6IsRecognized(){
        byte[] ip=new byte[40];
        ip[0]=0x60;
        assertTrue(PppWrap.ipv6(ip,40));
        assertFalse(new RoutePlan("10.0.0.9",32,1492,"1.1.1.1","").allows(ip,40));
    }
    @Test public void defaultRoutePlanCapturesBothFamilies(){
        Ipcp ip=new Ipcp();
        ip.local=new byte[]{10,0,0,9};
        ip.dns1=new byte[]{1,1,1,1};
        RoutePlan plan=RoutePlan.from(ip,1492);
        assertEquals("10.0.0.9",plan.address);
        assertEquals(1492,plan.mtu);
        assertTrue(plan.captureIpv4 && plan.captureIpv6 && plan.dropIpv6);
        assertTrue(plan.allows(ipv4(),20));
    }
}
