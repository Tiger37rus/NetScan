package ru.treenota.netscan;

import java.util.Arrays;

/** Bounded asynchronous Bulk IN queue. Wait always has a timeout. */
final class AsixAsyncRx {
    static final int SLOTS=4;
    static final int TIMEOUT=-1, ERROR=-2, HALT=-3, STALE=-4;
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
    private final int slots;
    private final int generation;
    private final boolean[] queued;
    private final long[] queuedAt;
    int queuedCount,completed,queueErrors,waitTimeouts,waitErrors,stale,bytes;
    int waitCalls,earlyTimeouts,requeues,emptyCompletions;
    long waitMs,queueDwellMs,maxQueueDwellMs,rxStoppedAt;
    int cancelBefore,cancelDrained,cancelTimeouts,cancelErrors;
    long cancelMs;
    boolean cancelComplete;
    private boolean closed;
    AsixAsyncRx(Pipe pipe){this(pipe,SLOTS,1);}
    AsixAsyncRx(Pipe pipe,int slots,int generation){
        this.pipe=pipe;
        this.slots=AsixRxDepth.clamp(slots);
        this.generation=generation;
        this.queued=new boolean[this.slots];
        this.queuedAt=new long[this.slots];
    }
    int slots(){return slots;}
    int generation(){return generation;}
    synchronized int active(){
        int n=0;
        for(boolean slot:queued)if(slot)n++;
        return n;
    }
    synchronized boolean prime(){return !closed && fill();}
    synchronized Packet take(int timeoutMs){
        if(closed || LinkHub.haltIo)return new Packet(HALT,0,null);
        if(!fill())return new Packet(ERROR,0,null);
        int requested=Math.max(0,timeoutMs);
        long deadline=System.nanoTime()+requested*1_000_000L;
        int staleTries=0;
        while(true){
            if(closed || LinkHub.haltIo)return new Packet(HALT,0,null);
            long now=System.nanoTime();
            int remain=(int)Math.max(0,(deadline-now)/1_000_000L);
            if(requested>0 && remain<1){
                if(now>=deadline){waitTimeouts++;return new Packet(TIMEOUT,0,null);}
                remain=1;
            }
            long waitedAt=System.nanoTime();
            int slot;
            try{slot=pipe.waitDone(remain);}
            catch(RuntimeException e){waitErrors++;return new Packet(ERROR,0,null);}
            int actual=(int)Math.max(0,(System.nanoTime()-waitedAt)/1_000_000L);
            waitCalls++;
            waitMs+=actual;
            if(LinkHub.haltIo)return new Packet(HALT,0,null);
            if(slot==TIMEOUT){
                if(actual+1<remain && System.nanoTime()<deadline){earlyTimeouts++;continue;}
                waitTimeouts++;
                return new Packet(TIMEOUT,0,null);
            }
            if(slot==STALE || slot<0 || slot>=slots || !queued[slot]){
                stale++;
                if(++staleTries>slots*2 || remain<=0){waitErrors++;return new Packet(ERROR,0,null);}
                continue;
            }
            queued[slot]=false;
            int n=pipe.received(slot);
            byte[] live=pipe.data(slot);
            if(n<0 || live==null || n>live.length){waitErrors++;return new Packet(ERROR,0,null);}
            byte[] copy=n==0?new byte[0]:Arrays.copyOf(live,n);
            completed++;
            if(n==0)emptyCompletions++;
            noteDwell(slot);
            bytes+=n;
            if(!pipe.queue(slot)){queueErrors++;return new Packet(n,n,copy);}
            markQueued(slot);
            queuedCount++;
            requeues++;
            return new Packet(n,n,copy);
        }
    }
    synchronized void cancelAndClose(){
        if(closed)return;
        closed=true;
        cancelBefore=active();
        cancelDrained=0;
        cancelTimeouts=0;
        cancelErrors=0;
        cancelComplete=cancelBefore==0;
        long started=System.nanoTime();
        LinkHub.note("Отмена UsbRequest · поток "+Thread.currentThread().getName()
            +" · активных до отмены "+cancelBefore+" · слотов "+slots);
        try{pipe.cancelAll();}catch(RuntimeException ignored){}
        int errors=0;
        while(active()>0){
            int slot;
            try{slot=pipe.waitDone(200);}
            catch(RuntimeException e){cancelErrors++;break;}
            if(slot==TIMEOUT){
                cancelTimeouts++;
                if(cancelTimeouts==1 || cancelTimeouts%5==0)
                    LinkHub.note("Ожидание завершения UsbRequest · активных "+active()
                        +" · тайм-аутов ожидания "+cancelTimeouts);
                continue;
            }
            if(slot==ERROR){
                cancelErrors++;
                if(++errors>=3)break;
                continue;
            }
            if(slot==STALE)continue;
            if(slot>=0 && slot<slots && queued[slot]){
                queued[slot]=false;
                cancelDrained++;
            }
        }
        cancelComplete=active()==0;
        if(!cancelComplete)
            LinkHub.note("Завершение UsbRequest не подтверждено · осталось активных "+active());
        try{pipe.closeAll();}catch(RuntimeException ignored){}
        Arrays.fill(queued,false);
        cancelMs=(System.nanoTime()-started)/1000000L;
        LinkHub.note("Отмена UsbRequest закончена · "+cancelMs+" мс · снято "+cancelDrained
            +" из "+cancelBefore+" · тайм-аутов "+cancelTimeouts
            +" · ошибок "+cancelErrors+" · все завершены "+(cancelComplete?"да":"нет"));
    }
    String cancelReport(){
        return "Очередь перед отменой · активных "+cancelBefore
            +"\nСнято завершений после отмены · "+cancelDrained
            +"\nТайм-ауты ожидания завершения · "+cancelTimeouts
            +"\nОшибки ожидания завершения · "+cancelErrors
            +"\nВсе запросы завершены до закрытия · "+(cancelComplete?"да":"нет")
            +"\nОтмена запросов · "+cancelMs+" мс";
    }
    String report(){
        return "Режим приёма · асинхронный UsbRequest"
            +"\nОчередь USB · слотов "+slots+" · активных "+active()+" · поставлено "+queuedCount
            +" · завершено "+completed+" · байт "+bytes
            +"\nОшибки постановки в очередь "+queueErrors
            +" · тайм-ауты ожидания "+waitTimeouts
            +" · ошибки ожидания "+waitErrors
            +" · устаревшие завершения "+stale
            +"\nОжидание UsbRequest · вызовов "+waitCalls
            +" · фактически "+waitMs+" мс"
            +" · ранних тайм-аутов "+earlyTimeouts
            +" · повторных постановок "+requeues
            +" · пустых завершений "+emptyCompletions
            +"\nВремя в очереди · среднее "+(completed==0?0:queueDwellMs/completed)
            +" мс · наибольшее "+maxQueueDwellMs+" мс"
            +"\n"+cancelReport()
            +"\nПоколение очереди · "+generation;
    }
    private boolean fill(){
        boolean any=false;
        for(int i=0;i<slots;i++){
            if(queued[i]){any=true;continue;}
            if(!pipe.queue(i)){queueErrors++;continue;}
            markQueued(i);
            queuedCount++;
            any=true;
        }
        return any;
    }
    private void markQueued(int slot){
        queued[slot]=true;
        queuedAt[slot]=System.nanoTime();
    }
    private void noteDwell(int slot){
        long at=queuedAt[slot];
        queuedAt[slot]=0;
        if(at<=0)return;
        long dwell=Math.max(0,(System.nanoTime()-at)/1_000_000L);
        queueDwellMs+=dwell;
        if(dwell>maxQueueDwellMs)maxQueueDwellMs=dwell;
    }
}
