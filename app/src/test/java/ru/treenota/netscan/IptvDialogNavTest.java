package ru.treenota.netscan;

import org.junit.Test;
import static org.junit.Assert.*;

public class IptvDialogNavTest {
    @Test public void settingsAndNetworkDialogsDoNotDuplicate(){
        IptvDialogNav nav=new IptvDialogNav();
        assertTrue(nav.openSettings());
        assertFalse(nav.openSettings());
        assertEquals(IptvDialogNav.Screen.SETTINGS,nav.current());
        assertTrue(nav.openNet());
        assertFalse(nav.openNet());
        assertEquals(IptvDialogNav.Screen.NET,nav.current());
    }

    @Test public void backFromNetworkReturnsToSettingsWithoutClosingChain(){
        IptvDialogNav nav=new IptvDialogNav();
        nav.openSettings();
        nav.openNet();
        assertTrue(nav.backFromNet());
        assertEquals(IptvDialogNav.Screen.SETTINGS,nav.current());
        assertTrue(nav.showing());
        assertTrue(IptvDialogNav.keepProfileOnBack());
        nav.close();
        assertEquals(IptvDialogNav.Screen.NONE,nav.current());
        assertFalse(nav.backFromNet());
    }

    @Test public void backFromIgmpReturnsToSettingsWithoutClosingChain(){
        IptvDialogNav nav=new IptvDialogNav();
        nav.openSettings();
        assertTrue(nav.openIgmp());
        assertFalse(nav.openIgmp());
        assertTrue(nav.backFromIgmp());
        assertEquals(IptvDialogNav.Screen.SETTINGS,nav.current());
        assertTrue(nav.showing());
    }
}
