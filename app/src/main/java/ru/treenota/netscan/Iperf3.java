package ru.treenota.netscan;

import java.nio.charset.StandardCharsets;
import java.util.Random;

/** iPerf3 control bytes. Cookie is 37 bytes, parameters are length-prefixed JSON. */
final class Iperf3 {
    static final int TEST_START=1,TEST_RUNNING=2,TEST_END=4,PARAM_EXCHANGE=9,CREATE_STREAMS=10;
    static final int SERVER_TERMINATE=11,CLIENT_TERMINATE=12,EXCHANGE_RESULTS=13,DISPLAY_RESULTS=14,IPERF_DONE=16;
    static final int ACCESS_DENIED=-1,SERVER_ERROR=-2;
    static final int COOKIE=37,SECONDS=8,STREAMS=4;
    static byte[] cookie(Random random){
        String alphabet="abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
        byte[] out=new byte[COOKIE];
        Random src=random==null?new Random():random;
        for(int i=0;i<36;i++)out[i]=(byte)alphabet.charAt(src.nextInt(alphabet.length()));
        return out;
    }
    static byte[] params(int seconds,int streams,boolean reverse){
        // iPerf3 checks presence, not the boolean value, of the reverse key.
        return frame("{\"tcp\":true,\"omit\":0,\"time\":"+seconds+",\"parallel\":"+streams
            +",\"len\":131072,\"client_version\":\"NetScan\""+(reverse?",\"reverse\":true":"")+"}");
    }
    static byte[] results(long[] bytes,int[] retries,long ms,boolean reverse){
        StringBuilder json=new StringBuilder("{\"cpu_util_total\":0,\"cpu_util_user\":0,\"cpu_util_system\":0,"
            +"\"sender_has_retransmits\":"+(reverse?-1:1)+",\"streams\":[");
        for(int i=0;i<bytes.length;i++){
            if(i>0)json.append(',');
            // The reference protocol numbers parallel streams 1, 3, 4, 5, ...
            json.append("{\"id\":").append(i==0?1:i+2).append(",\"bytes\":").append(bytes[i])
                .append(",\"retransmits\":").append(reverse?-1:retries[i])
                .append(",\"jitter\":0,\"errors\":0,\"packets\":0,\"start_time\":0,\"end_time\":")
                .append(ms/1000.0).append('}');
        }
        return frame(json.append("]}").toString());
    }
    private static byte[] frame(String json){
        byte[] body=json.getBytes(StandardCharsets.UTF_8);
        byte[] out=new byte[4+body.length];
        out[0]=(byte)(body.length>>>24);out[1]=(byte)(body.length>>>16);
        out[2]=(byte)(body.length>>>8);out[3]=(byte)body.length;
        System.arraycopy(body,0,out,4,body.length);
        return out;
    }
    static int length(byte[] head){
        if(head==null || head.length<4)return -1;
        return ((head[0]&255)<<24)|((head[1]&255)<<16)|((head[2]&255)<<8)|(head[3]&255);
    }
    static String stateName(int state){
        if(state==PARAM_EXCHANGE)return "параметры";
        if(state==CREATE_STREAMS)return "потоки";
        if(state==TEST_START)return "старт";
        if(state==TEST_RUNNING)return "измерение";
        if(state==TEST_END)return "конец";
        if(state==EXCHANGE_RESULTS)return "результаты";
        if(state==DISPLAY_RESULTS)return "показ";
        if(state==IPERF_DONE)return "готово";
        if(state==ACCESS_DENIED)return "сервер занят";
        if(state==SERVER_ERROR)return "ошибка сервера";
        return "состояние "+state;
    }
    static boolean busy(int state){return state==ACCESS_DENIED || state==SERVER_ERROR;}
}
