package ru.treenota.netscan;

import java.util.Arrays;
import java.util.function.LongSupplier;
import static ru.treenota.netscan.Dhcp.*;

final class PppSession {
    private static final int PAP=0xc023,CHAP=0xc223,IPCP=0x8021,LCP=0xc021;
    private static final long SECOND=1000000000L;
    final CableRun run;
    final EcmTrial.Input input;
    final LanMarker.Output output;
    final LongSupplier clock;
    final byte[] peer;
    final int sid;
    final Ipcp ip=new Ipcp();
    private int rxEth,rxSess,rxLcp,rxAuth,rxIpcp,rxIp,drop,echoTx,echoRx,txFail;
    private int dropPeer,dropSid,dropType,dropShort;
    private String dropWhy="";
    private long lastIn;
    boolean remote;
    String concentrator="";
    int mru=1492;
    PppSession(CableRun run,EcmTrial.Input input,LanMarker.Output output,LongSupplier clock,byte[] peer,int sid){
        this.run=run;this.input=input;this.output=output;this.clock=clock;this.peer=peer;this.sid=sid;
    }
    void send(int protocol,int code,int id,byte[] data){
        if(run.cancelled())return;
        byte[] frame=new byte[Math.max(60,26+data.length)];
        System.arraycopy(peer,0,frame,0,12);
        put(frame,12,0x8864);frame[14]=0x11;put(frame,16,sid);
        put(frame,18,6+data.length);put(frame,20,protocol);
        frame[22]=(byte)code;frame[23]=(byte)id;put(frame,24,4+data.length);
        System.arraycopy(data,0,frame,26,data.length);
        try{
            if(output.send(frame)!=frame.length){
                txFail++;
                LinkHub.note("PPPoE TX не удался · протокол "+protocol+" · ошибок "+txFail);
            }
        }finally{
            if(protocol==PAP || protocol==CHAP){Arrays.fill(frame,(byte)0);Arrays.fill(data,(byte)0);}
        }
    }
    private String status(long seconds){
        long min=seconds/60,sec=seconds%60;
        String who=concentrator==null||concentrator.isEmpty()?"не указан":concentrator;
        return "PPPoE · подключено в NetScan\nКонцентратор · "+who
            +"\nДлительность · "+min+":"+(sec<10?"0":"")+sec
            +"\n"+ip.report()+"\nMTU/MRU · "+mru+" Б\n"
            +(run.tunnel!=null && run.tunnel.ready()
                ?"Интернет Android через NetScan. Доступ ещё проверяется."
                :"Интернет Android не переключён.")
            +stats();
    }
    String connect(byte[] b,String method){
        boolean pap="PAP".equals(method);
        if(run.login==null)return "Выберите профиль PPPoE.";
        if(!pap && !"CHAP-MD5".equals(method))return "Для входа нужен PAP или CHAP-MD5.";
        if(pap && !run.login.papAllowed)return "Провайдер требует PAP. Передача пароля не разрешена.";
        run.stage("Авторизация · "+method);
        long now=clock.getAsLong(),deadline=now+10*SECOND,retry=now,echoAt=0;
        int identifier=-1,tries=0,errors=0,echoId=0,misses=0;
        boolean authorized=false,online=false;
        PppPing ping=null;
        PppDns dns=null;
        String lastPing="";
        long onlineAt=0,shown=-1;
        rxEth=rxSess=rxLcp=rxAuth=rxIpcp=rxIp=drop=echoTx=echoRx=0;lastIn=0;
        if(pap){identifier=1;send(PAP,1,identifier,run.login.pap());}
        try{
            while(!run.cancelled()){
                now=clock.getAsLong();
                if(!online && now>=deadline)return authorized?"Нет подтверждения IPCP.":"Нет ответа на авторизацию.";
                if(authorized && !ip.ours && now>=retry && tries<4){
                    send(IPCP,1,ip.id,ip.request());retry=now+2*SECOND;tries++;
                }
                if(online && now>=echoAt){
                    if(misses>=3)return "Узел PPP перестал отвечать на LCP Echo."+stats();
                    echoId=(echoId+1)&255;
                    send(LCP,9,echoId,new byte[4]);misses++;echoTx++;echoAt=now+15*SECOND;
                }
                if(online && ping==null && dns==null){
                    CableRun.Probe ask=run.takeProbe();
                    long elapsed=(now-onlineAt)/SECOND;
                    if(ask==CableRun.Probe.HTTPS){
                        lastPing="\nПроверка HTTPS внутри PPPoE пока недоступна: собственный TCP не реализован, а сокет Android мог бы уйти через Wi-Fi.";
                        run.stage(status(elapsed)+lastPing);
                    }else if(ask==CableRun.Probe.DNS){
                        if(Ipcp.valid(ip.dns1)||Ipcp.valid(ip.dns2)){
                            run.ready=false;run.stage(status(elapsed)+"\nПроверяем DNS через PPPoE…");
                            dns=new PppDns(peer,sid,ip);
                        }else{
                            lastPing="\nDNS через PPPoE недоступен: провайдер не выдал адрес DNS.";
                            run.stage(status(elapsed)+lastPing);
                        }
                    }else if((ask==CableRun.Probe.PEER && Ipcp.valid(ip.remote)) || ask==CableRun.Probe.EXTERNAL){
                        run.ready=false;
                        boolean external=ask==CableRun.Probe.EXTERNAL;
                        run.stage(status(elapsed)+(external?"\nПроверяем внешний IP через PPPoE…":"\nПроверяем узел PPP…"));
                        ping=external?new PppPing(peer,sid,ip,new byte[]{1,1,1,1},"внешнего IP 1.1.1.1"):new PppPing(peer,sid,ip);
                    }else if(elapsed!=shown){
                        shown=elapsed;
                        run.stage(status(elapsed)+lastPing);
                        if(elapsed==55 || elapsed==60 || elapsed%15==0)LinkHub.note("PPPoE "+elapsed+" с"+stats());
                    }
                }
                if(dns!=null && dns.tick(now,output)){
                    lastPing="\n"+dns.report();
                    run.ready=true;run.stage(status((now-onlineAt)/SECOND)+lastPing);dns=null;
                }
                if(ping!=null && ping.tick(now,output)){
                    lastPing="\n"+ping.report();
                    run.ready=true;run.stage(status((now-onlineAt)/SECOND)+lastPing);ping=null;
                }
                if(online && run.speedPort==null)
                    run.speedPort=new SpeedPort(output,peer,sid,ip.local,Ipcp.valid(ip.dns1)?ip.dns1:ip.dns2,mru);
                if(online)SpeedAttach.pump(run,now);
                if(online && run.tunnel!=null && run.tunnel.ready())pump(b);
                int n=input.read(b,online && run.speed!=null && !run.speed.done?4:online && run.tunnel!=null?40:200);
                if(run.cancelled())break;
                if(UsbRead.immediateMiss(n,clock.getAsLong()-now)){
                    errors++;
                    if(errors==1)LinkHub.note("PPPoE · пустой ответ USB пришёл сразу. Сеанс не останавливается.");
                }else errors=0;
                if(n>0){rxEth++;lastIn=clock.getAsLong();}
                if(n>0 && !PppoeTrial.peer(b,n,peer)){drop++;dropPeer++;noteDrop("MAC или заголовок PPPoE");continue;}
                if(n>0 && word(b,16)!=sid){drop++;dropSid++;noteDrop("другой Session ID");continue;}
                if(n<=0)continue;
                if(word(b,12)==0x8863 && (b[15]&255)==0xa7){
                    remote=true;return "Провайдер завершил сеанс PPPoE."+stats();
                }
                if(word(b,12)!=0x8864 || b[15]!=0 || word(b,18)<6){drop++;dropType++;noteDrop("не PPPoE Session");continue;}
                rxSess++;
                if(word(b,20)==0x21){
                    rxIp++;
                    if(ping!=null)ping.receive(b,n,clock.getAsLong());
                    if(dns!=null)dns.receive(b,n);
                    byte[] ipPacket=new byte[1600];
                    int size=PppWrap.ipv4(b,n,peer,sid,ipPacket);
                    if(size>0 && run.marks!=null)run.marks.mark("Первый входящий IPv4");
                    if(size>0 && SpeedAttach.take(run,ipPacket,size,clock.getAsLong())){
                        // Measurement stays on USB and is not written to VPN/TUN.
                    }else if(size>0 && run.tunnel!=null && run.tunnel.ready())run.tunnel.write(ipPacket,size);
                    continue;
                }
                int proto=word(b,20),code=b[22]&255,id=b[23]&255,end=22+word(b,24);
                if(end<26 || end>20+word(b,18)){drop++;dropShort++;noteDrop("обрезанный PPP");continue;}
                if(proto==LCP)rxLcp++;
                else if(proto==PAP || proto==CHAP)rxAuth++;
                else if(proto==IPCP)rxIpcp++;
                byte[] data=Arrays.copyOfRange(b,26,end);
                if(proto==LCP){
                    if(code==5){send(LCP,6,id,new byte[0]);return "Провайдер завершил PPP.";}
                    if(code==1)return "Провайдер запросил новое согласование LCP.";
                    if(code==9 && data.length>=4){
                        Arrays.fill(data,0,4,(byte)0);send(LCP,10,id,data);misses=0;
                    }
                    if(code==10 && id==echoId && data.length>=4){misses=0;echoRx++;}
                    continue;
                }
                if(!authorized){
                    if(!pap && proto==CHAP && code==1 && identifier<0){
                        if(data.length<2 || (data[0]&255)==0 || (data[0]&255)>=data.length)continue;
                        identifier=id;
                        send(CHAP,2,id,run.login.chap(id,Arrays.copyOfRange(data,1,1+(data[0]&255))));
                        continue;
                    }
                    if(id!=identifier || proto!=(pap?PAP:CHAP))continue;
                    if(pap && (data.length==0 || (data[0]&255)!=data.length-1))continue;
                    if(code==(pap?3:4))return "Провайдер отклонил авторизацию. Повторного входа не было.";
                    if(code!=(pap?2:3))continue;
                    authorized=true;
                    if(run.marks!=null)run.marks.mark("Авторизация");
                    run.login.clear();
                    run.stage("Авторизация успешна · получаем IPv4 и DNS");
                    deadline=clock.getAsLong()+12*SECOND;
                    continue;
                }
                if(proto==CHAP && code==1)return "Запрошена повторная авторизация. Подключитесь заново.";
                if(proto!=IPCP)continue;
                if(code==5){send(IPCP,6,id,new byte[0]);return "Провайдер закрыл IPv4.";}
                if(code==1){
                    int answer=ip.peer(data);
                    if(answer!=0)send(IPCP,answer,id,ip.response);
                    if(online && answer==4)return "Изменились параметры IPCP.";
                }else{
                    int previous=ip.id;
                    ip.reply(code,id,data);
                    if(ip.failure!=null)return ip.failure;
                    if(previous!=ip.id){tries=0;retry=now;}
                }
                if(!online && ip.open()){
                    online=true;onlineAt=clock.getAsLong();echoAt=onlineAt+15*SECOND;
                    run.ready=Ipcp.valid(ip.remote) && !Arrays.equals(ip.remote,ip.local);
                    run.ipv4=Ipcp.ip(ip.local);
                    run.peerIp=Ipcp.ip(ip.remote);
                    run.dns=Ipcp.ip(ip.dns1)+(Ipcp.valid(ip.dns2)?", "+Ipcp.ip(ip.dns2):"");
                    run.mru=mru;
                    if(run.marks!=null)run.marks.mark("IPv4");
                    if(run.mode==CableRun.Mode.AUTH){
                        run.stage("Авторизация успешна · параметры получены");
                        return "Авторизация успешна.\n"+ip.report()
                            +"\nИнтернет телефону не предоставлялся.\nСессия завершена после проверки."+stats();
                    }
                    if(run.onOnline!=null)run.onOnline.run();
                    run.stage(status(0));
                }
            }
            return online?"Сеанс завершён.\n"+status((clock.getAsLong()-onlineAt)/SECOND)+lastPing+stats():"Подключение отменено."+stats();
        }finally{SpeedAttach.halt(run);run.ready=false;run.login.clear();}
    }
    private String stats(){
        return "\nEthernet RX "+rxEth+" · Session "+rxSess+" · LCP "+rxLcp
            +" · Echo TX "+echoTx+" · Echo RX "+echoRx
            +" · вход "+rxAuth+" · IPCP "+rxIpcp+" · IPv4 "+rxIp+" · отброшено "+drop
            +" · TX ошибок "+txFail
            +(drop==0?"":" · причины "+dropPeer+"/"+dropSid+"/"+dropType+"/"+dropShort
                +(dropWhy.isEmpty()?"":" · "+dropWhy))
            +(lastIn==0?"":" · последний вход "+((clock.getAsLong()-lastIn)/1000000L)+" мс назад");
    }
    private void noteDrop(String why){
        dropWhy=why;
        if(drop<=4)LinkHub.note("PPPoE кадр отброшен · "+why);
    }
    private void pump(byte[] scratch){
        byte[] packet=new byte[1600];
        for(int i=0;i<32;i++){
            int n=run.tunnel.read(packet);
            if(n<=0)break;
            if(PppWrap.ipv6(packet,n) || !((packet[0]&0xf0)==0x40))continue;
            byte[] frame=PppWrap.session(peer,sid,packet,n,mru);
            if(frame!=null){
                if(output.send(frame)==frame.length){
                    if(run.marks!=null)run.marks.mark("Первый исходящий IPv4");
                }else{
                    txFail++;
                    if(txFail==1)LinkHub.note("Первая ошибка исходящего IPv4 в USB");
                }
            }
        }
    }
}
