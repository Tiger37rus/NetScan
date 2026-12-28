package ru.treenota.netscan;

import java.util.List;

/** Speedtest attaches to the live session. Ending the test does not drop the link. */
final class SpeedAttach {
    // Give transmit a turn after a small burst of ACKs instead of waiting for 16 frames.
    static int readBatch(CableRun run){
        return run.speedEngine!=null && run.speedEngine.uploading()?4:16;
    }
    static int read(CableRun run,EcmTrial.Input input,byte[] buffer,int timeout){
        SpeedEngine engine=run.speedEngine;
        if(engine==null || !engine.measuring())return input.read(buffer,timeout);
        long began=System.nanoTime();
        int n=input.read(buffer,timeout);
        engine.recordRead(n,System.nanoTime()-began);
        return n;
    }
    static void pump(CableRun run,long now){
        if(run==null)return;
        SpeedJob job=run.speed;
        if(run.cancelled() || run.speedPort==null || run.waitLink){
            String reason=run.cancelled()?"Подключение закрыто":run.waitLink?"Кабель отключён":"Нет сетевого пути";
            if(run.speedEngine!=null)run.speedEngine.disconnected(reason);
            run.speedEngine=null;
            if(job!=null && !job.done)job.finish(reason);
            return;
        }
        if(run.speedEngine!=null && (run.speedEngine.job!=job || run.speedEngine.port!=run.speedPort)){
            run.speedEngine.disconnected("Подключение изменилось");
            run.speedEngine=null;
        }
        if(job==null || job.done){
            run.speedEngine=null;
            return;
        }
        if(run.speedEngine==null){
            List<IperfCatalog.Server> catalog=IperfCatalog.autoOrder(run.speedCatalog);
            run.speedEngine=new SpeedEngine(job,run.speedPort,catalog);
            CableRun.Tunnel tunnel=run.tunnel;
            LinkHub.note("Speedtest · маршрут USB напрямую · TUN для Android "+
                (tunnel!=null && tunnel.ready()?"активен":"выключен"));
        }
        run.speedEngine.pump(now);
        if(job.done)run.speedEngine=null;
    }
    static boolean take(CableRun run,byte[] ip,int n,long now){
        if(run==null || run.speedEngine==null || ip==null)return false;
        return run.speedEngine.input(ip,n,now);
    }
    static void halt(CableRun run){
        if(run==null)return;
        if(run.speedEngine!=null)run.speedEngine.disconnected(run.cancelled()?"Подключение закрыто":"Сеанс завершён");
        run.speedEngine=null;
        run.speedPort=null;
        if(run.speed!=null && !run.speed.done)run.speed.finish("Подключение закрыто");
    }
}
