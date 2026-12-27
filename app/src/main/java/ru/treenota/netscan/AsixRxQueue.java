package ru.treenota.netscan;

/** Owns one RX queue generation. Recovery rebuilds requests without releasing USB. */
final class AsixRxQueue {
    interface Factory {
        AsixAsyncRx.Pipe open(int slots);
    }
    static final class Result {
        final boolean ok,skipped;
        final int beforeActive,afterActive,attempts;
        final long durationMs;
        final String text;
        Result(boolean ok,boolean skipped,int beforeActive,int afterActive,int attempts,long durationMs,String text){
            this.ok=ok;this.skipped=skipped;this.beforeActive=beforeActive;this.afterActive=afterActive;
            this.attempts=attempts;this.durationMs=durationMs;this.text=text;
        }
    }
    private final Factory factory;
    private final int slots;
    private AsixAsyncRx rx;
    private int generation=1;
    private boolean recovering,closed;
    private int attempts;
    private long lastRecoverAt;
    AsixRxQueue(Factory factory,int slots){
        this.factory=factory;
        this.slots=AsixRxDepth.clamp(slots);
    }
    synchronized AsixAsyncRx rx(){
        if(closed)return null;
        if(rx==null)rx=new AsixAsyncRx(factory.open(slots),slots,generation);
        return rx;
    }
    synchronized int generation(){return generation;}
    synchronized int attempts(){return attempts;}
    synchronized boolean recovering(){return recovering;}
    synchronized Result recover(String reason,boolean usbPresent,long nowMs){
        if(closed)return skip("очередь уже закрыта");
        if(recovering)return skip("восстановление уже идёт");
        if(!usbPresent)return skip("USB-устройство недоступно");
        if(attempts>=AsixRxRecover.MAX_ATTEMPTS)return skip("достигнут предел попыток");
        if(lastRecoverAt>0 && nowMs-lastRecoverAt<AsixRxRecover.COOLDOWN_MS)return skip("пауза между попытками");
        recovering=true;
        attempts++;
        lastRecoverAt=nowMs;
        long started=System.nanoTime();
        int before=rx==null?0:rx.active();
        try{
            if(rx!=null)rx.cancelAndClose();
            rx=null;
            generation++;
            rx=new AsixAsyncRx(factory.open(slots),slots,generation);
            if(!rx.prime()){
                long ms=(System.nanoTime()-started)/1000000L;
                return new Result(false,false,before,rx.active(),attempts,ms,
                    "Восстановление очереди · причина "+safe(reason)
                    +" · до активных "+before+" · после активных "+rx.active()
                    +" · "+ms+" мс · новые запросы не поставлены");
            }
            int after=rx.active();
            long ms=(System.nanoTime()-started)/1000000L;
            return new Result(after>0,false,before,after,attempts,ms,
                "Восстановление очереди · причина "+safe(reason)
                +" · до активных "+before+" · после активных "+after
                +" · поколение "+generation+" · "+ms+" мс · приём возобновлён");
        }catch(RuntimeException e){
            long ms=(System.nanoTime()-started)/1000000L;
            return new Result(false,false,before,0,attempts,ms,
                "Восстановление очереди · причина "+safe(reason)
                +" · до активных "+before+" · после активных 0 · "+ms
                +" мс · ошибка "+e.getClass().getSimpleName());
        }finally{
            recovering=false;
        }
    }
    synchronized void close(){
        closed=true;
        if(rx!=null){
            rx.cancelAndClose();
            rx=null;
        }
    }
    private Result skip(String why){
        return new Result(false,true,rx==null?0:rx.active(),rx==null?0:rx.active(),attempts,0,
            "Восстановление очереди пропущено · "+why);
    }
    private static String safe(String reason){return reason==null || reason.isEmpty()?"не указана":reason;}
}
