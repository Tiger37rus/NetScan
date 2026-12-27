package ru.treenota.netscan;

/** Physical USB Ethernet link is independent from Android system Ethernet. */
final class LinkSight {
    static boolean physicalUp(String link){
        return link!=null && link.contains("Мбит/с");
    }
    static boolean physicalDown(String link){
        return link!=null && (link.equals(RtlLink.DOWN) || link.startsWith("Линк не установлен") || link.equals("Нет линка"));
    }
    static String physicalState(String link){
        if(physicalUp(link))return "Линк активен";
        if(physicalDown(link))return "Нет линка";
        return "Проверяем линк…";
    }
    static String speed(String link){
        if(!physicalUp(link))return physicalDown(link)?"Нет линка":"Проверяем линк…";
        String[] parts=link.split(" · ",2);
        return parts[0];
    }
    static String duplex(String link){
        if(!physicalUp(link))return physicalDown(link)?"Проверьте кабель и порт":"Ethernet";
        String[] parts=link.split(" · ",2);
        return parts.length>1?parts[1]:"Ethernet";
    }
    static boolean contradicts(String banner,String hero){
        if(banner==null || hero==null)return false;
        boolean bannerDown=banner.contains("линк отсутствует") || banner.contains("Нет линка");
        boolean heroUp=hero.contains("Линк активен") || hero.contains("Мбит/с");
        return bannerDown && heroUp;
    }
}
