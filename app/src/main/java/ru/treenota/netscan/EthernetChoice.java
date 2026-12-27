package ru.treenota.netscan;

/** System Ethernet stays in charge unless the user explicitly asks for the classic AX88179 path. */
final class EthernetChoice {
    static boolean systemDhcp(boolean systemEthernet,boolean forceClassic){
        return systemEthernet && !forceClassic;
    }
    static boolean ownInternet(int vendor,int product,String revision,boolean internet,boolean systemEthernet,boolean forceClassic){
        if(!internet)return false;
        boolean classic=DhcpInternet.classic(vendor,product,revision);
        if(systemEthernet && !(classic && forceClassic))return false;
        if(DhcpInternet.rtl(vendor,product))return true;
        return classic;
    }
    static boolean forceApplies(int vendor,int product,String revision){
        return DhcpInternet.classic(vendor,product,revision);
    }
    static String systemText(String status){
        String body="Android уже обслуживает Ethernet. NetScan не захватывает адаптер и не запускает свой VPN.";
        if(status==null || status.isEmpty())return body+"\nПараметры системной сети пока недоступны.";
        return body+"\n"+status;
    }
    static String restoreText(){
        return "USB освобождён. Возврат штатного Ethernet не подтверждён. Если проводная сеть не появилась, переподключите адаптер.";
    }
}
