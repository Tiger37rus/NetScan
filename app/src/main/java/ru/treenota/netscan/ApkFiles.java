package ru.treenota.netscan;

/** Identifies only NetScan installer files created by this app. */
final class ApkFiles {
    static boolean ours(String name){
        return name!=null && name.matches("NetScan-build[0-9]+\\.apk");
    }
    static boolean removeAfterInstall(int installed,int downloaded){
        return downloaded>0 && installed>=downloaded;
    }
}
