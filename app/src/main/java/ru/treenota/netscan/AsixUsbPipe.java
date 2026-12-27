package ru.treenota.netscan;

import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbRequest;
import java.nio.ByteBuffer;
import java.util.concurrent.TimeoutException;

/** Android UsbRequest pipe for AX88179B Bulk IN. */
final class AsixUsbPipe implements AsixAsyncRx.Pipe {
    private final UsbDeviceConnection connection;
    private final int slots;
    private final UsbRequest[] requests;
    private final ByteBuffer[] buffers;
    private final byte[][] data;
    private final int[] received;
    private boolean closed;
    AsixUsbPipe(UsbDeviceConnection connection,UsbEndpoint input,int size){
        this(connection,input,size,AsixAsyncRx.SLOTS);
    }
    AsixUsbPipe(UsbDeviceConnection connection,UsbEndpoint input,int size,int slots){
        this.connection=connection;
        this.slots=AsixRxDepth.clamp(slots);
        this.requests=new UsbRequest[this.slots];
        this.buffers=new ByteBuffer[this.slots];
        this.data=new byte[this.slots][];
        this.received=new int[this.slots];
        for(int i=0;i<this.slots;i++){
            UsbRequest request=new UsbRequest();
            if(!request.initialize(connection,input))throw new IllegalStateException("UsbRequest");
            requests[i]=request;
            buffers[i]=ByteBuffer.allocateDirect(size);
            data[i]=new byte[size];
            received[i]=-1;
        }
    }
    public synchronized boolean queue(int slot){
        if(closed || slot<0 || slot>=slots || requests[slot]==null || buffers[slot]==null)return false;
        buffers[slot].clear();
        received[slot]=-1;
        try{return requests[slot].queue(buffers[slot]);}
        catch(RuntimeException e){return false;}
    }
    public int waitDone(int timeoutMs){
        if(closed)return AsixAsyncRx.ERROR;
        try{
            int waitMs=Math.max(0,timeoutMs);
            UsbRequest done=connection.requestWait(waitMs);
            if(done==null)return AsixAsyncRx.ERROR;
            synchronized(this){
                for(int i=0;i<slots;i++){
                    if(done!=requests[i] || buffers[i]==null || data[i]==null)continue;
                    ByteBuffer buffer=buffers[i];
                    int n=Math.max(0,buffer.position());
                    if(n>data[i].length)n=data[i].length;
                    buffer.flip();
                    if(n>0)buffer.get(data[i],0,n);
                    received[i]=n;
                    buffer.clear();
                    return i;
                }
            }
            return AsixAsyncRx.STALE;
        }catch(TimeoutException e){
            return AsixAsyncRx.TIMEOUT;
        }catch(RuntimeException e){
            return AsixAsyncRx.ERROR;
        }
    }
    public synchronized int received(int slot){return slot<0 || slot>=slots?-1:received[slot];}
    public synchronized byte[] data(int slot){return slot<0 || slot>=slots?null:data[slot];}
    public synchronized void cancelAll(){
        for(UsbRequest request:requests)if(request!=null)try{request.cancel();}catch(RuntimeException ignored){}
    }
    public synchronized void closeAll(){
        closed=true;
        for(int i=0;i<slots;i++){
            if(requests[i]==null)continue;
            try{requests[i].close();}catch(RuntimeException ignored){}
            requests[i]=null;
            buffers[i]=null;
            data[i]=null;
            received[i]=-1;
        }
    }
}
