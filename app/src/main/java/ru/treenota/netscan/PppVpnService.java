package ru.treenota.netscan;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.hardware.usb.*;
import android.net.*;
import android.os.*;
import java.io.*;
import java.net.*;

public final class PppVpnService extends VpnService {
    static final String STOP="ru.treenota.netscan.STOP";
    static final int NOTE=37;
    private ParcelFileDescriptor tun;
    private FileInputStream tunIn;
    private FileOutputStream tunOut;
    private Thread worker;
    private volatile boolean stopping,forwarding,internet,usbWatch,netWatch;
    private long rx,tx,startedAt,shownAt;
    private final Halt halt=new Halt();
    private final ServiceLife life=new ServiceLife();
    private int startId;
    private ConnectivityManager.NetworkCallback netCallback;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Runnable tick=new Runnable(){public void run(){
        CableRun run=LinkHub.run;
        LinkState now=LinkHub.snapshot();
        if(run!=null && (now.phase==LinkState.Phase.CONNECTED || now.phase==LinkState.Phase.WAIT_LINK
                || now.phase==LinkState.Phase.RECOVERING))
            LinkHub.set(connected(run,forwarding,internet,now.error));
        else refresh();
        ui.postDelayed(this,1000);
    }};
    private final BroadcastReceiver usbWatchReceiver=new BroadcastReceiver(){
        public void onReceive(Context context,Intent intent){
            if(!UsbManager.ACTION_USB_DEVICE_DETACHED.equals(intent.getAction()))return;
            LinkHub.note("VPNService · USB detach · "+(System.nanoTime()/1000000L)+" мс");
            haltNow("USB-адаптер недоступен");
        }
    };

    @Override public int onStartCommand(Intent intent,int flags,int startId){
        this.startId=startId;
        life.started(startId);
        if(intent!=null && STOP.equals(intent.getAction())){
            requestStop();
            return START_NOT_STICKY;
        }
        startNotice();
        watchUsb();
        watchNet();
        LinkHub.note("Служба запущена · "+SystemClock.elapsedRealtime()+" мс · startId "+startId);
        if(worker!=null && worker.isAlive()){
            if(life.stopping() || stopping)life.requestRestart();
            return START_NOT_STICKY;
        }
        beginWorker();
        return START_NOT_STICKY;
    }
    private void beginWorker(){
        stopping=false;LinkHub.stopRequested=false;LinkHub.haltIo=false;LinkHub.stallUsb=true;LinkHub.stopOnTxError=false;forwarding=false;internet=false;rx=tx=0;halt.reset();
        worker=new Thread(this::work,"netscan-link");
        worker.start();
        ui.post(tick);
    }
    @Override public void onRevoke(){
        internet=false;forwarding=false;
        LinkHub.set(state(LinkState.Phase.ERROR,"Системное разрешение VPN отозвано."));
        haltNow("Системное разрешение VPN отозвано");
        super.onRevoke();
    }
    @Override public void onDestroy(){
        if(!life.stopping())haltNow("служба остановлена");
        ui.removeCallbacks(tick);
        unwatchUsb();
        unwatchNet();
        LinkHub.note("Служба остановлена · "+SystemClock.elapsedRealtime()+" мс");
        super.onDestroy();
    }
    static void requestStop(Context context){
        Intent stop=new Intent(context,PppVpnService.class).setAction(STOP);
        context.startService(stop);
    }
    private void requestStop(){life.requestStop();haltNow("остановка");}
    private void haltNow(String reason){
        if(!halt.begin(reason))return;
        boolean emergency=reason!=null && (reason.contains("USB") || reason.contains("служб"));
        boolean dhcp=LinkHub.pendingMode==CableRun.Mode.CONNECT;
        stopping=true;life.requestStop();LinkHub.stopRequested=true;LinkHub.haltIo=!dhcp || emergency;LinkHub.nextSession();
        LinkHub.note((LinkHub.haltIo?"Аварийное":"Штатное")+" отключение начато · "+reason
            +" · поток "+Thread.currentThread().getName());
        CableRun run=LinkHub.run;
        if(run!=null)run.cancel();
        if(LinkHub.snapshot().active())LinkHub.set(state(LinkState.Phase.DISCONNECTING,LinkHub.snapshot().error));
        new Thread(()->{
            long begin=System.nanoTime();
            closeTun();
            LinkHub.note("TUN закрыт · "+((System.nanoTime()-begin)/1000000L)
                +" мс · рабочий поток "+(worker!=null && worker.isAlive()?"ещё работает":"завершён"));
        },"netscan-halt").start();
    }
    private void watchUsb(){
        if(usbWatch)return;
        IntentFilter filter=new IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(usbWatchReceiver,filter,RECEIVER_NOT_EXPORTED);
        else registerReceiver(usbWatchReceiver,filter);
        usbWatch=true;
    }
    private void watchNet(){
        if(netWatch)return;
        ConnectivityManager cm=getSystemService(ConnectivityManager.class);
        if(cm==null)return;
        try{
            netCallback=new ConnectivityManager.NetworkCallback(){
                public void onAvailable(Network network){
                    LinkHub.note("Сеть Android доступна · "+SystemClock.elapsedRealtime()+" мс");
                }
                public void onLost(Network network){
                    LinkHub.note("Сеть Android пропала · "+SystemClock.elapsedRealtime()+" мс");
                }
            };
            cm.registerDefaultNetworkCallback(netCallback);
            netWatch=true;
        }catch(RuntimeException ignored){}
    }
    private void unwatchNet(){
        if(!netWatch || netCallback==null)return;
        ConnectivityManager cm=getSystemService(ConnectivityManager.class);
        try{if(cm!=null)cm.unregisterNetworkCallback(netCallback);}catch(RuntimeException ignored){}
        netWatch=false;netCallback=null;
    }
    private void unwatchUsb(){
        if(!usbWatch)return;
        try{unregisterReceiver(usbWatchReceiver);}catch(RuntimeException ignored){}
        usbWatch=false;
    }
    private void work(){
        if(!UsbOwner.acquire("link")){fail("USB уже занят другой проверкой NetScan.");return;}
        UsbManager usb=getSystemService(UsbManager.class);
        UsbDevice device=find(usb,LinkHub.pendingDevice);
        startedAt=System.currentTimeMillis();
        LinkHub.set(state(LinkState.Phase.CONNECTING,""));
        if(device==null || usb==null || !usb.hasPermission(device)){fail("USB-адаптер недоступен.");return;}
        LinkHub.note("USB · устройств "+usb.getDeviceList().size()+" · соединение открывается");
        boolean asix=device.getVendorId()==0x0B95 && device.getProductId()==0x1790;
        boolean classic=DhcpInternet.classic(device.getVendorId(),device.getProductId(),LinkHub.pendingRevision);
        CableRun.Mode mode=LinkHub.pendingMode==null?CableRun.Mode.ONLINE:LinkHub.pendingMode;
        boolean classicPath=classic && (!LinkHub.systemEthernet || LinkHub.forceAutonomous);
        if((mode==CableRun.Mode.CONNECT || mode==CableRun.Mode.STATIC) && LinkHub.systemEthernet && !classicPath){
            fail("Штатный Ethernet не перехватывается.");
            return;
        }
        if(classic && mode!=CableRun.Mode.CONNECT && mode!=CableRun.Mode.STATIC){
            fail("Для AX88179 в этой сборке доступны DHCP и статический IP. PPPoE этим путём не запускается.");
            return;
        }
        RtlEcm ecm=!asix && !classic?RtlEcm.open(usb,device):null;
        StringBuilder asixLog=new StringBuilder();
        AsixClassic chip=classicPath?AsixClassic.open(usb,device,LinkHub.allowForce || LinkHub.forceAutonomous,asixLog):null;
        AsixPort port=asix && !classic?AsixPort.open(usb,device,LinkHub.allowForce,asixLog):null;
        if(ecm==null && port==null && chip==null){
            fail(classic?"Не удалось открыть AX88179.":asix?"Не удалось открыть AX88179B.":"Не удалось открыть Realtek ECM.");
            return;
        }
        try{
        CableRun run=new CableRun(mode,this::stage,LinkHub.pendingStatic,LinkHub.pendingService);
        run.login=LinkHub.pendingLogin;
        run.target=LinkHub.pendingTarget;
        boolean rtlInternet=ecm!=null && DhcpInternet.forward(device.getVendorId(),device.getProductId(),LinkHub.pendingInternet)
            && !LinkHub.systemEthernet;
        run.lan=(port!=null && mode==CableRun.Mode.CONNECT)
            || (mode==CableRun.Mode.CONNECT && (rtlInternet || chip!=null))
            || (mode==CableRun.Mode.STATIC && (ecm!=null || chip!=null));
        run.session=LinkHub.nextSession();
        run.marks=new LinkMarks(System.nanoTime());
        run.marks.mark("Начало подключения");
        LinkHub.note("Сессия "+run.session+" · "+mode);
        String link=chip!=null?chip.link:port!=null?port.link:ecm.link;
        byte[] mac=chip!=null?chip.mac:port!=null?port.mac:ecm.mac;
        run.link=link==null?"":link;
        run.phy=chip!=null?chip::liveLink:ecm!=null?ecm::readLink:port::liveLink;
        LinkHub.run=run;
        startPhy(run);
        try{
            if(RtlLink.DOWN.equals(link)){LinkHub.set(state(LinkState.Phase.ERROR,"Нет линка. Подключите кабель."));return;}
            if(ecm!=null)ecm.filter();
            EcmTrial.Input raw=chip!=null?chip.input():port!=null?port.input():ecm.input();
            boolean[] multicast={false};
            EcmTrial.Input source=(buffer,timeout)->{
                if(find(usb,LinkHub.pendingDevice)==null){
                    LinkHub.note("USB нет в списке Android во время чтения");
                    run.cancel();
                    return -1;
                }
                if(ecm!=null && run.iptvWantFilter!=multicast[0]){
                    if(run.iptvWantFilter)ecm.filterMulticast();
                    else ecm.filter();
                    multicast[0]=run.iptvWantFilter;
                }
                return raw.read(buffer,timeout);
            };
            LanMarker.Output sink=chip!=null?chip.output():port!=null?port.output():ecm.output();
            EcmTrial.Input test=mode==CableRun.Mode.ONLINE
                ?new PppoeDiscovery(source,sink,run,mac,System::nanoTime)
                :mode==CableRun.Mode.STATIC && LinkHub.pendingStatic!=null
                    ?(run.lan?LinkHub.pendingStatic.connect(source,sink,run,mac):LinkHub.pendingStatic.check(source,sink,run,mac))
                    :new Dhcp(source,sink,run,mac,System::nanoTime);
            if(mode==CableRun.Mode.ONLINE || ((mode==CableRun.Mode.CONNECT || mode==CableRun.Mode.STATIC) && run.lan && LinkHub.pendingInternet))
                run.onOnline=()->bringUp(run);
            String result=chip!=null?chip.run(test):port!=null?port.run(test):EcmTrial.run(ecm.port(),new StringBuilder(),test);
            if(run.marks!=null)LinkHub.note(run.marks.report());
            if(LinkClock.sameSession(run.session,LinkHub.generation)
                    && LinkHub.snapshot().phase!=LinkState.Phase.LINK_LOST)finish(result,run);
            else if(find(usb,LinkHub.pendingDevice)==null)
                LinkHub.note("USB-адаптер недоступен. Повторный вход сам не выполняется.");
            else LinkHub.note("Сессия остановлена. USB-адаптер остаётся в списке Android.");
        }catch(RuntimeException e){
            LinkHub.set(state(LinkState.Phase.ERROR,"Обмен по USB прерван."));
        }finally{
            long begin=System.nanoTime();
            stopPhy();
            closeTun();
            if(port!=null)port.close(run.lan);
            if(chip!=null)chip.close();
            if(ecm!=null)ecm.close();
            if(classicPath && LinkHub.systemEthernet)noteRestore();
            LinkHub.note("Остановка USB/VPN · "+((System.nanoTime()-begin)/1000000L)
                +" мс · аварийное="+(halt.started()?"да":"нет")
                +(halt.started()?" · "+halt.elapsedMs()+" мс":""));
            LinkHub.run=null;
            LinkHub.clearSecrets();
            LinkHub.pendingStatic=null;
            LinkHub.stopRequested=false;
            UsbOwner.release("link");
            LinkHub.note("Блокировка USB снята · владелец "+UsbOwner.holder());
            if(LinkHub.snapshot().phase==LinkState.Phase.ERROR || LinkHub.snapshot().phase==LinkState.Phase.LINK_LOST
                    || LinkHub.snapshot().phase==LinkState.Phase.DISCONNECTING){
                if(LinkHub.snapshot().phase==LinkState.Phase.DISCONNECTING)LinkHub.set(LinkState.idle());
                refresh();
            }
            else stopForeground(STOP_FOREGROUND_REMOVE);
            finishService();
        }
        }catch(RuntimeException e){
            LinkHub.set(state(LinkState.Phase.ERROR,"Обмен по USB прерван."));
            stopPhy();
            if(port!=null)port.close();
            if(chip!=null)chip.close();
            if(ecm!=null)ecm.close();
            UsbOwner.release("link");
            finishService();
        }
    }
    private void finishService(){
        if(life.takeRestart()){
            LinkHub.note("Служба перезапускается после остановки предыдущей сессии");
            beginWorker();
            return;
        }
        if(life.mayStop(startId))stopSelf(startId);
        else LinkHub.note("Поздняя остановка службы пропущена · startId "+startId);
    }
    private void bringUp(CableRun run){
        if(!LinkHub.pendingInternet){
            LinkHub.set(connected(run,false,false,""));
            return;
        }
        try{
            if(tun!=null)closeTun();
            Ipcp ip=new Ipcp();
            ip.local=parse(run.ipv4);
            ip.dns1=parse(run.dns.split(",")[0].trim());
            if(run.dns.contains(","))ip.dns2=parse(run.dns.split(",")[1].trim());
            boolean localOnly=run.mode==CableRun.Mode.STATIC && (run.gateway==null || run.gateway.isEmpty());
            RoutePlan plan=run.lan?RoutePlan.ipv4(run.ipv4,cidr(run.mask),run.mru,ip.dns1.length==0?run.dns:Ipcp.ip(ip.dns1),Ipcp.ip(ip.dns2),localOnly)
                :RoutePlan.from(ip,run.mru);
            Builder builder=new Builder().setSession("NetScan").setMtu(plan.mtu)
                .addAddress(plan.address,plan.prefix).setBlocking(false);
            if(localOnly)builder.addRoute(RoutePlan.network(plan.address,plan.prefix),plan.prefix);
            else builder.addRoute("0.0.0.0",0).addRoute("::",0);
            if(Ipcp.valid(parse(plan.dns1)))builder.addDnsServer(plan.dns1);
            if(Ipcp.valid(parse(plan.dns2)))builder.addDnsServer(plan.dns2);
            tun=builder.establish();
            if(run.marks!=null)run.marks.mark("TUN");
            if(tun==null){
                LinkHub.set(connected(run,false,false,"Не удалось включить интернет Android. Возможно, уже работает другой VPN."));
                return;
            }
            tunIn=new FileInputStream(tun.getFileDescriptor());
            tunOut=new FileOutputStream(tun.getFileDescriptor());
            run.tunnel=new CableRun.Tunnel(){
                public boolean ready(){return tun!=null && !stopping;}
                public int read(byte[] packet){
                    try{
                        int n=tunIn.read(packet);
                        if(n>0){
                            tx+=n;
                            long now=System.currentTimeMillis();
                            if(now-shownAt>=1000){shownAt=now;LinkHub.set(connected(run,true,internet,""));}
                        }
                        return n;
                    }catch(IOException e){return -1;}
                }
                public void write(byte[] packet,int n){
                    try{tunOut.write(packet,0,n);rx+=n;}catch(IOException ignored){}
                }
            };
            forwarding=true;
            if(run.marks!=null)run.marks.mark("VPN");
            LinkHub.set(connected(run,true,false,""));
            new Thread(()->confirm(run),"netscan-inet").start();
        }catch(Exception e){
            closeTun();
            LinkHub.set(connected(run,false,false,"Не удалось включить интернет Android."));
        }
    }
    private void confirm(CableRun run){
        boolean localOnly=run.mode==CableRun.Mode.STATIC && (run.gateway==null || run.gateway.isEmpty());
        if(localOnly){
            internet=false;
            if(!stopping)LinkHub.set(connected(run,forwarding,false,"Интернет не проверялся. Шлюз не задан."));
            LinkHub.note("Статический IP · локальная подсеть · интернет не проверялся");
            return;
        }
        boolean ok=false;
        ConnectivityManager cm=getSystemService(ConnectivityManager.class);
        if(cm!=null){
            for(int i=0;i<8 && !stopping && !ok;i++){
                for(Network network:cm.getAllNetworks()){
                    NetworkCapabilities caps=cm.getNetworkCapabilities(network);
                    if(caps==null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))continue;
                    try(Socket socket=network.getSocketFactory().createSocket()){
                        socket.connect(new InetSocketAddress("1.1.1.1",443),4000);
                        ok=true;break;
                    }catch(IOException ignored){}
                }
                if(!ok)try{Thread.sleep(500);}catch(InterruptedException ignored){break;}
            }
        }
        boolean dns=!run.lan || DhcpInternet.dnsReady(run.dns);
        internet=ok && forwarding && !stopping && dns;
        if(internet && run.marks!=null)run.marks.mark("Интернет подтверждён");
        String note=internet?"":!dns?"DNS не получен. Интернет не подтверждён.":"Доступ во внешний интернет не подтверждён.";
        if(run.lan)LinkHub.note(DhcpInternet.status(run.ipv4!=null && !run.ipv4.isEmpty(),forwarding,internet,dns));
        if(!stopping)LinkHub.set(connected(run,forwarding,internet,note));
    }
    private void stage(String text){
        CableRun run=LinkHub.run;
        if(run==null || stopping)return;
        if(run.mode!=CableRun.Mode.ONLINE && text!=null && (text.contains("адрес получен") || text.contains("Сеанс NetScan"))){
            LinkState now=LinkHub.snapshot();
            if(now.phase!=LinkState.Phase.CONNECTED || !now.androidPath)
                LinkHub.set(connected(run,false,false,""));
        }
        else if(LinkHub.snapshot().phase==LinkState.Phase.CONNECTING)
            LinkHub.set(state(LinkState.Phase.CONNECTING,""));
        refresh();
    }
    private void finish(String result,CableRun run){
        closeTun();
        boolean lost=result!=null && (result.contains("USB") || result.contains("адаптер"));
        String reason=plain(result);
        LinkHub.note("Сессия завершена · "+(reason.isEmpty()?"без текста":reason));
        if(stopping)LinkHub.set(state(LinkState.Phase.ERROR,reason.isEmpty()?"Подключение остановлено.":reason));
        else if(lost)LinkHub.set(state(LinkState.Phase.LINK_LOST,"USB-адаптер недоступен. Повторный вход сам не выполняется."));
        else LinkHub.set(state(LinkState.Phase.ERROR,reason.isEmpty()?"Сессия завершена.":reason));
    }
    private void noteRestore(){
        boolean back=false;
        ConnectivityManager cm=getSystemService(ConnectivityManager.class);
        for(int i=0;i<6 && !back;i++){
            if(cm!=null){
                for(Network network:cm.getAllNetworks()){
                    NetworkCapabilities caps=cm.getNetworkCapabilities(network);
                    if(caps!=null && caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                            && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN))back=true;
                }
            }
            if(!back)try{Thread.sleep(500);}catch(InterruptedException e){Thread.currentThread().interrupt();break;}
        }
        LinkHub.note(back?"Штатный Ethernet снова виден Android.":EthernetChoice.restoreText());
    }
    private void fail(String error){
        LinkHub.note("Ошибка запуска · "+error);
        LinkHub.set(state(LinkState.Phase.ERROR,error));
        LinkHub.clearSecrets();
        UsbOwner.release("link");
        stopForeground(STOP_FOREGROUND_REMOVE);
        finishService();
    }
    private LinkState connected(CableRun run,boolean path,boolean inet,String error){
        String ip=run.ipv4;
        if((ip==null || ip.isEmpty()) && run.profile!=null)ip=run.profile.encoded.split(";",-1)[0];
        if((ip==null || ip.isEmpty()) && run.lastStage!=null){
            int at=run.lastStage.indexOf("IP ");
            if(at>=0){
                String rest=run.lastStage.substring(at+3).trim();
                int end=rest.indexOf('\n');
                ip=end<0?rest:rest.substring(0,end);
            }
        }
        String extra=run.mask==null||run.mask.isEmpty()?"":"Маска "+run.mask+"\nШлюз "+run.gateway+"\nDNS "+run.dns+"\nСервер "+run.server
            +(run.leaseSec>0?"\nАренда "+run.leaseSec+" с":"");
        LinkState.Phase phase=run.waitLink?LinkState.Phase.WAIT_LINK
            :run.recovering?LinkState.Phase.RECOVERING:LinkState.Phase.CONNECTED;
        boolean ready=path && !run.waitLink && !run.recovering;
        return new LinkState(phase,kind(),LinkHub.pendingProfile,extra,
            ip==null?"":ip,run.dns,run.link,error,run.mru,startedAt,rx,tx,
            LinkSight.physicalUp(run.link),ip!=null && !ip.isEmpty(),
            run.mode==CableRun.Mode.ONLINE || (run.lan && path),ready,inet && ready);
    }
    private LinkState state(LinkState.Phase phase,String error){
        LinkState old=LinkHub.snapshot();
        CableRun run=LinkHub.run;
        String link=run!=null && run.link!=null && !run.link.isEmpty()?run.link:old.link;
        return new LinkState(phase,kind(),LinkHub.pendingProfile,old.operator,old.ipv4,old.dns,link,
            error,old.mtu,startedAt,rx,tx,LinkSight.physicalUp(link),old.params,old.session,false,false);
    }
    private Thread phyThread;
    private void startPhy(CableRun run){
        stopPhy();
        phyThread=new Thread(()->{
            PhyWatch watch=new PhyWatch(run.phy);
            while(!stopping && !run.cancelled() && LinkHub.run==run){
                String before=run.link;
                watch.poll(run,System.nanoTime());
                if(run.link!=null && !run.link.equals(before)){
                    LinkState now=LinkHub.snapshot();
                    if(now.phase==LinkState.Phase.CONNECTED || now.phase==LinkState.Phase.WAIT_LINK
                            || now.phase==LinkState.Phase.RECOVERING)
                        LinkHub.set(connected(run,now.androidPath || forwarding,internet,""));
                    else refresh();
                }
                try{Thread.sleep(1000);}catch(InterruptedException e){return;}
            }
        },"netscan-phy");
        phyThread.start();
    }
    private void stopPhy(){
        Thread thread=phyThread;
        phyThread=null;
        if(thread!=null)thread.interrupt();
    }
    private LinkState.Kind kind(){
        if(LinkHub.pendingMode==CableRun.Mode.CONNECT)return LinkState.Kind.DHCP;
        if(LinkHub.pendingMode==CableRun.Mode.STATIC)return LinkState.Kind.STATIC;
        return LinkState.Kind.PPPOE;
    }
    private void startNotice(){
        NotificationManager nm=getSystemService(NotificationManager.class);
        if(nm!=null && Build.VERSION.SDK_INT>=26){
            nm.createNotificationChannel(new NotificationChannel("netscan-link","Подключение NetScan",NotificationManager.IMPORTANCE_LOW));
        }
        Notification note=build(LinkHub.snapshot());
        if(Build.VERSION.SDK_INT>=29){
            startForeground(NOTE,note,ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                |ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED);
        }else startForeground(NOTE,note);
    }
    private void refresh(){
        if(stopping && !LinkHub.snapshot().active())return;
        NotificationManager nm=getSystemService(NotificationManager.class);
        if(nm!=null)nm.notify(NOTE,build(LinkHub.snapshot()));
    }
    private Notification build(LinkState state){
        Intent open=new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent tap=PendingIntent.getActivity(this,1,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop=PendingIntent.getService(this,2,new Intent(this,PppVpnService.class).setAction(STOP),
            PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,"netscan-link"):new Notification.Builder(this);
        return b.setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle(NotifyText.title(state))
            .setContentText(NotifyText.body(state,System.currentTimeMillis()).replace('\n',' '))
            .setStyle(new Notification.BigTextStyle().bigText(NotifyText.body(state,System.currentTimeMillis())))
            .setContentIntent(tap).setOngoing(NotifyText.persistent(state))
            .setOnlyAlertOnce(true)
            .addAction(0,NotifyText.OPEN,tap)
            .addAction(0,NotifyText.STOP,stop)
            .build();
    }
    private void closeTun(){
        forwarding=false;internet=false;
        try{if(tunIn!=null)tunIn.close();}catch(IOException ignored){}
        try{if(tunOut!=null)tunOut.close();}catch(IOException ignored){}
        try{if(tun!=null)tun.close();}catch(IOException ignored){}
        tun=null;tunIn=null;tunOut=null;
        CableRun run=LinkHub.run;
        if(run!=null)run.tunnel=null;
    }
    private static UsbDevice find(UsbManager usb,String name){
        if(usb==null || name==null)return null;
        for(UsbDevice device:usb.getDeviceList().values())if(name.equals(device.getDeviceName()))return device;
        return null;
    }
    private static int cidr(String mask){
        return LanPath.prefix(LanPath.parse(mask));
    }
    private static byte[] parse(String ip){
        byte[] out=new byte[4];
        if(ip==null)return out;
        String[] p=ip.trim().split("\\.");
        if(p.length!=4)return out;
        try{for(int i=0;i<4;i++)out[i]=(byte)Integer.parseInt(p[i]);}catch(NumberFormatException e){return new byte[4];}
        return out;
    }
    private static String plain(String text){
        if(text==null)return "";
        int cut=text.indexOf('\n');
        return cut<0?text:text.substring(0,cut);
    }
}
