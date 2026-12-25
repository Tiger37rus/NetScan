package ru.treenota.netscan;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class OperatorMatch {
    static final class Verdict {
        final String title,confidence,reason;
        final List<String> candidates;
        Verdict(String title,String confidence,String reason,List<String> candidates){
            this.title=title;this.confidence=confidence;this.reason=reason;this.candidates=candidates;
        }
    }

    static Verdict evaluate(OperatorBook book,List<Dhcp.Seen> dhcp,List<PppoeDiscovery.Seen> ppp){
        Map<String,Set<String>> byOperator=new LinkedHashMap<>();
        Set<String> unknownAc=new LinkedHashSet<>();
        Set<String> dhcpMacs=new LinkedHashSet<>(),pppMacs=new LinkedHashSet<>(),paired=new LinkedHashSet<>();
        boolean sharedOnly=false,publicIp=false,acHit=false,ipHit=false,serverHit=false;
        for(Dhcp.Seen offer:dhcp){
            if(offer.mac!=null && !offer.mac.equals("—"))dhcpMacs.add(offer.mac);
            Set<String> hits=book.ipHits(offer.address,OperatorBook.prefix(offer.maskBytes));
            if(!hits.isEmpty()){
                ipHit=true;
                if(OperatorBook.sharedAddress(offer.address))sharedOnly=true;
                else publicIp=true;
                add(byOperator,hits,"подсеть "+offer.ip);
            }
            if(offer.serverBytes!=null){
                Set<String> servers=book.ipHits(offer.serverBytes,-1);
                if(!servers.isEmpty()){
                    serverHit=true;
                    add(byOperator,servers,"DHCP-сервер "+offer.server);
                }
            }
        }
        for(PppoeDiscovery.Seen ac:ppp){
            if(ac.mac!=null && !ac.mac.isEmpty())pppMacs.add(ac.mac);
            if(ac.rawName==null||ac.rawName.isEmpty())continue;
            Set<String> hits=book.acHits(ac.rawName);
            if(hits.isEmpty()){unknownAc.add(ac.rawName);continue;}
            acHit=true;
            add(byOperator,hits,"AC-Name "+ac.rawName);
        }
        for(String mac:dhcpMacs)if(pppMacs.contains(mac))paired.add(mac);
        List<String> names=new ArrayList<>(byOperator.keySet());
        String macNote=paired.isEmpty()?""
            :" DHCP и PPPoE ответили с одного MAC у "+paired.size()
                +(paired.size()==1?" узла":" узлов")
                +". Совпадение MAC группирует наблюдения и не доказывает оператора.";
        if(names.isEmpty()){
            String reason=dhcp.isEmpty()&&ppp.isEmpty()
                ?"Нет ответов DHCP и PPPoE. Это не доказывает отсутствие оператора."
                :"Недостаточно совпадений со справочником. Оператор не назначен.";
            if(!unknownAc.isEmpty())reason+=" Неизвестные концентраторы: "+String.join(", ",unknownAc)+".";
            reason+=macNote;
            return new Verdict("Оператор не определён","недостаточно данных",reason,names);
        }
        if(names.size()>1){
            StringBuilder reason=new StringBuilder("Признаки указывают на разных операторов.");
            for(String name:names)reason.append(' ').append(name).append(": ").append(String.join(", ",byOperator.get(name))).append('.');
            reason.append(macNote);
            return new Verdict("Несколько возможных операторов","конфликт",reason.toString(),names);
        }
        String title=names.get(0);
        Set<String> signs=byOperator.get(title);
        boolean dhcpFamily=ipHit||serverHit;
        boolean related=dhcpFamily && acHit && !paired.isEmpty();
        boolean independent=dhcpFamily && acHit && paired.isEmpty() && !dhcpMacs.isEmpty() && !pppMacs.isEmpty();
        String confidence,reason;
        if(independent){
            confidence="высокая";
            reason="Совпали признаки разных узлов: "+String.join(", ",signs)+".";
        }else if(related || (dhcpFamily && acHit)){
            confidence="высокая";
            reason=related
                ?"Совпали связанные признаки "+(paired.size()==1?"одного узла":paired.size()+" узлов")+": "+String.join(", ",signs)+". Подсеть, DHCP-сервер и AC-Name одного и того же узла не считаются независимыми."
                :"Совпали DHCP и AC-Name: "+String.join(", ",signs)+".";
        }else if(acHit){
            confidence="средняя";
            reason="Совпадение по имени концентратора. Имя само по себе не уникально.";
        }else if(publicIp){
            confidence="средняя";
            reason="Совпадение по публичной подсети. Диапазон может использоваться повторно.";
        }else{
            confidence="низкая";
            reason=sharedOnly
                ?"Совпадение только по частному или CGNAT-адресу. Такой диапазон не определяет оператора однозначно."
                :"Совпадение по одному семейству признаков DHCP.";
        }
        if(!unknownAc.isEmpty())reason+=" Есть концентраторы вне справочника: "+String.join(", ",unknownAc)+".";
        reason+=macNote;
        reason+=" Повторы ответов уверенность не повышают.";
        return new Verdict(title,confidence,reason,names);
    }

    static String pairs(List<Dhcp.Seen> dhcp,List<PppoeDiscovery.Seen> ppp){
        Map<String,StringBuilder> nodes=new LinkedHashMap<>();
        for(Dhcp.Seen offer:dhcp){
            if(offer.mac==null||offer.mac.equals("—"))continue;
            nodes.computeIfAbsent(offer.mac,k->new StringBuilder("Узел · MAC ").append(k))
                .append(" · DHCP ").append(offer.server).append(" / ").append(offer.ip);
        }
        for(PppoeDiscovery.Seen ac:ppp){
            if(ac.mac==null||ac.mac.isEmpty())continue;
            String name=ac.rawName==null||ac.rawName.isEmpty()?ac.name:ac.rawName;
            StringBuilder row=nodes.computeIfAbsent(ac.mac,k->new StringBuilder("Узел · MAC ").append(k));
            row.append(" · PPPoE ").append(name==null||name.isEmpty()?"имя не указано":name);
        }
        if(nodes.isEmpty())return "";
        StringBuilder s=new StringBuilder();
        for(StringBuilder row:nodes.values()){
            if(s.length()>0)s.append('\n');
            s.append(row);
        }
        return s.toString();
    }

    private static void add(Map<String,Set<String>> map,Set<String> hits,String sign){
        for(String hit:hits)map.computeIfAbsent(hit,k->new LinkedHashSet<>()).add(sign);
    }

    static String report(OperatorBook book,List<Dhcp.Seen> dhcp,List<PppoeDiscovery.Seen> ppp,String link,String dhcpText,String pppText){
        Verdict v=evaluate(book,dhcp,ppp);
        StringBuilder s=new StringBuilder();
        s.append("Оператор · ").append(v.title).append('\n');
        s.append("Уверенность · ").append(v.confidence).append('\n');
        s.append("Признаки · ").append(v.reason).append('\n');
        if(link!=null && !link.isEmpty())s.append("Физическое подключение · ").append(link).append('\n');
        s.append(dhcpText==null||dhcpText.isEmpty()?"DHCP · нет данных":dhcpText).append('\n');
        s.append(pppText==null||pppText.isEmpty()?"PPPoE · нет данных":pppText);
        String nodes=pairs(dhcp,ppp);
        if(!nodes.isEmpty())s.append('\n').append(nodes);
        s.append("\nАренда не запрашивалась. Сеанс PPPoE не открывался.");
        return s.toString();
    }
}
