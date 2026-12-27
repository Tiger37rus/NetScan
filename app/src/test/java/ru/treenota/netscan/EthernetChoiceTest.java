package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class EthernetChoiceTest {
    @Test public void systemEthernetKeepsAndroidInCharge(){
        assertTrue(EthernetChoice.systemDhcp(true,false));
        assertFalse(EthernetChoice.systemDhcp(true,true));
        assertFalse(EthernetChoice.ownInternet(0x0B95,0x1790,"0100",true,true,false));
        assertFalse(EthernetChoice.ownInternet(0x0BDA,0x8153,"3100",true,true,true));
        assertFalse(EthernetChoice.ownInternet(0x0B95,0x1790,"0200",true,true,true));
        assertEquals(CompatPolicy.Mode.SYSTEM,
            CompatPolicy.mode(0x0B95,0x1790,"0100","Xiaomi","21081111RG","amber",34,true));
    }

    @Test public void classicOwnInternetNeedsExplicitPath(){
        assertTrue(EthernetChoice.ownInternet(0x0B95,0x1790,"0100",true,false,false));
        assertTrue(EthernetChoice.ownInternet(0x0B95,0x1790,"0100",true,true,true));
        assertFalse(EthernetChoice.ownInternet(0x0B95,0x1790,"0100",false,false,true));
        assertFalse(EthernetChoice.ownInternet(0x0B95,0x1790,"0200",true,false,true));
        assertTrue(EthernetChoice.forceApplies(0x0B95,0x1790,"0100"));
        assertFalse(EthernetChoice.forceApplies(0x0B95,0x1790,"0200"));
        assertFalse(EthernetChoice.forceApplies(0x0BDA,0x8153,"3100"));
        assertFalse(LinkHub.forceAutonomous);
    }

    @Test public void rtlStillGetsInternetWithoutSystemEthernet(){
        assertTrue(EthernetChoice.ownInternet(0x0BDA,0x8153,"3100",true,false,false));
        assertTrue(DhcpInternet.forward(0x0BDA,0x8153,true));
        assertFalse(CompatPolicy.allowed(CompatPolicy.Mode.DIAGNOSTIC,"CONNECT"));
        assertTrue(UiPolicy.adapterCardOn(0));
        assertFalse(UiPolicy.adapterCardOn(1));
        assertTrue(EthernetChoice.systemText("IP: 192.168.1.10").contains("не захватывает"));
        assertTrue(EthernetChoice.restoreText().contains("переподключите"));
    }
}
