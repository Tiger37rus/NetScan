package ru.treenota.netscan;

final class EcmTrial {
    interface Port {
        boolean claim();
        int current();
        boolean select(int alt);
        boolean release();
    }

    static boolean union(byte[] raw) {
        boolean config=false, control=false, found=false;
        for(int i=0;i<raw.length;) {
            int n=raw[i]&255;
            if(n<2 || i+n>raw.length)return false;
            int type=raw[i+1]&255;
            if(type==2) {
                if(n<9)return false;
                config=raw[i+5]==2;
                control=false;
            }
            if(type==4) {
                if(n<9)return false;
                control=config && raw[i+2]==0 && raw[i+3]==0 && raw[i+5]==2 && raw[i+6]==6;
            }
            if(control && type==36 && n>=3 && raw[i+2]==6) {
                if(found || n!=5 || raw[i+3]!=0 || raw[i+4]!=1)return false;
                found=true;
            }
            i+=n;
        }
        return found;
    }

    static String run(Port port,StringBuilder log) {
        if(!port.claim())return "Интерфейс данных занят или доступ запрещён.";
        log.append("ECM IF 1 claim OK");
        boolean attempted=false, enabled=false, restored=false, released=false;
        try {
            int before=port.current();
            log.append(" · before=").append(before);
            if(before==0) {
                attempted=true;
                boolean set=port.select(1);
                int active=port.current();
                log.append(" · set1=").append(set).append(" · active=").append(active);
                enabled=set && active==1;
            }
        } catch(RuntimeException e) { log.append(" · interrupted"); }
        finally {
            if(attempted) {
                try {
                    boolean reset=port.select(0);
                    int after=port.current();
                    log.append(" · set0=").append(reset).append(" · after=").append(after);
                    restored=reset && after==0;
                } catch(RuntimeException e) { log.append(" · reset interrupted"); }
            }
            try { released=port.release(); } catch(RuntimeException ignored) {}
            log.append(" · release ").append(released?"OK":"FAIL");
        }
        if(!released || (attempted && !restored))
            return "Восстановление не подтверждено. Отключите и подключите адаптер.";
        if(!attempted)return "Исходный режим 0 не подтверждён. Переключение пропущено.";
        return enabled ? "Режим данных включён и возвращён в исходное состояние. Обмен не проверялся."
                       : "Включение режима данных не подтверждено. Режим 0 восстановлен.";
    }
}
