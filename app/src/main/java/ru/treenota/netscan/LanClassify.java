package ru.treenota.netscan;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Classifies a subscriber LAN from DHCP signs. This is not a physical device identification. */
final class LanClassify {
    static final class Verdict {
        final boolean high,conflict,operator;
        final String reason,contradiction;
        final Dhcp.Seen offer;
        Verdict(boolean high,boolean conflict,boolean operator,String reason,String contradiction,Dhcp.Seen offer){
            this.high=high;this.conflict=conflict;this.operator=operator;
            this.reason=reason;this.contradiction=contradiction;this.offer=offer;
        }
    }

    static Verdict evaluate(List<Dhcp.Seen> offers,OperatorBook book){
        if(offers==null || offers.isEmpty())
            return new Verdict(false,false,false,"Нет предложений DHCP.","",null);
        Set<String> servers=new LinkedHashSet<>();
        boolean operator=false,conflict=false;
        String contradiction="";
        Dhcp.Seen chosen=null;
        for(Dhcp.Seen offer:offers){
            servers.add(offer.server+"|"+offer.mac);
            if(operatorSign(offer,book))operator=true;
            if(chosen==null)chosen=offer;
            else if(!sameLan(chosen,offer))conflict=true;
        }
        if(servers.size()>1){
            conflict=true;
            contradiction="Несколько DHCP-серверов.";
        }
        if(conflict && contradiction.isEmpty())contradiction="Противоречивые предложения DHCP.";
        if(operator){
            if(!contradiction.isEmpty())contradiction+=" ";
            contradiction+="Есть признаки операторской сети.";
        }
        if(conflict || operator)
            return new Verdict(false,conflict,operator,"Уверенности недостаточно.",contradiction,chosen);
        if(!lanSigns(chosen))
            return new Verdict(false,false,false,"Признаков локальной сети недостаточно.",
                weakReason(chosen),chosen);
        String reason="Согласованы локальная подсеть, шлюз и DHCP-сервер "+chosen.gateway+".";
        if(dnsMatches(chosen))reason+=" DNS совпадает со шлюзом.";
        if(chosen.mac!=null && !chosen.mac.equals("—"))
            reason+=" MAC источника "+chosen.mac+" использован только как вспомогательный признак.";
        return new Verdict(true,false,false,reason,"",chosen);
    }

    static String report(Verdict verdict,String dhcpText,long elapsedMs,boolean skippedPppoe){
        Dhcp.Seen offer=verdict.offer;
        StringBuilder s=new StringBuilder();
        s.append("Локальная сеть\n");
        s.append("Вероятно, абонентское устройство\n");
        s.append("Обнаружены признаки подключения через роутер, модем или другое локальное сетевое устройство. Определить оператора в данном тесте невозможно.\n");
        s.append("Подключите кабель провайдера напрямую к адаптеру.\n");
        if(offer!=null){
            s.append("IP ").append(offer.ip).append('\n');
            s.append("Маска ").append(offer.mask).append('\n');
            s.append("Шлюз ").append(offer.gateway).append('\n');
            s.append("Сервер ").append(offer.server).append('\n');
            s.append("DNS ").append(offer.dns).append('\n');
            s.append("MAC ").append(offer.mac).append('\n');
        }
        s.append("Причина классификации · ").append(verdict.reason).append('\n');
        s.append("Противоречия · ").append(verdict.contradiction.isEmpty()?"нет":verdict.contradiction).append('\n');
        s.append("Досрочное завершение · высокая уверенность в локальной сети.\n");
        if(skippedPppoe)s.append("Поиск PPPoE не выполнялся.\n");
        s.append("Длительность диагностики · ").append(elapsedMs).append(" мс\n");
        s.append("Аренда не запрашивалась. Сеанс PPPoE не открывался.\n");
        if(dhcpText!=null && !dhcpText.isEmpty())s.append(dhcpText);
        return s.toString();
    }

    static boolean commonGateway(String ip){
        return "192.168.0.1".equals(ip) || "192.168.1.1".equals(ip) || "192.168.2.1".equals(ip)
            || "192.168.3.1".equals(ip) || "192.168.8.1".equals(ip) || "192.168.31.1".equals(ip)
            || "192.168.50.1".equals(ip) || "192.168.88.1".equals(ip) || "192.168.100.1".equals(ip)
            || "192.168.178.1".equals(ip);
    }

    private static boolean lanSigns(Dhcp.Seen offer){
        if(offer==null)return false;
        if(!privateLan(offer.address))return false;
        if(offer.maskBytes==null || offer.serverBytes==null)return false;
        if(missing(offer.gateway) || missing(offer.server))return false;
        if(!offer.gateway.equals(offer.server))return false;
        if(!sameSubnet(offer.address,offer.serverBytes,offer.maskBytes))return false;
        if(knownOperatorRange(offer.address) || knownOperatorRange(offer.serverBytes))return false;
        return true;
    }

    private static boolean operatorSign(Dhcp.Seen offer,OperatorBook book){
        if(knownOperatorRange(offer.address) || knownOperatorRange(offer.serverBytes))return true;
        if(book==null)return false;
        if(!book.ipHits(offer.address,OperatorBook.prefix(offer.maskBytes)).isEmpty())return true;
        return offer.serverBytes!=null && !book.ipHits(offer.serverBytes,-1).isEmpty();
    }

    private static boolean sameLan(Dhcp.Seen a,Dhcp.Seen b){
        return a.server.equals(b.server) && a.mac.equals(b.mac) && a.gateway.equals(b.gateway)
            && a.mask.equals(b.mask);
    }

    private static boolean dnsMatches(Dhcp.Seen offer){
        if(missing(offer.dns) || missing(offer.gateway))return false;
        String first=offer.dns.split("[, ]")[0];
        return offer.gateway.equals(first);
    }

    private static String weakReason(Dhcp.Seen offer){
        if(offer==null)return "Нет предложения.";
        if(!privateLan(offer.address))return "Адрес не является частным адресом локальной сети.";
        if(missing(offer.gateway) || missing(offer.server) || offer.maskBytes==null)
            return "Не хватает маски, шлюза или DHCP-сервера.";
        if(!offer.gateway.equals(offer.server))return "Шлюз и DHCP-сервер не совпадают.";
        return "Параметры DHCP не образуют согласованную локальную сеть.";
    }

    private static boolean missing(String value){
        return value==null || value.isEmpty() || value.startsWith("не предоставлен");
    }

    static boolean privateLan(byte[] ip){
        if(ip==null || ip.length!=4)return false;
        int a=ip[0]&255,b=ip[1]&255;
        if(a==10)return true;
        if(a==192 && b==168)return true;
        return a==172 && b>=16 && b<=31;
    }

    static boolean knownOperatorRange(byte[] ip){
        if(ip==null || ip.length!=4)return false;
        int a=ip[0]&255,b=ip[1]&255,c=ip[2]&255;
        if(a==10 && b==202 && c>=128)return true;
        if(a==10 && b==205)return true;
        if(a==100 && b==85)return true;
        return false;
    }

    private static boolean sameSubnet(byte[] left,byte[] right,byte[] mask){
        if(left==null || right==null || mask==null)return false;
        for(int i=0;i<4;i++)if((left[i]&mask[i])!=(right[i]&mask[i]))return false;
        return true;
    }
}
