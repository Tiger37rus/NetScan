package ru.treenota.netscan;

import org.junit.Test;
import static org.junit.Assert.*;

public class DhcpTest {
    private byte[] reply(byte[] request){
        byte[] b=request.clone();
        b[29]=1; b[26]=10;
        Dhcp.put(b,24,0);
        Dhcp.put(b,24,~Dhcp.sum(b,14,20,0));
        Dhcp.put(b,34,67);
        Dhcp.put(b,36,68);
        b[42]=2; b[58]=10; b[61]=88;
        byte[] options={53,1,2,54,4,10,0,0,1,1,4,-1,-1,-1,0,3,4,10,0,0,1,6,4,1,1,1,1,-1};
        System.arraycopy(options,0,b,282,options.length);
        return b;
    }

    @Test public void validation(){
        byte[] q=Dhcp.discover(), b=reply(q);
        assertEquals(65535,Dhcp.sum(q,14,20,0));
        assertEquals(0x8000,Dhcp.word(q,52));
        assertEquals(1,q[284]);
        assertEquals(68,Dhcp.word(q,34));
        assertEquals(67,Dhcp.word(q,36));
        for(String field:new String[]{"10.0.0.88","255.255.255.0","Шлюз 10.0.0.1","DNS 1.1.1.1"})
            assertTrue(Dhcp.offer(b,b.length,q).contains(field));
        for(int i=0;i<b.length;i++)assertNull(Dhcp.offer(b,i,q));
        for(int offset:new int[]{24,34,36,40,46,70,278,284,286,309}){
            b[offset]^=1;
            assertNull(Dhcp.offer(b,b.length,q));
            b[offset]^=1;
        }
    }

    @Test public void roundTrip(){
        byte[][] sent=new byte[1][];
        long[] time={0};
        Dhcp probe=new Dhcp((buf,t)->{
            time[0]+=t*1000000L;
            byte[] b=reply(sent[0]);
            System.arraycopy(b,0,buf,0,b.length);
            return b.length;
        },q->{sent[0]=q;return q.length;},
            new CableRun(CableRun.Mode.OFFER,stage->{}),null,()->time[0]);
        StringBuilder log=new StringBuilder();
        String result=EcmTrial.run(new EcmTrial.Port(){
            int alt;
            public boolean claim(){return true;}
            public int current(){return alt;}
            public boolean select(int a){alt=a;return true;}
            public boolean release(){return alt==0;}
        },log,probe);
        assertTrue(result.contains("10.0.0.88"));
        assertTrue(log.toString().contains("after=0 · release OK"));
        assertFalse(log.toString().contains("DHCP · обнаружено"));
        assertTrue(log.toString().contains("результат чтения="));
    }

    @Test public void shortWrite(){
        Dhcp probe=new Dhcp((b,t)->{throw new AssertionError();},q->q.length-1);
        assertEquals(-1,probe.read(new byte[2048],5000));
    }
    private String lease(int kind){
        java.util.List<byte[]> frames=new java.util.ArrayList<>();
        Dhcp probe=new Dhcp((buf,t)->{
            byte[] b=reply(frames.get(0));
            b[6]=2;
            if(frames.size()>1){
                b[284]=(byte)(kind==6?6:5);
                if(kind==7)b[61]=89;
                if(kind==8)b[290]=2;
                b[309]=51; b[310]=4; b[314]=60; b[315]=-1;
                if(kind==6)b[58]=b[61]=0;
            }
            System.arraycopy(b,0,buf,0,b.length);
            return b.length;
        },q->{frames.add(q);return q.length;},true);
        probe.read(new byte[2048],200);
        assertEquals(kind==5?3:2,frames.size());
        assertEquals(3,frames.get(1)[284]);
        assertEquals(88,frames.get(1)[296]);
        if(kind==5){
            byte[] release=frames.get(2);
            assertEquals(7,release[284]);
            assertEquals(88,release[57]);
            assertEquals(1,release[33]);
            assertEquals(65535,Dhcp.sum(release,14,20,0));
        }
        return probe.summary();
    }
    @Test public void leaseAndRelease(){assertTrue(lease(5).contains("60 с"));}
    @Test public void rejection(){assertTrue(lease(6).contains("DHCPNAK"));}
    @Test public void wrongAddress(){assertTrue(lease(7).contains("Подтверждения аренды нет"));}
    @Test public void wrongServer(){assertTrue(lease(8).contains("Подтверждения аренды нет"));}

    @Test public void offerOnlyNeverRequestsLease(){
        java.util.List<byte[]> packets=new java.util.ArrayList<>();
        long[] time={0};
        Dhcp check=new Dhcp((buf,t)->{
            time[0]+=t*1000000L;
            byte[] frame=reply(packets.get(0));
            frame[6]=2;
            System.arraycopy(frame,0,buf,0,frame.length);
            return frame.length;
        },q->{packets.add(q);return q.length;},
            new CableRun(CableRun.Mode.OFFER,stage->{}),null,()->time[0]);
        assertTrue(check.read(new byte[2048],5000)>0);
        assertTrue(check.summary().contains("10.0.0.88"));
        assertTrue(check.summary().contains("Аренда не запрошена"));
        assertTrue(check.summary().contains("CIDR /24"));
        assertTrue(check.summary().contains("Первый кадр USB") || check.summary().contains("Ответ DHCP"));
        assertEquals(1,packets.size());
        assertEquals(1,packets.get(0)[284]);
    }

    @Test public void offerStopsAtFirstReply(){
        long[] time={0};
        int[] reads={0};
        byte[][] sent=new byte[1][];
        Dhcp check=new Dhcp((buf,t)->{
            time[0]+=t*1000000L;
            reads[0]++;
            byte[] frame=reply(sent[0]);
            System.arraycopy(frame,0,buf,0,frame.length);
            return frame.length;
        },q->{sent[0]=q;return q.length;},
            new CableRun(CableRun.Mode.OFFER,stage->{}),null,()->time[0]);
        assertTrue(check.read(new byte[2048],5000)>0);
        assertEquals(1,reads[0]);
        assertTrue(time[0]<5000000000L);
        assertTrue(check.summary().contains("Предложение DHCP"));
        assertTrue(check.summary().contains("не предоставлен сервером") || check.summary().contains("Аренда"));
    }

    @Test public void offerCancelDuringWait(){
        CableRun run=new CableRun(CableRun.Mode.OFFER,s->{});
        long[] time={0};
        Dhcp check=new Dhcp((buf,t)->{
            time[0]+=t*1000000L;
            run.cancel();
            return -1;
        },q->q.length,run,null,()->time[0]);
        assertEquals(0,check.read(new byte[2048],5000));
        assertTrue(check.summary().contains("остановлена"));
    }

    @Test public void operatorOfferOnly(){
        for(int third:new int[]{80,128}){
            byte[][] sent=new byte[1][];
            byte[] mac={2,1,2,3,4,5};
            long[] time={0};
            Dhcp probe=new Dhcp((buf,t)->{
                time[0]+=t*1000000L;
                byte[] b=reply(sent[0]);
                b[58]=100;b[59]=85;b[60]=(byte)third;b[61]=4;
                b[295]=-128;
                b[66]=10;b[69]=1;
                b[299]=b[302]=0;
                System.arraycopy(b,0,buf,0,b.length);
                return b.length;
            },q->{assertNull(sent[0]);sent[0]=q;assertEquals(1,q[284]);
                assertArrayEquals(mac,java.util.Arrays.copyOfRange(q,70,76));return q.length;},
                new CableRun(CableRun.Mode.OPERATOR,s->{}),mac,()->time[0]);
            assertTrue(probe.read(new byte[1500],5000)>0);
            assertTrue(probe.summary().contains("100.85."+third+".4"));
            assertTrue(probe.summary().contains("шлюз 0.0.0.0"));
            assertTrue(probe.summary().contains("Ретранслятор 10.0.0.1"));
            assertEquals(1,probe.collected().size());
        }
    }

    @Test public void collectsDistinctOffers(){
        long[] time={0};
        int[] n={0};
        byte[][] sent=new byte[1][];
        Dhcp probe=new Dhcp((buf,t)->{
            time[0]+=t*1000000L;
            if(n[0]>=3)return -1;
            byte[] b=reply(sent[0]);
            b[61]=(byte)(88+n[0]);
            b[11]=(byte)(2+n[0]);
            n[0]++;
            System.arraycopy(b,0,buf,0,b.length);
            return b.length;
        },q->{sent[0]=q;return q.length;},
            new CableRun(CableRun.Mode.OPERATOR,s->{}),null,()->time[0]);
        probe.read(new byte[2048],5000);
        assertEquals(3,probe.collected().size());
        assertTrue(probe.summary().contains("10.0.0.88"));
        assertTrue(probe.summary().contains("10.0.0.90"));
        assertTrue(probe.summary().contains("обнаружено предложений 3"));
    }

    @Test public void duplicateOffersCountedOnce(){
        long[] time={0};
        byte[][] sent=new byte[1][];
        Dhcp probe=new Dhcp((buf,t)->{
            time[0]+=t*1000000L;
            byte[] b=reply(sent[0]);
            System.arraycopy(b,0,buf,0,b.length);
            return b.length;
        },q->{sent[0]=q;return q.length;},
            new CableRun(CableRun.Mode.OPERATOR,s->{}),null,()->time[0]);
        probe.read(new byte[2048],5000);
        assertEquals(1,probe.collected().size());
        assertTrue(probe.collected().get(0).count>1);
        assertTrue(probe.summary().contains("обнаружено предложений 1"));
    }

    @Test public void ignoresForeignTransaction(){
        long[] time={0};
        byte[][] sent=new byte[1][];
        Dhcp probe=new Dhcp((buf,t)->{
            time[0]+=t*1000000L;
            byte[] b=reply(sent[0]);
            b[46]^=1;
            System.arraycopy(b,0,buf,0,b.length);
            return b.length;
        },q->{sent[0]=q;return q.length;},
            new CableRun(CableRun.Mode.OFFER,s->{}),null,()->time[0]);
        assertEquals(0,probe.read(new byte[2048],5000));
        assertTrue(probe.collected().isEmpty());
        assertTrue(probe.summary().contains("не получено"));
    }

    @Test public void operatorRetriesOnce(){
        long[] time={0};
        int[] count={0};
        Dhcp probe=new Dhcp((b,t)->{time[0]+=t*1000000L;return -1;},
            q->{assertEquals(1,q[284]);count[0]++;return q.length;},
            new CableRun(CableRun.Mode.OPERATOR,s->{}),null,()->time[0]);
        assertEquals(0,probe.read(new byte[1500],5000));
        assertEquals(2,count[0]);
        assertTrue(probe.summary().contains("не получено"));
    }

    private String session(int scenario){
        long[] time={0};
        java.util.List<byte[]> packets=new java.util.ArrayList<>();
        CableRun run=new CableRun(CableRun.Mode.CONNECT,s->{});
        Dhcp check=new Dhcp((buf,t)->{
            assertTrue(t>0 && t<=300);
            time[0]+=t*1000000L;
            assertTrue(time[0]<30000000000L);
            int count=packets.size();
            if(count==2 && time[0]>600000000L){
                if(scenario==0)run.cancel();
                return -1;
            }
            if(count==3 && (scenario==2 || scenario==3))return -1;
            if(count==4 && scenario==2)return -1;
            byte[] frame=reply(packets.get(count-1));
            frame[6]=2;
            if(count>=2){
                frame[284]=(byte)(count==3 && scenario==1?6:5);
                frame[309]=51;frame[310]=4;frame[314]=8;frame[315]=-1;
                if(count>=3 && scenario!=1)run.cancel();
            }
            System.arraycopy(frame,0,buf,0,frame.length);
            return frame.length;
        },q->{
            if(packets.size()>=2 && q[284]==3){
                assertEquals(88,q[57]);
                assertEquals(55,q[285]);
                assertEquals(65535,Dhcp.sum(q,14,20,0));
                assertEquals(packets.size()==2?1:-1,q[33]);
            }
            packets.add(q.clone());return q.length;
        },run,new byte[]{2,1,2,3,4,5},()->time[0]);
        check.read(new byte[2048],5000);
        assertEquals(scenario==1 || scenario==2?3:7,packets.get(packets.size()-1)[284]);
        return check.summary();
    }
    @Test public void disconnectReleases(){assertTrue(session(0).contains("DHCPRELEASE"));}
    @Test public void renewalRejected(){assertTrue(session(1).contains("DHCPNAK"));}
    @Test public void expiryStops(){assertTrue(session(2).contains("истёк"));}
    @Test public void broadcastRebind(){assertTrue(session(3).contains("Продлений 1"));}
    @Test public void unicastRenew(){assertTrue(session(4).contains("Продлений 1"));}

    @Test public void connectLanNeedsRealGateway(){
        long[] time={0};
        int[] acks={0};
        java.util.List<byte[]> packets=new java.util.ArrayList<>();
        CableRun run=new CableRun(CableRun.Mode.CONNECT,s->{});
        run.lan=true;
        Dhcp check=new Dhcp((buf,t)->{
            time[0]+=t*1000000L;
            byte[] frame=reply(packets.get(packets.size()-1));
            frame[6]=2;
            if(packets.size()>=2){
                frame[284]=5;
                byte[] options={53,1,5,54,4,10,0,0,1,1,4,-1,-1,-1,0,6,4,1,1,1,1,51,4,0,0,0,60,-1};
                java.util.Arrays.fill(frame,282,frame.length,(byte)0);
                System.arraycopy(options,0,frame,282,options.length);
                acks[0]++;
                if(acks[0]>2){run.cancel();return -1;}
            }
            System.arraycopy(frame,0,buf,0,frame.length);
            return frame.length;
        },q->{packets.add(q.clone());return q.length;},run,new byte[]{2,1,2,3,4,5},()->time[0]);
        check.read(new byte[2048],5000);
        assertTrue(check.summary(),check.summary().contains("маска и шлюз") || check.summary().contains("Вымышленные"));
        assertFalse(check.summary().contains("Интернет подтверждён"));
    }

    @Test public void sameMacAndTiming(){
        for(CableRun.Mode mode:new CableRun.Mode[]{CableRun.Mode.OFFER,CableRun.Mode.OPERATOR}){
            byte[] mac={2,1,2,3,4,5};
            byte[][] sent=new byte[1][];
            long[] clock={0};
            Dhcp probe=new Dhcp((buf,t)->{
                clock[0]+=42000000;
                byte[] b=reply(sent[0]);
                System.arraycopy(b,0,buf,0,b.length);
                return b.length;
            },q->{sent[0]=q;return q.length;},new CableRun(mode,s->{}),mac,()->clock[0]);
            probe.read(new byte[2048],5000);
            assertArrayEquals(mac,java.util.Arrays.copyOfRange(sent[0],6,12));
            assertTrue(probe.summary().contains("42 мс"));
            assertTrue(probe.summary().contains("от запроса"));
            assertTrue(probe.summary().contains("DISCOVER 1"));
            assertTrue(probe.summary().contains("Аренда не запрошена"));
        }
    }

    @Test public void offerRetriesOnce(){
        long[] time={0};
        int[] count={0};
        Dhcp probe=new Dhcp((b,t)->{time[0]+=t*1000000L;return -1;},
            q->{assertEquals(1,q[284]);count[0]++;return q.length;},
            new CableRun(CableRun.Mode.OFFER,s->{}),null,()->time[0]);
        assertEquals(0,probe.read(new byte[1500],5000));
        assertEquals(2,count[0]);
        assertTrue(probe.summary().contains("не получено"));
    }

    @Test public void connectCancelDuringWait(){
        CableRun run=new CableRun(CableRun.Mode.CONNECT,s->{});
        long[] time={0};
        Dhcp check=new Dhcp((buf,t)->{
            time[0]+=t*1000000L;
            run.cancel();
            return -1;
        },q->q.length,run,null,()->time[0]);
        assertEquals(0,check.read(new byte[2048],5000));
        assertTrue(check.summary().contains("остановлена"));
    }

    @Test public void retryTimingSeparatesDiscover(){
        long[] time={0};
        int[] sends={0};
        byte[][] sent=new byte[1][];
        Dhcp probe=new Dhcp((buf,t)->{
            time[0]+=t*1000000L;
            if(sends[0]<2)return -1;
            time[0]+=12000000L;
            byte[] b=reply(sent[0]);
            System.arraycopy(b,0,buf,0,b.length);
            return b.length;
        },q->{sent[0]=q;sends[0]++;return q.length;},
            new CableRun(CableRun.Mode.OFFER,s->{}),null,()->time[0]);
        probe.read(new byte[2048],5000);
        assertEquals(2,sends[0]);
        assertEquals(1,probe.collected().size());
        Dhcp.Seen seen=probe.collected().get(0);
        assertEquals(2,seen.discover);
        assertTrue(seen.firstMs>=5000);
        assertTrue(seen.replyMs<1000);
        assertTrue(probe.summary().contains("DISCOVER 2"));
        assertTrue(probe.summary().contains("от запроса"));
        assertTrue(probe.summary().contains("от начала"));
    }
}
