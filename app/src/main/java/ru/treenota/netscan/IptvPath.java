package ru.treenota.netscan;

/** Chooses one receive path. AX88179B stays unchanged. Stock Ethernet is not claimed. */
final class IptvPath {
    enum Kind { RTL, CLASSIC_USB, SYSTEM, UNAVAILABLE }
    static Kind choose(boolean rtl,boolean classic,boolean ax88179b,boolean systemEthernet,boolean forceClassic){
        if(ax88179b)return Kind.UNAVAILABLE;
        if(rtl)return Kind.RTL;
        if(classic && systemEthernet && !forceClassic)return Kind.SYSTEM;
        if(classic)return Kind.CLASSIC_USB;
        if(systemEthernet)return Kind.SYSTEM;
        return Kind.UNAVAILABLE;
    }
}
