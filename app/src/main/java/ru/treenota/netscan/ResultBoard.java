package ru.treenota.netscan;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Completed check cards stay in the section that started the operation. */
final class ResultBoard {
    static final int HOME=0,NET=1,CHECKS=2,SETTINGS=3,ENGINEER=4;
    private final Map<String,String> cards=new HashMap<>();
    private final Set<String> closed=new HashSet<>();
    private final Map<String,String> times=new HashMap<>();
    private final Set<String> stale=new HashSet<>();

    static int origin(String task,boolean engineer){
        if(engineer)return ENGINEER;
        if("OPERATOR".equals(task) || "OFFER".equals(task))return HOME;
        if("AUTH".equals(task) || "ONLINE".equals(task) || "SESSION".equals(task)
                || "CONNECT".equals(task) || "STATIC".equals(task) || "PPPOE".equals(task))
            return NET;
        if("IPTV".equals(task))return CHECKS;
        if("INFO".equals(task))return ENGINEER;
        return ENGINEER;
    }

    static boolean showsResults(int section){
        return section!=SETTINGS;
    }

    void put(int section,String device,String text,String time){
        if(section==SETTINGS || device==null || text==null)return;
        String key=key(section,device);
        cards.put(key,text);
        times.put(key,time==null?"":time);
        closed.remove(key);
        stale.remove(key);
    }

    String visible(int section,String device){
        if(!showsResults(section) || device==null)return null;
        String key=key(section,device);
        if(closed.contains(key))return null;
        return cards.get(key);
    }

    String time(int section,String device){
        return times.getOrDefault(key(section,device),"");
    }

    void close(int section,String device){
        if(device==null)return;
        closed.add(key(section,device));
    }

    boolean closed(int section,String device){
        return closed.contains(key(section,device));
    }

    void markStale(String device){
        if(device==null)return;
        for(int section=0;section<=ENGINEER;section++){
            String key=key(section,device);
            if(cards.containsKey(key) && !closed.contains(key))stale.add(key);
        }
    }

    boolean stale(int section,String device){
        return stale.contains(key(section,device));
    }

    void clearDevice(String device){
        if(device==null)return;
        for(int section=0;section<=ENGINEER;section++){
            String key=key(section,device);
            cards.remove(key);
            times.remove(key);
            closed.remove(key);
            stale.remove(key);
        }
    }

    void clearAll(){
        cards.clear();
        times.clear();
        closed.clear();
        stale.clear();
    }

    private static String key(int section,String device){
        return section+"|"+device;
    }
}
