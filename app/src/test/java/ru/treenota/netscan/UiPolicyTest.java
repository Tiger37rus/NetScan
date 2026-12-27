package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class UiPolicyTest {
    @Test public void diagnosticHidesLongConnectAndKeepsPppoeCheck(){
        assertFalse(UiPolicy.showLongConnect(CompatPolicy.Mode.DIAGNOSTIC));
        assertTrue(UiPolicy.showDiagnosticPppoe(CompatPolicy.Mode.DIAGNOSTIC));
        assertTrue(UiPolicy.showLongConnect(CompatPolicy.Mode.AUTONOMOUS));
        assertTrue(UiPolicy.showLongConnect(CompatPolicy.Mode.SYSTEM));
        assertFalse(UiPolicy.showPppoeSearchButton());
        assertFalse(UiPolicy.profilesNeedAdapter());
        assertFalse(UiPolicy.checksEmpty());
        assertTrue(UiPolicy.journalShare());
        assertTrue(UiPolicy.journalClearNeedsConfirm());
        assertTrue(UiPolicy.developerKeepsTools());
    }

    @Test public void ordinaryUiHidesManualRefreshAndKeepsEngineerTools(){
        assertFalse(UiPolicy.homeShowsAdapterDetails());
        assertFalse(UiPolicy.homeShowsRefreshLink());
        assertFalse(UiPolicy.settingsShowRefreshAdapters());
        assertTrue(UiPolicy.engineerKeepsAdapterDetails());
        assertTrue(UiPolicy.engineerKeepsRefreshLink());
        assertTrue(UiPolicy.engineerKeepsRefreshAdapters());
        assertTrue(UiPolicy.engineerHiddenByDefault());
        assertFalse(UiPolicy.engineerAutoStartsTests());
        assertFalse(UiPolicy.engineerLiftsCompatLimits());
        assertFalse(CompatPolicy.longAllowed(CompatPolicy.Mode.DIAGNOSTIC));
        assertTrue(CompatPolicy.allowed(CompatPolicy.Mode.DIAGNOSTIC,"AUTH"));
        assertFalse(CompatPolicy.allowed(CompatPolicy.Mode.DIAGNOSTIC,"USB_RATE"));
        assertTrue(UiPolicy.adapterCardOn(0));
        assertFalse(UiPolicy.adapterCardOn(1));
        assertFalse(UiPolicy.adapterCardOn(2));
        assertFalse(UiPolicy.adapterCardOn(3));
        assertTrue(UiPolicy.connectionStateOn(1));
        assertFalse(UiPolicy.connectionStateOn(0));
    }
}
