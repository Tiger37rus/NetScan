package ru.treenota.netscan;

/** AX88179B PHY helpers. Register numbers follow the public MII map. */
final class AsixPhy {
    static final int BMCR=0, BMSR=1, PHYSR=0x11;
    static final int POWER_DOWN=0x0800, AN_ENABLE=0x1000, AN_RESTART=0x0200;
    static final int LINK=0x0004, AN_DONE=0x0020;
    static String physr(int value){
        if((value&0x400)==0){
            if((value&0xc000)!=0)return "Линк не установлен · признаки скорости есть";
            return RtlLink.DOWN;
        }
        return AsixFrame.phy(value);
    }
    static boolean linked(int bmsr){return bmsr>=0 && (bmsr&LINK)!=0;}
    static int restartAutoneg(int bmcr){
        return AN_ENABLE | AN_RESTART;
    }
    static boolean needsPower(int power){return power>=0 && (power&0x02)==0;}
}
