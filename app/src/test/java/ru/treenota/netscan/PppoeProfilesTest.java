package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;
import javax.crypto.*;
import static ru.treenota.netscan.Dhcp.put;
import static ru.treenota.netscan.Dhcp.word;

public class PppoeProfilesTest {
    @Test public void profileRoundTrip()throws Exception{
        SecretKey key=KeyGenerator.getInstance("AES").generateKey();
        for(String password:new String[]{""," пример пароль ;  "}){
            String record=PppoeVault.seal(key,"Дом","логин",password,"ISP");
            assertArrayEquals(new String[]{"логин",password,"ISP"},PppoeVault.open(key,"Дом",record));
            assertNotEquals(record,PppoeVault.seal(key,"Дом","логин",password,"ISP"));
            try{PppoeVault.open(key,"Другой",record);fail();}catch(AEADBadTagException expected){}
        }
    }
    @Test public void namedService(){
        byte[] mac={2,0,0,0,0,1};
        byte[] q=PppoeDiscovery.request(mac,"NET");
        assertEquals(19,word(q,18));
        assertEquals(3,word(q,22));
        assertEquals(0x103,word(q,27));
        byte[] b=q.clone();
        System.arraycopy(mac,0,b,0,6);b[11]=9;b[15]=7;
        put(b,18,25);put(b,39,0x102);put(b,41,2);b[43]=65;b[44]=67;
        assertTrue(PppoeDiscovery.offer(b,b.length,q).contains("NET"));
        b[24]++;
        assertNull(PppoeDiscovery.offer(b,b.length,q));
    }
    @Test(expected=IllegalArgumentException.class) public void oversized(){
        PppoeDiscovery.request(new byte[6],"Я".repeat(128));
    }
}
