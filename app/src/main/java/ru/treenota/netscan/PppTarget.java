package ru.treenota.netscan;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class PppTarget {
    enum Mode { AUTO, PREFERRED, MANUAL }
    final Mode mode;
    final String ac, mac;
    PppTarget(Mode mode,String ac,String mac){
        this.mode=mode==null?Mode.AUTO:mode;
        this.ac=ac==null?"":ac.trim();
        this.mac=mac==null?"":mac.trim().toLowerCase(Locale.ROOT);
    }
    static final class Decision {
        final PppoeDiscovery.Seen chosen;
        final String notice;
        final boolean blocked;
        Decision(PppoeDiscovery.Seen chosen,String notice,boolean blocked){
            this.chosen=chosen;this.notice=notice==null?"":notice;this.blocked=blocked;
        }
    }
    static boolean same(String left,String right){
        return left!=null && right!=null && left.trim().equalsIgnoreCase(right.trim());
    }
    static Decision choose(List<PppoeDiscovery.Seen> list,PppTarget target){
        if(list==null || list.isEmpty())
            return new Decision(null,"Концентраторы не ответили.",true);
        if(target==null || target.mode==Mode.AUTO)
            return new Decision(list.get(0),"",false);
        List<PppoeDiscovery.Seen> hits=new ArrayList<>();
        for(PppoeDiscovery.Seen seen:list){
            boolean name=target.ac.isEmpty() || same(seen.rawName,target.ac) || same(seen.name,target.ac);
            boolean mac=target.mac.isEmpty() || same(seen.mac,target.mac);
            if(name && mac)hits.add(seen);
        }
        if(target.mode==Mode.MANUAL){
            if(hits.size()==1)return new Decision(hits.get(0),"",false);
            if(hits.isEmpty())return new Decision(null,"Выбранный концентратор не ответил. Автоматическая замена не выполнялась.",true);
            return new Decision(null,"Под выбор подходят несколько концентраторов. Укажите MAC. Автоматическая замена не выполнялась.",true);
        }
        if(!hits.isEmpty())return new Decision(hits.get(0),"",false);
        PppoeDiscovery.Seen first=list.get(0);
        String title=first.name==null||first.name.isEmpty()?"без имени":first.name;
        return new Decision(first,"Предпочтительный концентратор не ответил. Выбран "+title+" · "+first.mac+".",false);
    }
}
