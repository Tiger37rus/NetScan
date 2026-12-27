package ru.treenota.netscan;

import android.hardware.usb.*;

/** Experimental AX88179 path. bcdDevice 0100 and chip version 4 only. AX88179B settings are not applied. */
final class AsixClassic implements AutoCloseable {
    static final int ACCESS_MAC=0x01, ACCESS_PHY=0x02, PHY_ID=0x03;
    static final int CHIP=0x05, LINK=0x02, RX=0x0b, NODE=0x10, MEDIUM=0x22, BULK=0x2e;
    static final int MONITOR=0x24, PHYPWR=0x26, CLK=0x33, RXCOE=0x34, TXCOE=0x35;
    static final int PAUSE_H=0x55, PAUSE_L=0x54;
    static final int RX_START=0x0100|0x0200|0x0080|0x0020|0x0002|0x0008;
    static final int CHIP_179=4, CHIP_179A=6;
    static final byte[][] BULKIN={
        {7,0x4f,0,0x12,(byte)0xff},
        {7,0x20,3,0x16,(byte)0xff},
        {7,(byte)0xae,7,0x18,(byte)0xff},
        {7,(byte)0xcc,0x4c,0x18,8}
    };
    final UsbDeviceConnection connection;
    final UsbInterface iface;
    final UsbEndpoint input,output;
    final byte[] mac;
    final String link;
    final boolean forced,owned;
    final StringBuilder diag;
    private final byte[] pending=new byte[48*1024];
    private java.util.List<byte[]> frames=java.util.List.of();
    private int frameAt;
    private int rxFrames,txFrames,rxSilent,rxZero,rxOk,rxBytes,rxErrors,txErrors;
    private int rxArp,rxIpv4,rxIpv6,rxDhcp,rxOther;
    private long lastRxAt,lastTxAt;
    private boolean firstTx=true,txFrozen,closed;
    private int firstTxRc=Integer.MIN_VALUE,firstTxMs=-1,firstTxUsb,firstTxFrame;
    private final long started;
    AsixClassic(UsbDeviceConnection connection,UsbInterface iface,UsbEndpoint input,UsbEndpoint output,
                byte[] mac,String link,boolean forced,boolean owned,StringBuilder diag,long started){
        this.connection=connection;this.iface=iface;this.input=input;this.output=output;
        this.mac=mac;this.link=link;this.forced=forced;this.owned=owned;
        this.diag=diag==null?new StringBuilder():diag;
        this.started=started;
    }
    static boolean revision(String rev){return "0100".equals(rev);}
    static boolean chipOk(int status){return AsixFrame.chip(status)==CHIP_179;}
    static AsixClassic open(UsbManager usb,UsbDevice device,boolean allowForce,StringBuilder log){
        if(usb==null || device==null)return null;
        UsbDeviceConnection c=usb.openDevice(device);
        if(c==null)return null;
        AsixClassic port=attach(c,device,allowForce,true,log);
        if(port==null)try{c.close();}catch(RuntimeException ignored){}
        return port;
    }
    String liveLink(){
        byte[] raw=new byte[2];
        int n;
        try{n=connection.controlTransfer(0xc0,ACCESS_PHY,PHY_ID,AsixPhy.PHYSR,raw,2,800);}
        catch(RuntimeException e){n=-1;}
        int v=n==2?(raw[0]&255)|((raw[1]&255)<<8):0;
        return AsixGuard.phyStatus(n,v);
    }
    static AsixClassic attach(UsbDeviceConnection c,UsbDevice device,boolean allowForce,boolean owned,StringBuilder log){
        if(log==null)log=new StringBuilder();
        long started=System.nanoTime();
        if(c==null || device==null || device.getVendorId()!=0x0B95 || device.getProductId()!=0x1790)return null;
        UsbInterface iface=null;
        boolean claimed=false;
        try{
            byte[] raw=c.getRawDescriptors();
            String rev=Probe.revision(raw,device.getVendorId(),device.getProductId());
            mark(log,started,"Модель · "+AsixGuard.model(rev)+" · bcdDevice 0x"+rev
                +" · дескрипторы "+(raw==null?0:raw.length)+" Б");
            if(!revision(rev))return null;
            int active=query(c,0x80,8,0);
            mark(log,started,"Активная конфигурация · "+active);
            UsbEndpoint in=null,out=null;
            for(int i=0;i<device.getInterfaceCount();i++){
                UsbInterface candidate=device.getInterface(i);
                if(candidate.getId()!=0)continue;
                iface=candidate;
                for(int e=0;e<candidate.getEndpointCount();e++){
                    UsbEndpoint ep=candidate.getEndpoint(e);
                    mark(log,started,"EP · 0x"+Probe.hex(ep.getAddress(),2)
                        +" · тип "+ep.getType()+" · "+ep.getMaxPacketSize()+" Б");
                    if(ep.getType()!=UsbConstants.USB_ENDPOINT_XFER_BULK)continue;
                    if(ep.getDirection()==UsbConstants.USB_DIR_IN && in==null)in=ep;
                    if(ep.getDirection()==UsbConstants.USB_DIR_OUT && out==null)out=ep;
                }
            }
            if(iface==null || in==null || out==null){
                mark(log,started,"Нужны Bulk IN и Bulk OUT интерфейса 0.");
                return null;
            }
            boolean forced=false;
            if(!c.claimInterface(iface,false)){
                if(!allowForce || !c.claimInterface(iface,true))return null;
                forced=true;
            }
            claimed=true;
            mark(log,started,forced?"Экспериментальный захват USB":"Захват USB без force");
            int chip=read8(c,CHIP);
            mark(log,started,"Версия чипа · "+(chip<0?"чтение не удалось":Probe.hex(AsixFrame.chip(chip),1)));
            if(!chipOk(chip)){
                mark(log,started,"Ожидалась версия чипа 4 для AX88179. Настройки AX88179B не применялись.");
                c.releaseInterface(iface);
                return null;
            }
            notePhy(c,log,"PHY после захвата",started);
            if(!reset(c,log,started)){
                c.releaseInterface(iface);
                return null;
            }
            String link=waitLink(c,log,started);
            if(!AsixGuard.networkAllowed(link)){
                mark(log,started,"Сетевой обмен не запускался: физический линк не восстановлен.");
                stopRx(c,log,started);
                c.releaseInterface(iface);
                return null;
            }
            if(!linkReset(c,log,started,link)){
                stopRx(c,log,started);
                c.releaseInterface(iface);
                return null;
            }
            byte[] mac=readMac(c);
            mark(log,started,"Чтение MAC · "+(mac==null?"не удалось":AsixPort.macText(mac)));
            if(mac==null){
                stopRx(c,log,started);
                c.releaseInterface(iface);
                return null;
            }
            mark(log,started,"RX_CTL · "+read16(c,RX)+" · MEDIUM · "+read16(c,MEDIUM)
                +" · PHYPWR · "+read16(c,PHYPWR)+" · USB link · "+read8(c,LINK));
            return new AsixClassic(c,iface,in,out,mac,link,forced,owned,log,started);
        }catch(RuntimeException e){
            mark(log,started,"Ошибка USB · "+e.getClass().getSimpleName());
            if(claimed && iface!=null)try{c.releaseInterface(iface);}catch(RuntimeException ignored){}
            return null;
        }
    }
    static boolean reset(UsbDeviceConnection c,StringBuilder log,long started){
        if(!write16(c,PHYPWR,0,log,started))return false;
        if(!write16(c,PHYPWR,0x0020,log,started) || !pause(500))return false;
        if(!write8(c,CLK,0x03,log,started) || !pause(200))return false;
        mark(log,started,"AUTODETACH и EEPROM классического AX88179 не менялись.");
        byte[] bulk=BULKIN[0];
        if(!write(c,BULK,bulk,log,started))return false;
        if(!write8(c,PAUSE_H,0x34,log,started) || !write8(c,PAUSE_L,0x52,log,started))return false;
        if(!write8(c,RXCOE,0x01|0x02|0x04|0x20|0x40,log,started))return false;
        if(!write8(c,TXCOE,0x01|0x02|0x04|0x20|0x40,log,started))return false;
        if(!write16(c,RX,RX_START,log,started))return false;
        if(!write8(c,MONITOR,0x40|0x20|0x04,log,started))return false;
        if(!write16(c,MEDIUM,0x100|0x20|0x10|0x02|0x01,log,started))return false;
        int bmcr=readPhy(c,AsixPhy.BMCR);
        mark(log,started,"BMCR · "+bmcr);
        return bmcr>=0 && writePhy(c,AsixPhy.BMCR,AsixPhy.restartAutoneg(bmcr),log,started);
    }
    static boolean linkReset(UsbDeviceConnection c,StringBuilder log,long started,String link){
        write16(c,RX,0,log,started);
        write16(c,RX,RX_START,log,started);
        int usb=read8(c,LINK);
        int physr=readPhy(c,AsixPhy.PHYSR);
        mark(log,started,"USB link status · "+usb+" · PHYSR · "+physr);
        int mode=0x100|0x20|0x10;
        byte[] bulk=BULKIN[3];
        if((physr&0xc000)==0x8000){
            mode|=0x01|0x08;
            bulk=(usb&0x04)!=0?BULKIN[0]:(usb&0x02)!=0?BULKIN[1]:BULKIN[3];
        }else if((physr&0xc000)==0x4000){
            mode|=0x200;
            bulk=(usb&0x06)!=0?BULKIN[2]:BULKIN[3];
        }
        if((physr&0x2000)!=0)mode|=0x02;
        return write(c,BULK,bulk,log,started) && write16(c,MEDIUM,mode,log,started);
    }
    static String waitLink(UsbDeviceConnection c,StringBuilder log,long started){
        for(int i=0;i<12;i++){
            String state=notePhy(c,log,"PHY ожидание автосогласования",started);
            if(state.contains("Мбит/с"))return state;
            if(!pause(500))break;
        }
        return notePhy(c,log,"PHY после ожидания",started);
    }
    EcmTrial.Input input(){
        return (buffer,timeout)->{
            while(frameAt>=frames.size()){
                if(LinkHub.haltIo)return -1;
                int n;
                try{n=connection.bulkTransfer(input,pending,pending.length,timeout);}
                catch(RuntimeException e){rxSilent++;return -1;}
                if(n<0){rxSilent++;return n;}
                if(n==0){rxZero++;return 0;}
                rxOk++;
                rxBytes+=n;
                AsixFrame.Rx decoded=AsixFrame.decodeClassic(pending,n);
                frames=decoded.frames;
                frameAt=0;
                if(!decoded.ok() || frames.isEmpty()){
                    rxErrors++;
                    return 0;
                }
            }
            byte[] frame=frames.get(frameAt++);
            countKind(frame);
            int n=Math.min(frame.length,buffer.length);
            System.arraycopy(frame,0,buffer,0,n);
            rxFrames++;
            return n;
        };
    }
    LanMarker.Output output(){
        return frame->{
            if(LinkHub.haltIo || txFrozen)return -1;
            byte[] usb=AsixFrame.transmit(frame,frame.length);
            if(usb==null){failTx(-1,0,frame.length,0);return -1;}
            if(firstTx){
                diag.append("TX header · ").append(AsixFrame.txHeaderHex(usb)).append(" · ").append(usb.length).append(" Б\n");
                firstTx=false;
            }
            int n;
            long txAt=System.nanoTime();
            try{n=connection.bulkTransfer(output,usb,usb.length,1200);}
            catch(RuntimeException e){failTx(-1,usb.length,frame.length,(System.nanoTime()-txAt)/1000000L);return -1;}
            if(n!=usb.length){failTx(n,usb.length,frame.length,(System.nanoTime()-txAt)/1000000L);return -1;}
            txFrames++;
            lastTxAt=System.nanoTime();
            return frame.length;
        };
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
                .append(" · прочие ").append(rxOther).append("\n");
            if(lastRxAt>0)diag.append("Последний входящий кадр · ").append((System.nanoTime()-lastRxAt)/1000000L).append(" мс назад\n");
            else diag.append("Последний входящий кадр · нет\n");
            if(firstTxMs>=0)diag.append("Первый неудачный Bulk OUT · rc=").append(firstTxRc)
                .append(" · ").append(firstTxMs).append(" мс · кадр ").append(firstTxFrame)
                .append(" Б · USB ").append(firstTxUsb).append(" Б\n");
            LinkHub.note("Кадры TX "+txFrames+" · RX "+rxFrames+" · ошибки Bulk OUT "+txErrors);
            if(summary!=null)return summary;
            return n>0?"Получено по USB: "+n+" Б.":"Данные не получены.";
        }finally{java.util.Arrays.fill(buffer,(byte)0);}
    }
    String rateReport(){
        StringBuilder s=new StringBuilder();
        s.append("Успешных Bulk OUT ").append(txFrames).append(" · ошибок Bulk OUT ").append(txErrors).append('\n');
        if(firstTxMs>=0)s.append("Первый неотправленный кадр · ").append(firstTxFrame)
            .append(" Б · Bulk OUT rc=").append(firstTxRc).append(" · ").append(firstTxMs).append(" мс\n");
        else s.append("Первый неотправленный кадр · нет\n");
        if(lastRxAt>0)s.append("Последний успешный приём · ").append((System.nanoTime()-lastRxAt)/1000000L).append(" мс назад\n");
        else s.append("Последний успешный приём · нет\n");
        return s.toString();
    }
    public void close(){
        if(closed)return;
        closed=true;
        boolean stop=LinkHub.stopRequested;
        boolean halt=LinkHub.haltIo;
        LinkHub.haltIo=true;
        if(stop || halt)mark(diag,started,"Остановка. USB освобождается без дополнительных запросов.");
        else stopRx(connection,diag,started);
        UsbClose.finish(owned,()->{
            long releaseAt=System.nanoTime();
            try{connection.releaseInterface(iface);}catch(RuntimeException ignored){}
            mark(diag,started,"releaseInterface · "+((System.nanoTime()-releaseAt)/1000000L)+" мс");
        },()->{
            long shutAt=System.nanoTime();
            try{connection.close();}catch(RuntimeException e){
                mark(diag,started,"Ошибка connection.close · "+e.getClass().getSimpleName());
            }
            mark(diag,started,"connection.close · "+((System.nanoTime()-shutAt)/1000000L)+" мс");
        });
        LinkHub.haltIo=false;
    }
    private void failTx(int rc,int usbLen,int frameLen,long ms){
        txErrors++;
        if(txErrors==1){
            firstTxRc=rc;firstTxMs=(int)Math.max(0,ms);firstTxUsb=usbLen;firstTxFrame=frameLen;
            diag.append("Первая ошибка Bulk OUT · rc=").append(rc)
                .append(" · ").append(firstTxMs).append(" мс")
                .append(" · USB ").append(usbLen).append(" Б · кадр ").append(frameLen).append(" Б\n");
            LinkHub.note("Первая ошибка Bulk OUT · rc="+rc+" · "+firstTxMs+" мс · кадр "+frameLen+" Б · USB "+usbLen+" Б");
        }
        if(!LinkHub.stopOnTxError)return;
        txFrozen=true;
        LinkHub.haltIo=true;
        CableRun run=LinkHub.run;
        if(run!=null)run.cancel();
        mark(diag,started,"Первая ошибка Bulk OUT. Новые кадры остановлены.");
    }
    private void countKind(byte[] frame){
        String kind=AsixFrame.kind(frame);
        lastRxAt=System.nanoTime();
        if("ARP".equals(kind))rxArp++;
        else if("DHCP".equals(kind)){rxDhcp++;rxIpv4++;}
        else if("IPv4".equals(kind))rxIpv4++;
        else if("IPv6".equals(kind))rxIpv6++;
        else rxOther++;
    }
    private static void stopRx(UsbDeviceConnection c,StringBuilder log,long started){
        write16(c,RX,0,log,started);
    }
    private static String notePhy(UsbDeviceConnection c,StringBuilder log,String stage,long started){
        byte[] raw=new byte[2];
        int n;
        try{n=c.controlTransfer(0xc0,ACCESS_PHY,PHY_ID,AsixPhy.PHYSR,raw,2,800);}
        catch(RuntimeException e){n=-1;}
        int v=n==2?(raw[0]&255)|((raw[1]&255)<<8):0;
        String state=AsixGuard.phyStatus(n,v);
        mark(log,started,stage+" · bytes="+n+(n==2?" · "+Probe.hex(v,4):"")+" · "+state);
        return state;
    }
    private static byte[] readMac(UsbDeviceConnection c){
        byte[] mac=new byte[6];
        return c.controlTransfer(0xc0,ACCESS_MAC,NODE,6,mac,6,800)==6 && EcmAddress.unicast(mac)?mac:null;
    }
    private static int read8(UsbDeviceConnection c,int reg){
        byte[] raw=new byte[1];
        return c.controlTransfer(0xc0,ACCESS_MAC,reg,1,raw,1,800)==1?raw[0]&255:-1;
    }
    private static int read16(UsbDeviceConnection c,int reg){
        byte[] raw=new byte[2];
        return c.controlTransfer(0xc0,ACCESS_MAC,reg,2,raw,2,800)==2?(raw[0]&255)|((raw[1]&255)<<8):-1;
    }
    private static int readPhy(UsbDeviceConnection c,int reg){
        byte[] raw=new byte[2];
        int n=c.controlTransfer(0xc0,ACCESS_PHY,PHY_ID,reg,raw,2,800);
        if(n!=2)return -1;
        int v=(raw[0]&255)|((raw[1]&255)<<8);
        return v==65535?-2:v;
    }
    private static boolean writePhy(UsbDeviceConnection c,int reg,int value,StringBuilder log,long started){
        byte[] raw={(byte)value,(byte)(value>>>8)};
        int n=c.controlTransfer(0x40,ACCESS_PHY,PHY_ID,reg,raw,2,800);
        mark(log,started,"Запись PHY 0x"+Probe.hex(reg,2)+" · rc="+n);
        return n==2;
    }
    private static boolean write8(UsbDeviceConnection c,int reg,int value,StringBuilder log,long started){
        return write(c,reg,new byte[]{(byte)value},log,started);
    }
    private static boolean write16(UsbDeviceConnection c,int reg,int value,StringBuilder log,long started){
        return write(c,reg,new byte[]{(byte)value,(byte)(value>>>8)},log,started);
    }
    private static boolean write(UsbDeviceConnection c,int reg,byte[] data,StringBuilder log,long started){
        int n=c.controlTransfer(0x40,ACCESS_MAC,reg,data.length,data,data.length,800);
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
}
