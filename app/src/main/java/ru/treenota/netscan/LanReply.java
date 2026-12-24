package ru.treenota.netscan;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

final class LanReply {
    private static void put(byte[] b,int at,int v){
        b[at]=(byte)(v>>>8);
        b[at+1]=(byte)v;
    }
    static byte[] make(String pc,String phone,byte[] mac){
        if(!pc.matches("[0-9]{6}") || !phone.matches("[0-9]{6}") || mac.length!=6)
            throw new IllegalArgumentException();
        byte[] payload=("NETSCAN-TX-14/"+pc+"/"+phone).getBytes(StandardCharsets.US_ASCII);
        byte[] b=new byte[42+payload.length];
        Arrays.fill(b,0,6,(byte)255);
        System.arraycopy(mac,0,b,6,6);
        b[6]=(byte)((b[6]&252)|2);
        put(b,12,0x0800);
        b[14]=0x45;
        put(b,16,b.length-14);
        b[22]=1; b[23]=17;
        // No assigned IP. Limited broadcast, TTL 1, IPv4 UDP checksum omitted.
        Arrays.fill(b,30,34,(byte)255);
        int sum=0;
        for(int i=14;i<34;i+=2)sum+=((b[i]&255)<<8)+(b[i+1]&255);
        while(sum>65535)sum=(sum&65535)+(sum>>>16);
        put(b,24,~sum);
        put(b,34,49173);put(b,36,49174);put(b,38,payload.length+8);
        System.arraycopy(payload,0,b,42,payload.length);
        return b;
    }
}
