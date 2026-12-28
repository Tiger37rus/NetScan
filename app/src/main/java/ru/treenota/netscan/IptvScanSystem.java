package ru.treenota.netscan;

import android.net.Network;
import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.MulticastSocket;

/** Sequential system Ethernet scan. USB is not claimed. */
final class IptvScanSystem {
    static String open(Network network,String iface,String ipv4,CableRun run){
        IptvScanJob job=run==null?null:run.iptvScan;
        if(job==null)return "Поиск не задан.";
        if(network==null)return fail("Сеть Ethernet Android не выбрана");
        if(ipv4==null || ipv4.isEmpty() || IptvAddress.parse(ipv4)==null)
            return fail("Нет адреса IPv4. Произвольный адрес не подставлен.");
        try{
            for(int i=0;i<job.range.size() && !run.cancelled() && !LinkHub.haltIo;i++){
                String group=job.range.address(i);
                job.current=group;
                job.checked=i;
                job.status="Проверяется адрес";
                run.stage(job.report(System.currentTimeMillis()));
                probe(network,iface,ipv4,job,group,run);
                job.checked=i+1;
            }
        }catch(Exception e){
            job.status=fail(IptvSocket.reason(e));
        }finally{
            if((run.cancelled() || LinkHub.haltIo) && job.checked<job.range.size()){
                job.cancelled=true;
                job.finish(System.currentTimeMillis(),LinkHub.haltIo?"Поиск остановлен: адаптер недоступен":"Поиск остановлен");
            }else job.finish(System.currentTimeMillis(),"Поиск завершён");
            run.stage(job.report(System.currentTimeMillis()));
        }
        return job.report(System.currentTimeMillis());
    }
    private static void probe(Network network,String iface,String ipv4,IptvScanJob job,String group,CableRun run) throws Exception{
        MulticastSocket socket=null;
        InetAddress address=null;
        IptvScan.Probe probe=new IptvScan.Probe(group,job.range.port);
        try{
            socket=IptvSocket.open(network,iface,ipv4,group,job.range.port);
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
    private static String fail(String reason){
        LinkHub.note("IPTV · системный поиск · "+reason);
        return "Системный поиск multicast не удалось открыть. "+reason;
    }
    private static void leave(MulticastSocket socket,InetAddress group){
        IptvSocket.leave(socket,group==null?null:group.getHostAddress());
    }
}
