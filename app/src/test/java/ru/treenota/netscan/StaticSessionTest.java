package ru.treenota.netscan;
import org.junit.After;
import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;
import static ru.treenota.netscan.Dhcp.put;
import static ru.treenota.netscan.Dhcp.word;

public class StaticSessionTest {
    final byte[] client={2,1,2,3,4,5};
    final byte[] peerMac={2,0,0,0,0,1};
    final byte[] local={(byte)192,(byte)168,1,20};
    final byte[] gw={(byte)192,(byte)168,1,1};
    final byte[] mask={(byte)255,(byte)255,(byte)255,0};

    @After public void clean(){LinkHub.haltIo=false;LinkHub.lastJournal="";}

    StaticProfile full(){return new StaticProfile("Static Router","192.168.1.20;255.255.255.0;192.168.1.1;192.168.1.1;");}
    StaticProfile localOnly(){return new StaticProfile("Камера","192.168.1.20;255.255.255.0;;;");}

    byte[] arpReply(byte[] fromIp){
        byte[] b=new byte[60];
        System.arraycopy(client,0,b,0,6);System.arraycopy(peerMac,0,b,6,6);
        put(b,12,0x0806);put(b,14,1);put(b,16,0x0800);b[18]=6;b[19]=4;put(b,20,2);
        System.arraycopy(peerMac,0,b,22,6);System.arraycopy(fromIp,0,b,28,4);
        System.arraycopy(client,0,b,32,6);System.arraycopy(local,0,b,38,4);
        return b;
    }
    byte[] arpAsk(){
        byte[] b=new byte[60];
        java.util.Arrays.fill(b,0,6,(byte)255);System.arraycopy(peerMac,0,b,6,6);
        put(b,12,0x0806);put(b,14,1);put(b,16,0x0800);b[18]=6;b[19]=4;put(b,20,1);
        System.arraycopy(peerMac,0,b,22,6);System.arraycopy(gw,0,b,28,4);
        System.arraycopy(local,0,b,38,4);
        return b;
    }
    byte[] inbound(){
        byte[] ip=new byte[20];
        ip[0]=0x45;put(ip,2,20);ip[8]=64;ip[9]=1;
        System.arraycopy(gw,0,ip,12,4);System.arraycopy(local,0,ip,16,4);
        byte[] frame=new byte[34];
        System.arraycopy(client,0,frame,0,6);System.arraycopy(peerMac,0,frame,6,6);
        put(frame,12,0x0800);System.arraycopy(ip,0,frame,14,20);
        return frame;
    }

    @Test public void fullProfileAssignsAddressWithoutDhcp(){
        StaticProfile p=full();
        assertEquals("192.168.1.20",p.encoded.split(";")[0]);
        assertTrue(p.hasGateway());
        assertEquals("192.168.1.1",p.dnsText());
        CableRun run=new CableRun(CableRun.Mode.STATIC,s->{},p);
        long[] time={0};
        int[] reads={0};
        StaticSession session=new StaticSession((b,t)->{time[0]+=Math.max(1,t)*1000000L;if(++reads[0]>40)run.cancel();return -1;},
            q->q.length,run,p,client,()->time[0]);
        String result=session.open(new byte[2048]);
        assertEquals("192.168.1.20",run.ipv4);
        assertEquals("192.168.1.1",run.gateway);
        assertTrue(result.contains("Статический IP"));
        assertFalse(LinkHub.lastJournal.contains("DHCPDISCOVER"));
    }

    @Test public void profileWithoutGatewayAndDnsStaysEmpty(){
        StaticProfile p=localOnly();
        assertFalse(p.hasGateway());
        assertEquals("",p.dnsText());
        RoutePlan plan=RoutePlan.ipv4("192.168.1.20",24,1500,"","",true);
        assertTrue(plan.localOnly);
        assertEquals("192.168.1.0",RoutePlan.network("192.168.1.20",24));
        byte[] localPkt=new byte[20];
        localPkt[0]=0x45;put(localPkt,2,20);
        localPkt[16]=(byte)192;localPkt[17]=(byte)168;localPkt[18]=1;localPkt[19]=30;
        assertTrue(plan.allows(localPkt,20));
        localPkt[19]=1;localPkt[16]=8;localPkt[17]=8;localPkt[18]=8;localPkt[19]=8;
        assertFalse(plan.allows(localPkt,20));
        LanPath path=new LanPath(client,local,mask,new byte[4],new byte[4],new byte[4],1500);
        assertNull(path.nextHop(new byte[]{8,8,8,8}));
        assertArrayEquals(new byte[]{(byte)192,(byte)168,1,30},path.nextHop(new byte[]{(byte)192,(byte)168,1,30}));
    }

    @Test public void invalidAddressesAreRejected(){
        for(String bad:new String[]{"192.168.1.20;255.255.255.0;8.8.8.8;;","192.168.1.0;255.255.255.0;;;",
                "192.168.1.20;255.0.255.0;;;","192.168.1.20;255.255.255.0;;0.0.0.0;","not-an-ip;255.255.255.0;;;"}){
            try{new StaticProfile("A",bad);fail(bad);}catch(IllegalArgumentException expected){}
        }
        assertEquals("Static Router",new StaticProfile("Static Router","192.168.1.20;255.255.255.0;192.168.1.1;192.168.1.1;").name);
    }

    @Test public void answersArpAndDetectsConflict(){
        StaticProfile p=full();
        CableRun run=new CableRun(CableRun.Mode.STATIC,s->{},p);
        List<byte[]> sent=new ArrayList<>();
        long[] time={0};
        int[] reads={0};
        StaticSession session=new StaticSession((b,t)->{
            time[0]+=Math.max(1,t)*1000000L;
            reads[0]++;
            if(reads[0]==40){byte[] ask=arpAsk();System.arraycopy(ask,0,b,0,ask.length);return ask.length;}
            if(reads[0]>42)run.cancel();
            return -1;
        },q->{sent.add(q.clone());return q.length;},run,p,client,()->time[0]);
        session.open(new byte[2048]);
        assertTrue(sent.stream().anyMatch(f->word(f,12)==0x0806 && word(f,20)==2));

        CableRun conflict=new CableRun(CableRun.Mode.STATIC,s->{},p);
        byte[] other=new GatewayFrames(new byte[]{2,0,0,0,0,2},p.local,p.gateway).lookup();
        long[] t={0};
        String result=new StaticSession((b,to)->{t[0]+=Math.max(1,to)*1000000L;System.arraycopy(other,0,b,0,60);return 60;},
            q->q.length,conflict,p,client,()->t[0]).open(new byte[2048]);
        assertTrue(result.contains("конфликт"));
    }

    @Test public void tunnelMovesIpv4AndGatewayRoute(){
        StaticProfile p=full();
        CableRun run=new CableRun(CableRun.Mode.STATIC,s->{},p);
        run.lan=true;
        List<byte[]> sent=new ArrayList<>();
        byte[][] inboundSeen=new byte[1][];
        long[] time={0};
        boolean[] online={false};
        boolean[] arpSent={false};
        int[] reads={0};
        run.onOnline=()->{
            online[0]=true;
            run.tunnel=new CableRun.Tunnel(){
                public boolean ready(){return true;}
                public int read(byte[] packet){
                    if(sent.stream().anyMatch(f->word(f,12)==0x0800))return 0;
                    packet[0]=0x45;put(packet,2,40);packet[9]=6;
                    System.arraycopy(local,0,packet,12,4);
                    packet[16]=8;packet[17]=8;packet[18]=8;packet[19]=8;
                    return 40;
                }
                public void write(byte[] packet,int n){inboundSeen[0]=java.util.Arrays.copyOf(packet,n);}
            };
        };
        StaticSession session=new StaticSession((b,t)->{
            time[0]+=Math.max(1,t)*1000000L;
            reads[0]++;
            if(online[0] && !arpSent[0]){
                arpSent[0]=true;
                byte[] a=arpReply(gw);System.arraycopy(a,0,b,0,a.length);return a.length;
            }
            if(online[0] && arpSent[0] && reads[0]%2==0 && inboundSeen[0]==null)return -1;
            if(online[0] && inboundSeen[0]==null){byte[] in=inbound();System.arraycopy(in,0,b,0,in.length);return in.length;}
            if(online[0] && inboundSeen[0]!=null)run.cancel();
            return -1;
        },q->{sent.add(q.clone());return q.length;},run,p,client,()->time[0]);
        String result=session.open(new byte[2048]);
        assertTrue(online[0]);
        assertNotNull(inboundSeen[0]);
        assertTrue(sent.stream().anyMatch(f->word(f,12)==0x0800));
        assertTrue(result.contains("VPN/TUN"));
        assertTrue(sent.stream().noneMatch(f->f.length>36 && word(f,12)==0x0800 && f[23]==17 && word(f,34)==68));
    }

    @Test public void cancelStopsSessionAndLinkLossKeepsIt(){
        StaticProfile p=full();
        CableRun run=new CableRun(CableRun.Mode.STATIC,s->{},p);
        run.link="1000 Мбит/с · Full Duplex";
        String[] phy={"1000 Мбит/с · Full Duplex"};
        run.phy=()->phy[0];
        long[] time={0};
        int[] reads={0};
        StaticSession session=new StaticSession((b,t)->{
            time[0]+=Math.max(1,t)*1000000L;
            reads[0]++;
            if(reads[0]==50)phy[0]=RtlLink.DOWN;
            if(reads[0]==60)phy[0]="1000 Мбит/с · Full Duplex";
            if(reads[0]>70)run.cancel();
            return -1;
        },q->q.length,run,p,client,()->time[0]);
        String result=session.open(new byte[2048]);
        assertTrue(result.contains("Статический IP"));
        assertTrue(reads[0]>70);
        assertFalse(run.waitLink);
    }

    @Test public void existingProfilesAndSystemEthernetStayCompatible(){
        StaticProfile old=new StaticProfile("Static Router","192.168.1.20;255.255.255.0;192.168.1.1;192.168.1.1;");
        assertTrue(old.hasGateway());
        assertTrue(EthernetChoice.systemDhcp(true,false));
        assertFalse(EthernetChoice.ownInternet(0x0B95,0x1790,"0100",true,true,false));
        assertTrue(DhcpInternet.forward(0x0BDA,0x8153,true));
        assertFalse(CompatPolicy.allowed(CompatPolicy.Mode.DIAGNOSTIC,"STATIC"));
        assertTrue(CompatPolicy.allowed(CompatPolicy.Mode.AUTONOMOUS,"CONNECT"));
    }
}
