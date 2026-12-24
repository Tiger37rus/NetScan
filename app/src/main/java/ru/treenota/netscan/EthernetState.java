package ru.treenota.netscan;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class EthernetState<K> {
    private final Map<K, String> visible = new LinkedHashMap<>();

    static boolean accepts(boolean ethernet, boolean nonVpn, boolean vpn, boolean wifi, boolean cellular) {
        return ethernet && nonVpn && !vpn && !wifi && !cellular;
    }

    void capabilities(K key, boolean allowed) {
        if (allowed) visible.putIfAbsent(key, "Получаем параметры Ethernet…");
        else lost(key);
    }

    void lost(K key) { visible.remove(key); }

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
