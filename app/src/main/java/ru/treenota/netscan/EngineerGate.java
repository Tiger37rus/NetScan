package ru.treenota.netscan;

/** Hidden engineer menu stays off until five taps on the version line. */
final class EngineerGate {
    static final String PREFS="netscan_ui";
    static final String KEY="engineer";
    static final long WINDOW_MS=2500;
    private int taps;
    private long lastTap;

    String tap(long now){
        if(now-lastTap>WINDOW_MS)taps=0;
        lastTap=now;
        taps++;
        if(taps==3)return "До включения инженерного меню осталось 2 нажатия";
        if(taps==4)return "До включения инженерного меню осталось 1 нажатие";
        if(taps>=5){
            taps=0;
            return "Инженерное меню включено";
        }
        return "";
    }

    void reset(){taps=0;lastTap=0;}
    int taps(){return taps;}
    static boolean enabledAfterTap(String message){
        return "Инженерное меню включено".equals(message);
    }
}
