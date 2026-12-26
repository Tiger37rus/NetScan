package ru.treenota.netscan;

/** USB and Ethernet states stay separate. Phone model is not used. */
final class UsbSight {
    enum State { USB_ABSENT, NO_PERMISSION, NO_LINK, LINK_UP, DETACHED }
    static State of(boolean listed,boolean permission,boolean detached,String link){
        if(detached)return State.DETACHED;
        if(!listed)return State.USB_ABSENT;
        if(!permission)return State.NO_PERMISSION;
        if(link!=null && link.contains("Мбит/с"))return State.LINK_UP;
        return State.NO_LINK;
    }
    static String text(State state){
        if(state==State.DETACHED)return "USB-устройство физически отключено";
        if(state==State.USB_ABSENT)return "USB-устройство не найдено";
        if(state==State.NO_PERMISSION)return "USB-разрешение не получено";
        if(state==State.LINK_UP)return "Ethernet-линк установлен";
        return "Ethernet-линк отсутствует";
    }
}
