package ru.treenota.netscan;

import android.net.*;
import android.os.Handler;
import android.os.Looper;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.function.Consumer;

final class EthernetMonitor extends ConnectivityManager.NetworkCallback {
    private final ConnectivityManager manager;
    private final Consumer<String> display, log;
    private final EthernetState<Network> state = new EthernetState<>();
    private boolean active;
    private String last;
    private Network current;
    private String ipv4="",iface="";

    EthernetMonitor(ConnectivityManager manager, Consumer<String> display, Consumer<String> log) {
        this.manager = manager;
        this.display = display;
        this.log = log;
    }

    void start() {
        if (manager == null) { unavailable(); return; }
        NetworkRequest request = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build();
        try {
            manager.registerNetworkCallback(request, this, new Handler(Looper.getMainLooper()));
            active = true;
        } catch (RuntimeException e) { unavailable(); return; }
        display.accept(state.display());
    }

    private void unavailable() {
        display.accept("Не удалось получить сведения Ethernet от Android.");
        log.accept("Наблюдение Ethernet недоступно");
    }

    void stop() {
        if (!active) return;
        active = false;
        try { manager.unregisterNetworkCallback(this); }
        catch (IllegalArgumentException ignored) { /* Already unregistered. */ }
    }

    @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities c) {
        if (!active) return;
        if(EthernetState.accepts(
                c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET),
                c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN),
                c.hasTransport(NetworkCapabilities.TRANSPORT_VPN),
                c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
                c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)))current=network;
        state.capabilities(network, EthernetState.accepts(
                c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET),
                c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN),
                c.hasTransport(NetworkCapabilities.TRANSPORT_VPN),
                c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
                c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)));
        render();
    }

    @Override public void onLinkPropertiesChanged(Network network, LinkProperties properties) {
        if (!active) return;
        ArrayList<String> ips = new ArrayList<>(), gateways = new ArrayList<>(), dns = new ArrayList<>();
        for (LinkAddress a : properties.getLinkAddresses())
            ips.add(a.getAddress().getHostAddress() + "/" + a.getPrefixLength());
        for (RouteInfo route : properties.getRoutes()) {
            InetAddress gateway = route.getGateway();
            if (route.isDefaultRoute() && gateway != null && !gateway.isAnyLocalAddress())
                gateways.add(gateway.getHostAddress());
        }
        for (InetAddress server : properties.getDnsServers()) dns.add(server.getHostAddress());
        state.dynamicHints(network,()->describe(properties));
        state.update(network, properties.getInterfaceName(), ips, gateways, dns);
        current=network;
        iface=properties.getInterfaceName()==null?"":properties.getInterfaceName();
        ipv4="";
        for(LinkAddress a:properties.getLinkAddresses()){
            if(a.getAddress() instanceof java.net.Inet4Address){
                ipv4=a.getAddress().getHostAddress();
                break;
            }
        }
        render();
    }

    @Override public void onLost(Network network) {
        if (!active) return;
        log.accept("Ethernet Android пропал · "+android.os.SystemClock.elapsedRealtime()+" мс");
        state.lost(network);
        if(network.equals(current)){current=null;ipv4="";iface="";}
        render();
    }

    private static String describe(LinkProperties properties){
        StringBuilder hints=new StringBuilder("По текущему адресу Android · ").append(properties.getInterfaceName());
        boolean found=false;
        for(LinkAddress a:properties.getLinkAddresses()){
            if(!(a.getAddress() instanceof java.net.Inet4Address))continue;
            found=true;
            hints.append("\n").append(a).append("\n").append(EthernetState.hint(a.getAddress().getAddress(),a.getPrefixLength()));
        }
        if(!found)hints.append("\nНет адреса IPv4");
        if(android.os.Build.VERSION.SDK_INT>=30 && properties.getDhcpServerAddress()!=null)
            hints.append("\nDHCP-сервер ").append(properties.getDhcpServerAddress().getHostAddress());
        return hints.toString();
    }

    String operatorInfo(){return state.operatorInfo();}
    boolean connected(){return active && state.hasEthernet();}
    Network network(){refresh();return current;}
    String ipv4(){refresh();return ipv4;}
    String iface(){refresh();return iface;}
    private void refresh(){
        if(!active || manager==null || current==null)return;
        LinkProperties properties=manager.getLinkProperties(current);
        if(properties!=null)onLinkPropertiesChanged(current,properties);
    }
    boolean hasConnectionOrError() { return !active || state.hasEthernet(); }

    String currentStatus() {
        return active ? state.summary() : "Наблюдение Ethernet недоступно";
    }

    private void render() {
        display.accept(state.display());
        String summary = state.summary();
        if (!summary.equals(last)) { log.accept(summary); last = summary; }
    }
}
