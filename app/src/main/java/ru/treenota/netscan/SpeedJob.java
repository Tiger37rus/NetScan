package ru.treenota.netscan;

import java.util.ArrayList;
import java.util.List;

/** One Speedtest run. Stopping the test does not close the network session. */
final class SpeedJob {
    volatile boolean stop,done,keepSession=true;
    volatile String stage="Ожидание",reason="",server="",host="",ip="";
    volatile int port,streams=Iperf3.STREAMS,retx,timeouts,usbFail;
    volatile long downBytes,upBytes,downMs,upMs,rttMs,usbRx,usbTx;
    volatile double downMbps,upMbps;
    volatile boolean auto=true,manual;
    // A trace belongs to one direction only. Never feed an average back to the live dial.
    static final class Point {
        final float progress,mbps;
        final boolean upload;
        Point(long elapsedNs,float mbps,boolean upload){
            progress=Math.min(1f,elapsedNs/(Iperf3.SECONDS*1_000_000_000f));
            this.mbps=mbps;this.upload=upload;
        }
    }
    private final List<Point> samples=new ArrayList<>();
    private static final Point[] EMPTY=new Point[0];
    synchronized void sample(long elapsedNs,float mbps,boolean upload){
        if(stop || done)return;
        if(!samples.isEmpty() && samples.get(0).upload!=upload)samples.clear();
        samples.add(new Point(elapsedNs,mbps,upload));
    }
    synchronized Point[] chart(){
        return done || stop || samples.isEmpty()?EMPTY:samples.toArray(EMPTY);
    }
    synchronized void clearTrace(){samples.clear();}
    void finish(String why){
        if(done)return;
        reason=why==null?"":why;
        stage=reason.isEmpty()?"Готово":reason;
        done=true;stop=true;clearTrace();
    }
    static String number(double mbps){
        if(mbps<=0)return "—";
        if(mbps<0.01)return "<0,01";
        return String.format(java.util.Locale.ROOT,mbps<1?"%.2f":"%.1f",mbps).replace('.',',');
    }
    static String speed(double mbps){
        if(mbps<=0)return "—";
        return number(mbps)+" Мбит/с";
    }
}
