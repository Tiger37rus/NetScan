package ru.treenota.netscan;

import android.net.Network;
import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;

/** Automatic discovery on stock Android Ethernet. USB is not claimed. */
final class IptvAutoSystem {
    static String open(Network network,String iface,String ipv4,CableRun run){
        IptvAutoJob job=run==null?null:run.iptvAuto;
        if(job==null)return "Поиск не задан.";
        if(ipv4==null || ipv4.isEmpty() || IptvAddress.parse(ipv4)==null)
            return "Нет адреса IPv4. Произвольный адрес не подставлен.";
        if(network==null)return IptvMeter.unavailable()+"Системный Ethernet сейчас недоступен.";
        IptvDiscover discover=new IptvDiscover();
        try{
            job.stage="Пассивное прослушивание объявлений SAP/SDP";
            listen(network,iface,job,discover,run,IptvDiscover.SAP_GROUP,IptvDiscover.SAP_PORT,null,IptvAutoSession.PASSIVE_MS);
            job.stage="Объявления SAP/SDP";
            listen(network,iface,job,discover,run,IptvDiscover.SAP_GROUP,IptvDiscover.SAP_PORT,null,IptvAutoSession.DISCOVERY_MS);
            job.stage="Объявления SSDP";
            listen(network,iface,job,discover,run,IptvDiscover.SSDP_GROUP,IptvDiscover.SSDP_PORT,IptvAutoSession.ssdpQuery(),IptvAutoSession.DISCOVERY_MS);
            job.stage="Объявления mDNS";
            listen(network,iface,job,discover,run,IptvDiscover.MDNS_GROUP,IptvDiscover.MDNS_PORT,IptvAutoSession.mdnsQuery(),IptvAutoSession.DISCOVERY_MS);
            job.take(discover);
            IptvAutoSession.refreshPlan(job);
            if(!run.cancelled() && !LinkHub.haltIo){
                job.plannedCount=job.planned.size();
                job.stage=job.planned.isEmpty()?"Известных адресов для проверки нет":"Быстрый поиск · "+job.plannedCount;
                for(int i=0;i<job.planned.size() && !run.cancelled() && !LinkHub.haltIo;i++){
                    job.checked=i;
                    probe(network,iface,job,job.planned.get(i),run);
                    job.checked=i+1;
                }
            }
            job.ensureCandidates();
            resolveNames(network,iface,job,run);
        }catch(Exception e){
            job.stage="Системный автоматический поиск не удалось открыть.";
        }finally{
            if((run.cancelled() || LinkHub.haltIo) && !job.stage.contains("остановлен")){
                job.cancelled=true;
                job.finish(System.currentTimeMillis(),LinkHub.haltIo?"Поиск остановлен: адаптер недоступен":"Поиск остановлен");
            }else if(job.stage.contains("не удалось"))job.finish(System.currentTimeMillis(),job.stage);
            else if(job.streams().isEmpty())job.finish(System.currentTimeMillis(),IptvDiscover.empty());
            else job.finish(System.currentTimeMillis(),"Поиск завершён");
            run.stage(job.report(System.currentTimeMillis()));
        }
        return job.report(System.currentTimeMillis());
    }
    private static void listen(Network network,String iface,IptvAutoJob job,IptvDiscover discover,CableRun run,
                               String group,int port,byte[] query,int ms) throws Exception{
        MulticastSocket socket=null;
        InetAddress address=null;
        try{
            socket=bind(network,iface,group,port);
            address=InetAddress.getByName(group);
            if(query!=null)socket.send(new DatagramPacket(query,query.length,address,port));
            byte[] buf=new byte[2048];
            long until=System.nanoTime()+ms*1_000_000L;
            while(!run.cancelled() && !LinkHub.haltIo && System.nanoTime()<until){
                try{
                    DatagramPacket packet=new DatagramPacket(buf,buf.length);
                    socket.receive(packet);
                    byte[] payload=new byte[packet.getLength()];
                    System.arraycopy(packet.getData(),packet.getOffset(),payload,0,payload.length);
                    byte[] frame=wrap(group,port,packet.getAddress()==null?new byte[4]:packet.getAddress().getAddress(),payload);
                    discover.frame(frame,frame.length,System.nanoTime());
                    job.take(discover);
                    run.stage(job.report(System.currentTimeMillis()));
                }catch(java.net.SocketTimeoutException ignored){}
            }
        }finally{
            leave(socket,address);
            if(socket!=null)try{socket.close();}catch(RuntimeException ignored){}
        }
    }
    private static void probe(Network network,String iface,IptvAutoJob job,IptvAutoHint hint,CableRun run) throws Exception{
        IptvScan.Probe probe=new IptvScan.Probe(hint.group,hint.port);
        MulticastSocket socket=null;
        InetAddress address=null;
        try{
            socket=bind(network,iface,hint.group,hint.port);
            address=InetAddress.getByName(hint.group);
            byte[] buf=new byte[2048];
            long until=System.nanoTime()+IptvAutoSession.PROBE_MS*1_000_000L;
            while(!run.cancelled() && !LinkHub.haltIo && System.nanoTime()<until){
                try{
                    int wait=(int)Math.max(1,(until-System.nanoTime()+999_999L)/1_000_000L);
                    socket.setSoTimeout(Math.min(wait,IptvAutoSession.PROBE_MS));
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
        if(hit!=null && hit.mpeg)
            job.addStream(new IptvAutoHit(hit,"проверка известного адреса · "+hint.origin));
    }
    private static void resolveNames(Network network,String iface,IptvAutoJob job,CableRun run){
        IptvAutoNames names=new IptvAutoNames(job);
        byte[] buf=new byte[2048];
        while(!run.cancelled() && !LinkHub.haltIo){
            IptvAutoHit target=names.next(System.nanoTime());
            if(target==null)return;
            run.stage(job.report(System.currentTimeMillis()));
            try(MulticastSocket socket=bind(network,iface,target.group,target.port)){
                DatagramPacket packet=new DatagramPacket(buf,buf.length);
                while(!run.cancelled() && !LinkHub.haltIo){
                    int left=names.remainingMs(System.nanoTime());
                    if(left==0)break;
                    socket.setSoTimeout(Math.min(left,100));
                    packet.setLength(buf.length);
                    try{socket.receive(packet);}
                    catch(java.net.SocketTimeoutException timeout){continue;}
                    if(!target.sourceIp.isEmpty() && !target.sourceIp.equals(packet.getAddress().getHostAddress()))continue;
                    names.payload(java.util.Arrays.copyOf(buf,packet.getLength()),System.nanoTime());
                }
            }catch(Exception e){
                LinkHub.note("IPTV · не удалось уточнить название "+target.key());
            }
        }
    }
    private static MulticastSocket bind(Network network,String iface,String group,int port) throws Exception{
        MulticastSocket socket=new MulticastSocket(null);
        try{
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(port));
            socket.setSoTimeout(200);
            network.bindSocket(socket);
            InetAddress address=InetAddress.getByName(group);
            NetworkInterface nif=iface==null || iface.isEmpty()?null:NetworkInterface.getByName(iface);
            if(nif!=null)socket.joinGroup(new InetSocketAddress(address,port),nif);
            else socket.joinGroup(address);
            return socket;
        }catch(Exception e){
            socket.close();
            throw e;
        }
    }
    private static void leave(MulticastSocket socket,InetAddress group){
        if(socket==null || group==null)return;
        try{socket.leaveGroup(group);}catch(Exception ignored){}
    }
    private static byte[] wrap(String group,int port,byte[] src,byte[] payload){
        byte[] dest=IptvAddress.parse(group);
        byte[] ip=new byte[28+payload.length];
        ip[0]=0x45;Dhcp.put(ip,2,ip.length);ip[8]=1;ip[9]=17;
        if(src!=null && src.length==4)System.arraycopy(src,0,ip,12,4);
        System.arraycopy(dest,0,ip,16,4);
        Dhcp.put(ip,20,4000);Dhcp.put(ip,22,port);Dhcp.put(ip,24,8+payload.length);
        System.arraycopy(payload,0,ip,28,payload.length);
        byte[] frame=new byte[14+ip.length];
        System.arraycopy(IptvAddress.mac(dest),0,frame,0,6);
        Dhcp.put(frame,12,0x0800);
        System.arraycopy(ip,0,frame,14,ip.length);
        return frame;
    }
}
