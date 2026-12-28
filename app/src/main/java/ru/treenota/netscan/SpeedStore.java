package ru.treenota.netscan;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Catalog copy on the phone. Refresh is not measurement traffic. */
final class SpeedStore {
    static final String URL="https://raw.githubusercontent.com/itdoginfo/russian-iperf3-servers/main/list.yml";
    static List<IperfCatalog.Server> load(Context context){
        String saved=read(new File(context.getFilesDir(),"iperf3_ru.yml"));
        List<IperfCatalog.Server> parsed=IperfCatalog.parse(saved);
        if(!parsed.isEmpty())return parsed;
        return IperfCatalog.parse(asset(context));
    }
    static String refresh(Context context){
        try{
            HttpURLConnection c=(HttpURLConnection)new URL(URL).openConnection();
            c.setConnectTimeout(12000);c.setReadTimeout(20000);c.setUseCaches(false);
            try{
                if(c.getResponseCode()!=200)return "Список серверов не обновился. Оставлена прошлая копия.";
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                try(InputStream in=c.getInputStream()){
                    byte[] buf=new byte[4096];int n,total=0;
                    while((n=in.read(buf))!=-1){
                        total+=n;if(total>200_000)return "Список серверов слишком большой. Оставлена прошлая копия.";
                        out.write(buf,0,n);
                    }
                }
                String text=out.toString(StandardCharsets.UTF_8.name());
                List<IperfCatalog.Server> parsed=IperfCatalog.parse(text);
                if(parsed.isEmpty())return "Список серверов пуст. Оставлена прошлая копия.";
                write(new File(context.getFilesDir(),"iperf3_ru.yml"),text);
                return "Список серверов обновлён · "+parsed.size();
            }finally{c.disconnect();}
        }catch(Exception e){
            return "Список серверов не обновился. Оставлена прошлая копия.";
        }
    }
    private static String asset(Context context){
        try(InputStream in=context.getAssets().open("iperf3_ru.yml")){
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            byte[] buf=new byte[4096];int n;
            while((n=in.read(buf))!=-1)out.write(buf,0,n);
            return out.toString(StandardCharsets.UTF_8.name());
        }catch(Exception e){return "";}
    }
    private static String read(File file){
        if(file==null || !file.isFile())return "";
        try(FileInputStream in=new FileInputStream(file)){
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            byte[] buf=new byte[4096];int n;
            while((n=in.read(buf))!=-1)out.write(buf,0,n);
            return out.toString(StandardCharsets.UTF_8.name());
        }catch(Exception e){return "";}
    }
    private static void write(File file,String text) throws Exception{
        try(FileOutputStream out=new FileOutputStream(file)){
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }
}
