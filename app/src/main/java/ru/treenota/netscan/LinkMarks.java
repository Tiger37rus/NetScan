package ru.treenota.netscan;

/** Monotonic timestamps for one connection. Intervals are not wall-clock times. */
final class LinkMarks {
    private final long origin;
    private final StringBuilder text=new StringBuilder();
    LinkMarks(long originNanos){origin=originNanos;}
    void mark(String name){
        if(name==null || name.isEmpty() || text.indexOf(name+" ·")>=0)return;
        long ms=(System.nanoTime()-origin)/1000000L;
        if(ms<0)ms=0;
        text.append(name).append(" · ").append(ms).append(" мс\n");
    }
    String report(){return text.toString();}
}
