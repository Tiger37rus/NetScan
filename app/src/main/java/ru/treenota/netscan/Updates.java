package ru.treenota.netscan;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.concurrent.*;
import org.json.JSONObject;

final class Updates {
    private static final String BASE="https://api.treenota.ru/netscan/apk/";
    static final int SAVE=8202;
    private static final ExecutorService TASK=Executors.newSingleThreadExecutor();
    private static final String PACKAGE="ru.treenota.netscan";
    private static File temp(Activity a) { return new File(a.getCacheDir(),"verified-update.apk"); }

    static void get(String path,OutputStream out,long limit) throws IOException {
        HttpURLConnection c=(HttpURLConnection)new URL(BASE+path).openConnection();
        c.setConnectTimeout(12000);
        c.setReadTimeout(30000);
        c.setUseCaches(false);
        c.setInstanceFollowRedirects(false);
        try {
            if(c.getResponseCode()!=200) throw new IOException();
            try(InputStream in=c.getInputStream()) {
                byte[] buf=new byte[32768];
                int n;
                while((n=in.read(buf))!=-1) {
                    if((limit-=n)<0) throw new IOException();
                    out.write(buf,0,n);
                }
            }
        } finally { c.disconnect(); }
    }

    private static void report(Activity a,String msg) {
        a.runOnUiThread(()->Toast.makeText(a.getApplicationContext(),msg,Toast.LENGTH_LONG).show());
    }

    static void check(Activity a,Button b) {
        b.setEnabled(false);
        b.setText("Проверяем обновления…");
        TASK.execute(()->{
            try {
                ByteArrayOutputStream data=new ByteArrayOutputStream();
                get("latest.json",data,32768);
                JSONObject j=new JSONObject(data.toString("UTF-8"));
                if(!PACKAGE.equals(j.getString("package"))) throw new IOException();
                int version=j.getInt("version");
                if(version==0) { report(a,"Опубликованных версий пока нет"); return; }
                if(version<=BuildConfig.VERSION_CODE) { report(a,"Новых версий нет"); return; }
                String hash=j.getString("sha256");
                long size=j.getLong("size");
                if(!hash.matches("[a-f0-9]{64}") || size<1 || size>104857600) throw new IOException();
                String message=j.getString("name")+" · сборка "+version+" · "+
                    (size+1023)/1024+" КБ\n\n"+j.optString("notes")+
                    "\n\nСкачивание через доступную сеть Android. Установку подтвердите в Android.";
                a.runOnUiThread(()->{
                    if(!a.isDestroyed()&&!a.isFinishing()) themed(a)
                        .setTitle("Обновление NetScan").setMessage(message)
                        .setNegativeButton("Позже",null)
                        .setPositiveButton("Скачать",(d,w)->download(a,b,hash,size,version)).show();
                });
            } catch(Exception e) { report(a,"Сервис обновлений NetScan недоступен. Повторите позже."); }
            finally { reset(a,b); }
        });
    }

    private static AlertDialog.Builder themed(Activity a){
        boolean night=(a.getResources().getConfiguration().uiMode & 48)==32;
        return new AlertDialog.Builder(a,night?android.R.style.Theme_Material_Dialog_Alert:android.R.style.Theme_Material_Light_Dialog_Alert);
    }

    private static void reset(Activity a,Button b) {
        a.runOnUiThread(()->{ b.setEnabled(true); b.setText("Проверить обновления"); });
    }

    @SuppressWarnings("deprecation")
    private static void download(Activity a,Button b,String hash,long size,int version) {
        b.setEnabled(false);
        b.setText("Скачивание и проверка…");
        TASK.execute(()->{
            File file=temp(a);
            try {
                MessageDigest digest=MessageDigest.getInstance("SHA-256");
                try(OutputStream out=new java.security.DigestOutputStream(new FileOutputStream(file),digest)) {
                    get(hash+".apk",out,size);
                }
                StringBuilder hex=new StringBuilder();
                for(byte v:digest.digest()) hex.append(Probe.hex(v&255,2));
                if(file.length()!=size || !hash.equalsIgnoreCase(hex.toString())) throw new IOException();
                PackageManager pm=a.getPackageManager();
                PackageInfo apk=pm.getPackageArchiveInfo(file.getPath(),PackageManager.GET_SIGNATURES);
                if(apk==null || !PACKAGE.equals(apk.packageName) || apk.versionCode!=version ||
                   apk.signatures==null || apk.signatures.length!=1 ||
                   !Arrays.equals(apk.signatures,pm.getPackageInfo(a.getPackageName(),PackageManager.GET_SIGNATURES).signatures))
                    throw new IOException();
                if(android.os.Build.VERSION.SDK_INT>=29) {
                    try {
                        Uri ready=publishDownload(a,file,version);
                        ApkCleanup.remember(a,ready.toString(),version);
                        a.runOnUiThread(()->InstallPrompt.ready(ready));
                    } catch(Exception e) {
                        report(a,"Не удалось сохранить APK в «Загрузки». Проверьте свободное место.");
                    } finally { file.delete(); }
                    return;
                }
                a.runOnUiThread(()->{
                    if(a.isDestroyed()||a.isFinishing()) return;
                    try {
                        a.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("application/vnd.android.package-archive")
                            .putExtra(Intent.EXTRA_TITLE,"NetScan-build"+version+".apk"),SAVE);
                    } catch(ActivityNotFoundException e) { report(a,"Нет приложения для сохранения файла"); }
                });
            } catch(Exception e) {
                file.delete();
                report(a,BuildConfig.DEBUG ? "Установите подписанную release-сборку для проверки обновлений" :
                    "Загрузка или проверка APK не удалась. Файл не сохранён.");
            } finally { reset(a,b); }
        });
    }

    private static Uri publishDownload(Activity a,File file,int version) throws IOException {
        if (android.os.Build.VERSION.SDK_INT < 29) throw new IOException("MediaStore Downloads needs API 29");
        ContentResolver resolver=a.getContentResolver();
        ContentValues meta=new ContentValues();
        meta.put("_display_name","NetScan-build"+version+".apk");
        meta.put("mime_type","application/vnd.android.package-archive");
        meta.put("relative_path",android.os.Environment.DIRECTORY_DOWNLOADS+"/");
        meta.put("is_pending",1);
        Uri uri=resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,meta);
        if(uri==null)throw new IOException();
        boolean published=false;
        try {
            try(InputStream in=new FileInputStream(file);
                OutputStream out=resolver.openOutputStream(uri,"w")) {
                if(out==null)throw new IOException();
                byte[] buffer=new byte[32768];
                int n;
                while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
            }
            meta.clear();
            meta.put("is_pending",0);
            if(resolver.update(uri,meta,null,null)!=1)throw new IOException();
            published=true;
            return uri;
        } finally {
            if(!published)resolver.delete(uri,null,null);
        }
    }

    static void save(Activity a,Uri uri) {
        TASK.execute(()->{
            File file=temp(a);
            try {
                if(uri==null) return;
                try(InputStream in=new FileInputStream(file);
                    OutputStream out=a.getContentResolver().openOutputStream(uri,"wt")) {
                    byte[] buf=new byte[32768];
                    int n;
                    while((n=in.read(buf))!=-1) out.write(buf,0,n);
                }
                report(a,"APK сохранён. Откройте его для установки.");
            } catch(Exception e) { report(a,"Не удалось сохранить файл"); }
            finally { file.delete(); }
        });
    }
}
