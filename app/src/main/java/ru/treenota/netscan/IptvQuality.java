package ru.treenota.netscan;

/** Local receiver observations. No assumptions about the router or the decoder. */
final class IptvQuality {
    static final long SECOND=1_000_000_000L, PAUSE=SECOND/2, RECENT=30*SECOND;
    static final String STATUS="Состояние приёма · ", DETAIL="Наблюдение · ";
    static final String OK="Приём стабильный",BAD="Обнаружены сбои",INTERRUPTED="Приём прерван",
        STALLED="Пауза в потоке",TIMEOUT="Поток не обнаружен";
    static boolean warning(String status){
        return BAD.equals(status) || INTERRUPTED.equals(status) || STALLED.equals(status) || TIMEOUT.equals(status);
    }
    private long first,last,now,longest,lastIssue;
    private boolean started,issue;
    private int pauses;
    private String reason="";
    private IptvMeter.State state=IptvMeter.State.WAITING;

    void packet(long ns,boolean cc,boolean damaged,boolean rtpGap){
        if(!started){first=ns;started=true;}
        else{
            long gap=ns-last;
            longest=Math.max(longest,gap);
            if(gap>=PAUSE){
                pauses++;
                mark(ns,"Пауза "+gap/1_000_000+" мс");
            }
        }
        last=now=ns;
        state=IptvMeter.State.FLOWING;
        if(rtpGap)mark(ns,"Пропуск в нумерации RTP");
        if(cc)mark(ns,"Нарушена последовательность TS");
        if(damaged)mark(ns,"Повреждён пакет TS");
    }
    private void mark(long ns,String text){issue=true;lastIssue=ns;reason=text;}
    void tick(long ns,IptvMeter.State next){
        now=Math.max(now,ns);
        state=next;
    }
    private long silence(){return started?Math.max(0,now-last):0;}
    private boolean recent(){return issue && now-lastIssue<RECENT;}
    int pauses(){return pauses+(silence()>=PAUSE?1:0);}
    long maxMs(){return Math.max(longest,silence())/1_000_000;}
    String status(){
        if(state==IptvMeter.State.STOPPED)return "Приём остановлен";
        if(state==IptvMeter.State.TIMEOUT)return TIMEOUT;
        if(state==IptvMeter.State.INTERRUPTED)return INTERRUPTED;
        if(!started)return "Ожидание MPEG-TS";
        if(silence()>=PAUSE)return STALLED;
        if(recent())return BAD;
        if(last-first<5*SECOND)return "Проверяем поток";
        return OK;
    }
    String detail(){
        if(!started)return "Пока нет данных для оценки";
        if(silence()>=PAUSE)return "Без пакетов TS "+silence()/1_000_000+" мс";
        if(recent())return reason+" · "+(now-lastIssue)/SECOND+" с назад";
        long seconds=Math.min(30,(last-first)/SECOND);
        if(seconds<5)return "Наблюдение "+seconds+" из 5 с";
        return "Без замеченных сбоев за "+seconds+" с";
    }
}
