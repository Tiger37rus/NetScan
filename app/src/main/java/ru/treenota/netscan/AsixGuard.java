package ru.treenota.netscan;

/** Policy for AX88179B. Link-up adapters must not be reset just to start a check. */
final class AsixGuard {
    static String model(String rev){
        if("0200".equals(rev))return "ASIX AX88179B";
        if("0100".equals(rev))return "ASIX AX88179";
        return "ASIX AX88179";
    }
    static String phyStatus(int bytes,int value){
        if(bytes!=2)return "Нет доступа к PHY";
        if(value==65535)return "Ошибка чтения регистра PHY";
        return AsixPhy.physr(value);
    }
    static boolean keepPhyPowered(){return true;}
    static boolean rewriteFirmware(boolean linkUp){return false;}
    static boolean powerCyclePhy(boolean linkUp){return false;}
    static boolean networkAllowed(String link){
        return link!=null && link.contains("Мбит/с");
    }
    static boolean claimWrites(boolean diagnostic){return !diagnostic;}
}
