package ru.treenota.netscan;

/** MPEG-TS over RTP. Clock 90 kHz (RFC 2250), interarrival jitter per RFC 3550. */
final class IptvRtpStats {
    private int seq=-1,stamp,ssrc;
    private long arrival,missing;
    private double jitterMs;
    int received,lost;
    boolean measured;
    double jitterMs(){return jitterMs;}

    boolean accept(byte[] b,long now){
        int next=IptvServiceInfo.u16(b,2),ts=word(b,4),source=word(b,8);
        int delta=(next-seq)&65535;
        boolean gap=false;
        received++;
        if(seq<0 || source!=ssrc || (delta>=3000 && delta<65536-100)){
            missing=0;
            jitterMs=0;
            measured=false;
        }else if(delta==0 || delta>=65536-100){
            // A late packet can close a recent hole exactly once. Never move the high-water mark back.
            int back=65536-delta;
            if(back<64 && (missing&(1L<<back))!=0){
                missing&=~(1L<<back);
                lost--;
            }
            return false;
        }else{
            missing=delta>=64?0:missing<<delta;
            if(delta>1){
                gap=true;
                lost+=delta-1;
                missing|=delta>=64?~1L:(1L<<delta)-2;
            }
            // Signed subtraction wraps correctly for a 32-bit RTP timestamp.
            double diff=(now-arrival)/1_000_000.0-(ts-stamp)/90.0;
            jitterMs+=(Math.abs(diff)-jitterMs)/16;
            measured=true;
        }
        seq=next;stamp=ts;ssrc=source;arrival=now;
        return gap;
    }
    private static int word(byte[] b,int at){
        return (IptvServiceInfo.u16(b,at)<<16)|IptvServiceInfo.u16(b,at+2);
    }
}
