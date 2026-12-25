package ru.treenota.netscan;

import android.app.Activity;
import android.content.Context;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import org.json.*;

final class OperatorSync {
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private static final int LIMIT=2*1024*1024;
    private static volatile boolean loaded;
    private static String field(JSONObject row,String key)throws Exception{
        Object v=row.get(key);
        if(!(v instanceof String))throw new IOException();
        return (String)v;
    }
    static OperatorBook parse(String json)throws Exception{
        JSONObject root=new JSONObject(json);
        long revision=root.getLong("revision");
        JSONArray rows=root.getJSONArray("operators");
        if(!Integer.valueOf(1).equals(root.get("schema"))||revision<0||
           !(root.get("revision") instanceof Number)||root.getDouble("revision")!=revision||rows.length()>2000)
            throw new IOException();
        OperatorBook b=new OperatorBook(revision);
        for(int i=0;i<rows.length();i++){
            JSONObject r=rows.getJSONObject(i);
            b.add(field(r,"name"),field(r,"city"),field(r,"cidr"),field(r,"ac"));
        }
        return b;
    }
    static synchronized void load(Context ctx){
        if(loaded)return;
        try{
            String json=ctx.getSharedPreferences("operators",0).getString("catalog",null);
            if(json!=null)OperatorBook.current=parse(json);
        }catch(Exception ignored){}
        loaded=true;
    }
    static void refresh(Activity a,Button button,TextView status){
        button.setEnabled(false);status.setText("Загружаем базу операторов…");
        worker.execute(()->{
            boolean ok=false;
            try{
                ByteArrayOutputStream data=new ByteArrayOutputStream();
                Updates.get("operators.json",data,LIMIT);
                String json=StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(data.toByteArray())).toString();
                OperatorBook next=parse(json);
                if(next.revision<OperatorBook.current.revision)throw new IOException();
                if(!a.getSharedPreferences("operators",0).edit().putString("catalog",json).commit())throw new IOException();
                OperatorBook.current=next;
                ok=true;
            }catch(Exception ignored){}
            String message=ok?"База обновлена":"Не удалось обновить базу. Сохранены прежние данные.";
            a.runOnUiThread(()->{
                if(a.isDestroyed()||a.isFinishing())return;
                status.setText(OperatorBook.current.status()+"\n"+message);
                button.setEnabled(true);
            });
        });
    }
}
