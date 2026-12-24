package ru.treenota.netscan;
public class DataProbeTest {
    static class Port implements DataProbe.Access<Integer> {
        int claimed=-1, released=-1, alt=1;
        boolean grant=true, free=true;
        public boolean claim(Integer i){ claimed=i; return grant; }
        public int alternate(int i){ if(i!=claimed)throw new AssertionError(); if(alt==-2)throw new IllegalStateException(); return alt; }
        public boolean release(Integer i){ released=i; return free; }
    }
    static void check(boolean ok){ if(!ok)throw new AssertionError(); }
    @org.junit.Test public void scenarios(){
        DataProbe<Integer> d=new DataProbe<>();
        Port a=new Port();
        StringBuilder log=new StringBuilder();
        d.add(0,0,0,2,true,false);
        d.add(1,1,0,10,false,false);
        check(d.run(a,log).contains("однозначно") && a.claimed==-1);
        d.add(1,1,1,10,true,true);
        check(d.run(a,log).contains("Обмен") && a.claimed==1 && a.released==1);
        a.alt=0;
        check(d.run(a,log).contains("нет пары"));
        a.alt=-2; a.released=-1;
        check(d.run(a,log).contains("неизвестен") && a.released==1);
        a.free=false;
        check(d.run(a,log).contains("Переподключите"));
        a.grant=false; a.released=-1;
        check(d.run(a,log).contains("не предоставил") && a.released==-1);
        d.add(2,2,1,10,true,true);
        check(d.run(a,log).contains("однозначно"));
        d=new DataProbe<>();
        d.add(0,0,0,255,true,true);
        a=new Port(); a.alt=0;
        check(d.run(a,log).contains("Обмен") && a.released==0);
    }
}
