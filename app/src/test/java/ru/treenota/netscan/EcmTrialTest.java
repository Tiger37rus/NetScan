package ru.treenota.netscan;
public class EcmTrialTest {
    static class Fake implements EcmTrial.Port {
        int alt, mode, releases, switches;
        public boolean claim(){return mode!=1;}
        public int current(){return alt;}
        public boolean select(int n){
            switches++;
            alt=n;
            if(mode==2 && n==1)throw new IllegalStateException();
            return !(mode==3 && n==0);
        }
        public boolean release(){ releases++; return mode!=4; }
    }
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    @org.junit.Test public void trial(){
        byte[] raw={9,2,23,0,2,2,0,0,0,9,4,0,0,1,2,6,0,0,5,36,6,0,1};
        check(EcmTrial.union(raw));
        raw[5]=1;check(!EcmTrial.union(raw));
        raw[5]=2;raw[22]=2;check(!EcmTrial.union(raw));
        check(!EcmTrial.union(new byte[]{0}));
        for(int i=0;i<6;i++){
            Fake a=new Fake();a.mode=i;if(i==5)a.alt=1;
            String result=EcmTrial.run(a,new StringBuilder());
            check(a.releases==(i==1?0:1));
            check(a.switches==(i==1||i==5?0:2));
            check(a.alt==(i==5?1:0));
            check(result.contains("Обмен")== (i==0));
            check(result.contains("Отключите")== (i==3||i==4));
        }
    }
    @org.junit.Test public void receive(){
        for(int mode=0;mode<6;mode++){
            Fake a=new Fake();a.mode=mode;if(mode==5)a.alt=1;
            int[] calls={0};
            String result=EcmTrial.run(a,new StringBuilder(),(buffer,timeout)->{
                calls[0]++;check(a.alt==1 && timeout==5000);return 64;
            });
            check(calls[0]==((mode==0||mode==3||mode==4)?1:0));
            check(result.contains("64 Б")== (mode==0));
            check(a.releases==(mode==1?0:1));
        }
        Fake a=new Fake();
        check(EcmTrial.run(a,new StringBuilder(),(b,t)->-1).contains("не получены"));
        check(EcmTrial.run(a,new StringBuilder(),(b,t)->{throw new IllegalStateException();}).contains("прервано"));
        check(a.alt==0 && a.releases==2);
    }
    @org.junit.Test public void journalKeepsUsbWithoutRepeatingSummary(){
        Fake a=new Fake();
        StringBuilder log=new StringBuilder();
        String result=EcmTrial.run(a,log,new EcmTrial.Input(){
            public int read(byte[] b,int timeout){return 80;}
            public String summary(){return "DHCP · обнаружено предложений 1";}
        });
        check(result.contains("DHCP · обнаружено предложений 1"));
        check(log.toString().contains("результат чтения=80"));
        check(log.toString().contains("release OK"));
        check(!log.toString().contains("DHCP · обнаружено предложений 1"));
    }
}
