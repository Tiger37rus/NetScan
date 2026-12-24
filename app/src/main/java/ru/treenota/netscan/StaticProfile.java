package ru.treenota.netscan;

final class StaticProfile {
    final String name, encoded;
    final byte[] local, gateway;
    StaticProfile(String name,String encoded){
        this.name=name.trim();
        if(this.name.isEmpty() || this.name.length()>48)throw new IllegalArgumentException("Название от 1 до 48 символов");
        this.encoded=encoded;
        String[] parts=encoded.split(";",-1);
        if(parts.length!=5)throw new IllegalArgumentException("Проверьте поля профиля");
        local=parse(parts[0],"IPv4");
        byte[] mask=parse(parts[1],"маску");
        gateway=parse(parts[2],"шлюз");
        if(!GatewayFrames.onLink(local,mask,gateway))
            throw new IllegalArgumentException("Нужны разные адреса в одной подсети с маской от /1 до /30");
        for(int i=3;i<5;i++){
            if(parts[i].isEmpty())continue;
            int first=parse(parts[i],"DNS")[0]&255;
            if(first==0 || first==127 || first>=224)throw new IllegalArgumentException("Проверьте DNS");
        }
    }
    private static byte[] parse(String value,String field){
        byte[] bytes=new byte[4];
        String[] parts=value.split("\\.",-1);
        if(parts.length==4){
            for(int i=0;i<4;i++){
                if(!parts[i].matches("0|[1-9][0-9]{0,2}") || Integer.parseInt(parts[i])>255)
                    throw new IllegalArgumentException("Проверьте "+field);
                bytes[i]=(byte)Integer.parseInt(parts[i]);
            }
            return bytes;
        }
        throw new IllegalArgumentException("Проверьте "+field);
    }
    EcmTrial.Input check(EcmTrial.Input input,LanMarker.Output output,CableRun run,byte[] mac){
        return new EcmTrial.Input(){
            String result;
            public int read(byte[] b,int timeout){
                if(!EcmAddress.unicast(mac)){result="Не удалось прочитать MAC адаптера. Проверка пропущена.";return 0;}
                GatewayFrames frames=new GatewayFrames(mac,local,gateway);
                result="Статический IPv4\\nIP "+encoded.split(";")[0]+"\\nШлюз "+encoded.split(";")[2]+"\\n"
                    +new GatewayCheck(input,output,run,frames,System::nanoTime).test(b);
                return 0;
            }
            public String summary(){return result;}
        };
    }
}
