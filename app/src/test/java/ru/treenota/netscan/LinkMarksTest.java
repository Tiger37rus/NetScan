package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class LinkMarksTest {
    @Test public void recordsOnceInOrder(){
        long[] now={0};
        LinkMarks marks=new LinkMarks(System.nanoTime());
        marks.mark("Начало подключения");
        marks.mark("PADO");
        marks.mark("PADO");
        marks.mark("Интернет подтверждён");
        String text=marks.report();
        assertTrue(text.indexOf("Начало подключения")<text.indexOf("PADO"));
        assertTrue(text.indexOf("PADO")<text.indexOf("Интернет подтверждён"));
        assertEquals(text.indexOf("PADO"),text.lastIndexOf("PADO"));
        assertTrue(text.contains("мс"));
    }
}
