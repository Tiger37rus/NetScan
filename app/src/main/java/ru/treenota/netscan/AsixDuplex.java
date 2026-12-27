package ru.treenota.netscan;

import java.util.ArrayDeque;
import java.util.Arrays;

/** UsbRequest RX/TX for AX88179B. Completions of IN and OUT are separated. */
final class AsixDuplex {
    static final int TIMEOUT=-1, ERROR=-2, HALT=-3, STALE=-4, TX_DONE=-5;
    static final int TX_TIMEOUT_MS=1200;
    interface Pipe {
        boolean queueRx(int slot);
        boolean queueTx(byte[] data);
        int waitDone(int timeoutMs);
        int received(int slot);
        byte[] data(int slot);
        int txBytes();
        void cancelAll();
        void closeAll();
    }
    static final class Packet {
        final int status,bytes;
        final byte[] data;
        Packet(int status,int bytes,byte[] data){this.status=status;this.bytes=bytes;this.data=data;}
    }
    private final Pipe pipe;
    private final int rxSlots;
    private final boolean sequential;
    private final boolean[] rxQueued;
    private final long[] rxQueuedAt;
    private final ArrayDeque<Packet> held=new ArrayDeque<>();
    private boolean txQueued;
    private long txQueuedAt;
    private boolean closed;
    int rxQueuedCount,rxCompleted,txQueuedCount,txCompleted,queueErrors,waitTimeouts,waitErrors,stale;
    int waitCalls,earlyTimeouts,cancels;
    long waitMs,rxDwellMs,txDwellMs,maxRxDwellMs,maxTxDwellMs;
    long firstRxErrorAt,firstTxErrorAt;
    int firstRxError=Integer.MIN_VALUE,firstTxError=Integer.MIN_VALUE,firstTxMs=-1;
    int cancelBeforeRx,cancelBeforeTx,cancelDrained,cancelTimeouts,cancelErrors;
    long cancelMs;
    boolean cancelComplete;
    AsixDuplex(Pipe pipe,int rxSlots,boolean sequential){
        this.pipe=pipe;
        this.rxSlots=Math.max(1,rxSlots);
        this.sequential=sequential;
        this.rxQueued=new boolean[this.rxSlots];
        this.rxQueuedAt=new long[this.rxSlots];
    }
    int rxSlots(){return rxSlots;}
    synchronized int activeRx(){
        int n=0;
        for(boolean slot:rxQueued)if(slot)n++;
        return n;
    }
    synchronized int activeTx(){return txQueued?1:0;}
    synchronized int active(){return activeRx()+activeTx();}
    synchronized Packet take(int timeoutMs){
        if(closed || LinkHub.haltIo)return new Packet(HALT,0,null);
        Packet ready=held.poll();
        if(ready!=null)return ready;
        if(sequential && txQueued && !awaitTx(TX_TIMEOUT_MS))return new Packet(ERROR,0,null);
        if(!fillRx())return new Packet(ERROR,0,null);
        return waitRx(timeoutMs);
    }
    synchronized int send(byte[] data,int timeoutMs){
        if(closed || LinkHub.haltIo || data==null)return -1;
        int limit=Math.max(1,timeoutMs);
        if(txQueued && !awaitTx(limit))return failTx(-1,limit);
        if(sequential && !releaseRx(limit))return failTx(-2,limit);
        if(!pipe.queueTx(data)){queueErrors++;return failTx(-3,0);}
        txQueued=true;
        txQueuedAt=System.nanoTime();
        txQueuedCount++;
        LinkHub.note("UsbRequest TX поставлен · активных RX "+activeRx()+" · TX 1");
        if(!awaitTx(limit))return failTx(-1,limit);
        int n=pipe.txBytes();
        return n<0?-1:n;
    }
    synchronized void cancelAndClose(){
        if(closed)return;
        closed=true;
        cancelBeforeRx=activeRx();
        cancelBeforeTx=activeTx();
        cancelDrained=0;
        cancelTimeouts=0;
        cancelErrors=0;
        cancelComplete=active()==0;
        long started=System.nanoTime();
        LinkHub.note("Отмена UsbRequest RX/TX · поток "+Thread.currentThread().getName()
            +" · активных RX "+cancelBeforeRx+" · TX "+cancelBeforeTx);
        try{pipe.cancelAll();cancels++;}catch(RuntimeException ignored){}
        int errors=0;
        while(active()>0){
            int slot;
            try{slot=pipe.waitDone(200);}
            catch(RuntimeException e){cancelErrors++;break;}
            if(slot==TIMEOUT){
                cancelTimeouts++;
                if(cancelTimeouts==1 || cancelTimeouts%5==0)
                    LinkHub.note("Ожидание завершения UsbRequest · активных RX "+activeRx()
                        +" · TX "+activeTx()+" · тайм-аутов "+cancelTimeouts);
                continue;
            }
            if(slot==ERROR){
                cancelErrors++;
                if(++errors>=3)break;
                continue;
            }
            if(slot==STALE)continue;
            if(slot==TX_DONE){
                if(txQueued){txQueued=false;cancelDrained++;noteTxDwell();}
                continue;
            }
            if(slot>=0 && slot<rxSlots && rxQueued[slot]){
                rxQueued[slot]=false;
                cancelDrained++;
            }
        }
        cancelComplete=active()==0;
        if(!cancelComplete)
            LinkHub.note("Завершение UsbRequest не подтверждено · осталось RX "+activeRx()+" · TX "+activeTx());
        try{pipe.closeAll();}catch(RuntimeException ignored){}
        Arrays.fill(rxQueued,false);
        txQueued=false;
        held.clear();
        cancelMs=(System.nanoTime()-started)/1000000L;
        LinkHub.note("Отмена UsbRequest закончена · "+cancelMs+" мс · снято "+cancelDrained
            +" · тайм-аутов "+cancelTimeouts+" · ошибок "+cancelErrors
            +" · все завершены "+(cancelComplete?"да":"нет"));
    }
    String report(){
        return "Режим обмена · "+(sequential?"последовательный UsbRequest":"UsbRequest RX/TX")
            +"\nОчередь RX · слотов "+rxSlots+" · активных "+activeRx()+" · поставлено "+rxQueuedCount
            +" · завершено "+rxCompleted
            +"\nОчередь TX · активных "+activeTx()+" · поставлено "+txQueuedCount
            +" · завершено "+txCompleted
            +"\nОшибки постановки "+queueErrors
            +" · тайм-ауты ожидания "+waitTimeouts
            +" · ошибки ожидания "+waitErrors
            +" · устаревшие завершения "+stale
            +"\nОжидание UsbRequest · вызовов "+waitCalls+" · фактически "+waitMs+" мс"
            +" · ранних тайм-аутов "+earlyTimeouts
            +"\nВремя RX в очереди · среднее "+(rxCompleted==0?0:rxDwellMs/rxCompleted)
            +" мс · наибольшее "+maxRxDwellMs+" мс"
            +"\nВремя TX в очереди · среднее "+(txCompleted==0?0:txDwellMs/txCompleted)
            +" мс · наибольшее "+maxTxDwellMs+" мс"
            +"\nПервая ошибка RX · "+(firstRxError==Integer.MIN_VALUE?"нет":firstRxError)
            +"\nПервая ошибка TX · "+(firstTxError==Integer.MIN_VALUE?"нет":firstTxError
                +(firstTxMs<0?"":" · "+firstTxMs+" мс"))
            +"\n"+cancelReport();
    }
    String cancelReport(){
        return "Очередь перед отменой · RX "+cancelBeforeRx+" · TX "+cancelBeforeTx
            +"\nСнято завершений после отмены · "+cancelDrained
            +"\nТайм-ауты ожидания завершения · "+cancelTimeouts
            +"\nОшибки ожидания завершения · "+cancelErrors
            +"\nВсе запросы завершены до закрытия · "+(cancelComplete?"да":"нет")
            +"\nОтмена запросов · "+cancelMs+" мс";
    }
    private boolean fillRx(){
        if(sequential && (txQueued || activeRx()>0 || !held.isEmpty()))return true;
        boolean any=false;
        int want=sequential?1:rxSlots;
        for(int i=0;i<want;i++){
            if(rxQueued[i]){any=true;continue;}
            if(!pipe.queueRx(i)){queueErrors++;continue;}
            rxQueued[i]=true;
            rxQueuedAt[i]=System.nanoTime();
            rxQueuedCount++;
            any=true;
        }
        return any || !held.isEmpty();
    }
    private Packet waitRx(int timeoutMs){
        int requested=Math.max(0,timeoutMs);
        long deadline=System.nanoTime()+requested*1_000_000L;
        int staleTries=0;
        while(true){
            if(closed || LinkHub.haltIo)return new Packet(HALT,0,null);
            Packet ready=held.poll();
            if(ready!=null)return ready;
            if(requested>0 && System.nanoTime()>=deadline){
                waitTimeouts++;
                return new Packet(TIMEOUT,0,null);
            }
            int remain=remain(deadline,requested);
            int slot=waitOnce(remain);
            if(slot==TIMEOUT){
                if(System.nanoTime()<deadline)continue;
                waitTimeouts++;
                return new Packet(TIMEOUT,0,null);
            }
            if(slot==HALT)return new Packet(HALT,0,null);
            if(slot==ERROR){noteRxError(ERROR);return new Packet(ERROR,0,null);}
            if(slot==TX_DONE){finishTx();continue;}
            Packet packet=acceptRx(slot);
            if(packet!=null)return packet;
            if(++staleTries>rxSlots*2){waitErrors++;return new Packet(ERROR,0,null);}
        }
    }
    private boolean awaitTx(int timeoutMs){
        long deadline=System.nanoTime()+Math.max(1,timeoutMs)*1_000_000L;
        while(txQueued){
            if(closed || LinkHub.haltIo)return false;
            if(System.nanoTime()>=deadline)return false;
            int remain=remain(deadline,timeoutMs);
            int slot=waitOnce(Math.max(1,remain));
            if(slot==TX_DONE){finishTx();return true;}
            if(slot==TIMEOUT)continue;
            if(slot==ERROR || slot==HALT)return false;
            if(slot==STALE)continue;
            Packet packet=acceptRx(slot);
            if(packet!=null)held.add(packet);
        }
        return true;
    }
    private boolean releaseRx(int timeoutMs){
        long deadline=System.nanoTime()+Math.max(1,timeoutMs)*1_000_000L;
        while(activeRx()>0){
            if(closed || LinkHub.haltIo)return false;
            if(System.nanoTime()>=deadline)return false;
            int remain=remain(deadline,timeoutMs);
            int slot=waitOnce(Math.max(1,remain));
            if(slot==TIMEOUT)continue;
            if(slot==ERROR || slot==HALT)return false;
            if(slot==TX_DONE){finishTx();continue;}
            if(slot==STALE)continue;
            Packet packet=acceptRx(slot);
            if(packet!=null)held.add(packet);
        }
        return true;
    }
    private Packet acceptRx(int slot){
        if(slot<0 || slot>=rxSlots || !rxQueued[slot]){stale++;return null;}
        rxQueued[slot]=false;
        int n=pipe.received(slot);
        byte[] live=pipe.data(slot);
        if(n<0 || live==null || n>live.length){waitErrors++;noteRxError(ERROR);return new Packet(ERROR,0,null);}
        byte[] copy=n==0?new byte[0]:Arrays.copyOf(live,n);
        rxCompleted++;
        noteRxDwell(slot);
        if(!sequential){
            if(!pipe.queueRx(slot))queueErrors++;
            else{
                rxQueued[slot]=true;
                rxQueuedAt[slot]=System.nanoTime();
                rxQueuedCount++;
            }
        }
        return new Packet(n,n,copy);
    }
    private void finishTx(){
        if(!txQueued)return;
        txQueued=false;
        txCompleted++;
        noteTxDwell();
    }
    private int waitOnce(int timeoutMs){
        int waitMsWanted=Math.max(1,timeoutMs);
        long waitedAt=System.nanoTime();
        int slot;
        try{slot=pipe.waitDone(waitMsWanted);}
        catch(RuntimeException e){waitErrors++;return ERROR;}
        int actual=(int)Math.max(0,(System.nanoTime()-waitedAt)/1_000_000L);
        waitCalls++;
        waitMs+=actual;
        if(slot==TIMEOUT && actual+1<waitMsWanted)earlyTimeouts++;
        return slot;
    }
    private static int remain(long deadline,int requested){
        int remain=(int)Math.max(0,(deadline-System.nanoTime())/1_000_000L);
        if(requested>0 && remain<1)return 1;
        return remain;
    }
    private int failTx(int rc,int ms){
        if(firstTxError==Integer.MIN_VALUE){
            firstTxError=rc;
            firstTxMs=Math.max(0,ms);
            firstTxErrorAt=System.nanoTime();
        }
        return -1;
    }
    private void noteRxError(int rc){
        if(firstRxError!=Integer.MIN_VALUE)return;
        firstRxError=rc;
        firstRxErrorAt=System.nanoTime();
    }
    private void noteRxDwell(int slot){
        long at=rxQueuedAt[slot];
        rxQueuedAt[slot]=0;
        if(at<=0)return;
        long dwell=Math.max(0,(System.nanoTime()-at)/1_000_000L);
        rxDwellMs+=dwell;
        if(dwell>maxRxDwellMs)maxRxDwellMs=dwell;
    }
    private void noteTxDwell(){
        if(txQueuedAt<=0)return;
        long dwell=Math.max(0,(System.nanoTime()-txQueuedAt)/1_000_000L);
        txQueuedAt=0;
        txDwellMs+=dwell;
        if(dwell>maxTxDwellMs)maxTxDwellMs=dwell;
    }
}
