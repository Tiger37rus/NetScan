package ru.treenota.netscan;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

/** All I/O is driven by the existing USB session's reader thread. */
final class SpeedEngine {
    private enum Phase { RETRY, DNS, CONNECT, PARAMS, CREATE, STREAMS, RUNNING, EXCHANGE, HEADER, BODY, DISPLAY, DONE }
    private static final long SECOND=1_000_000_000L;
    private static final int EMPTY=-256;
    final SpeedJob job;
    final SpeedPort port;
    private final List<IperfCatalog.Server> catalog;
    private final Random random=new Random();
    private final List<TcpFlow> data=new ArrayList<>();
    private final HashSet<String> triedHosts=new HashSet<>();
    private final int initialFailures;
    private final long initialRx,initialTx;
    private Phase phase=Phase.DNS;
    private TcpFlow control;
    private byte[] cookie,dest,resolver;
    private int dnsId,dnsPort,dnsAttempts,serverIndex,portIndex,attempts,resultSize;
    private int nextLocal=36000+random.nextInt(10000);
    private long phaseAt,lastDns,sampleAt,sampled,now,searchAt;
    private boolean reverse=true,started,dnsSent,retried;
    private final List<byte[]> batch=new ArrayList<>(24);
    private long writeStart,lastPump,maxGap;
    private int ackWrites,pumps,txStart;
    private boolean exchangeWaiting;
    private long readNs;
    private int reads,emptyReads;
    private long[] measured;
    private int[] retries;
    SpeedEngine(SpeedJob job,SpeedPort port,List<IperfCatalog.Server> catalog){
        this.job=job;this.port=port;this.catalog=catalog==null?List.of():catalog;
        initialFailures=port.usbFail;initialRx=port.usbRx;initialTx=port.usbTx;
        triedHosts.add(job.host.toLowerCase(java.util.Locale.ROOT));
    }
    boolean measuring(){return phase==Phase.RUNNING && !job.done;}
    boolean uploading(){return !reverse && measuring();}
    void recordRead(int n,long ns){
        reads++;readNs+=ns;
        if(n<=0)emptyReads++;
    }
    void pump(long time){
        now=time;
        if(job.done)return;
        if(job.stop){close("Остановлено");return;}
        if(!started){started=true;searchAt=now;beginHost();}
        if(phase==Phase.RETRY){
            // Keep the USB reader free to service the session and cancellation.
            if(now-phaseAt<2*SECOND)return;
            searchAt=now;
            enter(Phase.CONNECT,"Повторное подключение");
        }
        if(phase==Phase.DNS || phase==Phase.CONNECT || phase==Phase.PARAMS || phase==Phase.CREATE){
            if(now-searchAt>=24*SECOND){close("Истекло время выбора сервера · "+job.stage);return;}
        }
        if(phase==Phase.DNS)dns();
        if(job.done || phase==Phase.DNS)return;
        if(phase==Phase.CONNECT && control==null){
            if(!port.ppp && port.path.nextHop(dest)==null){close("Нет шлюза для адреса сервера");return;}
            connect();
        }
        if(phase==Phase.RUNNING){
            maxGap=Math.max(maxGap,now-lastPump);
            lastPump=now;pumps++;
            if(reverse)for(TcpFlow flow:data)ack(flow,now-phaseAt<Iperf3.SECONDS*SECOND);
        }
        advance();
        if(job.done || control==null)return;
        drive(control);
        if(phase==Phase.STREAMS || phase==Phase.RUNNING){
            for(TcpFlow flow:data)drive(flow);
        }
    }
    private void enter(Phase next,String stage){
        phase=next;phaseAt=now;job.stage=stage;
        LinkHub.note("Speedtest · "+stage+" · "+job.host+":"+job.port);
    }
    private void beginHost(){
        dest=null;job.ip="";job.rttMs=0;
        if(IperfCatalog.ipv4(job.host)){
            resolved(LanPath.parse(job.host));return;
        }
        startDns(port.dns);
    }
    private void startDns(byte[] address){
        resolver=address;dnsAttempts=0;dnsSent=false;
        dnsId=random.nextInt(65536);dnsPort=14000+random.nextInt(10000);
        enter(Phase.DNS,"Определяем адрес сервера");
    }
    private void dns(){
        if(!Ipcp.valid(resolver)){close("Подключение не получило DNS-сервер");return;}
        if(now-phaseAt>=3*SECOND){
            String error=port.usbFail>initialFailures?"Ошибка передачи DNS по USB":
                "Запрос DNS не отправлен · "+port.route(resolver,now);
            dnsFailed(dnsSent?"DNS не ответил":error);return;
        }
        if(dnsAttempts!=0 && now-lastDns<(dnsSent?SECOND:250_000_000L))return;
        byte[] query=DnsQuery.packet(port.local,resolver,dnsPort,dnsId,job.host);
        if(query==null){next("Некорректное имя сервера",true);return;}
        boolean sent=port.send(query,now);
        if(dnsAttempts==0 || sent!=dnsSent)
            LinkHub.note("Speedtest · DNS "+text(resolver)+" · "+port.route(resolver,now)
                +(sent?" · запрос отправлен":" · запрос не отправлен"));
        dnsSent|=sent;dnsAttempts++;lastDns=now;
    }
    private void dnsFailed(String error){
        LinkHub.note("Speedtest · "+text(resolver)+" · "+error);
        if(Ipcp.valid(port.backup) && !Arrays.equals(port.backup,resolver))startDns(port.backup);
        else next(error,true);
    }
    private void resolved(byte[] ip){
        dest=ip;job.ip=text(ip);
        enter(Phase.CONNECT,"Подключение к серверу");
    }
    private void connect(){
        cookie=Iperf3.cookie(random);
        control=new TcpFlow(port.local,dest,nextLocal++,job.port,port.mtu);
        control.connect(now,random.nextInt());
        LinkHub.note("Speedtest · TCP "+job.ip+":"+job.port+" · "+port.route(dest,now)+" · USB");
    }
    private TcpFlow match(byte[] ip,int n){
        if(control==null || n<40 || n>ip.length || ip[9]!=6)return null;
        int h=(ip[0]&15)*4;
        if(h<20 || h+20>n || Dhcp.word(ip,h)!=job.port)return null;
        for(int i=0;i<4;i++)if(ip[12+i]!=dest[i] || ip[16+i]!=port.local[i])return null;
        int local=Dhcp.word(ip,h+2);
        if(local==control.sport)return control;
        for(TcpFlow flow:data)if(local==flow.sport)return flow;
        return null;
    }
    boolean input(byte[] ip,int n,long time){
        if(ip==null || n<20 || n>ip.length || job.done)return false;
        now=time;
        if(ip[9]==17 && phase==Phase.DNS && dnsSent){
            DnsQuery.Reply reply=DnsQuery.answer(ip,n,port.local,resolver,dnsPort,dnsId,job.host);
            if(reply==null)return false;
            port.received(n);
            if(reply.address==null)dnsFailed(reply.error);
            else{
                LinkHub.note("Speedtest · DNS "+job.host+" → "+text(reply.address));
                resolved(reply.address);
            }
            return true;
        }
        TcpFlow flow=match(ip,n);
        if(flow==null)return false;
        port.received(n);
        flow.input(ip,n,now);
        ack(flow,flow!=control && phase==Phase.RUNNING && reverse);
        return true;
    }
    private void ack(TcpFlow flow,boolean pair){
        byte[] ack=flow.ackPacket(pair,now);
        if(ack!=null && port.send(ack,now) && flow!=control && phase==Phase.RUNNING)ackWrites++;
    }
    private void drive(TcpFlow flow){
        batch.clear();
        flow.tick(now,batch);
        flow.flush(now,batch);
        for(int i=0;i<batch.size();i++)port.send(batch.get(i),now);
        batch.clear();
    }
    private void traceControl(){
        LinkHub.note("Speedtest · "+phase+" · "+job.host+":"+job.port+
            " · передано TCP "+control.txBytes+" Б · подтверждено "+control.ackedBytes+
            " Б · принято "+control.rxBytes+" Б · повторы "+control.retx+
            " · ошибки контрольной суммы "+control.badChecksums+" · USB ошибок "+(port.usbFail-initialFailures));
    }
    private boolean retrySelected(String message){
        if(job.auto || retried || job.stop || port.usbFail!=initialFailures)return false;
        retried=true;
        reset(true);
        enter(Phase.RETRY,message+" · повтор через 2 с");
        return true;
    }
    private void advance(){
        if(phase==Phase.DONE){
            if(!control.pending())complete();
            else if(now-phaseAt>3*SECOND)close("Сервер не подтвердил завершение");
            return;
        }
        if(control.state==TcpFlow.FAILED && control.available()==0){next(control.error,false);return;}
        if(control.state==TcpFlow.FIN && control.available()==0){next("Сервер закрыл соединение",false);return;}
        if(phase!=Phase.RUNNING && now-phaseAt>5*SECOND){
            // A completed transfer must never be repeated just to obtain the server report.
            if(phase==Phase.EXCHANGE && control.available()==0){
                if(!exchangeWaiting){exchangeWaiting=true;traceControl();}
                if(now-phaseAt<=10*SECOND)return;
                traceControl();
                close("Сервер не подтвердил результаты · показаны локальные замеры");return;
            }
            if(phase==Phase.PARAMS && control.available()==0){
                traceControl();
                if(!retrySelected("Нет ответа iPerf3"))next("Нет ответа iPerf3 · попробуйте другой сервер",false);
                return;
            }
            if(phase!=Phase.EXCHANGE && phase!=Phase.PARAMS){
                traceControl();next("Нет ответа · "+job.stage,false);return;
            }
        }
        switch(phase){
            case CONNECT:
                if(control.state!=TcpFlow.OPEN)return;
                job.rttMs=Math.max(1,control.rttNs/1_000_000L);
                control.send(cookie);
                enter(Phase.PARAMS,"Согласование с iPerf3");
                break;
            case PARAMS:
                if(!expect(Iperf3.PARAM_EXCHANGE))return;
                control.send(Iperf3.params(Iperf3.SECONDS,job.streams,reverse));
                enter(Phase.CREATE,"Подготовка измерения");
                break;
            case CREATE:
                if(!expect(Iperf3.CREATE_STREAMS))return;
                for(int i=0;i<job.streams;i++){
                    TcpFlow flow=new TcpFlow(port.local,dest,nextLocal++,job.port,port.mtu);
                    flow.countOnly=true;flow.connect(now,random.nextInt());data.add(flow);
                }
                enter(Phase.STREAMS,"Открываем потоки");
                break;
            case STREAMS:
                for(TcpFlow flow:data){
                    if(flow.state==TcpFlow.FAILED || flow.state==TcpFlow.FIN){next("Не удалось открыть потоки",false);return;}
                    if(flow.state==TcpFlow.OPEN && flow.txBytes==0 && !flow.pending())flow.send(cookie);
                }
                for(TcpFlow flow:data)if(flow.state!=TcpFlow.OPEN || flow.txBytes==0)return;
                int state=readState();
                if(state==Iperf3.TEST_START)state=readState();
                if(state==EMPTY)return;
                if(state!=Iperf3.TEST_RUNNING){unexpected(state);return;}
                sampled=0;sampleAt=now;job.clearTrace();
                ackWrites=pumps=0;txStart=port.usbOk;writeStart=port.writeNs;
                lastPump=now;maxGap=0;exchangeWaiting=false;
                reads=emptyReads=0;readNs=0;
                enter(Phase.RUNNING,reverse?"Загрузка":"Отдача");
                measure();
                break;
            case RUNNING:
                if(control.available()>0){unexpected(readState());return;}
                measure();
                break;
            case EXCHANGE:
                if(!expect(Iperf3.EXCHANGE_RESULTS))return;
                control.send(Iperf3.results(measured,retries,reverse?job.downMs:job.upMs,reverse));
                enter(Phase.HEADER,"Получаем результаты");
                break;
            case HEADER:
                if(control.available()<4)return;
                byte[] header=new byte[4];control.read(header);
                resultSize=Iperf3.length(header);
                if(resultSize<2 || resultSize>65536){close("Некорректный размер ответа iPerf3");return;}
                phase=Phase.BODY;phaseAt=now;
                break;
            case BODY:
                if(control.available()<resultSize)return;
                // Rates come from the local TCP counters. Consume exactly the framed server JSON.
                byte[] result=new byte[resultSize];control.read(result);
                if(result[0]!='{' || result[resultSize-1]!='}'){close("Некорректный ответ iPerf3");return;}
                phase=Phase.DISPLAY;phaseAt=now;
                break;
            case DISPLAY:
                if(!expect(Iperf3.DISPLAY_RESULTS))return;
                control.send(new byte[]{Iperf3.IPERF_DONE});
                enter(Phase.DONE,"Завершаем измерение");
                break;
            default:break;
        }
    }
    private void measure(){
        boolean end=now-phaseAt>=Iperf3.SECONDS*SECOND;
        long total=0;
        int retransmits=control.retx;
        if(end){measured=new long[data.size()];retries=new int[data.size()];}
        for(int i=0;i<data.size();i++){
            TcpFlow flow=data.get(i);
            if(!end && flow.state!=TcpFlow.OPEN){
                close(flow.error.isEmpty()?"Поток прерван · "+job.stage:flow.error);return;
            }
            long bytes=reverse?flow.rxBytes:Math.max(0,flow.ackedBytes-Iperf3.COOKIE);
            total+=bytes;retransmits+=flow.retx;
            if(end){measured[i]=bytes;retries[i]=flow.retx;}
            else if(!reverse){
                flow.sendTestData(now==phaseAt?4:8);
            }
        }
        job.retx=retransmits;
        if(now-sampleAt>=200_000_000L){
            job.sample(now-phaseAt,(float)mbps(total-sampled,(now-sampleAt)/1_000_000L),!reverse);
            sampleAt=now;sampled=total;
        }
        if(!end)return;
        reportIo();
        if(total==0){close(job.stage+" · нет подтверждённых данных");return;}
        long ms=(now-phaseAt)/1_000_000L;
        if(reverse){job.downBytes=total;job.downMs=ms;job.downMbps=mbps(total,ms);}
        else{job.upBytes=total;job.upMs=ms;job.upMbps=mbps(total,ms);}
        LinkHub.note("Speedtest · "+job.stage+" · "+total+" Б за "+ms+" мс · повторы TCP "+job.retx);
        control.send(new byte[]{Iperf3.TEST_END});
        enter(Phase.EXCHANGE,"Обмен результатами");
    }
    private void reportIo(){
        int segments=0,unordered=0,bad=0;
        for(TcpFlow flow:data){
            segments+=flow.receivedSegments;unordered+=flow.outOfOrder;bad+=flow.badChecksums;
        }
        LinkHub.note("Speedtest · "+job.stage+" · циклов "+pumps+" · макс. пауза "+maxGap/1_000_000L+
            " мс · чтений "+reads+" за "+readNs/1_000_000L+" мс · пустых "+emptyReads+
            " · USB TX "+(port.usbOk-txStart)+" кадров за "+(port.writeNs-writeStart)/1_000_000L+
            " мс записи · сегментов RX "+segments+" · ACK TX "+ackWrites+" · вне порядка "+unordered+
            " · ошибки контрольной суммы "+bad);
    }
    private int readState(){
        byte[] one=new byte[1];
        return control.read(one)==1?one[0]:EMPTY;
    }
    private boolean expect(int expected){
        int state=readState();
        if(state==expected)return true;
        if(state!=EMPTY)unexpected(state);
        return false;
    }
    private void unexpected(int state){
        if(state==Iperf3.ACCESS_DENIED && (phase==Phase.PARAMS || phase==Phase.CREATE)){
            if(retrySelected("Сервер занят"))return;
            next("Сервер занят · выберите другой",true);
            return;
        }
        next("iPerf3 · "+Iperf3.stateName(state),false);
    }
    private void complete(){
        control.close();drive(control);
        reset(false);
        if(reverse){
            reverse=false;job.clearTrace();searchAt=now;
            enter(Phase.CONNECT,"Готовим отдачу");
        }else close("");
    }
    private void next(String why,boolean skipHost){
        LinkHub.note("Speedtest · "+job.host+":"+job.port+" · "+why);
        job.timeouts++;
        // Keep both directions on the same endpoint. Never silently mix measurements.
        if(!job.auto || !reverse || job.downBytes>0 || phase==Phase.RUNNING
                || ++attempts>=8 || serverIndex>=catalog.size()){
            close(why);return;
        }
        reset(true);
        IperfCatalog.Server server=catalog.get(serverIndex);
        if(!skipHost && dest!=null && portIndex==0 && server.ports.length>1){
            job.port=server.ports[++portIndex];job.rttMs=0;
            enter(Phase.CONNECT,"Пробуем другой порт");return;
        }
        while(++serverIndex<catalog.size()){
            server=catalog.get(serverIndex);
            if(!triedHosts.add(server.host.toLowerCase(java.util.Locale.ROOT)))continue;
            portIndex=0;job.server=server.title();job.host=server.host;job.port=server.firstPort();
            beginHost();return;
        }
        close(why);
    }
    private void reset(boolean abort){
        if(control!=null)release(control,abort);
        for(TcpFlow flow:data)release(flow,abort);
        data.clear();control=null;
    }
    private void release(TcpFlow flow,boolean abort){
        if(abort){
            byte[] rst=flow.resetPacket();
            if(rst!=null)port.send(rst,now);
        }
        flow.abort();
    }
    void disconnected(String why){finish(why,false);}
    void close(String why){finish(why,true);}
    private void finish(String why,boolean canSend){
        if(job.done)return;
        reset(canSend);
        job.usbFail=port.usbFail-initialFailures;job.usbRx=port.usbRx-initialRx;job.usbTx=port.usbTx-initialTx;
        LinkHub.note("Speedtest · "+(why.isEmpty()?"Готово":why)+" · "+job.host+":"+job.port+
            " · загрузка "+SpeedJob.speed(job.downMbps)+" · отдача "+SpeedJob.speed(job.upMbps)+
            " · USB RX "+job.usbRx+" Б · TX "+job.usbTx+" Б · ошибок USB "+job.usbFail);
        job.finish(why);
    }
    static double mbps(long bytes,long ms){return ms<=0?0:(bytes*8.0)/(ms*1000.0);}
    private static String text(byte[] ip){return Dhcp.ip(ip,0);}
}
