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
    static boolean checksEmpty(){return true;}
    static boolean journalShare(){return true;}
    static boolean journalClearNeedsConfirm(){return true;}
    static boolean developerKeepsTools(){return true;}
}
