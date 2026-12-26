package ru.treenota.netscan;

import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbRequest;
import java.nio.ByteBuffer;
import java.util.concurrent.TimeoutException;

/** Android UsbRequest pipe for AX88179B Bulk IN. */
final class AsixUsbPipe implements AsixAsyncRx.Pipe {
    private final UsbDeviceConnection connection;
    private final UsbRequest[] requests=new UsbRequest[AsixAsyncRx.SLOTS];
    private final ByteBuffer[] buffers=new ByteBuffer[AsixAsyncRx.SLOTS];
    private final byte[][] data=new byte[AsixAsyncRx.SLOTS][];
    private final int[] received=new int[AsixAsyncRx.SLOTS];
    AsixUsbPipe(UsbDeviceConnection connection,UsbEndpoint input,int size){
        this.connection=connection;
        for(int i=0;i<AsixAsyncRx.SLOTS;i++){
            UsbRequest request=new UsbRequest();
            if(!request.initialize(connection,input))throw new IllegalStateException("UsbRequest");
            requests[i]=request;
            buffers[i]=ByteBuffer.allocateDirect(size);
            data[i]=new byte[size];
            received[i]=-1;
        }
    }
    public boolean queue(int slot){
        if(slot<0 || slot>=AsixAsyncRx.SLOTS || requests[slot]==null)return false;
        buffers[slot].clear();
        received[slot]=-1;
        try{return requests[slot].queue(buffers[slot]);}
        catch(RuntimeException e){return false;}
    }
    public int waitDone(int timeoutMs){
        try{
            UsbRequest done=connection.requestWait(Math.max(0,timeoutMs));
            if(done==null)return AsixAsyncRx.ERROR;
            for(int i=0;i<AsixAsyncRx.SLOTS;i++){
                if(done!=requests[i])continue;
                ByteBuffer buffer=buffers[i];
                int n=Math.max(0,buffer.position());
                if(n>data[i].length)n=data[i].length;
                buffer.flip();
                buffer.get(data[i],0,n);
                received[i]=n;
                return i;
            }
            return AsixAsyncRx.ERROR;
        }catch(TimeoutException e){
            return AsixAsyncRx.TIMEOUT;
        }catch(RuntimeException e){
            return AsixAsyncRx.ERROR;
        }
    }
    public int received(int slot){return slot<0 || slot>=AsixAsyncRx.SLOTS?-1:received[slot];}
    public byte[] data(int slot){return slot<0 || slot>=AsixAsyncRx.SLOTS?null:data[slot];}
    public void cancelAll(){
        for(UsbRequest request:requests)if(request!=null)try{request.cancel();}catch(RuntimeException ignored){}
    }
    public void closeAll(){
        for(int i=0;i<AsixAsyncRx.SLOTS;i++){
            if(requests[i]==null)continue;
            try{requests[i].close();}catch(RuntimeException ignored){}
            requests[i]=null;
        }
    }
}
