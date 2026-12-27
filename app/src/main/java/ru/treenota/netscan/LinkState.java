package ru.treenota.netscan;

final class LinkState {
    enum Phase { IDLE, CONNECTING, CONNECTED, WAIT_LINK, RECOVERING, DISCONNECTING, ERROR, LINK_LOST }
    enum Kind { NONE, PPPOE, DHCP, STATIC }
    final Phase phase;
    final Kind kind;
    final String profile,operator,ipv4,dns,link,error;
    final int mtu;
    final long startedAt,rx,tx;
    final boolean linkUp,params,session,androidPath,internet;
    LinkState(Phase phase,Kind kind,String profile,String operator,String ipv4,String dns,String link,
              String error,int mtu,long startedAt,long rx,long tx,
              boolean linkUp,boolean params,boolean session,boolean androidPath,boolean internet){
        this.phase=phase;this.kind=kind;
        this.profile=profile==null?"":profile;
        this.operator=operator==null?"":operator;
        this.ipv4=ipv4==null?"":ipv4;
        this.dns=dns==null?"":dns;
        this.link=link==null?"":link;
        this.error=error==null?"":error;
        this.mtu=mtu;this.startedAt=startedAt;this.rx=rx;this.tx=tx;
        this.linkUp=linkUp;this.params=params;this.session=session;
        this.androidPath=androidPath;this.internet=internet;
    }
    static LinkState idle(){
        return new LinkState(Phase.IDLE,Kind.NONE,"","","","","","",0,0,0,0,false,false,false,false,false);
    }
    boolean active(){
        return phase==Phase.CONNECTING || phase==Phase.CONNECTED || phase==Phase.WAIT_LINK
            || phase==Phase.RECOVERING || phase==Phase.DISCONNECTING;
    }
    boolean internetReady(){return internet && androidPath && session;}
    String title(){
        if(phase==Phase.CONNECTING)return "NetScan · Подключение…";
        if(phase==Phase.ERROR)return "NetScan · Ошибка подключения";
        if(phase==Phase.LINK_LOST)return "NetScan · USB-адаптер недоступен";
        if(phase==Phase.DISCONNECTING)return "NetScan · Отключение…";
        if(phase==Phase.CONNECTED && kind==Kind.PPPOE)return "NetScan · PPPoE подключено";
        if(phase==Phase.WAIT_LINK)return "NetScan · Ожидание линка";
        if(phase==Phase.RECOVERING)return "NetScan · Восстановление подключения";
        if(phase==Phase.CONNECTED && kind==Kind.DHCP)return "NetScan · DHCP подключено";
        if(phase==Phase.CONNECTED && kind==Kind.STATIC)return "NetScan · Статический IP";
        return "NetScan";
    }
    String detail(long now){
        StringBuilder s=new StringBuilder();
        if(kind==Kind.PPPOE)s.append("PPPoE");
        else if(kind==Kind.DHCP)s.append("DHCP");
        else if(kind==Kind.STATIC)s.append("Статический IP");
        if(!profile.isEmpty())s.append(" · ").append(profile);
        if(operator.startsWith("Маска"))s.append('\n').append(operator);
        else if(!operator.isEmpty())s.append(" · ").append(operator);
        if(!ipv4.isEmpty())s.append("\nIP · ").append(ipv4);
        if(!link.isEmpty())s.append("\nЛинк · ").append(link);
        if(startedAt>0 && now>=startedAt){
            long sec=(now-startedAt)/1000;
            s.append("\nДлительность · ").append(sec/60).append(':').append(sec%60<10?"0":"").append(sec%60);
        }
        if(rx>0 || tx>0)s.append("\nПринято · ").append(rx).append(" Б · передано · ").append(tx).append(" Б");
        if(phase==Phase.WAIT_LINK)s.append("\nОжидание линка. Интернет недоступен.");
        if(phase==Phase.RECOVERING)s.append("\nВосстановление подключения.");
        if(kind==Kind.STATIC){
            s.append("\nVPN/TUN · ").append(androidPath?"запущен":"не запущен");
            s.append("\nИнтернет · ").append(internetReady()?"доступен":
                androidPath && phase==Phase.CONNECTED?"недоступен или ещё не подтверждён":"не проверялся");
        }else s.append("\nИнтернет Android · ").append(internetReady()?"подтверждён":
            androidPath && phase==Phase.CONNECTED?"сеанс есть, доступ ещё не подтверждён":"не включён");
        if(!error.isEmpty())s.append('\n').append(error);
        return s.toString();
    }
}
