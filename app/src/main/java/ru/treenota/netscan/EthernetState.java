package ru.treenota.netscan;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class EthernetState<K> {
    private final Map<K, String> visible = new LinkedHashMap<>();

    private final Map<K,String> hints=new LinkedHashMap<>();
    static String hint(byte[] ip,int prefix){
        if(ip.length==4 && prefix==17 && ip[0]==100 && ip[1]==85 && (ip[2]&255)<128)
            return "Возможно, МТС · Иваново\nНизкая уверенность. Совпали подсеть и маска одного замера.";
        return "Оператор не определён. Нет совпадения в базе.";
    }
    void hints(K key,String value){if(visible.containsKey(key))hints.put(key,value);}
    String operatorInfo(){
        return hints.isEmpty()?"Параметры IPv4 пока недоступны.":String.join("\n\n",hints.values());
    }

    static boolean accepts(boolean ethernet, boolean nonVpn, boolean vpn, boolean wifi, boolean cellular) {
        return ethernet && nonVpn && !vpn && !wifi && !cellular;
    }

    void capabilities(K key, boolean allowed) {
        if (allowed) visible.putIfAbsent(key, "Получаем параметры Ethernet…");
        else lost(key);
    }

    void lost(K key) { visible.remove(key); hints.remove(key); }

    void update(K key, String device, List<String> ips, List<String> gateways, List<String> dns) {
        if (!visible.containsKey(key)) return;
        visible.put(key, (device == null || device.isEmpty() ? "Ethernet" : device)
                + "\nIP: " + values(ips)
                + "\nШлюз: " + values(gateways)
                + "\nDNS: " + values(dns));
    }

    private static String values(List<String> items) {
        return items.isEmpty() ? "нет данных" : String.join(", ", items);
    }

    boolean hasEthernet() { return !visible.isEmpty(); }

    String display() {
        return visible.isEmpty() ? "Android пока не сообщает о проводной сети."
                : String.join("\n\n", visible.values());
    }

    String summary() {
        return visible.isEmpty() ? "Android не сообщает о сети Ethernet"
                : "Сетей Ethernet в Android: " + visible.size();
    }
}
