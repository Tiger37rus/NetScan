package ru.treenota.netscan;

import android.hardware.usb.*;
import java.util.List;

/** AX88179B only. bcdDevice 0100 and chip version other than 6 are refused. */
final class AsixPort implements AutoCloseable {
    enum Step { STATE, CLAIM, RECOVER, FRAMES, WATCH, FULL }
    private static final int MAC=0x01, PHY=0x02, NODE=0x10, STATUS=0x05, LINK=0x02;
    private static final int RX=0x0b, MEDIUM=0x22, BULK=0x2e, MONITOR=0x24, PATH=0xb7;
    private static final int RX_START=0x0080|0x0100|0x0020|0x0002|0x0008;
    final UsbDeviceConnection connection;
    final UsbDevice device;
    final UsbInterface iface;
    final UsbEndpoint input,output;
    final byte[] mac;
    final String link;
    final boolean forced,owned;
    final StringBuilder diag;
    final Step step;
    private final byte[] pending=new byte[48*1024];
    private List<byte[]> frames=java.util.List.of();
    private int frameAt;
    private int rxFrames,txFrames,rxSilent,rxZero,rxOk,rxBytes,rxErrors,txErrors,rxNotes;
    private int rxArp,rxIpv4,rxIpv6,rxDhcp,rxOther,rxPppoeD,rxPppoeS;
    private int rxBroadcast,rxOwn,rxForeign;
    private long lastRxAt,lastTxAt;
    private int silentStreak;
    private boolean stallNoted,rxRearmed,txFrozen;
    private int firstTxRc=Integer.MIN_VALUE,firstTxMs=-1,firstTxUsb,firstTxFrame;
    private int savedRx=-1,savedMedium=-1,savedPath=-1;
    private boolean firstTx=true;
    private AsixRxQueue queue;
    private AsixDuplex duplex;
    private boolean rxModeNoted;
    private long lastUsbAt;
    private final long started;
    static String rxModeText(boolean async){return async?"Асинхронный (UsbRequest)":"Синхронный (BulkTransfer)";}
    static String xferModeText(){return AsixXferMode.text(LinkHub.xferMode);}
    AsixPort(UsbDeviceConnection connection,UsbDevice device,UsbInterface iface,UsbEndpoint input,UsbEndpoint output,
              byte[] mac,String link,boolean forced,boolean owned,StringBuilder diag,Step step,long started){
        this.connection=connection;this.device=device;this.iface=iface;this.input=input;this.output=output;
        this.mac=mac;this.link=link;this.forced=forced;this.owned=owned;
        this.diag=diag==null?new StringBuilder():diag;
        this.step=step;this.started=started;
    }
    static boolean revision(String rev){return "0200".equals(rev);}
    static AsixPort open(UsbManager usb,UsbDevice device,boolean allowForce){
        return open(usb,device,allowForce,new StringBuilder());
    }
    static AsixPort open(UsbManager usb,UsbDevice device,boolean allowForce,StringBuilder log){
        if(usb==null || device==null)return null;
        UsbDeviceConnection c=usb.openDevice(device);
        if(c==null)return null;
        AsixPort port=attach(c,device,allowForce,true,log);
        if(port==null)c.close();
        return port;
    }
    static AsixPort attach(UsbDeviceConnection c,UsbDevice device,boolean allowForce,boolean owned){
        return attach(c,device,allowForce,owned,new StringBuilder());
    }
    static AsixPort attach(UsbDeviceConnection c,UsbDevice device,boolean allowForce,boolean owned,StringBuilder log){
        return attach(c,device,allowForce,owned,log,Step.FULL);
    }
    static String diagnose(UsbDeviceConnection c,UsbDevice device,boolean allowForce,Step step,StringBuilder log){
        if(step==Step.STATE)return readState(c,device,log);
        if(step!=Step.CLAIM && step!=Step.RECOVER)return "Неизвестный диагностический шаг.";
        AsixPort port=attach(c,device,allowForce,false,log,step);
        if(port==null)return allowForce
            ?"Не удалось открыть AX88179B даже с экспериментальным захватом."
            :"Обычный захват USB отклонён. Включите экспериментальный захват и повторите.";
        try{
            if(step==Step.CLAIM){
                for(int i=0;i<4;i++){
                    notePhy(c,log,"PHY наблюдение после захвата",port.started);
                    if(!pause(250))break;
                }
                return "Захват выполнен без записи регистров. "+port.link;
            }
            return port.link.contains("Мбит/с")
                ?"Линк после восстановления · "+port.link
                :"Линк после восстановления не появился · "+port.link;
        }finally{
            port.close();
            log.append("Интерфейс USB освобождён\n");
        }
    }
    static String readState(UsbDeviceConnection c,UsbDevice device,StringBuilder log){
        long started=System.nanoTime();
        byte[] raw=c.getRawDescriptors();
        String rev=Probe.revision(raw,device.getVendorId(),device.getProductId());
        mark(log,started,"Модель · "+AsixGuard.model(rev)+" · bcdDevice 0x"+rev);
        notePhy(c,log,"PHY без захвата",started);
        noteRegs(c,log,"Регистры без захвата",started);
        keepUsb(c,log,started);
        byte[] mac=readMac(c);
        if(mac!=null)mark(log,started,"MAC адаптера прочитан");
        return "Состояние прочитано без захвата интерфейса.";
    }
    static AsixPort attach(UsbDeviceConnection c,UsbDevice device,boolean allowForce,boolean owned,StringBuilder log,Step step){
        if(log==null)log=new StringBuilder();
        long started=System.nanoTime();
        if(c==null || device==null || device.getVendorId()!=0x0B95 || device.getProductId()!=0x1790)return null;
        UsbInterface iface=null;
        boolean claimed=false;
        try{
            byte[] raw=c.getRawDescriptors();
            String rev=Probe.revision(raw,device.getVendorId(),device.getProductId());
            mark(log,started,"Модель · "+AsixGuard.model(rev)+" · bcdDevice 0x"+rev);
            if(!revision(rev) || query(c,0x80,8,0)!=1)return null;
            notePhy(c,log,"PHY до захвата",started);
            noteRegs(c,log,"Регистры до захвата",started);
            keepUsb(c,log,started);
            UsbEndpoint in=null,out=null;
            for(int k=0;k<device.getConfigurationCount();k++){
                UsbConfiguration cfg=device.getConfiguration(k);
                if(cfg.getId()!=1)continue;
                for(int j=0;j<cfg.getInterfaceCount();j++){
                    UsbInterface candidate=cfg.getInterface(j);
                    if(candidate.getId()!=0 || candidate.getInterfaceClass()!=0xff)continue;
                    iface=candidate;
                    for(int e=0;e<candidate.getEndpointCount();e++){
                        UsbEndpoint ep=candidate.getEndpoint(e);
                        if(ep.getType()!=UsbConstants.USB_ENDPOINT_XFER_BULK)continue;
                        if(ep.getAddress()==0x82)in=ep;
                        if(ep.getAddress()==0x03)out=ep;
                    }
                }
            }
            if(iface==null || in==null || out==null)return null;
            boolean forced=false;
            if(!c.claimInterface(iface,false)){
                if(!allowForce || !c.claimInterface(iface,true))return null;
                forced=true;
            }
            claimed=true;
            mark(log,started,forced?"Экспериментальный захват USB":"Захват USB без force");
            String afterClaim=notePhy(c,log,"PHY сразу после захвата",started);
            noteRegs(c,log,"Регистры сразу после захвата",started);
            int chip=read8(c,STATUS);
            mark(log,started,"Версия чипа · "+(chip<0?"чтение не удалось":Probe.hex(AsixFrame.chip(chip),1)));
            if(AsixFrame.chip(chip)!=6){
                c.releaseInterface(iface);
                return null;
            }
            if(step==Step.CLAIM){
                byte[] mac=readMac(c);
                return new AsixPort(c,device,iface,in,out,mac==null?new byte[6]:mac,afterClaim,forced,owned,log,step,started);
            }
            if(!afterClaim.contains("Мбит/с") && !recover(c,log,started))
                mark(log,started,"Восстановление линка не подтверждено.");
            keepUsb(c,log,started);
            String link=notePhy(c,log,"PHY после восстановления",started);
            if(step==Step.RECOVER){
                byte[] mac=readMac(c);
                return new AsixPort(c,device,iface,in,out,mac==null?new byte[6]:mac,link,forced,owned,log,step,started);
            }
            if(!AsixGuard.networkAllowed(link)){
                if(step!=Step.WATCH){
                    mark(log,started,"Сетевой обмен не запускался: физический линк не восстановлен.");
                    restore(c,log,started,-1,-1,-1);
                    c.releaseInterface(iface);
                    return null;
                }
                mark(log,started,"Линка нет. Наблюдение USB продолжается без DHCP и PPPoE.");
                byte[] idleMac=readMac(c);
                return new AsixPort(c,device,iface,in,out,idleMac==null?new byte[6]:idleMac,link,forced,owned,log,step,started);
            }
            if(!startMac(c,log,started)){
                restore(c,log,started,-1,-1,-1);
                c.releaseInterface(iface);
                return null;
            }
            byte[] mac=readMac(c);
            mark(log,started,"Чтение MAC · "+(mac==null?"не удалось":"OK"));
            if(mac==null){
                restore(c,log,started,-1,-1,-1);
                c.releaseInterface(iface);
                return null;
            }
            int savedRx=read16(c,RX),savedMedium=read16(c,MEDIUM),savedPath=read8(c,PATH);
            if(!configure(c,link,log,started)){
                restore(c,log,started,savedRx,savedMedium,savedPath);
                c.releaseInterface(iface);
                return null;
            }
            notePhy(c,log,"PHY после настройки приёма",started);
            AsixPort port=new AsixPort(c,device,iface,in,out,mac,link,forced,owned,log,step,started);
            port.savedRx=savedRx;port.savedMedium=savedMedium;port.savedPath=savedPath;
            return port;
        }catch(RuntimeException e){
            mark(log,started,"Ошибка USB · "+e.getClass().getSimpleName());
            if(claimed && iface!=null)try{c.releaseInterface(iface);}catch(RuntimeException ignored){}
            return null;
        }
    }
    static boolean recover(UsbDeviceConnection c,StringBuilder log,long started){
        long begin=System.nanoTime();
        int power=readPower(c);
        mark(log,started,"PHY power · "+power);
        if(AsixPhy.needsPower(power) || power<0){
            byte[] on={0x02};
            int n=c.controlTransfer(0x40,0x31,0,0,on,1,800);
            mark(log,started,"PHY power on · rc="+n);
            if(n!=1 || !pause(250))return false;
        }else mark(log,started,"PHY уже включён. Повторное выключение не выполняется.");
        notePhy(c,log,"PHY после включения питания",started);
        int bmcr=readPhy(c,AsixPhy.BMCR);
        int bmsr=readPhy(c,AsixPhy.BMSR);
        mark(log,started,"BMCR · "+bmcr+" · BMSR · "+bmsr);
        if(bmcr<0)return false;
        if(!writePhy(c,AsixPhy.BMCR,AsixPhy.restartAutoneg(bmcr),log,started))return false;
        keepUsb(c,log,started);
        for(int i=0;i<12;i++){
            bmsr=readPhy(c,AsixPhy.BMSR);
            String state=notePhy(c,log,"PHY ожидание автосогласования",started);
            mark(log,started,"BMSR · "+bmsr);
            if(AsixPhy.linked(bmsr) || state.contains("Мбит/с")){
                mark(log,started,"Автосогласование · "+((System.nanoTime()-begin)/1000000L)+" мс");
                return true;
            }
            if(!pause(500))return false;
        }
        mark(log,started,"Автосогласование не завершилось за ограниченное ожидание.");
        return false;
    }
    private static boolean startMac(UsbDeviceConnection c,StringBuilder log,long started){
        return write8(c,0xb9,0x02,log,started) && write16(c,RX,0,log,started)
            && write8(c,0x54,0x04,log,started) && write8(c,0x55,0x10,log,started)
            && write8(c,0x41,0xff,log,started) && write8(c,0x43,0,log,started) && write8(c,0x46,0,log,started)
            && write8(c,0x9e,0,log,started) && write8(c,0xb1,0,log,started) && write8(c,0xcc,0,log,started);
    }
    private static boolean configure(UsbDeviceConnection c,String link,StringBuilder log,long started){
        int usb=read8(c,LINK);
        mark(log,started,"USB link status · "+usb);
        int index=0;
        boolean giga=link.startsWith("1000");
        boolean full=link.contains("Full");
        if(giga)index=(usb&0x04)!=0?0:1;
        else if(link.startsWith("100")){
            index=(usb&0x04)!=0?2:4;
            if(!full)index++;
        }else index=6;
        byte[][] table={
            {5,0x7b,0,0x17,0x0f},{5,(byte)0xc0,0x02,0x06,0x0f},
            {7,(byte)0xf0,0,0x0c,0x0f},{6,0,0,0x06,0x0f},
            {5,(byte)0xc0,0x04,0x06,0x0f},{7,(byte)0xc0,0x04,0x06,0x0f},
            {7,0,0,0x03,0x3f}
        };
        int medium=0x100|0x20|0x10|(full?0x02:0)|(giga?0x01:0);
        boolean ok=write(c,BULK,table[index],log,started) && write16(c,MEDIUM,medium,log,started)
            && write16(c,RX,RX_START,log,started) && write8(c,MONITOR,0x04,log,started) && write8(c,PATH,0x03,log,started);
        mark(log,started,"RX_CTL · "+read16(c,RX)+" · PATH · "+read8(c,PATH)+" · TX_HDR · "+read8(c,0xcc));
        return ok;
    }
    static String readLink(UsbDeviceConnection c){
        return notePhy(c,new StringBuilder(),"PHY",System.nanoTime());
    }
    String liveLink(){return readLink(connection);}
    static String notePhy(UsbDeviceConnection c,StringBuilder log,String stage){
        return notePhy(c,log,stage,System.nanoTime());
    }
    static String notePhy(UsbDeviceConnection c,StringBuilder log,String stage,long started){
        byte[] raw=new byte[2];
        int n;
        try{n=c.controlTransfer(0xc0,PHY,3,AsixPhy.PHYSR,raw,2,800);}
        catch(RuntimeException e){n=-1;}
        int v=n==2?(raw[0]&255)|((raw[1]&255)<<8):0;
        String state=AsixGuard.phyStatus(n,v);
        mark(log,started,stage+" · bytes="+n+(n==2?" · "+Probe.hex(v,4):"")+" · "+state);
        return state;
    }
    static void noteRegs(UsbDeviceConnection c,StringBuilder log,String stage,long started){
        mark(log,started,stage+" · power="+readPower(c)+" · BMCR="+readPhy(c,AsixPhy.BMCR)
            +" · BMSR="+readPhy(c,AsixPhy.BMSR)+" · chip="+read8(c,STATUS)
            +" · AUTODETACH="+readAutodetach(c));
    }
    static void keepUsb(UsbDeviceConnection c,StringBuilder log,long started){
        int rc;
        try{rc=c.controlTransfer(0x40,AsixDetach.CMD,AsixDetach.value(false),0,null,0,800);}
        catch(RuntimeException e){rc=-1;}
        mark(log,started,"AUTODETACH выкл · "+AsixDetach.writeText(rc)
            +" · "+AsixDetach.readText(readAutodetachRc(c),readAutodetach(c)));
    }
    static int readAutodetachRc(UsbDeviceConnection c){
        byte[] raw=new byte[2];
        try{return c.controlTransfer(0xc0,AsixDetach.CMD,0,0,raw,2,800);}
        catch(RuntimeException e){return -1;}
    }
    static String macText(byte[] mac){
        if(mac==null || mac.length!=6)return "";
        StringBuilder s=new StringBuilder();
        for(int i=0;i<6;i++){
            if(i>0)s.append(':');
            s.append(Probe.hex(mac[i]&255,2));
        }
        return s.toString();
    }
    static byte[] readMac(UsbDeviceConnection c){
        byte[] mac=new byte[6];
        return c.controlTransfer(0xc0,MAC,NODE,6,mac,6,800)==6 && EcmAddress.unicast(mac)?mac:null;
    }
    static int readAutodetach(UsbDeviceConnection c){
        byte[] raw=new byte[2];
        try{
            int n=c.controlTransfer(0xc0,AsixDetach.CMD,0,0,raw,2,800);
            if(n==2)return (raw[0]&255)|((raw[1]&255)<<8);
            if(n==1)return raw[0]&255;
            n=c.controlTransfer(0xc0,AsixDetach.CMD,0,0,raw,1,800);
            if(n==1)return raw[0]&255;
            return -1;
        }catch(RuntimeException e){return -1;}
    }
    private static int readPower(UsbDeviceConnection c){
        byte[] raw=new byte[1];
        return c.controlTransfer(0xc0,0x31,0,0,raw,1,800)==1?raw[0]&255:-1;
    }
    private static int readPhy(UsbDeviceConnection c,int reg){
        byte[] raw=new byte[2];
        int n=c.controlTransfer(0xc0,PHY,3,reg,raw,2,800);
        if(n!=2)return -1;
        int v=(raw[0]&255)|((raw[1]&255)<<8);
        return v==65535?-2:v;
    }
    private static boolean writePhy(UsbDeviceConnection c,int reg,int value,StringBuilder log,long started){
        byte[] raw={(byte)value,(byte)(value>>>8)};
        int n=c.controlTransfer(0x40,PHY,3,reg,raw,2,800);
        mark(log,started,"Запись PHY 0x"+Probe.hex(reg,2)+" · rc="+n);
        return n==2;
    }
    private static int read8(UsbDeviceConnection c,int reg){
        byte[] raw=new byte[1];
        return c.controlTransfer(0xc0,MAC,reg,1,raw,1,800)==1?raw[0]&255:-1;
    }
    private static int read16(UsbDeviceConnection c,int reg){
        byte[] raw=new byte[2];
        return c.controlTransfer(0xc0,MAC,reg,2,raw,2,800)==2?(raw[0]&255)|((raw[1]&255)<<8):-1;
    }
    private static boolean write8(UsbDeviceConnection c,int reg,int value,StringBuilder log,long started){
        return write(c,reg,new byte[]{(byte)value},log,started);
    }
    private static boolean write16(UsbDeviceConnection c,int reg,int value,StringBuilder log,long started){
        return write(c,reg,new byte[]{(byte)value,(byte)(value>>>8)},log,started);
    }
    private static boolean write(UsbDeviceConnection c,int reg,byte[] data,StringBuilder log,long started){
        int n=c.controlTransfer(0x40,MAC,reg,data.length,data,data.length,800);
        if(log!=null)mark(log,started,"Запись MAC 0x"+Probe.hex(reg,2)+" · rc="+n);
        return n==data.length;
    }
    private static int query(UsbDeviceConnection c,int type,int request,int index){
        byte[] value=new byte[1];
        return c.controlTransfer(type,request,0,index,value,1,1200)==1?value[0]&255:-1;
    }
    private static boolean pause(int ms){
        try{Thread.sleep(ms);return true;}
        catch(InterruptedException e){Thread.currentThread().interrupt();return false;}
    }
    private static void mark(StringBuilder log,long started,String text){
        if(log==null)return;
        long at=(System.nanoTime()-started)/1000000L;
        log.append("+").append(at).append(" мс · ").append(text).append("\n");
        LinkHub.note("драйвер +"+at+" мс · "+text);
    }
    private static void restore(UsbDeviceConnection c,StringBuilder log,long started,int rx,int medium,int path){
        if(!write16(c,RX,0,log,started))return;
        if(medium>=0 && !write16(c,MEDIUM,medium,log,started))return;
        if(path>=0 && !write8(c,PATH,path,log,started))return;
        byte[] on={0x02};
        int n=c.controlTransfer(0x40,0x31,0,0,on,1,800);
        mark(log,started,"PHY оставлен включённым · rc="+n);
        notePhy(c,log,"PHY после восстановления",started);
    }
    EcmTrial.Input input(){
        return (buffer,timeout)->{
            noteRxMode();
            while(frameAt>=frames.size()){
                if(LinkHub.haltIo)return -1;
                int n=AsixXferMode.usbTx(LinkHub.xferMode)?readDuplex(timeout)
                    :LinkHub.asyncRx?readAsync(timeout):readSync(timeout);
                if(n<0){rxSilent++;silentStreak++;if(LinkHub.stallUsb)noteStall();return n;}
                if(n==0){rxZero++;return 0;}
                silentStreak=0;
                rxOk++;
                lastUsbAt=System.nanoTime();
                rxBytes+=n;
                AsixFrame.Rx decoded=AsixFrame.decode(pending,n);
                frames=decoded.frames;
                frameAt=0;
                if(!decoded.ok() || frames.isEmpty()){
                    rxErrors++;
                    noteRx(decoded);
                    return 0;
                }
                noteRx(decoded);
            }
            byte[] frame=frames.get(frameAt++);
            countKind(frame);
            int n=Math.min(frame.length,buffer.length);
            System.arraycopy(frame,0,buffer,0,n);
            rxFrames++;
            return n;
        };
    }
    private void noteRxMode(){
        if(rxModeNoted)return;
        rxModeNoted=true;
        mark(diag,started,"Режим обмена · "+xferModeText());
    }
    private int readSync(int timeout){
        try{return connection.bulkTransfer(input,pending,pending.length,timeout);}
        catch(RuntimeException e){return -1;}
    }
    private void openDuplex(){
        if(duplex!=null)return;
        int slots=AsixXferMode.rxSlots(LinkHub.xferMode,LinkHub.rxSlots);
        duplex=new AsixDuplex(new AsixDuplexPipe(connection,input,output,pending.length,slots),
            slots,AsixXferMode.sequential(LinkHub.xferMode));
        LinkHub.pulse=pulse();
    }
    private int readDuplex(int timeout){
        try{
            openDuplex();
            AsixDuplex.Packet packet=duplex.take(timeout);
            if(packet.status<0)return -1;
            int n=Math.min(packet.bytes,pending.length);
            if(n>0 && packet.data!=null)System.arraycopy(packet.data,0,pending,0,n);
            return n;
        }catch(RuntimeException e){return -1;}
    }
    private int readAsync(int timeout){
        try{
            if(queue==null){
                int slots=AsixRxDepth.clamp(LinkHub.rxSlots);
                queue=new AsixRxQueue(depth->new AsixUsbPipe(connection,input,pending.length,depth),slots);
                LinkHub.pulse=pulse();
            }
            AsixAsyncRx rx=queue.rx();
            if(rx==null)return -1;
            AsixAsyncRx.Packet packet=rx.take(timeout);
            if(packet.status<0)return -1;
            int n=Math.min(packet.bytes,pending.length);
            if(n>0 && packet.data!=null)System.arraycopy(packet.data,0,pending,0,n);
            return n;
        }catch(RuntimeException e){return -1;}
    }
    UsbPulse pulse(){
        return new UsbPulse(){
            public int frames(){return rxFrames;}
            public int usbDone(){
                if(duplex!=null)return duplex.rxCompleted;
                AsixAsyncRx rx=queue==null?null:queue.rx();return rx==null?0:rx.completed;
            }
            public int active(){
                if(duplex!=null)return duplex.activeRx();
                AsixAsyncRx rx=queue==null?null:queue.rx();return rx==null?0:rx.active();
            }
            public int queueErrors(){
                if(duplex!=null)return duplex.queueErrors;
                AsixAsyncRx rx=queue==null?null:queue.rx();return rx==null?0:rx.queueErrors;
            }
            public int timeouts(){
                if(duplex!=null)return duplex.waitTimeouts;
                AsixAsyncRx rx=queue==null?null:queue.rx();return rx==null?0:rx.waitTimeouts;
            }
            public int waitCalls(){
                if(duplex!=null)return duplex.waitCalls;
                AsixAsyncRx rx=queue==null?null:queue.rx();return rx==null?0:rx.waitCalls;
            }
            public long waitMs(){
                if(duplex!=null)return duplex.waitMs;
                AsixAsyncRx rx=queue==null?null:queue.rx();return rx==null?0:rx.waitMs;
            }
            public int earlyTimeouts(){
                if(duplex!=null)return duplex.earlyTimeouts;
                AsixAsyncRx rx=queue==null?null:queue.rx();return rx==null?0:rx.earlyTimeouts;
            }
            public long queueDwellMs(){
                if(duplex!=null)return duplex.rxDwellMs;
                AsixAsyncRx rx=queue==null?null:queue.rx();return rx==null?0:rx.queueDwellMs;
            }
            public int activeTx(){return duplex==null?0:duplex.activeTx();}
            public int txDone(){return duplex==null?0:duplex.txCompleted;}
            public long lastRxAgoMs(){
                long at=lastUsbAt>0?lastUsbAt:lastRxAt;
                return at<=0?-1:(System.nanoTime()-at)/1000000L;
            }
            public int txErrors(){return txErrors;}
            public boolean usbPresent(){
                try{return connection!=null && connection.getFileDescriptor()>=0;}
                catch(RuntimeException e){return false;}
            }
            public boolean recoverEnabled(){return LinkHub.xferMode==AsixXferMode.ASYNC63 && LinkHub.rxRecover;}
            public boolean recovering(){return queue!=null && queue.recovering();}
            public String tryRecover(String reason){return recoverRx(reason);}
        };
    }
    String recoverRx(String reason){
        if(!LinkHub.asyncRx || !LinkHub.rxRecover)return "Восстановление очереди выключено.";
        if(queue==null)return "Очередь приёма ещё не создана.";
        boolean present;
        try{present=connection!=null && connection.getFileDescriptor()>=0;}
        catch(RuntimeException e){present=false;}
        AsixRxQueue.Result result=queue.recover(reason,present,System.nanoTime()/1000000L);
        mark(diag,started,result.text);
        return result.text;
    }
    LanMarker.Output output(){
        return frame->{
            if(LinkHub.haltIo || txFrozen)return -1;
            if(firstTx)notePhy(connection,diag,"PHY перед первым кадром",started);
            byte[] usb=AsixFrame.transmit(frame,frame.length);
            if(usb==null){failTx(-1,0,frame.length,0);return -1;}
            if(firstTx){
                diag.append("TX header · ").append(AsixFrame.txHeaderHex(usb)).append(" · ").append(usb.length).append(" Б\n");
                firstTx=false;
            }
            int n;
            long txAt=System.nanoTime();
            try{
                if(AsixXferMode.usbTx(LinkHub.xferMode)){
                    openDuplex();
                    n=duplex.send(usb,AsixDuplex.TX_TIMEOUT_MS);
                }else n=connection.bulkTransfer(output,usb,usb.length,1200);
            }
            catch(RuntimeException e){failTx(-1,usb.length,frame.length,(System.nanoTime()-txAt)/1000000L);return -1;}
            if(n!=usb.length){failTx(n,usb.length,frame.length,(System.nanoTime()-txAt)/1000000L);return -1;}
            txFrames++;
            lastTxAt=System.nanoTime();
            return frame.length;
        };
    }
    void snapshotDuringTrial(String stage){
        mark(diag,started,"Счётчики · "+stage+" · TX "+txFrames+" · RX "+rxFrames
            +" · Bulk IN "+rxOk+" · без данных "+rxSilent+" · ошибки Bulk OUT "+txErrors);
    }
    String run(EcmTrial.Input test){
        if(test==null)return "Обмен не запускался.";
        byte[] buffer=new byte[2048];
        try{
            int n=test.read(buffer,5000);
            String summary=test.summary();
            diag.append("Кадры TX ").append(txFrames).append(" · RX ").append(rxFrames)
                .append(" · успешных Bulk IN ").append(rxOk)
                .append(" · байт Bulk IN ").append(rxBytes)
                .append(" · Bulk IN нулевой длины ").append(rxZero)
                .append(" · Bulk IN без данных ").append(rxSilent)
                .append(" · отклонённых Bulk IN ").append(rxErrors)
                .append(" · ошибки Bulk OUT ").append(txErrors).append("\n");
            diag.append("Кадры ARP ").append(rxArp).append(" · IPv4 ").append(rxIpv4)
                .append(" · IPv6 ").append(rxIpv6).append(" · DHCP ").append(rxDhcp)
                .append(" · PPPoE Discovery ").append(rxPppoeD)
                .append(" · PPPoE Session ").append(rxPppoeS)
                .append(" · прочие ").append(rxOther).append("\n");
            diag.append("Нам ").append(rxOwn).append(" · широковещание ").append(rxBroadcast)
                .append(" · чужие ").append(rxForeign).append("\n");
            if(lastRxAt>0)diag.append("Последний входящий кадр · ").append((System.nanoTime()-lastRxAt)/1000000L).append(" мс назад\n");
            else diag.append("Последний входящий кадр · нет\n");
            if(lastTxAt>0)diag.append("Последний исходящий кадр · ").append((System.nanoTime()-lastTxAt)/1000000L).append(" мс назад\n");
            if(firstTxMs>=0)diag.append("Первый неудачный Bulk OUT · rc=").append(firstTxRc)
                .append(" · ").append(firstTxMs).append(" мс · кадр ").append(firstTxFrame)
                .append(" Б · USB ").append(firstTxUsb).append(" Б\n");
            diag.append("Подряд Bulk IN без данных · ").append(silentStreak).append("\n");
            diag.append("Режим обмена · ").append(xferModeText()).append("\n");
            AsixAsyncRx live=queue==null?null:queue.rx();
            if(live!=null)diag.append(live.report()).append("\n");
            if(duplex!=null)diag.append(duplex.report()).append("\n");
            diag.append("Android USB API не отличает тайм-аут Bulk IN от ошибки: оба дают отрицательный результат.\n");
            LinkHub.note("Кадры TX "+txFrames+" · RX "+rxFrames+" · ошибки Bulk OUT "+txErrors);
            if(summary!=null)return summary;
            return n>0?"Получено по USB: "+n+" Б.":"Данные не получены.";
        }finally{java.util.Arrays.fill(buffer,(byte)0);}
    }
    private void noteStall(){
        if(stallNoted || silentStreak<20)return;
        stallNoted=true;
        int rx=read16(connection,RX);
        int medium=read16(connection,MEDIUM);
        byte[] node=new byte[6];
        int nodeRc=connection.controlTransfer(0xc0,MAC,NODE,6,node,6,800);
        String phy=notePhy(connection,diag,"PHY при отсутствии RX",started);
        mark(diag,started,"RX остановился · подряд без данных "+silentStreak
            +" · RX_CTL "+rx+" · MEDIUM "+medium+" · MAC "
            +(nodeRc==6?macText(node):"чтение "+nodeRc)+" · последний RX "
            +(lastRxAt==0?"нет":((System.nanoTime()-lastRxAt)/1000000L)+" мс назад")
            +" · последний TX "
            +(lastTxAt==0?"нет":((System.nanoTime()-lastTxAt)/1000000L)+" мс назад")
            +" · "+phy);
        if(!rxRearmed && rx>=0 && (rx&0x0080)==0){
            rxRearmed=true;
            write16(connection,RX,RX_START,diag,started);
            mark(diag,started,"RX_CTL снова включён известным значением · "+read16(connection,RX));
        }
    }
    private void failTx(int rc,int usbLen,int frameLen,long ms){
        txErrors++;
        noteTx(rc,usbLen,frameLen,ms);
        if(!LinkHub.stopOnTxError)return;
        txFrozen=true;
        LinkHub.haltIo=true;
        CableRun run=LinkHub.run;
        if(run!=null)run.cancel();
        mark(diag,started,"Первая ошибка Bulk OUT. Новые кадры остановлены.");
    }
    private void noteTx(int rc,int usbLen,int frameLen,long ms){
        if(txErrors!=1)return;
        firstTxRc=rc;firstTxMs=(int)Math.max(0,ms);firstTxUsb=usbLen;firstTxFrame=frameLen;
        diag.append("Первая ошибка Bulk OUT · rc=").append(rc)
            .append(" · ").append(firstTxMs).append(" мс")
            .append(" · USB ").append(usbLen).append(" Б · кадр ").append(frameLen)
            .append(" Б · PHY ").append(link).append('\n');
        LinkHub.note("Первая ошибка Bulk OUT · rc="+rc+" · "+firstTxMs+" мс · кадр "+frameLen+" Б · USB "+usbLen+" Б");
    }
    String rateReport(){
        StringBuilder s=new StringBuilder();
        s.append("Успешных Bulk OUT ").append(txFrames).append(" · ошибок Bulk OUT ").append(txErrors).append('\n');
        if(firstTxMs>=0)s.append("Первый неотправленный кадр · ").append(firstTxFrame)
            .append(" Б · Bulk OUT rc=").append(firstTxRc).append(" · ").append(firstTxMs).append(" мс\n");
        else s.append("Первый неотправленный кадр · нет\n");
        if(lastRxAt>0)s.append("Последний успешный приём · ").append((System.nanoTime()-lastRxAt)/1000000L).append(" мс назад\n");
        else s.append("Последний успешный приём · нет\n");
        s.append("Режим обмена · ").append(xferModeText()).append('\n');
        if(LinkHub.xferMode==AsixXferMode.ASYNC63)s.append("Очередь UsbRequest · ").append(AsixRxDepth.clamp(LinkHub.rxSlots))
            .append(" · восстановление ").append(LinkHub.rxRecover?"вкл":"выкл").append('\n');
        AsixAsyncRx live=queue==null?null:queue.rx();
        if(live!=null)s.append(live.report()).append('\n');
        if(duplex!=null)s.append(duplex.report()).append('\n');
        return s.toString();
    }
    private void noteRx(AsixFrame.Rx decoded){
        if(rxNotes>=8)return;
        rxNotes++;
        diag.append(decoded.brief())
            .append(" · trailer ").append(AsixFrame.trailerHex(pending,decoded.bytes))
            .append(" · tail4 ").append(AsixFrame.tail4Hex(pending,decoded.bytes))
            .append(" · desc ").append(AsixFrame.descHex(pending,decoded.bytes))
            .append("\n");
    }
    private void countKind(byte[] frame){
        if(frame!=null && frame.length>=6){
            boolean all=true;
            for(int i=0;i<6;i++)if(frame[i]!=(byte)0xff)all=false;
            if(all || (frame[0]&1)!=0)rxBroadcast++;
            else{
                boolean own=true;
                for(int i=0;i<6 && own;i++)if(frame[i]!=mac[i])own=false;
                if(own)rxOwn++;else rxForeign++;
            }
        }
        String kind=AsixFrame.kind(frame);
        lastRxAt=System.nanoTime();
        if("ARP".equals(kind))rxArp++;
        else if("DHCP".equals(kind)){rxDhcp++;rxIpv4++;}
        else if("IPv4".equals(kind))rxIpv4++;
        else if("IPv6".equals(kind))rxIpv6++;
        else if("PPPoE-Discovery".equals(kind))rxPppoeD++;
        else if("PPPoE-Session".equals(kind))rxPppoeS++;
        else rxOther++;
    }
    String watch(CableRun run,java.util.function.IntSupplier listed){
        long end=System.nanoTime()+300_000_000_000L;
        long next=0;
        byte[] buffer=new byte[2048];
        EcmTrial.Input in=input();
        while(run!=null && !run.cancelled() && !LinkHub.stopRequested && System.nanoTime()<end){
            try{in.read(buffer,1000);}catch(RuntimeException e){rxErrors++;}
            if(System.nanoTime()<next)continue;
            next=System.nanoTime()+5_000_000_000L;
            String phy=notePhy(connection,diag,"PHY наблюдение",started);
            noteRegs(connection,diag,"Питание наблюдение",started);
            int devices=listed==null?-1:listed.getAsInt();
            diag.append("Наблюдение · устройств ").append(devices)
                .append(" · ").append(phy)
                .append(" · TX ").append(txFrames)
                .append(" · RX ").append(rxFrames)
                .append(" · Bulk IN без данных ").append(rxSilent)
                .append(" · отклонённых ").append(rxErrors).append('\n');
            if(run!=null)run.stage("Наблюдение USB · "+((System.nanoTime()-started)/1000000000L)+" с");
        }
        return (run!=null && run.cancelled())?"Наблюдение остановлено.":"Наблюдение 5 минут завершено.";
    }
    private boolean closed;
    private final UsbReleaseGate releaseGate=new UsbReleaseGate();
    public void close(){close(false);}
    synchronized void close(boolean dhcp){
        if(closed)return;
        closed=true;
        boolean stop=LinkHub.stopRequested;
        boolean halt=LinkHub.haltIo;
        LinkHub.haltIo=true;
        mark(diag,started,"Закрытие AX88179B · поток "+Thread.currentThread().getName()
            +" · stop="+stop+" · halt="+halt+" · owned="+owned);
        if(duplex!=null){
            mark(diag,started,"Очередь перед отменой · RX "+duplex.activeRx()+" · TX "+duplex.activeTx());
            duplex.cancelAndClose();
            mark(diag,started,"Отмена UsbRequest · "+duplex.cancelMs+" мс");
            diag.append(duplex.cancelReport()).append('\n');
            duplex=null;
        }else if(queue!=null){
            AsixAsyncRx live=queue.rx();
            int active=live==null?0:live.active();
            mark(diag,started,"Очередь перед отменой · активных "+active
                +" · поколение "+queue.generation());
            queue.close();
            if(live!=null){
                mark(diag,started,"Отмена UsbRequest · "+live.cancelMs+" мс");
                diag.append(live.cancelReport()).append('\n');
            }
            queue=null;
        }else mark(diag,started,"Очередь UsbRequest не создавалась.");
        if(LinkHub.pulse!=null)LinkHub.pulse=null;
        boolean gone=false;
        boolean probeFailed=false;
        boolean descriptorOpen=false;
        try{descriptorOpen=connection!=null && connection.getFileDescriptor()>=0;}
        catch(RuntimeException e){descriptorOpen=false;}
        mark(diag,started,"Дескриптор USB перед освобождением · "+(descriptorOpen?"открыт":"закрыт"));
        if(UsbClose.probeBeforeRelease(stop,halt)){
            long probeAt=System.nanoTime();
            int n=-1;
            try{
                n=connection.controlTransfer(0xc0,PHY,3,AsixPhy.PHYSR,new byte[2],2,200);
            }catch(RuntimeException e){n=-1;}
            long probeMs=(System.nanoTime()-probeAt)/1000000L;
            mark(diag,started,"Чтение PHY перед освобождением · rc="+n+" · "+probeMs+" мс");
            probeFailed=n<0;
            gone=n<0 && !descriptorOpen;
            if(n<0 && descriptorOpen)
                mark(diag,started,"Чтение PHY не удалось, соединение USB ещё открыто. Это не доказательство отключения.");
        }
        long closeAt=System.nanoTime();
        if(stop || halt){
            mark(diag,started,"Остановка. USB освобождается без дополнительных запросов.");
        }else if(UsbClose.usbGoneMessage(stop,halt,gone)){
            mark(diag,started,"USB уже недоступен. Восстановление регистров пропущено.");
        }else if(!descriptorOpen){
            mark(diag,started,"Соединение USB уже закрыто. Восстановление регистров пропущено.");
        }else if(probeFailed){
            mark(diag,started,"Восстановление регистров пропущено после неудачного чтения PHY.");
        }else try{
            notePhy(connection,diag,"PHY перед освобождением",started);
            keepUsb(connection,diag,started);
            if(step==Step.FULL)restore(connection,diag,started,savedRx,savedMedium,savedPath);
            else mark(diag,started,"Освобождение без дополнительных записей в регистры.");
        }catch(RuntimeException ignored){}
        UsbClose.finish(owned,()->{
            if(!releaseGate.begin()){
                mark(diag,started,"Повторное освобождение USB пропущено.");
                return;
            }
            LinkHub.beginRelease();
            mark(diag,started,"Освобождение USB · поток "+Thread.currentThread().getName());
            long releaseAt=System.nanoTime();
            try{connection.releaseInterface(iface);}catch(RuntimeException ignored){}
            finally{LinkHub.endRelease();}
            mark(diag,started,"releaseInterface · "+((System.nanoTime()-releaseAt)/1000000L)+" мс");
        },()->{
            long shutAt=System.nanoTime();
            try{connection.close();}catch(RuntimeException e){
                mark(diag,started,"Ошибка connection.close · "+e.getClass().getSimpleName());
            }
            mark(diag,started,"connection.close · "+((System.nanoTime()-shutAt)/1000000L)+" мс");
        });
        mark(diag,started,"Закрытие USB · "+((System.nanoTime()-closeAt)/1000000L)+" мс");
        LinkHub.haltIo=false;
    }
}
