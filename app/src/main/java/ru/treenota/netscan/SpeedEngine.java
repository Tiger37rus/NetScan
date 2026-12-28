package ru.treenota.netscan;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** Runs iPerf3 on the active session. Does not open DHCP, PPPoE, VPN or Android sockets. */
final class SpeedEngine {
    private final SpeedJob job;
    private final SpeedPort port;
    private final List<IperfCatalog.Server> catalog;
    private final Random random=new Random();
    private byte[] cookie=Iperf3.cookie(random);
    private final List<TcpFlow> data=new ArrayList<>();
    private TcpFlow control;
    private byte[] dest;
    private int sport=40000,dnsId,dnsPort=14000,tryAt,portAt;
    private long started,phaseAt,sampleAt,bytesAt,phaseBytes;
    private int phase; // 0 dns, 1 connect, 2 cookie, 3 params, 4 streams, 5 run, 6 end, 7 results
    private boolean reverse=true,cookieSent,paramsSent,endSent;
    SpeedEngine(SpeedJob job,SpeedPort port,List<IperfCatalog.Server> catalog){
        this.job=job;this.port=port;this.catalog=catalog==null?List.of():catalog;
    }
    void pump(long now){
        if(job.done)return;
        if(started==0)started=now;
        if(job.stop){close("Остановлено");return;}
        if(phase==0)dns(now);
        else if(phase==1)connect(now);
        else run(now);
        flush(now);
    }
    boolean mine(byte[] ip,int n){
        if(ip==null || n<20 || port==null)return false;
        if(!Arrays.equals(Arrays.copyOfRange(ip,16,20),port.local))return false;
        int ihl=(ip[0]&15)*4;
        if(ihl<20 || ihl+4>n)return false;
        if(ip[9]==17)return Dhcp.word(ip,ihl+2)==dnsPort;
        if(ip[9]!=6)return false;
        int dport=Dhcp.word(ip,ihl+2);
        if(control!=null && dport==control.sport)return true;
        for(TcpFlow flow:data)if(dport==flow.sport)return true;
        return false;
    }
    void input(byte[] ip,int n,long now){
        if(!mine(ip,n))return;
        port.received(n);
        if(ip[9]==17){
            byte[] answer=DnsQuery.answer(ip,n,port.local,dnsPort,dnsId);
            if(answer!=null){dest=answer;phase=1;job.stage="Адрес сервера получен";}
            return;
        }
        if(control!=null)control.input(ip,n,now);
        for(TcpFlow flow:data)flow.input(ip,n,now);
        ackAll();
    }
    void close(String why){
        if(control!=null)control.abort();
        for(TcpFlow flow:data)flow.abort();
        data.clear();
        job.usbFail=port==null?0:port.usbFail;
        job.usbRx=port==null?0:port.usbRx;
        job.usbTx=port==null?0:port.usbTx;
        job.finish(why);
    }
    private void dns(long now){
        if(IperfCatalog.ipv4(job.host)){
            dest=LanPath.parse(job.host);phase=1;return;
        }
        if(port.dns==null || (port.dns[0]|port.dns[1]|port.dns[2]|port.dns[3])==0){
            nextServer("DNS активного подключения не получен");return;
        }
        if(phaseAt==0 || now-phaseAt>1_000_000_000L){
            dnsId=1+random.nextInt(65000);dnsPort=14000+random.nextInt(1000);
            byte[] query=DnsQuery.packet(port.local,port.dns,dnsPort,dnsId,job.host);
            if(query==null){nextServer("Имя сервера некорректно");return;}
            port.send(query,now);phaseAt=now;job.stage="DNS · "+job.host;
        }
        if(now-started>8_000_000_000L && dest==null)nextServer("DNS не ответил");
    }
    private void connect(long now){
        if(dest==null){phase=0;return;}
        if(control==null){
            sport=40000+random.nextInt(2000);
            control=new TcpFlow(port.local,dest,sport,job.port,port.mtu);
            control.connect(now,random.nextInt());
            phaseAt=now;job.ip=text(dest);job.stage="Подключение · "+job.host+":"+job.port;
            LinkHub.note("Speedtest · TCP "+job.ip+":"+job.port+" · USB, не VPN");
        }
        drive(control,now);
        if(control.state==TcpFlow.FAILED){nextServer(control.error);return;}
        if(control.state==TcpFlow.OPEN){
            job.rttMs=Math.max(1,control.rttNs/1_000_000L);
            phase=2;cookieSent=false;job.stage="Сервер ответил";
        }else if(now-phaseAt>5_000_000_000L)nextServer("Сервер не ответил");
    }
    private void run(long now){
        if(control==null){phase=1;return;}
        drive(control,now);
        for(TcpFlow flow:data)drive(flow,now);
        if(control.state==TcpFlow.FAILED){close(control.error);return;}
        if(phase==2){
            if(!cookieSent){control.send(cookie);cookieSent=true;}
            int state=readState();
            if(state==Integer.MIN_VALUE)return;
            if(Iperf3.busy(state)){nextServer(Iperf3.stateName(state));return;}
            if(state!=Iperf3.PARAM_EXCHANGE){close("Сервер ответил неожиданно.");return;}
            phase=3;paramsSent=false;
        }
        if(phase==3){
            if(!paramsSent){control.send(Iperf3.params(Iperf3.SECONDS,job.streams,reverse));paramsSent=true;}
            int state=readState();
            if(state==Integer.MIN_VALUE)return;
            if(state!=Iperf3.CREATE_STREAMS){close("Сервер не открыл потоки.");return;}
            phase=4;openData(now);
        }
        if(phase==4){
            boolean ready=true;
            for(TcpFlow flow:data)if(flow.state!=TcpFlow.OPEN)ready=false;
            if(!ready){
                if(now-phaseAt>5_000_000_000L)close("Потоки измерения не открылись.");
                return;
            }
            for(TcpFlow flow:data)flow.send(cookie);
            int state=readState();
            if(state==Integer.MIN_VALUE)return;
            if(state!=Iperf3.TEST_START && state!=Iperf3.TEST_RUNNING){close("Сервер не начал измерение.");return;}
            phase=5;phaseAt=now;sampleAt=now;bytesAt=now;phaseBytes=0;
            job.stage=reverse?"Загрузка":"Отдача";
        }
        if(phase==5){
            measure(now);
            if(now-phaseAt>=Iperf3.SECONDS*1_000_000_000L){
                finishPhase(now);
                control.send(new byte[]{(byte)Iperf3.TEST_END});
                endSent=true;phase=6;phaseAt=now;
                for(TcpFlow flow:data)flow.close();
            }
        }
        if(phase==6){
            int state=readState();
            if(state==Iperf3.EXCHANGE_RESULTS || state==Iperf3.DISPLAY_RESULTS || state==Iperf3.IPERF_DONE
                    || now-phaseAt>4_000_000_000L){
                if(reverse){
                    reverse=false;
                    resetControl();
                    phase=1;dest=LanPath.parse(job.ip);job.stage="Отдача";
                    return;
                }
                job.downMbps=mbps(job.downBytes,job.downMs);
                job.upMbps=mbps(job.upBytes,job.upMs);
                LinkHub.note(report());
                close("");
            }
        }
    }
    private void measure(long now){
        if(!reverse){
            byte[] zeros=new byte[Math.max(536,control.mss)];
            for(TcpFlow flow:data)if(flow.state==TcpFlow.OPEN)flow.send(zeros);
        }
        long total=0;
        for(TcpFlow flow:data)total+=reverse?flow.rxBytes:flow.txBytes;
        long delta=total-phaseBytes;
        if(now-sampleAt>=200_000_000L){
            double mbps=mbps(delta,(now-sampleAt)/1_000_000L);
            job.sample((float)mbps);
            sampleAt=now;phaseBytes=total;
        }
        if(reverse)job.downBytes=total;else job.upBytes=total;
        job.retx=control.retx;for(TcpFlow flow:data)job.retx+=flow.retx;
    }
    private void finishPhase(long now){
        long ms=Math.max(1,(now-phaseAt)/1_000_000L);
        if(reverse){job.downMs=ms;job.downBytes=sumRx();}
        else{job.upMs=ms;job.upBytes=sumTx();}
    }
    private void openData(long now){
        data.clear();
        for(int i=0;i<job.streams;i++){
            TcpFlow flow=new TcpFlow(port.local,dest,sport+1+i,job.port,port.mtu);
            flow.countOnly=reverse;
            flow.connect(now,random.nextInt());
            data.add(flow);
        }
        phaseAt=now;
    }
    private void drive(TcpFlow flow,long now){
        for(byte[] packet:flow.tick(now))port.send(packet,now);
        for(byte[] packet:flow.flush(now))port.send(packet,now);
    }
    private void flush(long now){
        if(control!=null)drive(control,now);
        for(TcpFlow flow:data)drive(flow,now);
        ackAll();
    }
    private void ackAll(){
        if(control!=null && control.state==TcpFlow.OPEN){
            byte[] ack=control.ackPacket();
            if(ack!=null)port.send(ack,System.nanoTime());
        }
        for(TcpFlow flow:data)if(flow.state==TcpFlow.OPEN || flow.state==TcpFlow.FIN){
            byte[] ack=flow.ackPacket();
            if(ack!=null)port.send(ack,System.nanoTime());
        }
    }
    private int readState(){
        byte[] one=new byte[1];
        if(control.read(one)<1)return Integer.MIN_VALUE;
        return one[0];
    }
    private void nextServer(String why){
        job.timeouts++;
        LinkHub.note("Speedtest · "+job.host+":"+job.port+" · "+why);
        if(control!=null)control.abort();
        control=null;data.clear();dest=null;cookieSent=false;paramsSent=false;
        if(!job.auto || tryAt>=7){close(why);return;}
        if(portAt+1<currentPorts()){portAt++;job.port=ports()[portAt];phase=0;started=System.nanoTime();return;}
        tryAt++;portAt=0;
        if(tryAt>=catalog.size()){close("Свободный сервер не найден.");return;}
        IperfCatalog.Server server=catalog.get(tryAt);
        job.server=server.label();job.host=server.host;job.port=server.firstPort();
        phase=0;started=System.nanoTime();job.stage="Другой сервер · "+server.city;
    }
    private int currentPorts(){return ports().length;}
    private int[] ports(){
        if(tryAt<catalog.size())return catalog.get(tryAt).ports;
        return new int[]{job.port};
    }
    private void resetControl(){
        if(control!=null)control.abort();
        for(TcpFlow flow:data)flow.abort();
        data.clear();control=null;cookie=Iperf3.cookie(random);cookieSent=false;paramsSent=false;endSent=false;
    }
    private long sumRx(){long n=0;for(TcpFlow flow:data)n+=flow.rxBytes;return n;}
    private long sumTx(){long n=0;for(TcpFlow flow:data)n+=flow.txBytes;return n;}
    private String report(){
        return "Speedtest · "+job.server+" · "+job.ip+":"+job.port
            +" · потоков "+job.streams
            +" · загрузка "+SpeedJob.speed(mbps(job.downBytes,job.downMs))
            +" · отдача "+SpeedJob.speed(mbps(job.upBytes,job.upMs))
            +" · задержка TCP "+job.rttMs+" мс"
            +" · байт "+(job.downBytes+job.upBytes)
            +" · повторов TCP "+job.retx
            +" · USB RX "+job.usbRx+" · USB TX "+job.usbTx
            +" · ошибок USB "+job.usbFail
            +" · путь USB, не Wi-Fi и не мобильная сеть";
    }
    static double mbps(long bytes,long ms){return ms<=0?0:(bytes*8.0)/(ms*1000.0);}
    private static String text(byte[] ip){
        return (ip[0]&255)+"."+(ip[1]&255)+"."+(ip[2]&255)+"."+(ip[3]&255);
    }
}
