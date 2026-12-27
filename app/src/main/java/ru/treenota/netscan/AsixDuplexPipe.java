package ru.treenota.netscan;

import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbRequest;
import java.nio.ByteBuffer;
import java.util.concurrent.TimeoutException;

/** Android UsbRequest pipe for AX88179B Bulk IN and Bulk OUT. */
final class AsixDuplexPipe implements AsixDuplex.Pipe {
    private final UsbDeviceConnection connection;
    private final int slots;
    private final UsbRequest[] rx;
    private final ByteBuffer[] rxBuffers;
    private final byte[][] rxData;
    private final int[] received;
    private final UsbRequest tx;
    private ByteBuffer txBuffer;
    private int txBytes=-1;
    private boolean closed;
    AsixDuplexPipe(UsbDeviceConnection connection,UsbEndpoint input,UsbEndpoint output,int rxSize,int slots){
        this.connection=connection;
        this.slots=Math.max(1,slots);
        this.rx=new UsbRequest[this.slots];
        this.rxBuffers=new ByteBuffer[this.slots];
        this.rxData=new byte[this.slots][];
        this.received=new int[this.slots];
        for(int i=0;i<this.slots;i++){
            UsbRequest request=new UsbRequest();
            if(!request.initialize(connection,input))throw new IllegalStateException("UsbRequest RX");
            rx[i]=request;
            rxBuffers[i]=ByteBuffer.allocateDirect(rxSize);
            rxData[i]=new byte[rxSize];
            received[i]=-1;
        }
        tx=new UsbRequest();
        if(!tx.initialize(connection,output))throw new IllegalStateException("UsbRequest TX");
    }
    public synchronized boolean queueRx(int slot){
        if(closed || slot<0 || slot>=slots || rx[slot]==null || rxBuffers[slot]==null)return false;
        rxBuffers[slot].clear();
        received[slot]=-1;
        try{return rx[slot].queue(rxBuffers[slot]);}
        catch(RuntimeException e){return false;}
    }
    public synchronized boolean queueTx(byte[] data){
        if(closed || tx==null || data==null || data.length==0)return false;
        txBuffer=ByteBuffer.allocateDirect(data.length);
        txBuffer.put(data);
        txBuffer.flip();
        txBytes=-1;
        try{return tx.queue(txBuffer);}
        catch(RuntimeException e){return false;}
    }
    public int waitDone(int timeoutMs){
        if(closed)return AsixDuplex.ERROR;
        try{
            int waitMs=Math.max(1,timeoutMs);
            UsbRequest done=connection.requestWait(waitMs);
            if(done==null)return AsixDuplex.ERROR;
            synchronized(this){
                if(done==tx){
                    txBytes=txBuffer==null?0:Math.max(0,txBuffer.position());
                    return AsixDuplex.TX_DONE;
                }
                for(int i=0;i<slots;i++){
                    if(done!=rx[i] || rxBuffers[i]==null || rxData[i]==null)continue;
                    ByteBuffer buffer=rxBuffers[i];
                    int n=Math.max(0,buffer.position());
                    if(n>rxData[i].length)n=rxData[i].length;
                    buffer.flip();
                    if(n>0)buffer.get(rxData[i],0,n);
                    received[i]=n;
                    buffer.clear();
                    return i;
                }
            }
            return AsixDuplex.STALE;
        }catch(TimeoutException e){
            return AsixDuplex.TIMEOUT;
        }catch(RuntimeException e){
            return AsixDuplex.ERROR;
        }
    }
    public synchronized int received(int slot){return slot<0 || slot>=slots?-1:received[slot];}
    public synchronized byte[] data(int slot){return slot<0 || slot>=slots?null:rxData[slot];}
    public synchronized int txBytes(){return txBytes;}
    public synchronized void cancelAll(){
        for(UsbRequest request:rx)if(request!=null)try{request.cancel();}catch(RuntimeException ignored){}
        if(tx!=null)try{tx.cancel();}catch(RuntimeException ignored){}
    }
    public synchronized void closeAll(){
        closed=true;
        for(int i=0;i<slots;i++){
            if(rx[i]==null)continue;
            try{rx[i].close();}catch(RuntimeException ignored){}
            rx[i]=null;
            rxBuffers[i]=null;
            rxData[i]=null;
            received[i]=-1;
        }
        if(tx!=null)try{tx.close();}catch(RuntimeException ignored){}
        txBuffer=null;
        txBytes=-1;
    }
}
