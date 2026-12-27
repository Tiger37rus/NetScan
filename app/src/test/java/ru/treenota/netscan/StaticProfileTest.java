package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class StaticProfileTest {
    private final String valid="192.168.1.5;255.255.255.0;192.168.1.1;;";
    @Test public void valid(){
        assertEquals("Дом",new StaticProfile(" Дом ",valid).name);
        assertEquals(valid+"1.1.1.1",new StaticProfile("a",valid+"1.1.1.1").encoded);
        StaticProfile only=new StaticProfile("Камера","192.168.1.20;255.255.255.0;;;");
        assertFalse(only.hasGateway());
        assertEquals("",only.dnsText());
    }
    @Test public void malformed(){
        for(String bad:new String[]{valid.replace(".5;",".255;"),valid.replace(".5;",".1;"),
                valid.replace(".5;",".256;"),valid.replace(".5;",".0;"),
                valid.replace("1.1;","2.1;"),valid.replace("255.0;","253.0;"),valid+"0.0.0.0",valid+"x"}){
            try{new StaticProfile("A",bad);fail(bad);}catch(IllegalArgumentException expected){}
        }
    }
    @Test public void noMac(){
        StaticProfile p=new StaticProfile("a",valid);
        CableRun run=new CableRun(CableRun.Mode.STATIC,s->{},p);
        EcmTrial.Input check=p.check((b,t)->failRead(),q->failRead(),run,null);
        check.read(new byte[2048],5000);
        assertTrue(check.summary().contains("MAC"));
    }
    private int failRead(){throw new AssertionError();}
    @Test public void conflict(){
        StaticProfile p=new StaticProfile("a",valid);
        CableRun run=new CableRun(CableRun.Mode.STATIC,s->{},p);
        byte[] source={2,0,0,0,0,1};
        byte[] conflict=new GatewayFrames(new byte[]{2,0,0,0,0,2},p.local,p.gateway).lookup();
        EcmTrial.Input check=p.check((b,t)->{System.arraycopy(conflict,0,b,0,60);return 60;},
            q->{assertEquals(0x806,Dhcp.word(q,12));return q.length;},run,source);
        check.read(new byte[2048],5000);
        assertTrue(check.summary().contains("конфликт"));
    }
}
