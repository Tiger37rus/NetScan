package ru.treenota.netscan;

/** Diagnostic timer. It uses only the monotonic values passed in. */
final class DiagClock {
    static String line(long started,long now,String stage){
        long sec=started<=0 || now<started?0:(now-started)/1000;
        String body=stage==null?"":stage.replaceFirst("(?s)^Проверка DHCP без VPN · \\d+ с(?: · цикл \\d+)?\\n?","");
        return "Проверка DHCP без VPN · "+sec+" с"+(body.isEmpty()?"":"\n"+body);
    }
    static String rate(long started,long now,String stage){
        long sec=started<=0 || now<started?0:(now-started)/1000;
        String body=stage==null?"":stage.replaceFirst("(?s)^Испытание USB · \\d+ с(?: · \\d+ запрос/с)?\\n?","");
        return "Испытание USB · "+sec+" с"+(body.isEmpty()?"":"\n"+body);
    }
}
