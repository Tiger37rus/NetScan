package ru.treenota.netscan;

/** One live MPEG-TS buffer from the existing IPTV receiver. No second USB or multicast reader. */
final class IptvPipe implements IptvTap {
    private final byte[] buf=new byte[2*1024*1024];
    private int head,size;
    private boolean closed;
    private final IptvTs ts=new IptvTs();
    int droppedBytes;
    synchronized void open(){
        closed=false;
        head=size=droppedBytes=0;
        ts.reset();
        notifyAll();
    }
    synchronized void clear(){
        head=size=0;
        ts.reset();
        notifyAll();
    }
    synchronized void close(){
        closed=true;
        head=size=0;
        notifyAll();
    }
    synchronized boolean closed(){return closed;}
    synchronized int available(){return size;}
    public synchronized void payload(byte[] udp,long nowNs){
        byte[] media=ts.media(udp);
        ts.feed(udp);
        if(closed || media.length==0)return;
        int room=buf.length-size;
        if(media.length>room){
            int drop=((media.length-room+187)/188)*188;
            drop=Math.min(drop,size-(size%188));
            if(drop>0){
                head=(head+drop)%buf.length;
                size-=drop;
                droppedBytes+=drop;
            }
        }
        int n=Math.min(media.length,buf.length-size);
        n-=n%188;
        for(int i=0;i<n;i++)buf[(head+size+i)%buf.length]=media[i];
        size+=n;
        notifyAll();
    }
    synchronized int read(byte[] out,int offset,int length) throws InterruptedException{
        while(size==0 && !closed)wait();
        if(size==0)return -1;
        int n=Math.min(length,size);
        for(int i=0;i<n;i++){
            out[offset+i]=buf[head];
            head=(head+1)%buf.length;
        }
        size-=n;
        return n;
    }
    synchronized boolean encrypted(){return ts.encrypted;}
    synchronized String video(){return ts.video();}
    synchronized String audio(){return ts.audio();}
    synchronized String allVideo(){return ts.allVideo();}
    synchronized String allAudio(){return ts.allAudio();}
}
