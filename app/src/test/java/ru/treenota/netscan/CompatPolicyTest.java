package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class CompatPolicyTest {
    @Test public void xiaomi11tAx88179BWithoutSystemEthernetIsDiagnostic(){
        CompatPolicy.Mode mode=CompatPolicy.mode(0x0B95,0x1790,"0200","Xiaomi","21081111RG","amber",34,false);
        assertEquals(CompatPolicy.Mode.DIAGNOSTIC,mode);
        assertFalse(CompatPolicy.longAllowed(mode));
        assertTrue(CompatPolicy.pppoeAuthAllowed(mode));
        assertTrue(CompatPolicy.diagnosticPppoe(mode));
        assertFalse(CompatPolicy.speedtestAllowed(mode));
        assertTrue(CompatPolicy.forceClaim(0x0B95,0x1790,"0200",mode));
        assertTrue(CompatPolicy.allowed(mode,"INFO"));
        assertTrue(CompatPolicy.allowed(mode,"OFFER"));
        assertTrue(CompatPolicy.allowed(mode,"OPERATOR"));
        assertTrue(CompatPolicy.allowed(mode,"PPPOE"));
        assertTrue(CompatPolicy.allowed(mode,"AUTH"));
        assertTrue(CompatPolicy.allowed(mode,"ASIX_STATE"));
        assertFalse(CompatPolicy.allowed(mode,"CONNECT"));
        assertFalse(CompatPolicy.allowed(mode,"STATIC"));
        assertFalse(CompatPolicy.allowed(mode,"ONLINE"));
        assertFalse(CompatPolicy.allowed(mode,"SESSION"));
        assertFalse(CompatPolicy.allowed(mode,"USB_RATE"));
        assertFalse(CompatPolicy.allowed(mode,"LAN_CHECK"));
        assertEquals(CompatPolicy.LIMITED,"Ограниченная совместимость адаптера с данным устройством");
    }

    @Test public void systemEthernetPrefersSystemMode(){
        CompatPolicy.Mode mode=CompatPolicy.mode(0x0B95,0x1790,"0200","Xiaomi","21081111RG","agate",34,true);
        assertEquals(CompatPolicy.Mode.SYSTEM,mode);
        assertTrue(CompatPolicy.longAllowed(mode));
        assertFalse(CompatPolicy.forceClaim(0x0B95,0x1790,"0200",mode));
    }

    @Test public void ax88179BIsNotRestrictedOnOtherDevices(){
        CompatPolicy.Mode lenovo=CompatPolicy.mode(0x0B95,0x1790,"0200","Lenovo","TB336FU","TB336FU",35,false);
        assertEquals(CompatPolicy.Mode.AUTONOMOUS,lenovo);
        assertTrue(CompatPolicy.longAllowed(lenovo));
        assertTrue(CompatPolicy.forceClaim(0x0B95,0x1790,"0200",lenovo));
        CompatPolicy.Mode older=CompatPolicy.mode(0x0B95,0x1790,"0200","Xiaomi","21081111RG","amber",33,false);
        assertEquals(CompatPolicy.Mode.AUTONOMOUS,older);
    }

    @Test public void rtlAndClassicStayAutonomousWithoutSystemEthernet(){
        assertEquals(CompatPolicy.Mode.AUTONOMOUS,
            CompatPolicy.mode(0x0BDA,0x8153,"3100","Xiaomi","21081111RG","amber",34,false));
        assertEquals(CompatPolicy.Mode.AUTONOMOUS,
            CompatPolicy.mode(0x0B95,0x1790,"0100","Xiaomi","21081111RG","amber",34,false));
        assertFalse(CompatPolicy.forceClaim(0x0BDA,0x8153,"3100",CompatPolicy.Mode.AUTONOMOUS));
        assertFalse(CompatPolicy.forceClaim(0x0B95,0x1790,"0100",CompatPolicy.Mode.AUTONOMOUS));
        assertTrue(CompatPolicy.allowed(CompatPolicy.Mode.AUTONOMOUS,"CONNECT"));
        assertTrue(CompatPolicy.allowed(CompatPolicy.Mode.AUTONOMOUS,"ONLINE"));
    }

    @Test public void diagnosticTitlesStayPlain(){
        assertEquals("Системный",CompatPolicy.title(CompatPolicy.Mode.SYSTEM));
        assertEquals("Автономный",CompatPolicy.title(CompatPolicy.Mode.AUTONOMOUS));
        assertEquals("Диагностический",CompatPolicy.title(CompatPolicy.Mode.DIAGNOSTIC));
        assertEquals("Ограниченная совместимость с устройством",CompatPolicy.explain(CompatPolicy.Mode.DIAGNOSTIC));
    }
}
