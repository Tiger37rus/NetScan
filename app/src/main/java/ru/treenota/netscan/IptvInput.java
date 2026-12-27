package ru.treenota.netscan;

import java.io.IOException;
import java.io.InputStream;

/** Blocking MPEG-TS stream from the existing IPTV pipe. Does not open USB or multicast. */
final class IptvInput extends InputStream {
    private final IptvPipe pipe;
    private final byte[] one=new byte[1];
    IptvInput(IptvPipe pipe){this.pipe=pipe;}
    public int read() throws IOException {
        int n=read(one,0,1);
        return n<0?-1:one[0]&255;
    }
    public int read(byte[] buffer,int offset,int length) throws IOException {
        if(length==0)return 0;
        try{
            return pipe.read(buffer,offset,length);
        }catch(InterruptedException e){
            Thread.currentThread().interrupt();
            throw new IOException("Чтение IPTV прервано");
        }
    }
}
