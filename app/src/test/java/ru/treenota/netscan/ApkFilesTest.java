package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class ApkFilesTest {
    @Test public void onlyNamedInstallers(){
        assertTrue(ApkFiles.ours("NetScan-build49.apk"));
        assertFalse(ApkFiles.ours("photo.jpg"));
        assertFalse(ApkFiles.ours("NetScan.apk"));
        assertTrue(ApkFiles.removeAfterInstall(50,49));
        assertFalse(ApkFiles.removeAfterInstall(49,50));
    }
}