package ru.treenota.netscan;

import java.util.Locale;

/** Compatibility mode is chosen from controller, revision, device, Android and system Ethernet. */
final class CompatPolicy {
    static final String LIMITED="Ограниченная совместимость адаптера с данным устройством";
    enum Mode { SYSTEM, AUTONOMOUS, DIAGNOSTIC }

    static Mode mode(int vendor,int product,String revision,String manufacturer,String model,String device,int sdk,boolean systemEthernet){
        if(systemEthernet)return Mode.SYSTEM;
        if(asixB(vendor,product,revision) && xiaomi11t(manufacturer,model,device,sdk))
            return Mode.DIAGNOSTIC;
        return Mode.AUTONOMOUS;
    }

    static boolean asixB(int vendor,int product,String revision){
        return vendor==0x0B95 && product==0x1790 && "0200".equals(revision);
    }

    static boolean xiaomi11t(String manufacturer,String model,String device,int sdk){
        if(sdk<34)return false;
        String man=norm(manufacturer);
        String mod=norm(model);
        String dev=norm(device);
        boolean xiaomi=man.contains("xiaomi") || man.contains("redmi") || man.contains("poco");
        boolean named=mod.equals("21081111rg") || mod.contains("11t")
            || dev.equals("amber") || dev.equals("agate") || dev.startsWith("agate");
        return named && (xiaomi || mod.equals("21081111rg"));
    }

    static boolean longAllowed(Mode mode){return mode!=Mode.DIAGNOSTIC;}
    static boolean pppoeAuthAllowed(Mode mode){return mode!=Mode.DIAGNOSTIC;}
    static boolean speedtestAllowed(Mode mode){return mode!=Mode.DIAGNOSTIC;}

    static boolean forceClaim(int vendor,int product,String revision,Mode mode){
        return asixB(vendor,product,revision) && mode!=Mode.SYSTEM;
    }

    static boolean allowed(Mode mode,String task){
        if(mode!=Mode.DIAGNOSTIC)return true;
        if(task==null)return false;
        return task.equals("INFO") || task.equals("OFFER") || task.equals("OPERATOR")
            || task.equals("PPPOE") || task.equals("ASIX_STATE") || task.equals("CHANNELS");
    }

    static String title(Mode mode){
        if(mode==Mode.SYSTEM)return "Системный";
        if(mode==Mode.DIAGNOSTIC)return "Диагностический";
        return "Автономный";
    }

    static String explain(Mode mode){
        if(mode==Mode.SYSTEM)return "Сетью управляет Android.";
        if(mode==Mode.DIAGNOSTIC)
            return LIMITED+". Доступны сведения об адаптере, скорость и Duplex, проверка DHCP без аренды, определение провайдера и поиск концентраторов PPPoE.";
        return "Работает собственный драйвер NetScan.";
    }

    private static String norm(String value){
        return value==null?"":value.trim().toLowerCase(Locale.ROOT);
    }
}
