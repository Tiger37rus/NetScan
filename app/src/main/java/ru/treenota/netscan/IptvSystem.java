package ru.treenota.netscan;

import android.net.Network;
import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;

/** Stock Android Ethernet multicast. USB is not claimed. Kernel IGMP is not reported as confirmed. */
final class IptvSystem {
    static String open(Network network,String iface,String ipv4,CableRun run){
        if(run==null || run.iptv==null)return "Канал не выбран.";
        if(ipv4==null || ipv4.isEmpty() || IptvAddress.parse(ipv4)==null)
            return "Нет адреса IPv4. Произвольный адрес не подставлен.";
        if(network==null)return IptvMeter.unavailable()+"Системный Ethernet сейчас недоступен.";
        IptvChannel channel=run.iptv;
        IptvMeter meter=new IptvMeter(channel,System.nanoTime());
        run.iptvPipe.open();
        meter.tap=run.iptvPipe;meter.systemEthernet=true;
        run.iptvPlay.start(System.nanoTime());
        MulticastSocket socket=null;
        InetAddress group=null;
        try{
            socket=bind(network,iface,channel);
            group=InetAddress.getByName(channel.group);
            byte[] buf=new byte[2048];
            run.stage(meter.report());
            while(!run.cancelled() && !LinkHub.haltIo){
                if(run.iptv!=null && !run.iptv.key().equals(channel.key())){
                    leave(socket,group);
                    socket.close();
                    channel=run.iptv;
                    run.iptvPipe.clear();
                    meter=new IptvMeter(channel,System.nanoTime());
                    meter.tap=run.iptvPipe;meter.systemEthernet=true;
                    run.iptvPlay.start(System.nanoTime());
                    socket=bind(network,iface,channel);
                    group=InetAddress.getByName(channel.group);
                }
                long now=System.nanoTime();
                meter.tick(now,false,false,run.iptvContinue);
                try{
                    DatagramPacket packet=new DatagramPacket(buf,buf.length);
                    socket.receive(packet);
                    now=System.nanoTime();
                    byte[] ip=frame(channel,packet);
                    meter.packet(ip,ip.length,now);
                    if(meter.packets>0)run.iptvPlay.receiving();
                    if(run.iptvPipe.encrypted())run.iptvPlay.encrypted();
                    run.iptvPlay.table(run.iptvPipe.video(),run.iptvPipe.audio());
                    run.iptvPlay.all(run.iptvPipe.allVideo(),run.iptvPipe.allAudio());
                }catch(java.net.SocketTimeoutException ignored){}
                meter.tick(System.nanoTime(),false,false,run.iptvContinue);
                if(meter.state==IptvMeter.State.TIMEOUT && !run.iptvContinue){
                    run.stage(meter.report());
                    while(!run.cancelled() && !run.iptvContinue && !LinkHub.haltIo){
                        try{
                            DatagramPacket packet=new DatagramPacket(buf,buf.length);
                            socket.receive(packet);
                            meter.packet(frame(channel,packet),28+packet.getLength(),System.nanoTime());
                            break;
                        }catch(java.net.SocketTimeoutException ignored){}
                    }
                    if(!run.iptvContinue && meter.firstNs==0)break;
                }
                if(meter.reportDue(now))run.stage(meter.report());
            }
            leave(socket,group);
        }catch(Exception e){
            return IptvMeter.unavailable()+"Системный приём multicast не удалось открыть.";
        }finally{
            if(socket!=null)try{socket.close();}catch(RuntimeException ignored){}
            meter.tick(System.nanoTime(),false,true,run.iptvContinue);
            run.iptvPipe.close();
            run.iptvPlay.stop();
            run.stage(meter.report());
        }
        return meter.report();
    }
    private static MulticastSocket bind(Network network,String iface,IptvChannel channel) throws Exception{
        MulticastSocket socket=new MulticastSocket(null);
        socket.setReuseAddress(true);
        socket.bind(new InetSocketAddress(channel.port));
        socket.setSoTimeout(200);
        network.bindSocket(socket);
        InetAddress group=InetAddress.getByName(channel.group);
        NetworkInterface nif=iface==null || iface.isEmpty()?null:NetworkInterface.getByName(iface);
        if(nif!=null)socket.joinGroup(new InetSocketAddress(group,channel.port),nif);
        else socket.joinGroup(group);
        return socket;
    }
    private static void leave(MulticastSocket socket,InetAddress group){
        if(socket==null || group==null)return;
        try{socket.leaveGroup(group);}catch(Exception ignored){}
    }
    static byte[] frame(IptvChannel channel,DatagramPacket packet){
        byte[] src=packet.getAddress()==null?new byte[4]:packet.getAddress().getAddress();
        if(src.length!=4)src=new byte[4];
        byte[] dst=IptvAddress.parse(channel.group);
        int payload=packet.getLength();
        byte[] ip=new byte[28+payload];
        ip[0]=0x45;
        Dhcp.put(ip,2,ip.length);
        ip[8]=1;ip[9]=17;
        System.arraycopy(src,0,ip,12,4);
        if(dst!=null)System.arraycopy(dst,0,ip,16,4);
        Dhcp.put(ip,20,packet.getPort());
        Dhcp.put(ip,22,channel.port);
        Dhcp.put(ip,24,8+payload);
        System.arraycopy(packet.getData(),packet.getOffset(),ip,28,payload);
        return ip;
    }
}
