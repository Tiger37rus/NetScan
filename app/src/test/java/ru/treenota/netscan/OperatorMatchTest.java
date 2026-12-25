package ru.treenota.netscan;
import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

public class OperatorMatchTest {
    private OperatorBook book(){
        OperatorBook b=new OperatorBook(8);
        b.add("МТС","Иваново","100.85.0.0/17","");
        b.add("МТС","Иваново","100.85.128.0/17","");
        b.add("МТС","Иваново","","RDP");
        b.add("МТС","Иваново","","BRAS-37-000-2");
        return b;
    }
    private Dhcp.Seen offer(String ip,int last,int count){
        long[] time={0};
        byte[][] sent=new byte[1][];
        Dhcp collect=new Dhcp((buf,t)->{
            time[0]+=t*1000000L;
            byte[] b=sent[0].clone();
            b[29]=1;b[26]=10;
            Dhcp.put(b,24,0);
            Dhcp.put(b,24,~Dhcp.sum(b,14,20,0));
            Dhcp.put(b,34,67);Dhcp.put(b,36,68);
            b[42]=2;
            String[] p=ip.split("\\.");
            b[58]=(byte)Integer.parseInt(p[0]);
            b[59]=(byte)Integer.parseInt(p[1]);
            b[60]=(byte)Integer.parseInt(p[2]);
            b[61]=(byte)last;
            byte[] options={53,1,2,54,4,100,85,(byte)128,1,1,4,-1,-1,-128,0,3,4,10,0,0,1,6,4,1,1,1,1,-1};
            System.arraycopy(options,0,b,282,options.length);
            System.arraycopy(b,0,buf,0,b.length);
            return b.length;
        },req->{sent[0]=req;return req.length;},new CableRun(CableRun.Mode.OFFER,s->{}),null,()->time[0]);
        collect.read(new byte[2048],300);
        assertFalse(collect.collected().isEmpty());
        Dhcp.Seen seen=collect.collected().get(0);
        seen.count=count;
        return seen;
    }
    private PppoeDiscovery.Seen ac(String name,String mac,int count){
        PppoeDiscovery.Seen seen=new PppoeDiscovery.Seen(name,name,"",mac,12);
        seen.count=count;
        return seen;
    }
    @Test public void highWhenIndependentSignsAgree(){
        OperatorMatch.Verdict v=OperatorMatch.evaluate(book(),
            Arrays.asList(offer("100.85.29.196",196,4)),
            Arrays.asList(ac("RDP","02:00:00:00:00:01",7)));
        assertEquals("МТС · Иваново",v.title);
        assertEquals("высокая",v.confidence);
        assertFalse(v.reason.contains("независимые признаки"));
    }
    @Test public void sameMacIsRelatedNotProof(){
        Dhcp.Seen dhcp=offer("100.85.29.196",196,2);
        OperatorMatch.Verdict v=OperatorMatch.evaluate(book(),
            Arrays.asList(dhcp),
            Arrays.asList(ac("RDP",dhcp.mac,3)));
        assertEquals("высокая",v.confidence);
        assertTrue(v.reason.contains("связанные признаки одного узла"));
        assertFalse(v.reason.contains("связанные признаки 1"));
        assertTrue(v.reason.contains("не доказывает оператора"));
        String pairs=OperatorMatch.pairs(Arrays.asList(dhcp),Arrays.asList(ac("RDP",dhcp.mac,3)));
        assertTrue(pairs.contains(dhcp.mac));
        assertTrue(pairs.contains("RDP"));
    }
    @Test public void severalPairedNodesUseCount(){
        Dhcp.Seen first=offer("100.85.29.196",196,1);
        Dhcp.Seen second=offerFrom("100.85.128.10",10,2);
        OperatorMatch.Verdict v=OperatorMatch.evaluate(book(),
            Arrays.asList(first,second),
            Arrays.asList(ac("RDP",first.mac,1),ac("BRAS-37-000-2",second.mac,1)));
        assertNotEquals(first.mac,second.mac);
        assertTrue(v.reason,v.reason.contains("связанные признаки 2 узлов"));
        assertFalse(v.reason.contains("одного узла"));
    }
    private Dhcp.Seen offerFrom(String ip,int last,int macLast){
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
            String[] p=ip.split("\\.");
            b[58]=(byte)Integer.parseInt(p[0]);
            b[59]=(byte)Integer.parseInt(p[1]);
            b[60]=(byte)Integer.parseInt(p[2]);
            b[61]=(byte)last;
            byte[] options={53,1,2,54,4,100,85,(byte)128,1,1,4,-1,-1,-128,0,3,4,10,0,0,1,6,4,1,1,1,1,-1};
            System.arraycopy(options,0,b,282,options.length);
            System.arraycopy(b,0,buf,0,b.length);
            return b.length;
        },req->{sent[0]=req;return req.length;},new CableRun(CableRun.Mode.OFFER,s->{}),null,()->time[0]);
        collect.read(new byte[2048],300);
        assertFalse(collect.collected().isEmpty());
        return collect.collected().get(0);
    }
    @Test public void macAloneDoesNotAssignOperator(){
        OperatorMatch.Verdict v=OperatorMatch.evaluate(new OperatorBook(3),
            Arrays.asList(offer("100.85.29.196",196,1)),
            Arrays.asList(ac("UNKNOWN-BRAS","02:00:00:00:00:09",1)));
        assertEquals("Оператор не определён",v.title);
    }
    @Test public void repeatsDoNotRaiseConfidence(){
        OperatorMatch.Verdict once=OperatorMatch.evaluate(book(),
            Arrays.asList(offer("100.85.29.196",196,1)),Collections.emptyList());
        OperatorMatch.Verdict many=OperatorMatch.evaluate(book(),
            Arrays.asList(offer("100.85.29.196",196,9)),Collections.emptyList());
        assertEquals(once.confidence,many.confidence);
        assertEquals("низкая",once.confidence);
    }
    @Test public void cgnatAloneIsLow(){
        OperatorMatch.Verdict v=OperatorMatch.evaluate(book(),
            Arrays.asList(offer("100.85.210.185",185,1)),Collections.emptyList());
        assertEquals("низкая",v.confidence);
        assertTrue(v.reason.contains("CGNAT")||v.reason.contains("частн"));
    }
    @Test public void conflictIsNotForced(){
        OperatorBook b=book();
        b.add("Другой","Иваново","","RDP");
        OperatorMatch.Verdict v=OperatorMatch.evaluate(b,
            Collections.emptyList(),Arrays.asList(ac("RDP","02:00:00:00:00:01",1)));
        assertEquals("конфликт",v.confidence);
        assertEquals("Несколько возможных операторов",v.title);
    }
    @Test public void unknownDoesNotAssign(){
        OperatorMatch.Verdict v=OperatorMatch.evaluate(book(),
            Collections.emptyList(),Arrays.asList(ac("UNKNOWN-BRAS","02:00:00:00:00:09",3)));
        assertEquals("Оператор не определён",v.title);
        assertTrue(v.reason.contains("UNKNOWN-BRAS"));
    }
    @Test public void missingAnswersAreNotFailure(){
        OperatorMatch.Verdict v=OperatorMatch.evaluate(book(),Collections.emptyList(),Collections.emptyList());
        assertEquals("недостаточно данных",v.confidence);
        assertTrue(v.reason.contains("не доказывает"));
    }
}
