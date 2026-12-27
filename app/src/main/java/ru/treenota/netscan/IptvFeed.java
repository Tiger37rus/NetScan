package ru.treenota.netscan;

import android.os.ParcelFileDescriptor;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.OutputStream;

/** Feeds the existing MPEG-TS pipe into LibVLC through a local file descriptor. Nothing is written to disk. */
final class IptvFeed {
    private final IptvPipe source;
    private ParcelFileDescriptor readEnd,writeEnd;
    private Thread writer;
    private volatile boolean run;
    IptvFeed(IptvPipe source){this.source=source;}
    FileDescriptor open() throws IOException {
        close();
        ParcelFileDescriptor[] pair=ParcelFileDescriptor.createPipe();
        readEnd=pair[0];
        writeEnd=pair[1];
        run=true;
        writer=new Thread(this::pump,"iptv-vlc");
        writer.start();
        LinkHub.note("Плеер · передача MPEG-TS в LibVLC начата");
        return readEnd.getFileDescriptor();
    }
    void close(){
        run=false;
        closeQuiet(writeEnd);
        writeEnd=null;
        if(writer!=null){
            writer.interrupt();
            writer=null;
        }
        closeQuiet(readEnd);
        readEnd=null;
    }
    private void pump(){
        byte[] buf=new byte[188*40];
        try(OutputStream out=new ParcelFileDescriptor.AutoCloseOutputStream(writeEnd)){
            IptvInput in=new IptvInput(source);
            while(run){
                int n=in.read(buf,0,buf.length);
                if(n<0)break;
                out.write(buf,0,n);
            }
        }catch(IOException ignored){
        }finally{
            LinkHub.note("Плеер · передача MPEG-TS в LibVLC остановлена");
        }
    }
    private static void closeQuiet(ParcelFileDescriptor fd){
        if(fd==null)return;
        try{fd.close();}catch(IOException ignored){}
    }
}
