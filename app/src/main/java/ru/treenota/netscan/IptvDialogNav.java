package ru.treenota.netscan;

/** Navigation between IPTV settings, IP configuration and IGMP dialogs. */
final class IptvDialogNav {
    enum Screen { NONE, SETTINGS, NET, IGMP }
    private Screen current=Screen.NONE;
    Screen current(){return current;}
    boolean showing(){return current!=Screen.NONE;}
    boolean openSettings(){
        if(current==Screen.SETTINGS)return false;
        current=Screen.SETTINGS;
        return true;
    }
    boolean openNet(){
        if(current==Screen.NET)return false;
        current=Screen.NET;
        return true;
    }
    boolean openIgmp(){
        if(current==Screen.IGMP)return false;
        current=Screen.IGMP;
        return true;
    }
    boolean backFromNet(){
        if(current!=Screen.NET)return false;
        current=Screen.SETTINGS;
        return true;
    }
    boolean backFromIgmp(){
        if(current!=Screen.IGMP)return false;
        current=Screen.SETTINGS;
        return true;
    }
    void close(){current=Screen.NONE;}
    static boolean keepProfileOnBack(){return true;}
}
