package ru.treenota.netscan;

/** Official AX88179A/B AUTODETACH command. Not a random register value. */
final class AsixDetach {
    static final int CMD=0xc0;
    static final int DELAY=0x0500;
    static int value(boolean enable){return DELAY|(enable?1:0);}
    static boolean writeOk(int rc){return rc==0;}
    static String writeText(int rc){
        return writeOk(rc)?"OK · запись без данных, rc=0":"отказ · rc="+rc;
    }
    static String readText(int rc,int value){
        if(rc<0)return "чтение недоступно · rc="+rc+" · команда, вероятно, только для записи";
        return "rc="+rc+" · "+value;
    }
}
