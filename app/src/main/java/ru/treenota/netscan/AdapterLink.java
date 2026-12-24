package ru.treenota.netscan;

// Read-only USB vendor requests. No interface claim or configuration change.
final class AdapterLink {
    static String read(String id,String revision,int config,boolean union,RtlLink.Reader port,StringBuilder log){
        if("0BDA:8153".equals(id) && "3100".equals(revision)
                && (config==1 || (config==2 && union)))return RtlLink.check(port,log);
        String unknown="Скорость недоступна";
        if(!"0B95:1790".equals(id) || !"0200".equals(revision) || config!=1)return unknown;
        // Linux ax88179_178a.c: AX_ACCESS_PHY, AX88179_PHY_ID, GMII_PHY_PHYSR
        byte[] raw=new byte[2];
        int n;
        try {n=port.read(0xc0,2,3,0x11,raw,800);}
        catch(RuntimeException e){n=-1;}
        int v=(raw[0]&255)|((raw[1]&255)<<8);
        log.append("AX88179 PHY 11 · bytes=").append(n).append(" · ").append(Probe.hex(v,4)).append("\n");
        if(n!=2 || v==65535)return unknown;
        if((v&0x400)==0)return RtlLink.DOWN;
        int speed=new int[]{10,100,1000,0}[v>>>14];
        if(speed==0)return "Линк есть · скорость неизвестна";
        return speed+" Мбит/с · "+((v&0x2000)!=0?"Full Duplex":"Half Duplex");
    }
}
