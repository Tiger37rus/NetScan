package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class OperatorEarlyTest {
    private byte[] offer(byte[] request,String ip,String server,String gateway,String dns){
        byte[] b=request.clone();
        b[29]=1;b[26]=10;
        Dhcp.put(b,24,0);
        Dhcp.put(b,24,~Dhcp.sum(b,14,20,0));
        Dhcp.put(b,34,67);Dhcp.put(b,36,68);
        b[42]=2;
        putIp(b,58,ip);
        byte[] mask=new byte[]{-1,-1,-1,0};
        byte[] srv=ipBytes(server),gw=ipBytes(gateway),dn=ipBytes(dns);
        byte[] options=new byte[]{53,1,2,54,4,srv[0],srv[1],srv[2],srv[3],
            1,4,mask[0],mask[1],mask[2],mask[3],
            3,4,gw[0],gw[1],gw[2],gw[3],
            6,4,dn[0],dn[1],dn[2],dn[3],-1};
        System.arraycopy(options,0,b,282,options.length);
        return b;
    }
    private static void putIp(byte[] b,int at,String ip){System.arraycopy(ipBytes(ip),0,b,at,4);}
    private static byte[] ipBytes(String ip){
        String[] p=ip.split("\\.");
        return new byte[]{(byte)Integer.parseInt(p[0]),(byte)Integer.parseInt(p[1]),
            (byte)Integer.parseInt(p[2]),(byte)Integer.parseInt(p[3])};
    }

    @Test public void homeLanStopsWithoutDiscoverRetryOrRequest(){
        long[] time={0};
        int[] discover={0},request={0};
        byte[][] sent=new byte[1][];
        Dhcp dhcp=new Dhcp((buf,t)->{
            time[0]+=t*1000000L;
            if(sent[0]==null)return -1;
            byte[] b=offer(sent[0],"192.168.1.20","192.168.1.1","192.168.1.1","192.168.1.1");
            System.arraycopy(b,0,buf,0,b.length);
            return b.length;
        },q->{
            if(q.length>284 && q[284]==1)discover[0]++;
            if(q.length>284 && q[284]==3)request[0]++;
            sent[0]=q;return q.length;
        },new CableRun(CableRun.Mode.OPERATOR,s->{}),null,()->time[0]);
        dhcp.read(new byte[2048],5000);
        assertTrue(dhcp.lanEarly());
        assertEquals(1,discover[0]);
        assertEquals(0,request[0]);
        assertTrue(dhcp.summary().startsWith("Локальная сеть"));
        assertTrue(dhcp.summary().contains("Поиск PPPoE не выполнялся"));
        assertFalse(dhcp.summary().contains("PPPoE не обнаружено"));
    }

    @Test public void operatorScanSkipsPadiOnLan(){
        long[] time={0};
        int[] padi={0};
        byte[][] sent=new byte[1][];
        CableRun run=new CableRun(CableRun.Mode.OPERATOR,s->{});
        Dhcp dhcp=new Dhcp((buf,t)->{
            time[0]+=t*1000000L;
            if(sent[0]==null || Dhcp.word(sent[0],12)!=0x0800)return -1;
            byte[] b=offer(sent[0],"192.168.1.20","192.168.1.1","192.168.1.1","192.168.1.1");
            System.arraycopy(b,0,buf,0,b.length);
            return b.length;
        },q->{
            if(q.length>13 && Dhcp.word(q,12)==0x8863)padi[0]++;
            sent[0]=q;return q.length;
        },run,new byte[]{2,0,0,0,0,1},()->time[0]);
        OperatorScan scan=new OperatorScan(dhcp,new PppoeDiscovery((buf,t)->{
            time[0]+=t*1000000L;return -1;
        },q->{
            if(q.length>13 && Dhcp.word(q,12)==0x8863)padi[0]++;
            return q.length;
        },run,new byte[]{2,0,0,0,0,1},()->time[0]),run);
        scan.read(new byte[2048],5000);
        assertEquals(0,padi[0]);
        assertTrue(scan.summary().startsWith("Локальная сеть"));
    }

    @Test public void mtsOfferKeepsFullWindow(){
        long[] time={0};
        int[] discover={0};
        byte[][] sent=new byte[1][];
        Dhcp dhcp=new Dhcp((buf,t)->{
            time[0]+=t*1000000L;
            if(sent[0]==null)return -1;
            byte[] b=offer(sent[0],"100.85.29.196","100.85.128.1","10.0.0.1","1.1.1.1");
            System.arraycopy(b,0,buf,0,b.length);
            return b.length;
        },q->{discover[0]++;sent[0]=q;return q.length;},
            new CableRun(CableRun.Mode.OPERATOR,s->{}),null,()->time[0]);
        dhcp.read(new byte[2048],5000);
        assertFalse(dhcp.lanEarly());
        assertTrue(dhcp.summary().contains("100.85.29.196"));
        assertFalse(dhcp.summary().startsWith("Локальная сеть"));
    }
}
