package ru.treenota.netscan;

/** Shared view of the active connection for Speedtest and later tools. */
final class NetLink {
    static boolean ready(CableRun run,LinkState state){
        if(run==null || state==null || run.cancelled())return false;
        if(state.phase!=LinkState.Phase.CONNECTED && state.phase!=LinkState.Phase.WAIT_LINK
                && state.phase!=LinkState.Phase.RECOVERING)return false;
        if(run.ipv4==null || run.ipv4.isEmpty() || "—".equals(run.ipv4))return false;
        return run.speedPort!=null;
    }
    static String kind(LinkState state){
        if(state==null)return "Нет подключения";
        if(state.kind==LinkState.Kind.DHCP)return "Автоматический IP (DHCP)";
        if(state.kind==LinkState.Kind.PPPOE)return "PPPoE";
        if(state.kind==LinkState.Kind.STATIC)return "Статический IPv4";
        return "Нет подключения";
    }
    static String profile(LinkState state){
        if(state==null || state.profile==null || state.profile.isEmpty()){
            if(state!=null && state.kind==LinkState.Kind.DHCP)return "без отдельного профиля";
            return "профиль не указан";
        }
        return state.profile;
    }
    static String pathNote(LinkState state){
        if(state!=null && state.androidPath)return "Измерение идёт через USB. VPN нужен только другим приложениям.";
        return "Автономный режим без VPN";
    }
    static boolean usesAndroidSockets(){return false;}
}
