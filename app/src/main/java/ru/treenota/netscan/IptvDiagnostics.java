package ru.treenota.netscan;

/** Split measured fields once, using full prefixes so a channel name cannot duplicate a section. */
final class IptvDiagnostics {
    final StringBuilder signal=new StringBuilder(),network=new StringBuilder(),
        igmp=new StringBuilder(),streams=new StringBuilder();
    String name="",status="",detail="";

    IptvDiagnostics(String report){
        if(report==null)return;
        for(String line:report.split("\n")){
            if(line.startsWith(IptvQuality.STATUS))status=line.substring(IptvQuality.STATUS.length());
            else if(line.startsWith(IptvQuality.DETAIL))detail=line.substring(IptvQuality.DETAIL.length());
            else if(line.startsWith("Название в потоке · "))name=line+"\n";
            else if(line.contains(" → "))streams.append(line).append('\n');
            else if(line.startsWith("IGMP ") || line.startsWith("Конфигурация USB "))igmp.append(line).append('\n');
            else if(starts(line,"Адрес ","Источник ","Тип ","Ethernet-","Multicast-","UDP-","UDP выбранного","Отброшено ","Данные ","Кадров VLAN "))
                network.append(line).append('\n');
            else if(starts(line,"Первый пакет ","Битрейт сети ","Средний ","Минимум ","Максимум ",
                "Пакетов ","Приём ","MPEG-TS ","Ошибки последовательности ","Повреждено пакетов ",
                "Паузы от ","Наибольший интервал ","Доступ MPEG-TS ","RTP потери ","Джиттер RTP ","Потери UDP "))
                signal.append(line).append('\n');
        }
    }
    private static boolean starts(String line,String... keys){
        for(String key:keys)if(line.startsWith(key))return true;
        return false;
    }
    private static void block(StringBuilder out,String title,CharSequence body){
        if(body.length()==0)return;
        if(out.length()>0)out.append('\n');
        out.append(title).append('\n').append(body);
    }
    String text(IptvPlay play){
        StringBuilder out=new StringBuilder();
        block(out,"Качество потока",signal);
        block(out,"Сеть",network);
        block(out,"Multicast и IGMP",igmp);
        block(out,"Видео и аудио",name+(play==null?"Плеер ещё не запускался\n":play.report()));
        if(play!=null)block(out,"Декодирование",play.decoder+"\n"+play.audioDecoder+"\n"+play.surface+"\n"+play.position+"\n");
        block(out,"Обнаруженные UDP-потоки",streams);
        return out.toString().trim();
    }
}
