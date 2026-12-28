package ru.treenota.netscan;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import static ru.treenota.netscan.IptvServiceInfo.u16;

/** DVB SDT actual TS (EN 300 468). Names are suggestions, never playlist edits. */
final class IptvServiceNames {
    private int transport=-1,version=-1;
    private final LinkedHashMap<Integer,String> names=new LinkedHashMap<>();

    String get(int ts,int program){
        if(ts!=transport || program<0)return "";
        String name=names.get(program);
        return name==null?"":name;
    }

    void accept(byte[] b,int end,int currentTs,int program){
        if(end<11 || b[0]!=0x42 || (b[6]&255)>(b[7]&255))return;
        int ts=u16(b,3),v=(b[5]>>1)&31;
        if(currentTs!=-1 && currentTs!=ts)return;
        // Validate the loop before replacing a previous table. SDT can arrive before PAT.
        int p=11;
        while(p+5<=end)p+=5+(u16(b,p+3)&4095);
        if(p!=end)return;
        if(ts!=transport || v!=version){
            names.clear();
            transport=ts;version=v;
        }
        for(p=11;p<end;){
            int id=u16(b,p),next=p+5+(u16(b,p+3)&4095);
            if(id==program || program<0 && names.size()<64){
                String name=descriptor(b,p+5,next);
                if(!name.isEmpty())names.put(id,name);
            }
            p=next;
        }
    }

    private static String descriptor(byte[] b,int p,int end){
        while(p+2<=end){
            int next=p+2+(b[p+1]&255);
            if(next>end)return "";
            if(b[p]==0x48 && p+5<=next){
                int lenAt=p+4+(b[p+3]&255);
                if(lenAt>=next || lenAt+1+(b[lenAt]&255)!=next)return "";
                return decode(b,lenAt+1,next);
            }
            p=next;
        }
        return "";
    }

    static String decode(byte[] b,int p,int end){
        if(p>=end)return "";
        int code=b[p]&255;
        try{
            Charset charset=StandardCharsets.US_ASCII;
            if(code<32){
                p++;
                if(code==0x15)charset=StandardCharsets.UTF_8;
                else if(code==0x11)charset=StandardCharsets.UTF_16BE;
                else if(code==0x10 && p+2<=end && b[p]==0){
                    charset=Charset.forName("ISO-8859-"+(b[p+1]&255));p+=2;
                }else if(code>=1 && code<=11)charset=Charset.forName("ISO-8859-"+(code+4));
                else return "";
            }else{
                // Plain ASCII is also the common subset of unmarked DVB text.
                for(int i=p;i<end;i++)if(b[i]<0){charset=StandardCharsets.UTF_8;break;}
            }
            return clean(charset.newDecoder().decode(ByteBuffer.wrap(b,p,end-p)).toString());
        }catch(CharacterCodingException | IllegalArgumentException unsupported){
            return "";
        }
    }

    static String clean(String value){
        if(value==null || value.indexOf('\ufffd')>=0)return "";
        StringBuilder out=new StringBuilder();
        for(int p=0;p<value.length();){
            int c=value.codePointAt(p);
            p+=Character.charCount(c);
            if(Character.getType(c)==Character.FORMAT || c==0x86 || c==0x87)continue;
            if(Character.isISOControl(c) || Character.isSpaceChar(c))c=' ';
            if(c==' ' && (out.length()==0 || out.charAt(out.length()-1)==' '))continue;
            if(out.length()+Character.charCount(c)>64)break;
            out.appendCodePoint(c);
        }
        return out.toString().trim();
    }
}
