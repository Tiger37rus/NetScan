package ru.treenota.netscan;

/** Future player handoff. This build only confirms packet receive. */
interface IptvTap {
    void payload(byte[] udp,long nowNs);
}
