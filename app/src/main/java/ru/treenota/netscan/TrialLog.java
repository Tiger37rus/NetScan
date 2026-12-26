package ru.treenota.netscan;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Full trial journal on disk. Writes stay off the UI thread. */
final class TrialLog {
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private final File file;
    private final StringBuilder memory=new StringBuilder();
    TrialLog(File file){this.file=file;}
    synchronized void add(String line){
        if(line==null)return;
        String text=line.endsWith("\n")?line:line+"\n";
        memory.append(text);
        if(file==null)return;
        IO.execute(()->write(text));
    }
    synchronized String full(){return memory.toString();}
    synchronized void load(){
        if(file==null || !file.isFile())return;
        try{
            byte[] raw=java.nio.file.Files.readAllBytes(file.toPath());
            memory.setLength(0);
            memory.append(new String(raw,StandardCharsets.UTF_8));
        }catch(Exception ignored){}
    }
    synchronized void clear(){
        memory.setLength(0);
        if(file!=null)IO.execute(()->{try{if(file.exists())file.delete();}catch(Exception ignored){}});
    }
    private void write(String text){
        try(FileOutputStream out=new FileOutputStream(file,true)){
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }catch(Exception ignored){}
    }
}
