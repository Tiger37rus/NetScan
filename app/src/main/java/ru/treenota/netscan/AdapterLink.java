package ru.treenota.netscan;

// Read-only USB vendor requests. No interface claim or configuration change.
final class AdapterLink {
    static String read(String id,String revision,int config,boolean union,RtlLink.Reader port,StringBuilder log){
        if("0BDA:8153".equals(id) && "3100".equals(revision)
                && (config==1 || (config==2 && union)))return RtlLink.check(port,log);
        String unknown="Скорость недоступна";
        if(!"0B95:1790".equals(id) || config!=1)return unknown;
        if(!"0200".equals(revision) && !"0100".equals(revision))return unknown;
        // Linux ax88179_178a.c: AX_ACCESS_PHY, AX88179_PHY_ID, GMII_PHY_PHYSR
        byte[] raw=new byte[2];
        int n;
        try {n=port.read(0xc0,2,3,0x11,raw,800);}
        catch(RuntimeException e){n=-1;}
        int v=(raw[0]&255)|((raw[1]&255)<<8);
        log.append(("0100".equals(revision)?"AX88179":"AX88179B")+" PHY 11 · bytes=").append(n);
        if(n==2)log.append(" · ").append(Probe.hex(v,4));
        log.append("\n");
        return AsixGuard.phyStatus(n,v);
    }
}
