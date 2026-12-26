package ru.treenota.netscan;

import android.hardware.usb.*;
import java.util.List;

/** AX88179B only. bcdDevice 0100 and chip version other than 6 are refused. */
final class AsixPort implements AutoCloseable {
    private static final int MAC=0x01, NODE=0x10, STATUS=0x05, LINK=0x02;
    private static final int RX=0x0b, MEDIUM=0x22, BULK=0x2e, MONITOR=0x24;
    private static final int RX_START=0x0080|0x0100|0x0020|0x0002|0x0008;
    final UsbDeviceConnection connection;
    final UsbInterface iface;
    final UsbEndpoint input,output;
    final byte[] mac;
    final String link;
    final boolean forced,owned;
    private final byte[] pending=new byte[48*1024];
    private List<byte[]> frames=java.util.List.of();
    private int frameAt;
    AsixPort(UsbDeviceConnection connection,UsbInterface iface,UsbEndpoint input,UsbEndpoint output,
              byte[] mac,String link,boolean forced,boolean owned){
        this.connection=connection;this.iface=iface;this.input=input;this.output=output;
        this.mac=mac;this.link=link;this.forced=forced;this.owned=owned;
    }
    static boolean revision(String rev){return "0200".equals(rev);}
    static AsixPort open(UsbManager usb,UsbDevice device,boolean allowForce){
        if(usb==null || device==null)return null;
        UsbDeviceConnection c=usb.openDevice(device);
        if(c==null)return null;
        AsixPort port=attach(c,device,allowForce,true);
        if(port==null)c.close();
        return port;
    }
    static AsixPort attach(UsbDeviceConnection c,UsbDevice device,boolean allowForce,boolean owned){
        if(c==null || device==null || device.getVendorId()!=0x0B95 || device.getProductId()!=0x1790)return null;
        try{
            byte[] raw=c.getRawDescriptors();
            if(!revision(Probe.revision(raw,device.getVendorId(),device.getProductId())))return null;
            if(query(c,0x80,8,0)!=1)return null;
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
            int chip=read8(c,STATUS);
            if(AsixFrame.chip(chip)!=6 || !start(c)){
                c.releaseInterface(iface);
                return null;
            }
            byte[] mac=new byte[6];
            if(c.controlTransfer(0xc0,MAC,NODE,6,mac,6,800)!=6 || !EcmAddress.unicast(mac)){
                stop(c);c.releaseInterface(iface);return null;
            }
            String link=readLink(c);
            if(!RtlLink.DOWN.equals(link) && !link.startsWith("Скорость") && !configure(c,link)){
                stop(c);c.releaseInterface(iface);return null;
            }
            return new AsixPort(c,iface,in,out,mac,link,forced,owned);
        }catch(RuntimeException e){
            return null;
        }
    }
    private static boolean start(UsbDeviceConnection c){
        if(c.controlTransfer(0x40,0x08,0x01,0,null,0,800)<0)return false;
        byte[] power={0x02};
        if(c.controlTransfer(0x40,0x31,0,0,power,1,800)!=1)return false;
        try{Thread.sleep(250);}catch(InterruptedException e){Thread.currentThread().interrupt();return false;}
        return write8(c,0xb9,0x02) && write16(c,RX,0)
            && write8(c,0x54,0x04) && write8(c,0x55,0x10)
            && write8(c,0x41,0xff) && write8(c,0x43,0) && write8(c,0x46,0)
            && write8(c,0x9e,0) && write8(c,0xb1,0) && write8(c,0xcc,0);
    }
    private static boolean configure(UsbDeviceConnection c,String link){
        int usb=read8(c,LINK);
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
        return write(c,BULK,table[index]) && write16(c,MEDIUM,medium)
            && write16(c,RX,RX_START) && write8(c,MONITOR,0x04) && write8(c,0xb7,0x03);
    }
    static String readLink(UsbDeviceConnection c){
        byte[] raw=new byte[2];
        int n=c.controlTransfer(0xc0,0x02,3,0x11,raw,2,800);
        if(n!=2)return "Скорость недоступна";
        return AsixFrame.phy((raw[0]&255)|((raw[1]&255)<<8));
    }
    private static int read8(UsbDeviceConnection c,int reg){
        byte[] raw=new byte[1];
        return c.controlTransfer(0xc0,MAC,reg,1,raw,1,800)==1?raw[0]&255:-1;
    }
    private static boolean write8(UsbDeviceConnection c,int reg,int value){
        return write(c,reg,new byte[]{(byte)value});
    }
    private static boolean write16(UsbDeviceConnection c,int reg,int value){
        return write(c,reg,new byte[]{(byte)value,(byte)(value>>>8)});
    }
    private static boolean write(UsbDeviceConnection c,int reg,byte[] data){
        return c.controlTransfer(0x40,MAC,reg,data.length,data,data.length,800)==data.length;
    }
    private static int query(UsbDeviceConnection c,int type,int request,int index){
        byte[] value=new byte[1];
        return c.controlTransfer(type,request,0,index,value,1,1200)==1?value[0]&255:-1;
    }
    private static void stop(UsbDeviceConnection c){
        write16(c,RX,0);
        write8(c,0xb7,0);
    }
    EcmTrial.Input input(){
        return (buffer,timeout)->{
            while(frameAt>=frames.size()){
                int n=connection.bulkTransfer(input,pending,pending.length,timeout);
                if(n<=0)return n;
                frames=AsixFrame.receive(pending,n);
                frameAt=0;
                if(frames.isEmpty())return 0;
            }
            byte[] frame=frames.get(frameAt++);
            int n=Math.min(frame.length,buffer.length);
            System.arraycopy(frame,0,buffer,0,n);
            return n;
        };
    }
    LanMarker.Output output(){
        return frame->{
            byte[] usb=AsixFrame.transmit(frame,frame.length);
            if(usb==null)return -1;
            return connection.bulkTransfer(output,usb,usb.length,1200)==usb.length?frame.length:-1;
        };
    }
    String run(EcmTrial.Input test){
        if(test==null)return "Обмен не запускался.";
        byte[] buffer=new byte[2048];
        try{
            int n=test.read(buffer,5000);
            String summary=test.summary();
            if(summary!=null)return summary;
            return n>0?"Получено по USB: "+n+" Б.":"Данные не получены.";
        }finally{java.util.Arrays.fill(buffer,(byte)0);}
    }
    public void close(){
        try{stop(connection);}catch(RuntimeException ignored){}
        try{connection.releaseInterface(iface);}catch(RuntimeException ignored){}
        if(owned)try{connection.close();}catch(RuntimeException ignored){}
    }
}
