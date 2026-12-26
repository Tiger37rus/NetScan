package ru.treenota.netscan;

/** Holds the latest AX88179B snapshots and samples A/B. */
final class AsixSnapStore {
    static AsixSnap last, sampleA, sampleB;
    static final StringBuilder timeline=new StringBuilder();
    static synchronized void note(String line){
        if(line==null || line.isEmpty())return;
        timeline.append(System.nanoTime()/1_000_000L).append(" мс · ").append(line).append('\n');
    }
    static synchronized void keep(AsixSnap snap){
        if(snap==null)return;
        last=snap;
        LinkHub.note(snap.text().trim());
    }
    static synchronized String timelineText(){return timeline.toString();}
    static synchronized void saveA(){if(last!=null)sampleA=copy(last,"образец А");}
    static synchronized void saveB(){if(last!=null)sampleB=copy(last,"образец Б");}
    static synchronized String compare(){return AsixSnap.compare(sampleA,sampleB);}
    private static AsixSnap copy(AsixSnap source,String stage){
        AsixSnap snap=new AsixSnap(stage+" · "+source.stage,source.device,source.monoMs);
        snap.fields.addAll(source.fields);
        return snap;
    }
}
