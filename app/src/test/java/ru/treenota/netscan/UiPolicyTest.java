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
        assertTrue(UiPolicy.checksEmpty());
        assertTrue(UiPolicy.journalShare());
        assertTrue(UiPolicy.journalClearNeedsConfirm());
        assertTrue(UiPolicy.developerKeepsTools());
    }
}
