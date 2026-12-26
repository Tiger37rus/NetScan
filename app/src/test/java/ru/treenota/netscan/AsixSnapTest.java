package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class AsixSnapTest {
    @Test public void compareShowsSameDiffAndCounters(){
        AsixSnap a=new AsixSnap("до захвата","usb",10);
        a.add("RX_CTL","01AA",AsixSnap.rxText(0x01AA));
        a.add("MEDIUM","0133",AsixSnap.mediumText(0x0133));
        a.counter("Время снимка","10 мс");
        AsixSnap b=new AsixSnap("после инициализации","usb",20);
        b.add("RX_CTL","01AA",AsixSnap.rxText(0x01AA));
        b.add("MEDIUM","0020",AsixSnap.mediumText(0x0020));
        b.counter("Время снимка","20 мс");
        String text=AsixSnap.compare(a,b);
        assertTrue(text.contains("Совпадающие параметры"));
        assertTrue(text.contains("RX_CTL"));
        assertTrue(text.contains("Различающиеся параметры"));
        assertTrue(text.contains("MEDIUM"));
        assertTrue(text.contains("А 0133"));
        assertTrue(text.contains("Б 0020"));
        assertTrue(text.contains("Счётчики и время"));
        assertTrue(text.contains("Первое различие"));
        assertTrue(text.contains("не оцениваются как удачные или неудачные"));
        assertFalse(text.contains("удачное подключение"));
        assertFalse(text.contains("неудачное подключение"));
    }
    @Test public void rxBitsAreDecoded(){
        String text=AsixSnap.rxText(0x01AA);
        assertTrue(text.contains("START"));
        assertTrue(text.contains("AP"));
        assertTrue(text.contains("AB"));
        assertTrue(text.contains("DROPCRC"));
        assertFalse(text.contains("PRO"));
        assertFalse(text.contains("IPE"));
    }
    @Test public void missingSamplesCannotCompare(){
        assertEquals("Для сравнения нужны оба образца А и Б.",AsixSnap.compare(null,new AsixSnap("Б","",1)));
    }
    @Test public void usbLinkBitsAreDecoded(){
        assertTrue(AsixSnap.usbLinkText(0x04).contains("USB3"));
        assertTrue(AsixSnap.mediumText(0x0133).contains("RECEIVE"));
        assertTrue(AsixSnap.mediumText(0x0133).contains("FULL"));
    }
    @Test public void samplesKeepLastSnapshot(){
        AsixSnapStore.last=null;AsixSnapStore.sampleA=null;AsixSnapStore.sampleB=null;
        AsixSnap snap=new AsixSnap("разрешение USB","usb",5);
        snap.add("bcdDevice","0x0200");
        AsixSnapStore.keep(snap);
        AsixSnapStore.saveA();
        snap=new AsixSnap("после инициализации","usb",9);
        snap.add("bcdDevice","0x0200");
        AsixSnapStore.keep(snap);
        AsixSnapStore.saveB();
        String text=AsixSnapStore.compare();
        assertTrue(text.contains("образец А"));
        assertTrue(text.contains("образец Б"));
        AsixSnapStore.last=null;AsixSnapStore.sampleA=null;AsixSnapStore.sampleB=null;
        LinkHub.lastJournal="";
    }
}
