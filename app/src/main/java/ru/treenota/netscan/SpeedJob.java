package ru.treenota.netscan;

import java.util.ArrayList;
import java.util.List;

/** One Speedtest run. Stopping the test does not close the network session. */
final class SpeedJob {
    volatile boolean stop,done,keepSession=true;
    volatile String stage="Ожидание",reason="",server="",host="",ip="";
    volatile int port,streams=Iperf3.STREAMS,retx,timeouts,usbFail;
    volatile long downBytes,upBytes,downMs,upMs,rttMs,usbRx,usbTx;
    volatile double liveMbps,downMbps,upMbps;
    volatile boolean auto=true,manual;
    final List<Float> samples=new ArrayList<>();
    void sample(float mbps){
        liveMbps=mbps;
        synchronized(samples){
            samples.add(mbps);
            if(samples.size()>120)samples.remove(0);
        }
    }
    float[] chart(){
        synchronized(samples){
            float[] out=new float[samples.size()];
            for(int i=0;i<out.length;i++)out[i]=samples.get(i);
            return out;
        }
    }
    void finish(String why){
        if(done)return;
        reason=why==null?"":why;
        stage=reason.isEmpty()?"Готово":reason;
        done=true;stop=true;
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
