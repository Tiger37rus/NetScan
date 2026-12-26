package ru.treenota.netscan;

import android.hardware.usb.*;
import java.util.List;

/** AX88179B only. bcdDevice 0100 and chip version other than 6 are refused. */
final class AsixPort implements AutoCloseable {
    private static final int MAC=0x01, NODE=0x10, STATUS=0x05, LINK=0x02;
    private static final int RX=0x0b, MEDIUM=0x22, BULK=0x2e, MONITOR=0x24, PATH=0xb7;
    private static final int RX_START=0x0080|0x0100|0x0020|0x0002|0x0008;
    final UsbDeviceConnection connection;
    final UsbInterface iface;
    final UsbEndpoint input,output;
    final byte[] mac;
    final String link;
    final boolean forced,owned;
    final StringBuilder diag;
    private final byte[] pending=new byte[48*1024];
    private List<byte[]> frames=java.util.List.of();
    private int frameAt;
    private int rxFrames,txFrames,rxErrors,txErrors;
    private int savedRx=-1,savedMedium=-1,savedPath=-1;
    private boolean firstTx=true;
    AsixPort(UsbDeviceConnection connection,UsbInterface iface,UsbEndpoint input,UsbEndpoint output,
              byte[] mac,String link,boolean forced,boolean owned,StringBuilder diag){
        this.connection=connection;this.iface=iface;this.input=input;this.output=output;
        this.mac=mac;this.link=link;this.forced=forced;this.owned=owned;
        this.diag=diag==null?new StringBuilder():diag;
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
        if(log==null)log=new StringBuilder();
        if(c==null || device==null || device.getVendorId()!=0x0B95 || device.getProductId()!=0x1790)return null;
        try{
            byte[] raw=c.getRawDescriptors();
            String rev=Probe.revision(raw,device.getVendorId(),device.getProductId());
            log.append("Модель · ").append(AsixGuard.model(rev)).append(" · bcdDevice 0x").append(rev).append("\n");
            if(!revision(rev))return null;
            if(query(c,0x80,8,0)!=1)return null;
            notePhy(c,log,"PHY до захвата");
            UsbInterface iface=null;UsbEndpoint in=null,out=null;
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
            log.append(forced?"Экспериментальный захват USB\n":"Захват USB без force\n");
            String afterClaim=notePhy(c,log,"PHY после захвата");
            int chip=read8(c,STATUS);
            log.append("Версия чипа · ").append(chip<0?"чтение не удалось":Probe.hex(AsixFrame.chip(chip),1)).append("\n");
            if(AsixFrame.chip(chip)!=6){
                c.releaseInterface(iface);
                return null;
            }
            boolean linkUp=afterClaim.contains("Мбит/с");
            if(!start(c,log,linkUp)){
                restore(c,log,-1,-1,-1);
                c.releaseInterface(iface);
                return null;
            }
            byte[] mac=new byte[6];
            int macRead=c.controlTransfer(0xc0,MAC,NODE,6,mac,6,800);
            log.append("Чтение MAC · bytes=").append(macRead).append("\n");
            if(macRead!=6 || !EcmAddress.unicast(mac)){
                restore(c,log,-1,-1,-1);
                c.releaseInterface(iface);
                return null;
            }
            String link=notePhy(c,log,"PHY после инициализации");
            int savedRx=read16(c,RX),savedMedium=read16(c,MEDIUM),savedPath=read8(c,PATH);
            if(!RtlLink.DOWN.equals(link) && !link.startsWith("Скорость") && !link.startsWith("Нет доступа")
                    && !link.startsWith("Ошибка") && !configure(c,link,log)){
                restore(c,log,savedRx,savedMedium,savedPath);
                c.releaseInterface(iface);
                return null;
            }
            notePhy(c,log,"PHY после настройки приёма");
            AsixPort port=new AsixPort(c,iface,in,out,mac,link,forced,owned,log);
            port.savedRx=savedRx;port.savedMedium=savedMedium;port.savedPath=savedPath;
            return port;
        }catch(RuntimeException e){
            log.append("Ошибка USB · ").append(e.getClass().getSimpleName()).append("\n");
            return null;
        }
    }
    private static boolean start(UsbDeviceConnection c,StringBuilder log,boolean linkUp){
        if(!AsixGuard.rewriteFirmware(linkUp)){
            log.append("Линк уже есть. Режим прошивки и питание PHY не меняются.\n");
            return write8(c,0xb9,0x02,log) && write16(c,RX,0,log);
        }
        log.append("Линка нет. Выполняется ограниченная подготовка PHY.\n");
        int fw=c.controlTransfer(0x40,0x08,0x01,0,null,0,800);
        log.append("FW_MODE · rc=").append(fw).append("\n");
        if(fw<0)return false;
        if(AsixGuard.powerCyclePhy(linkUp)){
            byte[] off={0};
            int down=c.controlTransfer(0x40,0x31,0,0,off,1,800);
            log.append("PHY power off · rc=").append(down).append("\n");
            if(down!=1)return false;
            if(!pause(250))return false;
        }
        byte[] on={0x02};
        int up=c.controlTransfer(0x40,0x31,0,0,on,1,800);
        log.append("PHY power on · rc=").append(up).append("\n");
        if(up!=1 || !pause(250))return false;
        notePhy(c,log,"PHY после включения питания");
        if(!waitLink(c,log))log.append("Линк не появился за ограниченное ожидание.\n");
        return write8(c,0xb9,0x02,log) && write16(c,RX,0,log)
            && write8(c,0x54,0x04,log) && write8(c,0x55,0x10,log)
            && write8(c,0x41,0xff,log) && write8(c,0x43,0,log) && write8(c,0x46,0,log)
            && write8(c,0x9e,0,log) && write8(c,0xb1,0,log) && write8(c,0xcc,0,log);
    }
    private static boolean waitLink(UsbDeviceConnection c,StringBuilder log){
        for(int i=0;i<8;i++){
            String state=notePhy(c,log,"PHY ожидание линка");
            if(state.contains("Мбит/с"))return true;
            if(!pause(500))return false;
        }
        return false;
    }
    private static boolean configure(UsbDeviceConnection c,String link,StringBuilder log){
        int usb=read8(c,LINK);
        log.append("USB link status · ").append(usb).append("\n");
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
        return write(c,BULK,table[index],log) && write16(c,MEDIUM,medium,log)
            && write16(c,RX,RX_START,log) && write8(c,MONITOR,0x04,log) && write8(c,PATH,0x03,log);
    }
    static String readLink(UsbDeviceConnection c){
        return notePhy(c,new StringBuilder(),"PHY");
    }
    static String notePhy(UsbDeviceConnection c,StringBuilder log,String stage){
        byte[] raw=new byte[2];
        int n;
        try{n=c.controlTransfer(0xc0,0x02,3,0x11,raw,2,800);}
        catch(RuntimeException e){n=-1;}
        int v=n==2?(raw[0]&255)|((raw[1]&255)<<8):-1;
        String state=AsixGuard.phyStatus(n,v<0?0:v);
        log.append(stage).append(" · bytes=").append(n);
        if(n==2)log.append(" · ").append(Probe.hex(v,4));
        log.append(" · ").append(state).append("\n");
        return state;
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
    private static int read8(UsbDeviceConnection c,int reg){
        byte[] raw=new byte[1];
        return c.controlTransfer(0xc0,MAC,reg,1,raw,1,800)==1?raw[0]&255:-1;
    }
    private static int read16(UsbDeviceConnection c,int reg){
        byte[] raw=new byte[2];
        return c.controlTransfer(0xc0,MAC,reg,2,raw,2,800)==2?(raw[0]&255)|((raw[1]&255)<<8):-1;
    }
    private static boolean write8(UsbDeviceConnection c,int reg,int value){
        return write(c,reg,new byte[]{(byte)value},null);
    }
    private static boolean write8(UsbDeviceConnection c,int reg,int value,StringBuilder log){
        return write(c,reg,new byte[]{(byte)value},log);
    }
    private static boolean write16(UsbDeviceConnection c,int reg,int value){
        return write(c,reg,new byte[]{(byte)value,(byte)(value>>>8)},null);
    }
    private static boolean write16(UsbDeviceConnection c,int reg,int value,StringBuilder log){
        return write(c,reg,new byte[]{(byte)value,(byte)(value>>>8)},log);
    }
    private static boolean write(UsbDeviceConnection c,int reg,byte[] data,StringBuilder log){
        int n=c.controlTransfer(0x40,MAC,reg,data.length,data,data.length,800);
        if(log!=null)log.append("Запись MAC 0x").append(Probe.hex(reg,2)).append(" · rc=").append(n).append("\n");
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
    private static void restore(UsbDeviceConnection c,StringBuilder log,int rx,int medium,int path){
        write16(c,RX,0,log);
        if(medium>=0)write16(c,MEDIUM,medium,log);
        if(path>=0)write8(c,PATH,path,log);
        else write8(c,PATH,0x03,log);
        if(rx>=0)write16(c,RX,rx,log);
        if(AsixGuard.keepPhyPowered()){
            byte[] on={0x02};
            int n=c.controlTransfer(0x40,0x31,0,0,on,1,800);
            if(log!=null)log.append("PHY оставлен включённым · rc=").append(n).append("\n");
        }
        notePhy(c,log==null?new StringBuilder():log,"PHY после восстановления");
    }
    EcmTrial.Input input(){
        return (buffer,timeout)->{
            while(frameAt>=frames.size()){
                int n=connection.bulkTransfer(input,pending,pending.length,timeout);
                if(n<0){rxErrors++;return n;}
                if(n==0)return 0;
                frames=AsixFrame.receive(pending,n);
                frameAt=0;
                if(frames.isEmpty())return 0;
            }
            byte[] frame=frames.get(frameAt++);
            int n=Math.min(frame.length,buffer.length);
            System.arraycopy(frame,0,buffer,0,n);
            rxFrames++;
            return n;
        };
    }
    LanMarker.Output output(){
        return frame->{
            if(firstTx){
                notePhy(connection,diag,"PHY перед первым кадром");
                firstTx=false;
            }
            byte[] usb=AsixFrame.transmit(frame,frame.length);
            if(usb==null){txErrors++;return -1;}
            int n=connection.bulkTransfer(output,usb,usb.length,1200);
            if(n!=usb.length){txErrors++;return -1;}
            txFrames++;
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
                .append(" · ошибки Bulk OUT ").append(txErrors)
                .append(" · ошибки Bulk IN ").append(rxErrors).append("\n");
            if(summary!=null)return summary;
            return n>0?"Получено по USB: "+n+" Б.":"Данные не получены.";
        }finally{java.util.Arrays.fill(buffer,(byte)0);}
    }
    public void close(){
        try{
            notePhy(connection,diag,"PHY перед освобождением");
            restore(connection,diag,savedRx,savedMedium,savedPath);
        }catch(RuntimeException ignored){}
        try{connection.releaseInterface(iface);}catch(RuntimeException ignored){}
        try{notePhy(connection,diag,"PHY после освобождения");}catch(RuntimeException ignored){}
        if(owned)try{connection.close();}catch(RuntimeException ignored){}
    }
}
