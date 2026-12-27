package ru.treenota.netscan;

import java.util.ArrayList;
import java.util.List;

/** Presentation of IPTV search results. Discovery itself is not changed here. */
final class IptvSearchView {
    static String actionLabel(boolean running){
        return running?"Остановить поиск":"Начать поиск";
    }
    static String streamTitle(IptvAutoHit hit){
        if(hit==null)return "";
        if(hit.name!=null && !hit.name.trim().isEmpty())return hit.name.trim();
        return hit.group+":"+hit.port;
    }
    static String streamAddress(IptvAutoHit hit){
        if(hit==null)return "";
        return hit.group+":"+hit.port;
    }
    static boolean sameStream(IptvAutoHit hit,IptvAutoHint hint){
        if(hit==null || hint==null || hit.group==null || hint.group==null)return false;
        if(!hit.group.equals(hint.group))return false;
        if(hint.port>0)return hint.port==hit.port;
        return true;
    }
    static boolean confirmedGroup(List<IptvAutoHit> streams,IptvAutoHint hint){
        if(streams==null || hint==null)return false;
        for(IptvAutoHit hit:streams)if(hit!=null && hit.mpeg && sameStream(hit,hint))return true;
        return false;
    }
    static List<IptvAutoHit> confirmedStreams(List<IptvAutoHit> streams){
        List<IptvAutoHit> out=new ArrayList<>();
        if(streams==null)return out;
        for(IptvAutoHit hit:streams)if(hit!=null && hit.mpeg)out.add(hit);
        return out;
    }
    static List<IptvAutoHint> unconfirmedGroups(List<IptvAutoHit> streams,List<IptvAutoHint> groups){
        List<IptvAutoHint> out=new ArrayList<>();
        if(groups==null)return out;
        for(IptvAutoHint hint:groups){
            if(hint==null || confirmedGroup(streams,hint))continue;
            boolean seen=false;
            for(IptvAutoHint old:out)if(old.key().equals(hint.key()) && old.origin.equals(hint.origin)){seen=true;break;}
            if(!seen)out.add(hint);
        }
        return out;
    }
    static boolean showGroups(List<IptvAutoHint> unconfirmed){
        return unconfirmed!=null && !unconfirmed.isEmpty();
    }
    static boolean showServices(List<IptvAutoService> services){
        return services!=null && !services.isEmpty();
    }
    static boolean showEmptyResult(boolean done,int confirmed){
        return done && confirmed==0;
    }
    static String groupsCaption(boolean open,int count){
        return (open?"Скрыть":"Показать")+" неподтверждённые multicast-группы ("+count+")";
    }
    static final String SETTINGS_SEARCH="Поиск каналов";
    static final String SETTINGS_NET="IP-конфигурация IPTV";
    static String[] settingsItems(){
        return new String[]{SETTINGS_SEARCH,SETTINGS_NET};
    }
    static boolean autoSelected(boolean manual){return !manual;}
    static boolean manualSelected(boolean manual){return manual;}
    static String modeCaption(String title,boolean selected){
        return selected?"✓  "+title:title;
    }
}
