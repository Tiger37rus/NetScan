package ru.treenota.netscan;

/** Two permanent rows. Receive quality and playback state are independent. */
final class IptvMini {
    final String status,errors,playback,rate,resolution;
    final boolean warning,hasErrors;

    IptvMini(String report,IptvPlay play,String key,boolean live){
        String address="",quality="",speed="",count="",damage="";
        if(live && report!=null)for(String line:report.split("\n")){
            if(line.startsWith("Адрес "))address=value(line,"Адрес ");
            if(line.startsWith(IptvQuality.STATUS))quality=value(line,IptvQuality.STATUS);
            if(line.startsWith("Битрейт сети "))speed=value(line,"Битрейт сети ");
            if(line.startsWith("Ошибки последовательности MPEG-TS "))count=value(line,"Ошибки последовательности MPEG-TS ");
            if(line.startsWith("Повреждено пакетов TS · "))damage=value(line,"Повреждено пакетов TS · ");
        }
        boolean current=live && key!=null && key.equals(address);
        status=!live?"Приём остановлен":!current || quality.isEmpty()?"Ожидание потока":quality;
        String number=current && !count.isEmpty()?total(count,damage):"—";
        errors="Ошибки TS  "+number;
        hasErrors=!number.equals("0") && !number.equals("—");
        boolean ready=current && play!=null && play.state!=IptvPlay.State.IDLE;
        playback=!live?"Остановлено":!ready?"Подключение":play.title();
        warning=IptvQuality.warning(status) || ready && (play.state==IptvPlay.State.DECODE ||
            play.state==IptvPlay.State.UNSUPPORTED || play.state==IptvPlay.State.ENCRYPTED);
        rate=current && speed.endsWith("кбит/с")?speed:"— кбит/с";
        resolution=ready && !"нет".equals(play.resolution)?play.resolution:"—";
    }
    private static String value(String line,String prefix){return line.substring(prefix.length()).trim();}
    private static String total(String cc,String damaged){
        try{return Long.toString(Long.parseLong(cc)+(damaged.isEmpty()?0:Long.parseLong(damaged)));}
        catch(NumberFormatException e){return "—";}
    }
}
