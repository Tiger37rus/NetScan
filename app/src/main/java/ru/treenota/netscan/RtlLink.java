package ru.treenota.netscan;

// RTL8153 PLA_PHYSTATUS, Linux drivers/net/usb/r8152.c and include/linux/usb/r8152.h
final class RtlLink {
    static final String DOWN="Линк не установлен";
    interface Reader { int read(int type,int request,int value,int index,byte[] buffer,int timeout); }
    static String check(Reader port,StringBuilder log){
        byte[] raw=new byte[4];
        int n;
        try { n=port.read(0xc0,5,0xe908,0x0100,raw,800); }
        catch(RuntimeException e){ n=-1; }
        log.append("RTL8153 PHY E908 · bytes=").append(n);
        String status="Скорость недоступна";
        if(n==4){
            int v=raw[0]&255;
            log.append(" · status=0x").append(Probe.hex(v,2));
            if(v!=255){
                if((v&2)==0)status=DOWN;
                else {
                    int bits=v&28;
                    int speed=bits==16?1000:bits==8?100:bits==4?10:0;
                    status=speed==0?"Линк есть · скорость неизвестна":
                        speed+" Мбит/с · "+((v&1)!=0?"Full Duplex":"Half Duplex");
                }
            }
        }
        log.append(" · ").append(status).append("\n");
        return status;
    }
}
