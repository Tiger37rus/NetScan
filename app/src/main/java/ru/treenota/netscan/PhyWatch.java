package ru.treenota.netscan;

/** Live PHY status from the USB connection that already owns the adapter. */
final class PhyWatch {
    interface Reader { String read(); }
    static final long PERIOD_NS=1_000_000_000L;
    private final Reader reader;
    private long lastNs;
    PhyWatch(Reader reader){this.reader=reader;}
    String poll(CableRun run,long nowNs){
        if(reader==null || run==null)return run==null?"":run.link;
        if(lastNs!=0 && nowNs-lastNs<PERIOD_NS)return run.link;
        lastNs=nowNs;
        String next;
        try{next=reader.read();}catch(RuntimeException e){next=run.link;}
        if(next==null || next.isEmpty() || next.equals(run.link))return run.link;
        String previous=run.link;
        run.link=next;
        LinkHub.note("Линк · "+next);
        if(LinkSight.physicalDown(next) && !LinkSight.physicalDown(previous))
            LinkHub.note("Ожидание линка. DHCP-сессия сохраняется.");
        if(LinkSight.physicalUp(next) && LinkSight.physicalDown(previous))
            LinkHub.note("Восстановление подключения.");
        return next;
    }
    static boolean down(CableRun run){
        return run!=null && LinkSight.physicalDown(run.link);
    }
}
