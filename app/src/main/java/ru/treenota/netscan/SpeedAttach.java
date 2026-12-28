package ru.treenota.netscan;

import java.util.List;

/** Speedtest attaches to the live session. Ending the test does not drop the link. */
final class SpeedAttach {
    static void pump(CableRun run,long now){
        if(run==null)return;
        if(run.cancelled() || run.speedPort==null){
            if(run.speedEngine!=null){
                run.speedEngine.close(run.cancelled()?"Подключение закрыто":"Нет сетевого пути");
                run.speedEngine=null;
            }
            return;
        }
        if(run.speed==null){
            if(run.speedEngine!=null){run.speedEngine.close("Остановлено");run.speedEngine=null;}
            return;
        }
        if(run.waitLink){
            if(run.speedEngine!=null)run.speedEngine.close("Кабель отключён");
            run.speedEngine=null;run.speed=null;
            return;
        }
        if(run.speed.done){
            run.speedEngine=null;
            return;
        }
        if(run.speedEngine==null){
            List<IperfCatalog.Server> catalog=IperfCatalog.autoOrder(run.speedCatalog);
            run.speedEngine=new SpeedEngine(run.speed,run.speedPort,catalog);
            LinkHub.note("Speedtest · активное подключение сохраняется");
        }
        run.speedEngine.pump(now);
        if(run.speed.done)run.speedEngine=null;
    }
    static boolean take(CableRun run,byte[] ip,int n,long now){
        if(run==null || run.speedEngine==null || ip==null)return false;
        if(!run.speedEngine.mine(ip,n))return false;
        run.speedEngine.input(ip,n,now);
        return true;
    }
    static void halt(CableRun run){
        if(run==null)return;
        if(run.speedEngine!=null)run.speedEngine.close(run.cancelled()?"Подключение закрыто":"Сеанс завершён");
        run.speedEngine=null;
        run.speedPort=null;
        if(run.speed!=null && !run.speed.done)run.speed.finish("Подключение закрыто");
    }
}
