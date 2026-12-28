package ru.treenota.netscan;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Public Russian iPerf3 list. Addresses are checked, duplicates are dropped. */
final class IperfCatalog {
    static final class Server {
        final String name,city,host;
        final int[] ports;
        Server(String name,String city,String host,int[] ports){
            this.name=name;this.city=city;this.host=host;this.ports=ports;
        }
        String brand(){
            String brand=name;
            if(brand.toLowerCase(Locale.ROOT).endsWith(" "+city.toLowerCase(Locale.ROOT)))
                brand=brand.substring(0,brand.length()-city.length()-1).trim();
            switch(brand.toLowerCase(Locale.ROOT)){
                case "mts": return "МТС";
                case "ttk": return "ТТК";
                case "ertelecom": return "ЭР-Телеком";
                case "beeline": return "Билайн";
                default: return brand;
            }
        }
        String cityName(){return localCity(city);}
        String title(){
            String brand=brand();
            if(city.equals("—") || city.equalsIgnoreCase(brand))return brand;
            return brand+" · "+cityName();
        }
        String endpoint(){return host+":"+firstPort();}
        boolean matches(String query){
            String key=normalize(name+" "+city+" "+title()+" "+endpoint());
            for(String token:normalize(query).split(" +"))if(!key.contains(token))return false;
            return true;
        }
        int firstPort(){return ports[0];}
    }
    private static String normalize(String value){
        return value.trim().toLowerCase(Locale.ROOT).replace('ё','е').replace("-","");
    }
    private static String localCity(String city){
        switch(city.toLowerCase(Locale.ROOT)){
            case "astrakhan": return "Астрахань";
            case "barnaul": return "Барнаул";
            case "bryansk": return "Брянск";
            case "cheboksary": return "Чебоксары";
            case "chelyabinsk": return "Челябинск";
            case "irkutsk": return "Иркутск";
            case "izhevsk": return "Ижевск";
            case "kazan": return "Казань";
            case "kirov": return "Киров";
            case "krasnodar": return "Краснодар";
            case "krasnoyarsk": return "Красноярск";
            case "kurgan": return "Курган";
            case "kursk": return "Курск";
            case "lipetsk": return "Липецк";
            case "magnitogorsk": return "Магнитогорск";
            case "moscow": return "Москва";
            case "naberezhnye chelny": return "Набережные Челны";
            case "nizhny novgorod": return "Нижний Новгород";
            case "novokuznetsk": return "Новокузнецк";
            case "novosibirsk": return "Новосибирск";
            case "omsk": return "Омск";
            case "orenburg": return "Оренбург";
            case "penza": return "Пенза";
            case "perm": return "Пермь";
            case "rostov-on-don": return "Ростов-на-Дону";
            case "ryazan": return "Рязань";
            case "saint petersburg": return "Санкт-Петербург";
            case "samara": return "Самара";
            case "saransk": return "Саранск";
            case "saratov": return "Саратов";
            case "tomsk": return "Томск";
            case "tula": return "Тула";
            case "tver": return "Тверь";
            case "tyumen": return "Тюмень";
            case "ufa": return "Уфа";
            case "ulyanovsk": return "Ульяновск";
            case "vladimir": return "Владимир";
            case "volgograd": return "Волгоград";
            case "voronezh": return "Воронеж";
            case "yakutsk": return "Якутск";
            case "yaroslavl": return "Ярославль";
            case "yekaterinburg": return "Екатеринбург";
            case "yoshkar-ola": return "Йошкар-Ола";
            default: return city;
        }
    }
    static List<Server> parse(String text){
        List<Server> out=new ArrayList<>();
        if(text==null)return out;
        Map<String,Server> seen=new LinkedHashMap<>();
        String name="",city="",host="",port="";
        for(String raw:text.split("\n")){
            String line=raw.trim();
            if(line.startsWith("- ")){
                add(seen,name,city,host,port);
                name=city=host=port="";
                line=line.substring(2).trim();
            }
            int cut=line.indexOf(':');
            if(cut<=0)continue;
            String key=line.substring(0,cut).trim();
            String value=line.substring(cut+1).trim();
            if("Name".equals(key))name=value;
            else if("City".equals(key))city=value;
            else if("address".equals(key))host=value;
            else if("port".equals(key))port=value;
        }
        add(seen,name,city,host,port);
        out.addAll(seen.values());
        return out;
    }
    static List<Server> autoOrder(List<Server> all){
        List<Server> first=new ArrayList<>(),rest=new ArrayList<>();
        if(all==null)return first;
        for(Server server:all){
            if(server.city.toLowerCase(Locale.ROOT).contains("moscow")
                    || server.city.toLowerCase(Locale.ROOT).contains("моск"))first.add(server);
            else rest.add(server);
        }
        first.addAll(rest);
        return first;
    }
    static boolean hostOk(String host){
        if(host==null)return false;
        String value=host.trim();
        if(value.isEmpty() || value.length()>253 || value.contains(" ") || value.contains("/"))return false;
        if(ipv4(value))return true;
        if(value.startsWith(".") || value.endsWith(".") || value.contains(".."))return false;
        for(int i=0;i<value.length();i++){
            char c=value.charAt(i);
            if(!(c>='a' && c<='z' || c>='A' && c<='Z' || c>='0' && c<='9' || c=='.' || c=='-'))return false;
        }
        return value.contains(".");
    }
    static boolean ipv4(String host){
        if(host==null)return false;
        String[] p=host.trim().split("\\.");
        if(p.length!=4)return false;
        try{
            for(String part:p){
                if(part.isEmpty() || part.length()>3)return false;
                int n=Integer.parseInt(part);
                if(n<0 || n>255)return false;
            }
            return true;
        }catch(NumberFormatException e){return false;}
    }
    static int[] ports(String text){
        if(text==null)return new int[0];
        String value=text.trim();
        try{
            if(value.contains("-")){
                String[] p=value.split("-",2);
                int a=Integer.parseInt(p[0].trim()),b=Integer.parseInt(p[1].trim());
                if(a<1 || b>65535 || b<a || b-a>32)return new int[0];
                int[] out=new int[b-a+1];
                for(int i=0;i<out.length;i++)out[i]=a+i;
                return out;
            }
            int port=Integer.parseInt(value);
            return port>=1 && port<=65535?new int[]{port}:new int[0];
        }catch(NumberFormatException e){return new int[0];}
    }
    private static void add(Map<String,Server> seen,String name,String city,String host,String port){
        if(!hostOk(host))return;
        int[] ports=ports(port);
        if(ports.length==0)return;
        String key=host.toLowerCase(Locale.ROOT)+":"+ports[0]+"-"+ports[ports.length-1];
        if(seen.containsKey(key))return;
        seen.put(key,new Server(name.isEmpty()?host:name,city.isEmpty()?"—":city,host,ports));
    }
}
