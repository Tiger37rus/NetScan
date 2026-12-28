package ru.treenota.netscan;

import android.net.Network;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.util.Enumeration;

/** Multicast socket bound to Android Ethernet. USB is not claimed and IGMP stays with Android. */
final class IptvSocket {
    static final String[] OPEN_ORDER={"bindSocket","bind","setNetworkInterface","joinGroup"};
    static MulticastSocket open(Network network,String iface,String ipv4,String group,int port) throws Exception{
        if(network==null)throw new IllegalStateException("Сеть Ethernet Android не выбрана");
        if(ipv4==null || ipv4.isEmpty() || IptvAddress.parse(ipv4)==null)
            throw new IllegalStateException("Нет адреса IPv4");
        if(!IptvAddress.multicast(group) || !IptvAddress.port(port))
            throw new IllegalArgumentException("Некорректный multicast-адрес или порт");
        NetworkInterface nif=find(iface,ipv4);
        if(nif==null)throw new IllegalStateException(missing(iface));
        MulticastSocket socket=new MulticastSocket(null);
        try{
            socket.setReuseAddress(true);
            socket.setSoTimeout(200);
            network.bindSocket(socket);
            socket.bind(new InetSocketAddress(port));
            socket.setNetworkInterface(nif);
            InetAddress address=InetAddress.getByName(group);
            socket.joinGroup(new InetSocketAddress(address,port),nif);
            LinkHub.note("IPTV · системный Ethernet · интерфейс "+nif.getName()
                +" · группа "+group+":"+port+" · подписка запрошена у Android");
            return socket;
        }catch(Exception e){
            try{socket.close();}catch(Exception ignored){}
            throw e;
        }
    }
    static void leave(MulticastSocket socket,String group){
        if(socket==null || group==null)return;
        try{socket.leaveGroup(InetAddress.getByName(group));}catch(Exception ignored){}
        try{socket.close();}catch(Exception ignored){}
    }
    static String reason(Exception error){
        if(error==null)return "причина не указана";
        String type=error.getClass().getSimpleName();
        String text=error.getMessage()==null?"":error.getMessage().replace('\n',' ').replace('\r',' ').trim();
        if(text.length()>160)text=text.substring(0,160);
        return text.isEmpty()?type:type+": "+text;
    }
    static String missing(String iface){
        return iface==null || iface.isEmpty()
            ?"Сетевой интерфейс Ethernet не найден"
            :"Сетевой интерфейс Ethernet не найден: "+iface;
    }
    static NetworkInterface find(String iface,String ipv4) throws Exception{
        if(iface!=null && !iface.isEmpty()){
            NetworkInterface named=NetworkInterface.getByName(iface);
            if(named!=null)return named;
        }
        if(ipv4==null || ipv4.isEmpty())return null;
        InetAddress want=InetAddress.getByName(ipv4);
        Enumeration<NetworkInterface> all=NetworkInterface.getNetworkInterfaces();
        if(all==null)return null;
        while(all.hasMoreElements()){
            NetworkInterface nif=all.nextElement();
            Enumeration<InetAddress> addresses=nif.getInetAddresses();
            while(addresses.hasMoreElements())if(want.equals(addresses.nextElement()))return nif;
        }
        return null;
    }
}
