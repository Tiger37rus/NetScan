package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class IptvMiniTest {
    private static final String KEY="239.1.1.1:1234";
    private static final String REPORT="Адрес "+KEY+"\nБитрейт сети 5104 кбит/с\n"+
        IptvQuality.STATUS+IptvQuality.OK+"\nОшибки последовательности MPEG-TS 0\n";
    @Test public void stableAndPlaying(){
        IptvPlay p=new IptvPlay();p.state=IptvPlay.State.PLAYING;p.resolution="720×576";
        IptvMini m=new IptvMini(REPORT,p,KEY,true);
        assertEquals(IptvQuality.OK,m.status);
        assertEquals("5104 кбит/с",m.rate);
        assertFalse(m.hasErrors);assertFalse(m.warning);
        assertEquals("720×576",m.resolution);
        assertEquals("Воспроизведение",m.playback);
    }
    @Test public void countersRemainAfterRecovery(){
        IptvMini m=new IptvMini(REPORT+"Повреждено пакетов TS · 5\n",null,KEY,true);
        assertTrue(m.hasErrors);assertTrue(m.errors.endsWith("5"));
        assertEquals(IptvQuality.OK,m.status);
    }
    @Test public void stopOrSwitchDropsPreviousReport(){
        IptvMini next=new IptvMini(REPORT,null,"239.1.1.2:1234",true);
        assertFalse(next.rate.contains("5104"));
        assertEquals("Ожидание потока",next.status);
        assertEquals("Приём остановлен",new IptvMini(REPORT,null,KEY,false).status);
    }
    @Test public void warningDoesNotDependOnPlayer(){
        IptvMini m=new IptvMini(REPORT.replace(IptvQuality.OK,IptvQuality.STALLED),null,KEY,true);
        assertTrue(m.warning);
    }
}
