package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class OperatorBadgeTest {
    @Test public void identifiedOperatorKeepsCityAndBrand(){
        OperatorBook book=new OperatorBook(8);
        book.add("МТС","Иваново","100.85.0.0/17","");
        book.add("Ростелеком","Москва","10.1.0.0/16","");
        assertTrue(OperatorBadge.identified("МТС · Иваново"));
        assertTrue(OperatorBadge.identified("Ростелеком · Москва"));
        assertEquals("МТС",book.brandOfTitle("МТС · Иваново"));
        assertEquals("Ростелеком",book.brandOfTitle("Ростелеком · Москва"));
        assertFalse(OperatorBadge.identified("Оператор не определён"));
        assertFalse(OperatorBadge.identified("Несколько возможных операторов"));
        assertFalse(OperatorBadge.identified("Локальная сеть"));
        assertNull(book.logo("МТС"));
        book.logo("мтс",new byte[]{1,2,3});
        assertArrayEquals(new byte[]{1,2,3},book.logo("МТС"));
        book.logo("ростелеком",new byte[]{4,5});
        assertArrayEquals(new byte[]{4,5},book.logo("Ростелеком"));
    }

    @Test public void pppoeHintStillResolvesBrand(){
        OperatorBook previous=OperatorBook.current;
        try{
            OperatorBook book=new OperatorBook(9);
            book.add("МТС","Иваново","","RDP");
            OperatorBook.current=book;
            assertEquals("МТС",book.brand("Возможно, МТС · Иваново · по AC-Name"));
        }finally{
            OperatorBook.current=previous;
        }
    }
}
