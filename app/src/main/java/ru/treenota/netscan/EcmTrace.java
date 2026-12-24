package ru.treenota.netscan;

import static ru.treenota.netscan.Dhcp.word;

// Only aggregate counters. No payloads, addresses or credentials are retained.
final class EcmTrace {
    int writes,reads,empty,vlan,pado,dhcp,padi,discover,shortWrites,fast;
    void sent(byte[] b,int n){
        if(n!=b.length){shortWrites++;return;}
        writes++;
        if(n>=20 && word(b,12)==0x8863 && b[15]==9)padi++;
        if(n>=285 && word(b,12)==0x0800 && b[23]==17 && word(b,34)==68
                && word(b,36)==67 && b[282]==53 && b[284]==1)discover++;
    }
    void received(byte[] b,int n,int timeout,long ns){
        if(n<=0){
            empty++;
            if(timeout>=50 && ns<5000000L)fast++;
            return;
        }
        reads++;
        if(n<14 || n>b.length)return;
        int offset=14,type=word(b,12);
        if(type==0x8100 || type==0x88a8){
            vlan++;
            if(n<18)return;
            type=word(b,16);offset=18;
        }
        if(type==0x8863 && n>=offset+6 && b[offset+1]==7)pado++;
        if(type!=0x0800 || n<offset+20 || b[offset+9]!=17)return;
        int h=(b[offset]&15)*4,u=offset+h;
        if(h>=20 && n>=u+8 && word(b,u)==67 && word(b,u+2)==68)dhcp++;
    }
    String report(){
        return "\nUSB TX="+writes+" · неполных="+shortWrites+" · DISCOVER="+discover+" · PADI="+padi
            +"\nUSB RX="+reads+" · UDP 67→68="+dhcp+" · PADO="+pado+" · VLAN="+vlan
            +" · без данных="+empty+" · быстрых отказов="+fast;
    }
    static EcmTrial.Input combined(EcmTrial.Input dhcp,EcmTrial.Input ppp,CableRun run){
        return new EcmTrial.Input(){
            private String result;
            public int read(byte[] b,int timeout){
                int first=dhcp.read(b,timeout);
                result=dhcp.summary();
                if(run.cancelled())return first;
                int second=ppp.read(b,timeout);
                result+="\n"+ppp.summary();
                return Math.max(first,second);
            }
            public String summary(){return result;}
        };
    }
}
