package ru.treenota.netscan;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Duration and journal time. Callers pass the clock; this class does not read the wall clock itself. */
final class LinkClock {
    private static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("HH:mm:ss",Locale.ROOT);
    static String duration(long startedAt,long now){
        if(startedAt<=0 || now<startedAt)return "0:00";
        long sec=(now-startedAt)/1000;
        return (sec/60)+":"+(sec%60<10?"0":"")+sec%60;
    }
    static String stamp(LocalTime time,String line){
        return CLOCK.format(time)+"  "+(line==null?"":line);
    }
    static String event(LocalTime time,long monoMs,int session,String line){
        return CLOCK.format(time)+" · "+monoMs+" мс · s"+session+" · "+(line==null?"":line);
    }
    static boolean sameSession(int token,int current){return token>0 && token==current;}
}
