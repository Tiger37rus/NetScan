package ru.treenota.netscan;

/** Ordinary adapter states stay separate from Android system Ethernet. */
final class AdapterSight {
    enum State {
        USB_ABSENT, USB_UNAVAILABLE, NEED_PERMISSION, NO_LINK, LINK_UP, CHECKING
    }

    static State of(boolean listed,boolean permission,boolean detached,String link){
        if(detached && !listed)return State.USB_UNAVAILABLE;
        if(!listed)return State.USB_ABSENT;
        if(!permission)return State.NEED_PERMISSION;
        if(LinkSight.physicalUp(link))return State.LINK_UP;
        if(LinkSight.physicalDown(link))return State.NO_LINK;
        return State.CHECKING;
    }

    static String text(State state){
        if(state==State.USB_UNAVAILABLE)return "USB-адаптер недоступен";
        if(state==State.USB_ABSENT)return "USB-адаптер не подключён";
        if(state==State.NEED_PERMISSION)return "Требуется разрешение Android";
        if(state==State.NO_LINK)return "Адаптер подключён, физический линк отсутствует";
        if(state==State.LINK_UP)return "Адаптер подключён, физический линк активен";
        return "Проверяем адаптер…";
    }

    static boolean mixesSystemEthernet(String text){
        return text!=null && text.contains("системн") && text.contains("линк отсутствует");
    }
}
