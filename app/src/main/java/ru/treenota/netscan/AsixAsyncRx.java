package ru.treenota.netscan;

/** Bounded asynchronous Bulk IN queue. Wait always has a timeout. */
final class AsixAsyncRx {
    static final int SLOTS=4;
    static final int TIMEOUT=-1, ERROR=-2, HALT=-3;
    interface Pipe {
        boolean queue(int slot);
        int waitDone(int timeoutMs);
        int received(int slot);
        byte[] data(int slot);
        void cancelAll();
        void closeAll();
    }
    static final class Packet {
        final int status,bytes;
        final byte[] data;
        Packet(int status,int bytes,byte[] data){this.status=status;this.bytes=bytes;this.data=data;}
    }
    private final Pipe pipe;
    private final boolean[] queued=new boolean[SLOTS];
    int queuedCount,completed,queueErrors,waitTimeouts,waitErrors,bytes;
    long cancelMs;
    private boolean closed;
    AsixAsyncRx(Pipe pipe){this.pipe=pipe;}
    Packet take(int timeoutMs){
        if(closed || LinkHub.haltIo)return new Packet(HALT,0,null);
        if(!fill())return new Packet(ERROR,0,null);
        int slot;
        try{slot=pipe.waitDone(Math.max(0,timeoutMs));}
        catch(RuntimeException e){waitErrors++;return new Packet(ERROR,0,null);}
        if(LinkHub.haltIo)return new Packet(HALT,0,null);
        if(slot==TIMEOUT){waitTimeouts++;return new Packet(TIMEOUT,0,null);}
        if(slot<0 || slot>=SLOTS){waitErrors++;return new Packet(ERROR,0,null);}
        queued[slot]=false;
        int n=pipe.received(slot);
        byte[] data=pipe.data(slot);
        if(n<0 || data==null){waitErrors++;return new Packet(ERROR,0,null);}
        completed++;
        bytes+=n;
        if(!pipe.queue(slot)){queueErrors++;return new Packet(n,n,data);}
        queued[slot]=true;
        queuedCount++;
        return new Packet(n,n,data);
    }
    void cancelAndClose(){
        if(closed)return;
        closed=true;
        long started=System.nanoTime();
        try{pipe.cancelAll();}catch(RuntimeException ignored){}
        for(int i=0;i<SLOTS+1;i++){
            int slot;
            try{slot=pipe.waitDone(200);}
            catch(RuntimeException e){break;}
            if(slot<0)break;
            if(slot<SLOTS)queued[slot]=false;
        }
        try{pipe.closeAll();}catch(RuntimeException ignored){}
        cancelMs=(System.nanoTime()-started)/1000000L;
    }
    String report(){
        return "Режим приёма · асинхронный UsbRequest"
            +"\nОчередь USB · поставлено "+queuedCount+" · завершено "+completed
            +" · байт "+bytes
            +"\nОшибки постановки в очередь "+queueErrors
            +" · тайм-ауты ожидания "+waitTimeouts
            +" · ошибки ожидания "+waitErrors
            +"\nОтмена запросов · "+cancelMs+" мс";
    }
    private boolean fill(){
        boolean any=false;
        for(int i=0;i<SLOTS;i++){
            if(queued[i]){any=true;continue;}
            if(!pipe.queue(i)){queueErrors++;continue;}
            queued[i]=true;
            queuedCount++;
            any=true;
        }
        return any;
    }
}
