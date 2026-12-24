package ru.treenota.netscan;

import org.junit.Test;
import static org.junit.Assert.*;

public class RtlLinkTest {
    private String read(int bits,int size){
        return RtlLink.check((type,request,value,index,b,t)->{
            assertEquals(192,type);
            assertEquals(5,request);
            assertEquals(0xe908,value);
            assertEquals(256,index);
            assertEquals(4,b.length);
            assertTrue(t>0);
            b[0]=(byte)bits;
            return size;
        },new StringBuilder());
    }
    @Test public void negotiated(){
        assertEquals("1000 Мбит/с · Full Duplex",read(0xf3,4));
        assertEquals("100 Мбит/с · Full Duplex",read(0x8b,4));
        assertEquals("1000 Мбит/с · Full Duplex",read(0x73,4));
        assertEquals("100 Мбит/с · Full Duplex",read(11,4));
        assertEquals("100 Мбит/с · Half Duplex",read(10,4));
        assertEquals("10 Мбит/с · Half Duplex",read(6,4));
    }
    @Test public void noCarrier(){
        assertEquals("Линк не установлен",read(0x90,4));
        assertEquals("Линк не установлен",read(0x84,4));
        assertEquals("Линк не установлен",read(0,4));
        assertEquals("Линк не установлен",read(16,4));
    }
    @Test public void ambiguous(){
        for(int v:new int[]{2,0x1b,255})assertFalse(read(v,4).contains("Мбит"));
        for(int n=-1;n<4;n++)assertEquals("Скорость недоступна",read(19,n));
    }
    @Test public void denied(){
        assertEquals("Скорость недоступна",RtlLink.check((a,b,c,d,e,f)->{
            throw new SecurityException();
        },new StringBuilder()));
    }
}
