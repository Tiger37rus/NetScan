package ru.treenota.netscan;

import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import static org.junit.Assert.*;

public class EcmAddressTest {
    private static byte[] raw(){
        return new byte[]{9,2,31,0,2,2,0,0,0, 9,4,0,0,1,2,6,0,0,
                13,36,15,4,0,0,0,0,0,0,0,0,0};
    }

    private static EcmAddress.Strings descriptor(String value){
        return (index,language,b)->{
            b[1]=3;
            if(index==0){
                assertEquals(0,language);
                b[0]=4;b[2]=9;b[3]=4;
                return 4;
            }
            assertEquals(4,index);
            assertEquals(0x0409,language);
            byte[] bytes=value.getBytes(StandardCharsets.UTF_16LE);
            System.arraycopy(bytes,0,b,2,bytes.length);
            b[0]=(byte)(bytes.length+2);
            return bytes.length+2;
        };
    }

    @Test public void validUnicast(){
        assertArrayEquals(new byte[]{2,10,11,12,13,14},EcmAddress.read(raw(),descriptor("020a0B0c0d0E")));
    }
    @Test public void noReadForOtherInterface(){
        for(int field:new int[]{0,5,11,12,14,15,18,19,20,21}){
            byte[] b=raw();
            b[field]=(byte)255;
            if(field==21)b[field]=0;
            assertNull(EcmAddress.read(b,(i,l,data)->{throw new AssertionError("unrelated device");}));
        }
        for(int n=0;n<raw().length;n++)
            assertNull(EcmAddress.read(Arrays.copyOf(raw(),n),descriptor("020a0B0c0d0E")));
    }
    @Test public void invalidOrUnavailable(){
        for(String value:new String[]{"000000000000","FFFFFFFFFFFF","010000000000","02000000000X","0200","02000000000а"})
            assertNull(EcmAddress.read(raw(),descriptor(value)));
        assertNull(EcmAddress.read(raw(),(i,l,b)->-1));
        assertNull(EcmAddress.read(raw(),(i,l,b)->{throw new SecurityException();}));
    }
}
