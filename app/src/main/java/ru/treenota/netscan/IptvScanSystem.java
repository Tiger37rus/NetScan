package ru.treenota.netscan;

import android.net.Network;
import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;

/** Sequential system Ethernet scan. USB is not claimed. */
final class IptvScanSystem {
    static String open(Network network,String iface,String ipv4,CableRun run){
        IptvScanJob job=run==null?null:run.iptvScan;
        if(job==null)return "Поиск не задан.";
        if(ipv4==null || ipv4.isEmpty() || IptvAddress.parse(ipv4)==null)
            return "Нет адреса IPv4. Произвольный адрес не подставлен.";
        if(network==null)return IptvMeter.unavailable()+"Системный Ethernet сейчас недоступен.";
        try{
            for(int i=0;i<job.range.size() && !run.cancelled() && !LinkHub.haltIo;i++){
                String group=job.range.address(i);
                job.current=group;
                job.checked=i;
                job.status="Проверяется адрес";
                run.stage(job.report(System.currentTimeMillis()));
                probe(network,iface,job,group,run);
                job.checked=i+1;
            }
        }catch(Exception e){
            job.status="Системный поиск multicast не удалось открыть.";
        }finally{
            job.running=false;
            job.done=true;
            if((run.cancelled() || LinkHub.haltIo) && job.checked<job.range.size()){
                job.cancelled=true;
                job.status=LinkHub.haltIo?"Поиск остановлен: адаптер недоступен":"Поиск остановлен";
            }else if(job.status.equals("Проверяется адрес"))job.status="Поиск завершён";
            run.stage(job.report(System.currentTimeMillis()));
        }
        return job.report(System.currentTimeMillis());
    }
    private static void probe(Network network,String iface,IptvScanJob job,String group,CableRun run) throws Exception{
        IptvChannel channel=new IptvChannel(group,group,job.range.port,IptvChannel.Kind.UDP,"","");
        MulticastSocket socket=null;
        InetAddress address=null;
        IptvScan.Probe probe=new IptvScan.Probe(group,job.range.port);
        try{
            socket=bind(network,iface,channel);
            address=InetAddress.getByName(group);
            byte[] buf=new byte[2048];
            long until=System.nanoTime()+job.range.waitMs*1_000_000L;
            while(!run.cancelled() && !LinkHub.haltIo && System.nanoTime()<until){
                try{
                    DatagramPacket packet=new DatagramPacket(buf,buf.length);
                    socket.receive(packet);
                    byte[] payload=new byte[packet.getLength()];
                    System.arraycopy(packet.getData(),packet.getOffset(),payload,0,payload.length);
                    probe.accept(payload,System.nanoTime());
                }catch(java.net.SocketTimeoutException ignored){}
            }
        }finally{
            leave(socket,address);
            if(socket!=null)try{socket.close();}catch(RuntimeException ignored){}
        }
        IptvScanHit hit=probe.hit();
        if(hit!=null)job.add(hit);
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
}
