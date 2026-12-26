package ru.treenota.netscan;

/** Assembles a complete trial journal before any screen limit is applied. */
final class JournalExport {
    static String pendingAndStored(String stored,String pending){
        String left=stored==null?"":stored;
        String right=pending==null?"":pending;
        return left+right;
    }
    static String lastTrial(String full){
        if(full==null || full.isEmpty())return "";
        int at=full.lastIndexOf("=== Испытание ");
        return at<0?full:full.substring(at);
    }
    static String header(String version,int build,String id,String started,String finished,String why,String counters){
        return "NetScan "+version+" · build "+build
            +"\nИспытание "+id
            +"\nНачало "+started
            +"\nЗавершение "+(finished==null||finished.isEmpty()?"ещё идёт":finished)
            +"\nПричина "+(why==null||why.isEmpty()?"не указана":why)
            +"\n"+(counters==null?"":counters)+"\n";
    }
}
