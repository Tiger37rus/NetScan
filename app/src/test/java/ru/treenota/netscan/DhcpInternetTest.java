package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class DhcpInternetTest {
    @Test public void onlyRtl8153GetsDhcpInternet(){
        assertTrue(DhcpInternet.rtl(0x0BDA,0x8153));
        assertTrue(DhcpInternet.forward(0x0BDA,0x8153,true));
        assertFalse(DhcpInternet.forward(0x0BDA,0x8153,false));
        assertTrue(DhcpInternet.rtl(0x0BDA,0x8153));
        assertFalse(DhcpInternet.forward(0x0B95,0x1790,true));
        assertFalse(DhcpInternet.rtl(0x0B95,0x1790));
        assertFalse(DhcpInternet.forward(0x0B95,0x1790,false));
        assertTrue(DhcpInternet.classic(0x0B95,0x1790,"0100"));
        assertFalse(DhcpInternet.classic(0x0B95,0x1790,"0200"));
        assertTrue(DhcpInternet.ax88179b(0x0B95,0x1790,"0200"));
        assertTrue(CompatPolicy.allowed(CompatPolicy.Mode.AUTONOMOUS,"CONNECT"));
        assertFalse(CompatPolicy.allowed(CompatPolicy.Mode.DIAGNOSTIC,"CONNECT"));
        assertTrue(UiPolicy.adapterCardOn(0));
        assertFalse(UiPolicy.adapterCardOn(1));
        assertTrue(UiPolicy.connectionStateOn(1));
    }
    @Test public void missingRouteIsNotInvented(){
        assertFalse(DhcpInternet.routeReady(null,new byte[]{-1,-1,-1,0}));
        assertFalse(DhcpInternet.routeReady(new byte[]{(byte)192,(byte)168,1,1},null));
        assertTrue(DhcpInternet.routeReady(new byte[]{(byte)192,(byte)168,1,1},new byte[]{-1,-1,-1,0}));
        assertFalse(DhcpInternet.dnsReady(null));
        assertFalse(DhcpInternet.dnsReady(""));
        assertFalse(DhcpInternet.dnsReady("не предоставлен"));
        assertTrue(DhcpInternet.dnsReady("192.168.1.1"));
    }
    @Test public void leaseIsNotInternet(){
        assertEquals("Аренда не получена",DhcpInternet.status(false,false,false,false));
        assertEquals("Аренда получена. VPN не запущен",DhcpInternet.status(true,false,false,true));
        assertEquals("Аренда получена. DNS не получен. Интернет не подтверждён",DhcpInternet.status(true,true,true,false));
        assertEquals("Аренда получена. Передача включена. Интернет не подтверждён",DhcpInternet.status(true,true,false,true));
        assertEquals("Интернет подтверждён",DhcpInternet.status(true,true,true,true));
    }
    @Test public void routePlanKeepsTrafficInsideVpn(){
        RoutePlan plan=RoutePlan.dhcp("10.0.0.8",24,1500,"10.0.0.1","");
        byte[] ip=new byte[20];
        ip[0]=0x45;Dhcp.put(ip,2,20);
        assertTrue(plan.allows(ip,20));
        byte[] v6=new byte[]{0x60,0,0,0,0,8,0,0};
        assertFalse(plan.allows(v6,8));
        assertTrue(plan.dropIpv6);
        assertTrue(plan.captureIpv6);
    }
}
