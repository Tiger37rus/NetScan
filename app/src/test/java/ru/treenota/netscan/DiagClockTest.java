package ru.treenota.netscan;
import org.junit.Test;
import static org.junit.Assert.*;

public class DiagClockTest {
    @Test public void ticksWithoutPackets(){
        assertEquals("Проверка DHCP без VPN · 0 с",DiagClock.line(1000,1000,""));
        assertEquals("Проверка DHCP без VPN · 7 с\nARP · запрос отправлен",DiagClock.line(1000,8000,"ARP · запрос отправлен"));
        assertTrue(DiagClock.line(1000,6000,"Проверка DHCP без VPN · 4 с\nARP").contains("5 с"));
        assertTrue(DiagClock.line(1000,8000,"Проверка DHCP без VPN · 4 с · цикл 2\nARP").contains("7 с"));
    }
    @Test public void rateTicksWithoutPackets(){
        assertEquals("Испытание USB · 0 с",DiagClock.rate(1000,1000,""));
        assertEquals("Испытание USB · 7 с\nОтправлено 3 · ответов 3",DiagClock.rate(1000,8000,"Испытание USB · 4 с · 1 запрос/с\nОтправлено 3 · ответов 3"));
    }
}
