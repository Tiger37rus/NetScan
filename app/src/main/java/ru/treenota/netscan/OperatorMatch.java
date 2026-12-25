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
        boolean sharedOnly=false,publicIp=false,acHit=false,ipHit=false,serverHit=false;
        for(Dhcp.Seen offer:dhcp){
            Set<String> hits=book.ipHits(offer.address,OperatorBook.prefix(offer.maskBytes));
            if(hits.isEmpty())continue;
            ipHit=true;
            if(OperatorBook.sharedAddress(offer.address))sharedOnly=true;
            else publicIp=true;
            add(byOperator,hits,"подсеть "+offer.ip);
            if(offer.serverBytes!=null){
                Set<String> servers=book.ipHits(offer.serverBytes,-1);
                if(!servers.isEmpty()){
                    serverHit=true;
                    add(byOperator,servers,"DHCP-сервер "+offer.server);
                }
            }
        }
        for(PppoeDiscovery.Seen ac:ppp){
            if(ac.rawName==null||ac.rawName.isEmpty())continue;
            Set<String> hits=book.acHits(ac.rawName);
            if(hits.isEmpty()){unknownAc.add(ac.rawName.isEmpty()?ac.name:ac.rawName);continue;}
            acHit=true;
            add(byOperator,hits,"AC-Name "+ac.rawName);
        }
        List<String> names=new ArrayList<>(byOperator.keySet());
        if(names.isEmpty()){
            String reason=dhcp.isEmpty()&&ppp.isEmpty()
                ?"Нет ответов DHCP и PPPoE. Это не доказывает отсутствие оператора."
                :"Недостаточно совпадений со справочником. Оператор не назначен.";
            if(!unknownAc.isEmpty())reason+=" Неизвестные концентраторы: "+String.join(", ",unknownAc)+".";
            return new Verdict("Оператор не определён","недостаточно данных",reason,names);
        }
        if(names.size()>1){
            StringBuilder reason=new StringBuilder("Признаки указывают на разных операторов.");
            for(String name:names)reason.append(' ').append(name).append(": ").append(String.join(", ",byOperator.get(name))).append('.');
            return new Verdict("Несколько возможных операторов","конфликт",reason.toString(),names);
        }
        String title=names.get(0);
        Set<String> signs=byOperator.get(title);
        boolean independent=acHit && (ipHit||serverHit);
        String confidence,reason;
        if(independent){
            confidence="высокая";
            reason="Совпали независимые признаки: "+String.join(", ",signs)+".";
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
                :"Совпадение по одному признаку справочника.";
        }
        if(!unknownAc.isEmpty())reason+=" Есть концентраторы вне справочника: "+String.join(", ",unknownAc)+".";
        reason+=" Повторы ответов уверенность не повышают.";
        return new Verdict(title,confidence,reason,names);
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
        s.append("\nАренда не запрашивалась. Сеанс PPPoE не открывался.");
        return s.toString();
    }
}
