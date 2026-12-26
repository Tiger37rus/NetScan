package ru.treenota.netscan;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

/** Removes only NetScan installer files this app can still see. */
final class ApkCleanup {
    private static final String PREF="netscan-apk";
    static void remember(Context context,String uri,int version){
        context.getSharedPreferences(PREF,Context.MODE_PRIVATE).edit()
            .putString("uri",uri).putInt("version",version).apply();
    }
    static void afterStart(Context context,int installed){
        android.content.SharedPreferences prefs=context.getSharedPreferences(PREF,Context.MODE_PRIVATE);
        int downloaded=prefs.getInt("version",0);
        String saved=prefs.getString("uri",null);
        if(ApkFiles.removeAfterInstall(installed,downloaded) && saved!=null){
            delete(context.getContentResolver(),Uri.parse(saved));
            prefs.edit().remove("uri").remove("version").apply();
        }
        if(Build.VERSION.SDK_INT<29)return;
        ContentResolver resolver=context.getContentResolver();
        String[] cols={MediaStore.MediaColumns._ID,MediaStore.MediaColumns.DISPLAY_NAME};
        try(Cursor cursor=resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,cols,
                MediaStore.MediaColumns.DISPLAY_NAME+" LIKE ?",new String[]{"NetScan-build%.apk"},null)){
            if(cursor==null)return;
            int id=cursor.getColumnIndex(MediaStore.MediaColumns._ID);
            int name=cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME);
            while(cursor.moveToNext()){
                String file=cursor.getString(name);
                if(!ApkFiles.ours(file))continue;
                int build=Integer.parseInt(file.replaceAll("\\D",""));
                if(build>installed)continue;
                delete(resolver,Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI,cursor.getString(id)));
            }
        }catch(RuntimeException ignored){}
    }
    static Uri publish(Context context,java.io.File source,String name) throws java.io.IOException {
        if(Build.VERSION.SDK_INT<29)throw new java.io.IOException();
        ContentResolver resolver=context.getContentResolver();
        ContentValues meta=new ContentValues();
        meta.put(MediaStore.MediaColumns.DISPLAY_NAME,name);
        meta.put(MediaStore.MediaColumns.MIME_TYPE,"text/plain");
        meta.put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/NetScan");
        meta.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri uri=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,meta);
        if(uri==null)throw new java.io.IOException();
        boolean ok=false;
        try(java.io.InputStream in=new java.io.FileInputStream(source);
            java.io.OutputStream out=resolver.openOutputStream(uri,"w")){
            if(out==null)throw new java.io.IOException();
            byte[] buffer=new byte[8192];
            int n;
            while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
            meta.clear();
            meta.put(MediaStore.MediaColumns.IS_PENDING,0);
            if(resolver.update(uri,meta,null,null)!=1)throw new java.io.IOException();
            ok=true;
            return uri;
        }finally{if(!ok)resolver.delete(uri,null,null);}
    }
    private static void delete(ContentResolver resolver,Uri uri){
        try{resolver.delete(uri,null,null);}catch(RuntimeException ignored){}
    }
}