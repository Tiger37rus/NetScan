package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class OperatorBookTest {
    @Test public void branding(){
        OperatorBook b=new OperatorBook(5);
        b.add("МТС","Иваново","100.85.128.0/17","bras");
        b.add("мтс","Москва","","msk");
        b.logo("мтс",new byte[]{42});
        assertEquals(42,b.logo(b.brand(b.ac("bras")))[0]);
        assertEquals(42,b.logo(b.brand(b.ac("msk")))[0]);
        assertNull(b.brand(b.ac("unknown")));
        assertEquals("МТ",OperatorBook.initials("МТС"));
        assertEquals("СЛ",OperatorBook.initials("Сеть Линий"));
    }
    @Test public void longestAndMultiple(){
        OperatorBook b=new OperatorBook(4);
        byte[] ip={100,85,(byte)195,74};
        b.add("Другой","","100.85.0.0/16","");
        b.add("МТС","Иваново","100.85.128.0/17","bras-a");
        b.add("МТС","Иваново","100.85.0.0/17","bras-b");
        assertTrue(b.ip(ip,24).contains("Иваново"));
        assertTrue(b.ac("bras-b").contains("МТС"));
        assertFalse(b.ac("bras").contains("МТС"));
        b.add("Второй","","100.85.128.0/17","bras-a");
        assertTrue(b.ip(ip,17).contains("Несколько"));
        assertTrue(b.ac("bras-a").contains("Несколько"));
    }
    @Test(expected=IllegalArgumentException.class) public void invalidNetwork(){
        new OperatorBook(2).add("A","","100.85.195.74/17","");
    }
    @Test public void masks(){
        assertEquals(17,OperatorBook.prefix(new byte[]{-1,-1,-128,0}));
        assertEquals(-1,OperatorBook.prefix(new byte[]{-1,0,-1,0}));
        assertFalse(new OperatorBook(1).ip(new byte[]{100,85,80,4},17).contains("МТС"));
    }
    @Test public void builtinAcNames(){
        assertTrue(OperatorBook.current.ac("RDP").contains("МТС"));
        assertTrue(OperatorBook.current.ac("BRAS-37-000-2").contains("МТС"));
        assertTrue(OperatorBook.sharedAddress(new byte[]{100,85,29,(byte)196}));
        assertFalse(OperatorBook.sharedAddress(new byte[]{80,70,105,(byte)179}));
    }
}
