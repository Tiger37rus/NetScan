package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;
import static ru.treenota.netscan.Dhcp.*;
import java.util.*;

public class PppSessionTest {
    final byte[] peer={2,0,0,0,0,9,2,0,0,0,0,1};
    final List<String> stages=new ArrayList<>();
    final CableRun run=new CableRun(CableRun.Mode.ONLINE,stages::add);
    final Queue<byte[]> queue=new ArrayDeque<>();
    int writes,auth,echo,pings;
    long now;
    boolean deny,drop,stop,remote;
    byte[] packet(int proto,int code,int id,byte... data){
        byte[] b=new byte[Math.max(60,26+data.length)];
        System.arraycopy(peer,0,b,6,6);System.arraycopy(peer,6,b,0,6);
        put(b,12,0x8864);b[14]=17;put(b,16,123);put(b,18,6+data.length);
        put(b,20,proto);b[22]=(byte)code;b[23]=(byte)id;put(b,24,4+data.length);
        System.arraycopy(data,0,b,26,data.length);return b;
    }
    int send(byte[] b){
        writes++;
        int proto=word(b,20),id=b[23]&255;
        if(proto==0xc023 || proto==0xc223){
            auth++;
            if(proto==0xc023)assertArrayEquals(new byte[]{1,97,1,98},Arrays.copyOfRange(b,26,30));
            else{
                assertEquals(7,id);assertEquals(16,b[26]);assertEquals(97,b[43]);
                try{
                    assertArrayEquals(java.security.MessageDigest.getInstance("MD5").digest(new byte[]{7,98,1,2,3}),
                        Arrays.copyOfRange(b,27,43));
                }catch(Exception e){throw new AssertionError(e);}
            }
            queue.add(packet(proto,(proto==0xc023?2:3)+(deny?1:0),id,(byte)0));
        }else if(proto==0x8021 && b[22]==1){
            if(id==1){
                queue.add(packet(proto,1,5,new byte[]{3,6,10,0,0,1}));
                queue.add(packet(proto,3,id,new byte[]{3,6,10,0,0,9,-127,6,1,1,1,1,-125,6,8,8,8,8}));
            }else queue.add(packet(proto,2,id,Arrays.copyOfRange(b,26,22+word(b,24))));
        }else if(proto==0xc021 && b[22]==9){
            echo++;
            if(!drop)queue.add(packet(proto,10,id,new byte[4]));
        }else if(proto==0x21){
            pings++;
            byte[] r=b.clone();
            System.arraycopy(peer,0,r,6,6);System.arraycopy(peer,6,r,0,6);
            r[37]=1;r[41]=9;r[42]=0;put(r,44,0);put(r,44,~sum(r,42,24,0));
            queue.add(r);
        }
        return b.length;
    }
    int read(byte[] b,int wait){
        now+=queue.isEmpty()?wait*1000000L:1000000L;
        assertTrue(now<80000000000L);
        if(queue.isEmpty() && run.ready){
            if(remote){
                byte[] p=packet(0,0,0);put(p,12,0x8863);p[15]=(byte)0xa7;put(p,18,0);queue.add(p);
            }else if(!drop && pings==0)run.requestPing();
            else if(!drop && echo>0)run.cancel();
        }
        if(queue.isEmpty())return -1;
        byte[] frame=queue.remove();System.arraycopy(frame,0,b,0,frame.length);return frame.length;
    }
    String start(String method,boolean allow){
        run.login=new PppLogin("a","b",allow);
        if(method.equals("CHAP-MD5"))queue.add(packet(0xc223,1,7,new byte[]{3,1,2,3}));
        return new PppSession(run,this::read,this::send,()->now,peer,123).connect(new byte[2048],method);
    }
    @Test public void diagnosticAuthStopsAfterAddress(){
        CableRun check=new CableRun(CableRun.Mode.AUTH,stages::add);
        check.login=new PppLogin("a","b",true);
        PppSessionTest host=this;
        String s=new PppSession(check,host::read,host::send,()->now,peer,123).connect(new byte[2048],"PAP");
        assertTrue(s.contains("Авторизация успешна"));
        assertTrue(s.contains("10.0.0.9"));
        assertTrue(s.contains("Интернет телефону не предоставлялся"));
        assertTrue(s.contains("Сессия завершена после проверки"));
        assertEquals(0,pings);
        assertEquals(0,echo);
        assertEquals(0,check.login.password[0]);
    }
    @Test public void diagnosticAuthDoesNotRetryAfterReject(){
        deny=true;
        CableRun check=new CableRun(CableRun.Mode.AUTH,stages::add);
        check.login=new PppLogin("a","b",false);
        queue.add(packet(0xc223,1,7,new byte[]{3,1,2,3}));
        String s=new PppSession(check,this::read,this::send,()->now,peer,123).connect(new byte[2048],"CHAP-MD5");
        assertTrue(s.contains("отклонил"));
        assertEquals(1,auth);
    }
    @Test public void chapToPing(){
        String s=start("CHAP-MD5",false);
        assertTrue(s.contains("10.0.0.9"));assertTrue(s.contains("1.1.1.1, 8.8.8.8"));
        assertTrue(s.contains("3 из 3"));assertEquals(1,echo);assertEquals(3,pings);
        assertEquals(0,run.login.password[0]);
    }
    @Test public void papOptIn(){assertTrue(start("PAP",true).contains("10.0.0.9"));}
    @Test public void papForbidden(){assertTrue(start("PAP",false).contains("не разрешена"));assertEquals(0,writes);}
    @Test public void unsupported(){start("EAP",true);assertEquals(0,writes);}
    @Test public void rejectedOnce(){deny=true;assertTrue(start("CHAP-MD5",false).contains("отклонил"));assertEquals(1,writes);}
    @Test public void lost(){drop=true;assertTrue(start("PAP",true).contains("перестал"));assertEquals(3,echo);}
    @Test public void terminated(){remote=true;assertTrue(start("PAP",true).contains("Провайдер завершил"));}
    @Test public void cancelStopsSession(){
        run.login=new PppLogin("a","b",true);
        queue.add(packet(0xc023,2,1,(byte)0));
        run.cancel();
        String s=new PppSession(run,this::read,this::send,()->now,peer,123).connect(new byte[2048],"PAP");
        assertTrue(s.contains("отменено") || s.contains("завершён"));
        assertTrue(s.contains("Ethernet RX"));
    }
    @Test public void cancelAfterAuthKeepsUiReason(){
        String s=start("PAP",true);
        assertTrue(s.contains("завершён") || s.contains("отменено"));
        assertTrue(s.contains("Session"));
        assertTrue(s.contains("последний вход") || s.contains("IPv4"));
        assertTrue(s.contains("Echo TX") || s.contains("Echo RX") || s.contains("LCP"));
    }
    @Test public void cancelDuringAuth(){
        run.login=new PppLogin("a","b",true);
        queue.add(packet(0xc023,2,1,(byte)0));
        String s=new PppSession(run, (b,wait)->{run.cancel();return -1;}, this::send, ()->now, peer, 123)
            .connect(new byte[2048],"PAP");
        assertTrue(s.contains("отменено"));
    }
    @Test public void noDnsAndWrongAck(){
        Ipcp ip=new Ipcp();
        ip.reply(4,1,Arrays.copyOfRange(ip.request(),6,18));
        assertEquals(6,ip.request().length);
        ip.reply(3,2,new byte[]{3,6,10,0,0,3});
        ip.reply(2,2,ip.request());assertFalse(ip.ours);
        ip.reply(2,3,ip.request());assertTrue(ip.ours);assertFalse(ip.open());
        assertEquals(4,ip.peer(new byte[]{2,2}));
        assertEquals(2,ip.peer(new byte[0]));assertTrue(ip.open());
    }

    @Test public void fromDiscoveryToRelease(){
        run.login=new PppLogin("a","b",false);
        int[] closed={0};
        PppoeDiscovery discovery=new PppoeDiscovery(this::read,b->{
            if(word(b,12)==0x8863){
                int code=b[15]&255;
                if(code==0xa7){assertEquals(123,word(b,16));closed[0]++;return b.length;}
                byte[] reply=b.clone();
                System.arraycopy(peer,6,reply,0,6);System.arraycopy(peer,0,reply,6,6);
                if(code==9){
                    reply[15]=7;put(reply,18,22);put(reply,36,0x102);put(reply,38,2);
                    reply[40]=65;reply[41]=67;
                }else{assertEquals(0x19,code);reply[15]=0x65;put(reply,16,123);}
                queue.add(reply);
            }else if(word(b,20)==0xc021 && b[22]==1){
                queue.add(packet(0xc021,1,8,new byte[]{3,5,(byte)0xc2,0x23,5}));
                queue.add(packet(0xc021,2,b[23],Arrays.copyOfRange(b,26,30)));
                queue.add(packet(0xc223,1,7,new byte[]{3,1,2,3}));
            }else if(word(b,20)!=0xc021 || b[22]!=2)return send(b);
            return b.length;
        },run,Arrays.copyOfRange(peer,6,12),()->now);
        EcmTrialTest.Fake port=new EcmTrialTest.Fake();
        String report=EcmTrial.run(port,new StringBuilder(),discovery);
        assertTrue(report,report.contains("10.0.0.9"));
        assertTrue(report.contains("3 из 3"));
        assertTrue(report.contains("Концентратор · AC"));
        assertTrue(report.contains("Длительность"));
        assertEquals(1,auth);assertEquals(1,closed[0]);assertEquals(0,port.alt);assertEquals(1,port.releases);
    }
}
