package ru.treenota.netscan;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.*;
import static ru.treenota.netscan.IptvServiceInfoTest.*;

public class IptvServiceNamesTest {
    private static byte[] sdt(int ts,int id,String title){
        byte[] text=title.getBytes(StandardCharsets.UTF_8);
        int[] body=new int[14+text.length];
        int[] head={0,1,255,0,id,255,128,6+text.length,72,4+text.length,1,0,1+text.length,21};
        System.arraycopy(head,0,body,0,head.length);
        for(int i=0;i<text.length;i++)body[14+i]=text[i];
        byte[] b=section(66,ts,body);
        b[1]|=64;
        stamp(b);
        return psi(17,0,b);
    }

    @Test public void actualServiceMayArriveBeforePat(){
        IptvServiceInfo info=new IptvServiceInfo();
        info.feed(sdt(11,1,"Мой канал"));
        assertEquals("",info.name());
        info.feed(pat());
        assertEquals("Мой канал",info.name());
    }
    @Test public void rejectsWrongTransportServiceAndCrc(){
        IptvServiceInfo info=new IptvServiceInfo();
        info.feed(pat());
        info.feed(sdt(12,1,"Чужой"));
        byte[] wrong=sdt(11,2,"Второй");wrong[3]++;info.feed(wrong);
        byte[] bad=sdt(11,1,"Ошибка");bad[3]+=2;bad[12]++;info.feed(bad);
        assertEquals("",info.name());
    }
    @Test public void handlesCyrillicSelectorsAndUnsafeText(){
        byte[] b={1,(byte)0xbc,(byte)0xc2,(byte)0xc1};
        assertEquals("МТС",IptvServiceNames.decode(b,0,b.length));
        assertEquals("",IptvServiceNames.decode(new byte[]{21,(byte)0xff},0,2));
        assertEquals("Кино HD",IptvServiceNames.clean("  Ки\u202eно\n\tHD "));
        assertEquals(63,IptvServiceNames.clean("a".repeat(63)+"🎬").length());
    }
    @Test public void searchAndBulkAddKeepLocalEdits(){
        IptvScan.Probe p=new IptvScan.Probe("239.1.1.1",1234);
        p.accept(pat(),1);p.accept(sdt(11,1,"Кино"),1000);
        IptvScanHit hit=new IptvAutoHit(p.hit(),"test").scanHit();
        IptvList list=new IptvList("local","Каналы");
        assertEquals("Кино",hit.title(list));
        assertEquals(1,IptvScan.addConfirmed(list,Collections.singletonList(hit)));
        assertEquals("Кино",list.channels.get(0).name);
        list.channels.set(0,new IptvChannel("Своё",hit.group,hit.port,IptvChannel.Kind.UDP,"",""));
        assertEquals("Своё",hit.title(list));
        assertEquals(0,IptvScan.addConfirmed(list,Collections.singletonList(hit)));
        assertEquals("Своё",list.channels.get(0).name);
    }
    @Test public void announcementNeedsSamePortAndGroup(){
        IptvAutoJob job=new IptvAutoJob(1);
        IptvAutoHit hit=new IptvAutoHit("239.1.1.1",1234,"","TS",true,false,"","",pat(),1);
        job.addStream(hit);
        job.addService(new IptvAutoService("Другой",hit.group,1235,"","SAP/SDP",false));
        assertEquals(hit.key(),hit.scanHit().channel().name);
        job.addService(new IptvAutoService("Местный",hit.group,1234,"","SAP/SDP",false));
        assertEquals("Местный",hit.scanHit().channel().name);
        hit.note(sdt(11,1,"Из потока"),2000000);
        assertEquals("Из потока",hit.scanHit().channel().name);
    }
}
