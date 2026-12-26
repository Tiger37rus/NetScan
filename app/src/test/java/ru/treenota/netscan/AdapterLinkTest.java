package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class AdapterLinkTest {
    private String asix(int status){
        return AdapterLink.read("0B95:1790","0200",1,false,(t,r,v,i,b,m)->{
            assertEquals(192,t);assertEquals(2,r);assertEquals(3,v);assertEquals(17,i);
            b[0]=(byte)status;b[1]=(byte)(status>>8);return 2;
        },new StringBuilder());
    }
    @Test public void asixSpeeds(){
        assertEquals("1000 Мбит/с · Full Duplex",asix(0xa400));
        assertEquals("1000 Мбит/с · Full Duplex",AdapterLink.read("0B95:1790","0100",1,false,(t,r,v,i,b,m)->{
            b[0]=0;b[1]=(byte)0xa4;return 2;
        },new StringBuilder()));
        assertEquals("100 Мбит/с · Half Duplex",asix(0x4400));
        assertEquals("10 Мбит/с · Full Duplex",asix(0x2400));
        assertEquals(RtlLink.DOWN,asix(0x2000));
        assertEquals("Линк не установлен · признаки скорости есть",asix(0x9000));
        assertEquals("Ошибка чтения регистра PHY",asix(65535));
    }
    @Test public void realtekBothModes(){
        for(int mode:new int[]{1,2})assertEquals("1000 Мбит/с · Full Duplex",
            AdapterLink.read("0BDA:8153","3100",mode,mode==2,(t,r,v,i,b,m)->{
                b[0]=(byte)0xf3;return 4;
            },new StringBuilder()));
    }
    @Test public void refuseUnknownRevision(){
        assertEquals("Скорость недоступна",AdapterLink.read("0B95:1790","1234",1,false,
            (t,r,v,i,b,m)->{throw new AssertionError();},new StringBuilder()));
    }
    @Test public void operatorCleared(){
        EthernetState<String> state=new EthernetState<>();
        state.capabilities("a",true);
        state.hints("a",EthernetState.hint(new byte[]{100,85,80,4},17));
        assertTrue(state.operatorInfo().contains("МТС"));
        state.lost("a");
        assertFalse(state.operatorInfo().contains("МТС"));
        assertFalse(EthernetState.hint(new byte[]{100,85,80,4},24).contains("МТС"));
    }
}
