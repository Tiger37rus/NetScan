package ru.treenota.netscan;

final class NotifyText {
    static final String OPEN="Открыть NetScan";
    static final String STOP="Отключиться";
    static String title(LinkState state){return state==null?"NetScan":state.title();}
    static String body(LinkState state,long now){
        if(state==null)return "";
        String text=state.detail(now);
        return text.replaceAll("(?i)парол\\S*","").trim();
    }
    static boolean persistent(LinkState state){
        return state!=null && (state.active() || state.phase==LinkState.Phase.ERROR || state.phase==LinkState.Phase.LINK_LOST);
    }
}
