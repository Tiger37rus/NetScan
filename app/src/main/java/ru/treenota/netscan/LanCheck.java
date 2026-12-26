package ru.treenota.netscan;

import java.util.Arrays;

/** Finite DHCP diagnostics without VPN. The whole check ends within 60 seconds. */
final class LanCheck {
    static final long LIMIT_NS=60_000_000_000L;
    private final EcmTrial.Input input;
    private final LanMarker.Output output;
    private final CableRun run;
    private final java.util.function.LongSupplier clock;
    LanCheck(EcmTrial.Input input,LanMarker.Output output,CableRun run,java.util.function.LongSupplier clock){
        this.input=input;this.output=output;this.run=run;this.clock=clock;
    }
    String open(byte[] buffer,byte[] request,Dhcp.Reply ack,byte[] client,long started){
        if(ack.router==null || ack.mask==null)return finish("Для проверки нужны маска и шлюз.",null,started,false);
        byte[] dns1=ack.dns==null?new byte[4]:LanPath.parse(ack.dns.split(",")[0]);
        int mtu=1500;
        try{if(ack.mtu!=null)mtu=Integer.parseInt(ack.mtu);}catch(RuntimeException ignored){}
        LanPath path=new LanPath(client,ack.address,ack.mask,ack.router,dns1,new byte[4],mtu);
        run.ipv4=Dhcp.ip(ack.address,0);
        run.mask=Dhcp.ip(ack.mask,0);
        run.gateway=Dhcp.ip(ack.router,0);
        run.server=ack.server==null?"":Dhcp.ip(ack.server,0);
        run.dns=ack.dns==null?"":ack.dns;
        String[] result={"","","","",""};
        boolean[] ok={false,false,false,false,false};
        int step=0,cycle=1,echo=0,own=0,broadcast=0,other=0,fromGw=0;
        boolean released=false;
        long stepAt=clock.getAsLong();
        long lastRx=stepAt;
        boolean silentNoted=false;
        note("Этап · аренда DHCP получена · "+elapsed(started)+" с");
        try{
            sendArp(path,ack.router);
            result[0]="ARP · запрос отправлен";
            show(started,result,cycle);
            long limit=run.deadlineNs>0?run.deadlineNs:started+LIMIT_NS;
            while(!run.cancelled() && !LinkHub.haltIo && clock.getAsLong()<limit){
                long now=clock.getAsLong();
                if(now>=limit)break;
                int n=input.read(buffer,200);
                now=clock.getAsLong();
                if(n>0){
                    lastRx=now;
                    silentNoted=false;
                    String who=dest(buffer,n,path.mac);
                    if("broadcast".equals(who))broadcast++;
                    else if("own".equals(who))own++;
                    else other++;
                    byte[] gwMac=path.cached(ack.router,now);
                    if(gwMac!=null && n>=12 && Arrays.equals(Arrays.copyOfRange(buffer,6,12),gwMac))fromGw++;
                    if(path.asksUs(buffer,n)){
                        send(path.arp(Arrays.copyOfRange(buffer,28,32),true,Arrays.copyOfRange(buffer,22,28)),path);
                        note("ARP · ответ на запрос к нашему адресу");
                    }
                    if(step==0 && arpReply(buffer,n,ack.router)){
                        path.learn(ack.router,Arrays.copyOfRange(buffer,22,28),now);
                        ok[0]=true;
                        result[0]="ARP · ответ получен · MAC "+AsixPort.macText(Arrays.copyOfRange(buffer,6,12));
                        note(result[0]);
                        step=1;stepAt=now;
                        result[1]=keep(ok[1],result[1],sendProbe(path,0,now));
                        show(started,result,cycle);
                    }else{
                        byte[] ip=path.unwrap(buffer,n,now);
                        if(ip!=null){
                            int ping=step-1;
                            byte[] expect=ping==0?path.gateway:ping==1?new byte[]{1,1,1,1}:new byte[]{8,8,8,8};
                            if(step>=1 && step<=3 && path.echoReply(ip,ip.length,0x4e53,step,expect)){
                                echo++;
                                ok[step]=true;
                                result[step]="Ping "+name(ping)+" · ответ получен · ICMP";
                                note(result[step]+" · id 20051 · seq "+step);
                                step++;stepAt=now;
                                if(step<=3)result[step]=keep(ok[step],result[step],sendProbe(path,step-1,now));
                                else result[4]=keep(ok[4],result[4],sendDns(path,now));
                                show(started,result,cycle);
                            }else if(step==4 && path.dnsReply(ip,ip.length,0x4e53,path.dns1)){
                                ok[4]=true;
                                result[4]="DNS · ответ получен · id 20051";
                                note(result[4]);
                                cycle++;
                                step=0;stepAt=now;
                                if(now<limit){
                                    sendArp(path,ack.router);
                                    note("Повторный цикл · "+cycle);
                                    show(started,result,cycle);
                                }else step=5;
                            }
                        }else if(path.dropped>0 && !path.dropWhy.isEmpty()){
                            note("Кадр отброшен · "+path.dropWhy);
                        }
                    }
                }else if(!silentNoted && now-lastRx>=3_000_000_000L){
                    silentNoted=true;
                    note("Входящих кадров нет · "+((now-lastRx)/1000000L)+" мс");
                }
                if(step<5 && now-stepAt>=4_000_000_000L){
                    if(step==0){if(!ok[0])result[0]="ARP · ответ не получен";}
                    else if(step<4){if(!ok[step])result[step]="Ping "+name(step-1)+" · ответ не получен";}
                    else if(!ok[4])result[4]="DNS · ответ не получен";
                    note(result[step]);
                    step++;stepAt=now;
                    if(step==1)result[1]=keep(ok[1],result[1],sendProbe(path,0,now));
                    else if(step<4)result[step]=keep(ok[step],result[step],sendProbe(path,step-1,now));
                    else if(step==4)result[4]=keep(ok[4],result[4],sendDns(path,now));
                    else{
                        cycle++;
                        step=0;
                        if(clock.getAsLong()<limit){
                            sendArp(path,ack.router);
                            note("Повторный цикл · "+cycle);
                        }else step=5;
                    }
                    show(started,result,cycle);
                }
            }
        }catch(RuntimeException e){
            return finish("Проверка прервана при обмене по USB.",path,started,false);
        }finally{
            if(!run.cancelled() && !LinkHub.haltIo)released=send(Dhcp.message(request,ack,true),path);
            else note("DHCPRELEASE пропущен при остановке.");
        }
        String why=run.cancelled()||LinkHub.haltIo?"Проверка отменена."
            :clock.getAsLong()>=(run.deadlineNs>0?run.deadlineNs:started+LIMIT_NS)?"Проверка завершена по пределу 60 с."
            :"Проверка завершена.";
        why+=" · ICMP "+echo+" · кадров от шлюза "+fromGw;
        why+="\nНам "+own+" · широковещание "+broadcast+" · чужие "+other+" · циклов "+cycle;
        return finish(why+(released?" DHCPRELEASE передан в USB.":" DHCPRELEASE не отправлен."),path,started,true,result);
    }
    private static String keep(boolean already,String previous,String sent){
        return already && previous!=null && previous.contains("ответ получен")?previous:sent;
    }
    private String sendProbe(LanPath path,int ping,long now){
        byte[] dest=ping==0?path.gateway:ping==1?new byte[]{1,1,1,1}:new byte[]{8,8,8,8};
        byte[] ip=path.echo(dest,0x4e53,ping+1);
        byte[] frame=path.wrap(ip,ip.length,now);
        if(frame==null)return "Ping "+name(ping)+" · нет MAC, запрос не отправлен";
        boolean ok=send(frame,path);
        String text="Ping "+name(ping)+(ok?" · запрос отправлен":" · ошибка отправки")
            +" · "+Dhcp.ip(path.local,0)+" → "+Dhcp.ip(dest,0);
        note(text);
        return text;
    }
    private String sendDns(LanPath path,long now){
        if(path.dns1[0]==0)return "DNS · сервер не получен";
        byte[] ip=path.dns(path.dns1,0x4e53);
        byte[] frame=path.wrap(ip,ip.length,now);
        if(frame==null)return "DNS · нет MAC, запрос не отправлен";
        boolean ok=send(frame,path);
        String text="DNS"+(ok?" · запрос отправлен":" · ошибка отправки")+" · id 20051";
        note(text);
        return text;
    }
    private void sendArp(LanPath path,byte[] gateway){
        send(path.arp(gateway,false,null),path);
        note("ARP · запрос шлюза · "+Dhcp.ip(path.local,0)+" → "+Dhcp.ip(gateway,0)
            +" · MAC "+AsixPort.macText(path.mac));
    }
    private boolean arpReply(byte[] frame,int n,byte[] gateway){
        return n>=42 && Dhcp.word(frame,12)==0x0806 && Dhcp.word(frame,20)==2
            && Arrays.equals(Arrays.copyOfRange(frame,28,32),gateway);
    }
    private boolean send(byte[] frame,LanPath path){
        if(frame==null || run.cancelled() || LinkHub.haltIo)return false;
        boolean ok=false;
        try{ok=output.send(frame)==frame.length;}catch(RuntimeException ignored){}
        path.sent(ok);
        return ok;
    }
    private void show(long started,String[] result,int cycle){
        run.stage("Проверка DHCP без VPN · "+elapsed(started)+" с · цикл "+cycle+"\n"+join(result));
    }
    private String finish(String why,LanPath path,long started,boolean done,String... result){
        String text=why+"\nВремя · "+elapsed(started)+" с\n"+join(result)
            +(path==null?"":"\n"+path.stats());
        note(why);
        run.stage(text);
        return text;
    }
    private static String join(String[] result){
        if(result==null)return "";
        StringBuilder s=new StringBuilder();
        for(String line:result)if(line!=null && !line.isEmpty())s.append(line).append('\n');
        return s.toString().trim();
    }
    private static String dest(byte[] frame,int n,byte[] mac){
        if(frame==null || n<6)return "short";
        boolean multi=(frame[0]&1)!=0;
        boolean all=true;
        for(int i=0;i<6;i++)if(frame[i]!=(byte)0xff)all=false;
        if(all)return "broadcast";
        if(multi)return "multicast";
        for(int i=0;i<6;i++)if(frame[i]!=mac[i])return "foreign";
        return "own";
    }
    private static String name(int ping){return ping==0?"шлюза":ping==1?"1.1.1.1":"8.8.8.8";}
    private long elapsed(long started){return Math.max(0,(clock.getAsLong()-started)/1000000000L);}
    private static void note(String line){LinkHub.note(line);}
}
