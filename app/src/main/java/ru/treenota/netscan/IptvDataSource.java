package ru.treenota.netscan;

import android.net.Uri;
import androidx.media3.common.C;
import androidx.media3.datasource.BaseDataSource;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import java.io.IOException;

/** Reads MPEG-TS from the existing IPTV pipe. Does not open USB or a second multicast socket. */
final class IptvDataSource extends BaseDataSource {
    private final IptvPipe pipe;
    private boolean opened;
    IptvDataSource(IptvPipe pipe){
        super(true);
        this.pipe=pipe;
    }
    static final class Factory implements DataSource.Factory {
        private final IptvPipe pipe;
        Factory(IptvPipe pipe){this.pipe=pipe;}
        public DataSource createDataSource(){return new IptvDataSource(pipe);}
    }
    public long open(DataSpec dataSpec){
        transferInitializing(dataSpec);
        opened=true;
        transferStarted(dataSpec);
        return C.LENGTH_UNSET;
    }
    public int read(byte[] buffer,int offset,int length) throws IOException {
        if(!opened)throw new IOException("Источник IPTV не открыт");
        if(length==0)return 0;
        try{
            int n=pipe.read(buffer,offset,length);
            if(n==-1)return C.RESULT_END_OF_INPUT;
            if(n>0)bytesTransferred(n);
            return n;
        }catch(InterruptedException e){
            Thread.currentThread().interrupt();
            throw new IOException("Чтение IPTV прервано");
        }
    }
    public Uri getUri(){return Uri.parse("iptv://live");}
    public void close(){
        if(opened){
            opened=false;
            transferEnded();
        }
    }
}
