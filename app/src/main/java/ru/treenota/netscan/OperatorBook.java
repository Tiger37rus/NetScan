package ru.treenota.netscan;

import java.util.*;

final class OperatorBook {
    static volatile OperatorBook current=builtin();
    final long revision;
    private final Map<String,Set<String>> entries=new HashMap<>();
    private final Set<String> names=new HashSet<>();
    private final Map<String,String> brands=new HashMap<>();
    private final Map<String,byte[]> logos=new HashMap<>();
    void logo(String key,byte[] png){logos.put(key,png);}
    byte[] logo(String brand){return logos.get(brand.trim().toLowerCase(Locale.ROOT));}
    String brand(String line){
        int end=line.lastIndexOf(" · по ");
        if(!line.startsWith("Возможно, ")||end<="Возможно, ".length())return null;
        return brands.get(line.substring("Возможно, ".length(),end));
    }
    String brandOfTitle(String title){
        if(title==null || title.isEmpty())return null;
        String brand=brands.get(title);
        if(brand!=null)return brand;
        int split=title.indexOf(" · ");
        return split>0?title.substring(0,split):title;
    }
    static String initials(String brand){
        String[] parts=brand.trim().split("\\s+");
        String first=parts[0];
        String letters=parts.length>1?first.substring(0,first.offsetByCodePoints(0,1))
                +parts[1].substring(0,parts[1].offsetByCodePoints(0,1)):
                first.substring(0,first.offsetByCodePoints(0,Math.min(2,first.codePointCount(0,first.length()))));
        return letters.toUpperCase(Locale.ROOT);
    }
    OperatorBook(long revision){this.revision=revision;}
    private static OperatorBook builtin(){
        OperatorBook b=new OperatorBook(-1);
        for(String cidr:new String[]{"100.85.0.0/17","100.85.128.0/17"})
            b.add("МТС","Иваново",cidr,"");
        for(String ac:new String[]{"RDP","BRAS-37-000-2"})
            b.add("МТС","Иваново","",ac);
        return b;
    }
    String status(){
        return (revision<0?"Встроенная база":"База № "+revision)+" · Карточек: "+names.size();
    }
    static int bits(byte[] ip){
        int n=0;
        for(byte b:ip)n=n<<8|(b&255);
        return n;
    }
    static int prefix(byte[] mask){
        if(mask==null||mask.length!=4)return -1;
        int n=bits(mask),p=Integer.bitCount(n);
        return p>0 && n==(-1<<(32-p))?p:-1;
    }
    void add(String name,String city,String cidr,String ac){
        String title=name+(city.isEmpty()?"":" · "+city);
        if(name.trim().isEmpty()||name.length()>128||city.length()>128||ac.length()>192||
            (cidr.isEmpty()&&ac.isEmpty())||(title+ac).matches("(?s).*\\p{Cc}.*"))throw new IllegalArgumentException();
        if(!cidr.isEmpty()){
            String[] parts=cidr.split("[./]",-1);
            if(parts.length!=5)throw new IllegalArgumentException();
            byte[] ip=new byte[4];
            for(int i=0;i<4;i++){
                int v=Integer.parseInt(parts[i]);
                if(v<0||v>255||!parts[i].equals(""+v))throw new IllegalArgumentException();
                ip[i]=(byte)v;
            }
            int p=Integer.parseInt(parts[4]);
            if(p<1||p>32||!parts[4].equals(""+p)||!cidr.contains("/")||
               cidr.indexOf('/')!=cidr.lastIndexOf('/')||!cidr.endsWith("/"+p)||
               (bits(ip)&(-1<<(32-p)))!=bits(ip))throw new IllegalArgumentException();
            put(p+":"+bits(ip),title);
        }
        if(!ac.isEmpty())put("ac:"+ac,title);
        names.add(title);
        brands.put(title,name);
    }
    private void put(String key,String title){
        entries.computeIfAbsent(key,k->new LinkedHashSet<>()).add(title);
    }
    private String match(Set<String> hits,String source){
        if(hits==null)return "Нет совпадения по "+source+".";
        if(hits.size()>1)return "Несколько совпадений по "+source+" ("+hits.size()+").";
        return "Возможно, "+hits.iterator().next()+" · по "+source;
    }
    String ip(byte[] ip,int prefix){
        Set<String> hits=ipHits(ip,prefix);
        if(ip==null||ip.length!=4)return "Нет IPv4.";
        if(hits.isEmpty())return "Нет совпадения по IP.";
        int n=bits(ip);
        for(int p=32;p>0;p--){
            if(revision<0 && prefix!=p)continue;
            if(entries.get(p+":"+(n&(-1<<(32-p))))!=null)return match(hits,"подсети /"+p);
        }
        return match(hits,"подсети");
    }
    String ac(String value){return match(entries.get("ac:"+value),"AC-Name");}
    Set<String> ipHits(byte[] ip,int prefix){
        if(ip==null||ip.length!=4)return Collections.emptySet();
        int n=bits(ip);
        for(int p=32;p>0;p--){
            if(revision<0 && prefix>0 && prefix!=p)continue;
            Set<String> hits=entries.get(p+":"+(n&(-1<<(32-p))));
            if(hits!=null)return hits;
        }
        return Collections.emptySet();
    }
    Set<String> acHits(String value){
        if(value==null||value.isEmpty())return Collections.emptySet();
        Set<String> hits=entries.get("ac:"+value);
        return hits==null?Collections.emptySet():hits;
    }
    static boolean sharedAddress(byte[] ip){
        if(ip==null||ip.length!=4)return true;
        int a=ip[0]&255,b=ip[1]&255;
        return a==0||a==10||a==127||a==169&&b==254||a==192&&b==168
            ||a==172&&b>=16&&b<=31||a==100&&b>=64&&b<=127;
    }
}
