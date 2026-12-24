package ru.treenota.netscan;

import java.nio.charset.StandardCharsets;

final class LanMarker implements EcmTrial.Input {
    private static final byte[] PREFIX="NETSCAN-RX-13/".getBytes(StandardCharsets.US_ASCII);
    private final EcmTrial.Input source;
    interface Output { int send(byte[] frame); }
    private final Output output;
    private String sent;
    private String code;
    private int count;

    LanMarker(EcmTrial.Input source) { this(source,null); }
    LanMarker(EcmTrial.Input source,Output output) { this.source=source;this.output=output; }

    private static int word(byte[] b,int i){return (b[i]&255)*256+(b[i+1]&255);}
    static String parse(byte[] b,int n){
        if(n<42 || n>b.length || word(b,12)!=0x0800)return null;
        for(int i=0;i<6;i++)if(b[i]!=-1)return null;
        int ip=14, header=(b[ip]&15)*4, udp=ip+header, length=8+PREFIX.length+6;
        if((b[ip]&240)!=64 || header<20 || udp+length>n || b[ip+9]!=17 ||
           (word(b,ip+6)&0x3fff)!=0 || word(b,ip+2)!=header+length ||
           word(b,udp+2)!=49173 || word(b,udp+4)!=length)return null;
        for(int i=ip+16;i<ip+20;i++)if(b[i]!=-1)return null;
        int offset=udp+8;
        for(byte v:PREFIX)if(b[offset++]!=v)return null;
        for(int i=offset;i<offset+6;i++)if(b[i]<48||b[i]>57)return null;
        return new String(b,offset,6,StandardCharsets.US_ASCII);
    }

    public int read(byte[] b,int timeout){
        long start=System.nanoTime();
        int last=-1;
        for(int i=0;i<512;i++){
            int left=timeout-(int)((System.nanoTime()-start)/1000000L);
            if(left<=0)break;
            int n=source.read(b,left);
            if(n<=0 || n>b.length)break;
            last=n;
            count++;
            code=parse(b,n);
            if(code!=null)break;
        }
        if(code!=null && output!=null){
            java.security.SecureRandom random=new java.security.SecureRandom();
            String phone=Integer.toString(100000+random.nextInt(900000));
            byte[] mac=new byte[6];
            random.nextBytes(mac);
            byte[] frame=LanReply.make(code,phone,mac);
            sent="Запись в USB не подтверждена.";
            try {
                int n=output.send(frame);
                if(n==frame.length)sent="Код телефона: "+phone+". Сверьте на ПК.";
                else sent+=" TX="+n+"/"+frame.length;
            } catch(RuntimeException ignored) {}
        }
        return last;
    }

    public String summary(){
        return code==null ? "Метка ПК не найдена. Чтений с данными: "+count+"."
                : "Получена метка ПК: "+code+". "+(sent==null?"Сверьте код на компьютере.":sent);
    }
}
