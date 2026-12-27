package ru.treenota.netscan;

import android.hardware.usb.*;

/** Opens the verified RTL8153 ECM data path. Caller closes the connection. */
final class RtlEcm implements AutoCloseable {
    final UsbDevice device;
    final UsbDeviceConnection connection;
    final UsbInterface idle,data,management;
    final UsbEndpoint input,output;
    final byte[] raw,mac;
    final String link;
    RtlEcm(UsbDevice device,UsbDeviceConnection connection,UsbInterface idle,UsbInterface data,
           UsbInterface management,UsbEndpoint input,UsbEndpoint output,byte[] raw,byte[] mac,String link){
        this.device=device;this.connection=connection;this.idle=idle;this.data=data;
        this.management=management;this.input=input;this.output=output;
        this.raw=raw;this.mac=mac;this.link=link;
    }
    static int query(UsbDeviceConnection c,int type,int request,int index){
        byte[] value=new byte[1];
        return c.controlTransfer(type,request,0,index,value,1,1200)==1?value[0]&255:-1;
    }
    static RtlEcm open(UsbManager usb,UsbDevice device){
        if(usb==null || device==null)return null;
        if(device.getVendorId()!=0x0BDA || device.getProductId()!=0x8153)return null;
        UsbDeviceConnection c=usb.openDevice(device);
        if(c==null)return null;
        try{
            byte[] raw=c.getRawDescriptors();
            String rev=Probe.revision(raw,device.getVendorId(),device.getProductId());
            int active=query(c,0x80,8,0);
            if(!"3100".equals(rev) || active!=2 || !EcmTrial.union(raw)){c.close();return null;}
            UsbInterface zero=null,one=null,control=null;
            for(int k=0;k<device.getConfigurationCount();k++){
                UsbConfiguration cfg=device.getConfiguration(k);
                if(cfg.getId()!=2)continue;
                for(int j=0;j<cfg.getInterfaceCount();j++){
                    UsbInterface i=cfg.getInterface(j);
                    if(i.getId()==0 && i.getAlternateSetting()==0 && i.getInterfaceClass()==2
                            && i.getInterfaceSubclass()==6)control=i;
                    if(i.getId()!=1 || i.getInterfaceClass()!=10)continue;
                    if(i.getAlternateSetting()==0 && i.getEndpointCount()==0)zero=i;
                    if(i.getAlternateSetting()==1 && i.getEndpointCount()==2){
                        int mask=0;
                        for(int e=0;e<2;e++){
                            UsbEndpoint ep=i.getEndpoint(e);
                            if(ep.getType()==2)mask|=ep.getAddress()==129?1:ep.getAddress()==2?2:0;
                        }
                        if(mask==3)one=i;
                    }
                }
            }
            if(zero==null || one==null){c.close();return null;}
            UsbEndpoint in=one.getEndpoint(one.getEndpoint(0).getAddress()==129?0:1);
            UsbEndpoint out=one.getEndpoint(one.getEndpoint(0).getAddress()==2?0:1);
            StringBuilder log=new StringBuilder();
            String link=AdapterLink.read("0BDA:8153",rev,active,true,
                (type,req,val,idx,buf,ms)->c.controlTransfer(type,req,val,idx,buf,buf.length,ms),log);
            byte[] mac=EcmAddress.read(raw,(index,lang,b)->c.controlTransfer(0x80,6,0x0300|index,lang,b,b.length,650));
            return new RtlEcm(device,c,zero,one,control,in,out,raw,mac,link);
        }catch(RuntimeException e){
            c.close();
            return null;
        }
    }
    EcmTrial.Input input(){
        return (buffer,timeout)->connection.bulkTransfer(input,buffer,buffer.length,timeout);
    }
    LanMarker.Output output(){
        return frame->connection.bulkTransfer(output,frame,frame.length,1200);
    }
    EcmTrial.Port port(){
        return new EcmTrial.Port(){
            public boolean claim(){return connection.claimInterface(idle,false);}
            public int current(){return query(connection,0x81,10,1);}
            public boolean select(int alt){return connection.setInterface(alt==0?idle:data);}
            public boolean release(){return connection.releaseInterface(idle);}
        };
    }
    String readLink(){
        return AdapterLink.read("0BDA:8153","3100",2,true,
            (type,req,val,idx,buf,ms)->connection.controlTransfer(type,req,val,idx,buf,buf.length,ms),
            new StringBuilder());
    }
    void filter(){
        boolean claimed=false;
        try{
            claimed=management!=null && connection.claimInterface(management,false);
            if(claimed)connection.controlTransfer(0x21,0x43,0x0c,0,null,0,600);
        }catch(RuntimeException ignored){
        }finally{
            if(claimed)connection.releaseInterface(management);
        }
    }
    void filterMulticast(){
        boolean claimed=false;
        try{
            claimed=management!=null && connection.claimInterface(management,false);
            if(claimed)connection.controlTransfer(0x21,0x43,0x0e,0,null,0,600);
        }catch(RuntimeException ignored){
        }finally{
            if(claimed)connection.releaseInterface(management);
        }
    }
    public void close(){
        try{connection.close();}catch(RuntimeException ignored){}
    }
}
