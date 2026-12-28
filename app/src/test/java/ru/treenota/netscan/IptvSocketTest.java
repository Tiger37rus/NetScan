package ru.treenota.netscan;

import org.junit.Test;
import java.net.DatagramPacket;
import java.net.InetAddress;
import static org.junit.Assert.*;

public class IptvSocketTest {
    @Test public void systemPathStaysOnAndroidEthernetAndLeavesRtlAlone(){
        assertEquals(IptvPath.Kind.SYSTEM,IptvPath.choose(false,true,false,true,false));
        assertEquals(IptvPath.Kind.RTL,IptvPath.choose(true,true,false,true,false));
        assertEquals(IptvPath.Kind.CLASSIC_USB,IptvPath.choose(false,true,false,true,true));
        assertEquals(IptvPath.Kind.UNAVAILABLE,IptvPath.choose(false,false,true,true,false));
        assertArrayEquals(new String[]{"bindSocket","bind","setNetworkInterface","joinGroup"},IptvSocket.OPEN_ORDER);
    }

    @Test public void failureReasonIsShortAndKeepsInterfaceName(){
        assertEquals("IllegalStateException: Сеть Ethernet Android не выбрана",IptvSocket.reason(new IllegalStateException("Сеть Ethernet Android не выбрана")));
        assertEquals("IOException",IptvSocket.reason(new java.io.IOException()));
        String longText="a\nb".repeat(100);
        assertFalse(IptvSocket.reason(new IllegalStateException(longText)).contains("\n"));
        assertTrue(IptvSocket.reason(new IllegalStateException(longText)).length()<200);
        assertEquals("Сетевой интерфейс Ethernet не найден: eth0",IptvSocket.missing("eth0"));
        assertEquals("Сетевой интерфейс Ethernet не найден",IptvSocket.missing(""));
    }

    @Test public void receivedDatagramBecomesUdpForTheChosenChannel() throws Exception{
        byte[] payload=new byte[188];
        payload[0]=0x47;
        DatagramPacket packet=new DatagramPacket(payload,payload.length,InetAddress.getByName("192.168.37.22"),4000);
        IptvChannel channel=new IptvChannel("Канал","239.10.37.1",5500,IptvChannel.Kind.UDP,"","");
        byte[] ip=IptvSystem.frame(channel,packet);
        IptvParse.Udp udp=IptvParse.udp(ip,ip.length);
        assertNotNull(udp);
        assertEquals("",IptvParse.mismatch(udp,channel));
        assertEquals(5500,udp.dstPort);
        assertEquals(188,udp.payload);
        IptvMeter meter=new IptvMeter(channel,1);
        meter.systemEthernet=true;
        meter.packet(ip,ip.length,2);
        assertEquals(1,meter.packets);
        assertTrue(meter.report().contains("IGMP · управляет Android"));
    }
}
