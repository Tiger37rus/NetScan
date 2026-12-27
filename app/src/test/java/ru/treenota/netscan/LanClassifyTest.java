package ru.treenota.netscan;
import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

public class LanClassifyTest {
    private OperatorBook book(){
        OperatorBook b=new OperatorBook(8);
        b.add("МТС","Иваново","100.85.0.0/17","");
        b.add("МТС","Иваново","100.85.128.0/17","");
        b.add("МТС","Иваново","10.202.128.0/17","");
        b.add("МТС","Иваново","10.205.0.0/17","");
        return b;
    }
    private Dhcp.Seen offer(String ip,String mask,String server,String gateway,String dns,int macLast){
        long[] time={0};
        byte[][] sent=new byte[1][];
        Dhcp collect=new Dhcp((buf,t)->{
            time[0]+=t*1000000L;
            byte[] b=sent[0].clone();
            b[11]=(byte)macLast;b[29]=1;b[26]=10;
            Dhcp.put(b,24,0);
            Dhcp.put(b,24,~Dhcp.sum(b,14,20,0));
            Dhcp.put(b,34,67);Dhcp.put(b,36,68);
            b[42]=2;
            putIp(b,58,ip);
            byte[] maskBytes=ipBytes(mask);
            byte[] serverBytes=ipBytes(server);
            byte[] gw=ipBytes(gateway);
            byte[] dnsBytes=ipBytes(dns);
            byte[] options=new byte[]{53,1,2,54,4,serverBytes[0],serverBytes[1],serverBytes[2],serverBytes[3],
                1,4,maskBytes[0],maskBytes[1],maskBytes[2],maskBytes[3],
                3,4,gw[0],gw[1],gw[2],gw[3],
                6,4,dnsBytes[0],dnsBytes[1],dnsBytes[2],dnsBytes[3],-1};
            System.arraycopy(options,0,b,282,options.length);
            System.arraycopy(b,0,buf,0,b.length);
            return b.length;
        },req->{sent[0]=req;return req.length;},new CableRun(CableRun.Mode.OFFER,s->{}),null,()->time[0]);
        collect.read(new byte[2048],300);
        assertFalse(collect.collected().isEmpty());
        return collect.collected().get(0);
    }
    private static void putIp(byte[] b,int at,String ip){
        byte[] v=ipBytes(ip);
        System.arraycopy(v,0,b,at,4);
    }
    private static byte[] ipBytes(String ip){
        String[] p=ip.split("\\.");
        return new byte[]{(byte)Integer.parseInt(p[0]),(byte)Integer.parseInt(p[1]),
            (byte)Integer.parseInt(p[2]),(byte)Integer.parseInt(p[3])};
    }

    @Test public void homeLanIsHigh(){
        LanClassify.Verdict v=LanClassify.evaluate(
            Arrays.asList(offer("192.168.1.20","255.255.255.0","192.168.1.1","192.168.1.1","192.168.1.1",2)),book());
        assertTrue(v.high);
        assertFalse(v.conflict);
        String report=LanClassify.report(v,"DHCP · обнаружено предложений 1",1200,true);
        assertTrue(report.startsWith("Локальная сеть"));
        assertTrue(report.contains("Вероятно, абонентское устройство"));
        assertTrue(report.contains("Поиск PPPoE не выполнялся"));
        assertFalse(report.contains("PPPoE не обнаружено"));
        assertTrue(report.contains("192.168.1.20"));
    }

    @Test public void otherDefaultRoutersAreHigh(){
        for(String gw:new String[]{"192.168.0.1","192.168.31.1","192.168.88.1","192.168.178.1"}){
            String host=gw.substring(0,gw.lastIndexOf('.'))+".20";
            assertTrue(gw,LanClassify.evaluate(
                Arrays.asList(offer(host,"255.255.255.0",gw,gw,gw,3)),book()).high);
            assertTrue(LanClassify.commonGateway(gw));
        }
    }

    @Test public void customRouterAddressIsHigh(){
        LanClassify.Verdict v=LanClassify.evaluate(
            Arrays.asList(offer("192.168.50.20","255.255.255.0","192.168.50.254","192.168.50.254","8.8.8.8",4)),book());
        assertTrue(v.high);
        assertFalse(LanClassify.commonGateway("192.168.50.254"));
    }

    @Test public void separateDnsStillLan(){
        assertTrue(LanClassify.evaluate(
            Arrays.asList(offer("192.168.1.20","255.255.255.0","192.168.1.1","192.168.1.1","1.1.1.1",5)),book()).high);
    }

    @Test public void operatorPrivateAndCgnatAreNotLan(){
        assertFalse(LanClassify.evaluate(
            Arrays.asList(offer("10.202.128.20","255.255.128.0","10.202.128.1","10.202.128.1","10.202.128.1",6)),book()).high);
        assertFalse(LanClassify.evaluate(
            Arrays.asList(offer("100.85.0.20","255.255.128.0","100.85.0.1","100.85.0.1","100.85.0.1",7)),book()).high);
        assertTrue(LanClassify.evaluate(
            Arrays.asList(offer("100.85.0.20","255.255.128.0","100.85.0.1","100.85.0.1","100.85.0.1",7)),book()).operator);
    }

    @Test public void operatorOn192168IsNotLan(){
        OperatorBook b=book();
        b.add("Тест","Город","192.168.1.0/24","");
        LanClassify.Verdict v=LanClassify.evaluate(
            Arrays.asList(offer("192.168.1.20","255.255.255.0","192.168.1.1","192.168.1.1","192.168.1.1",8)),b);
        assertFalse(v.high);
        assertTrue(v.operator);
    }

    @Test public void noOffersStayUnknown(){
        LanClassify.Verdict v=LanClassify.evaluate(Collections.emptyList(),book());
        assertFalse(v.high);
        assertTrue(v.reason.contains("Нет предложений"));
    }

    @Test public void conflictingOffersAreNotEarly(){
        LanClassify.Verdict v=LanClassify.evaluate(Arrays.asList(
            offer("192.168.1.20","255.255.255.0","192.168.1.1","192.168.1.1","192.168.1.1",9),
            offer("192.168.2.20","255.255.255.0","192.168.2.1","192.168.2.1","192.168.2.1",10)
        ),book());
        assertFalse(v.high);
        assertTrue(v.conflict);
    }

    @Test public void privateAddressAloneIsNotEnough(){
        LanClassify.Verdict v=LanClassify.evaluate(
            Arrays.asList(offer("192.168.1.20","255.255.255.0","192.168.1.1","10.0.0.1","1.1.1.1",11)),book());
        assertFalse(v.high);
    }
}
