package ru.treenota.netscan;

/** Ordinary UI visibility for the three compatibility modes. */
final class UiPolicy {
    static boolean showLongConnect(CompatPolicy.Mode mode){
        return mode!=CompatPolicy.Mode.DIAGNOSTIC;
    }
    static boolean showDiagnosticPppoe(CompatPolicy.Mode mode){
        return mode==CompatPolicy.Mode.DIAGNOSTIC;
    }
    static boolean showPppoeSearchButton(){return false;}
    static boolean profilesNeedAdapter(){return false;}
    static boolean checksEmpty(){return false;}
    static boolean journalShare(){return true;}
    static boolean journalClearNeedsConfirm(){return true;}
    static boolean developerKeepsTools(){return true;}
    static boolean homeShowsAdapterDetails(){return false;}
    static boolean homeShowsRefreshLink(){return false;}
    static boolean settingsShowRefreshAdapters(){return false;}
    static boolean engineerKeepsAdapterDetails(){return true;}
    static boolean engineerKeepsRefreshLink(){return true;}
    static boolean engineerKeepsRefreshAdapters(){return true;}
    static boolean engineerHiddenByDefault(){return true;}
    static boolean engineerAutoStartsTests(){return false;}
    static boolean engineerLiftsCompatLimits(){return false;}
    static boolean adapterCardOn(int section){return section==0;}
    static boolean connectionStateOn(int section){return section==1;}
}
