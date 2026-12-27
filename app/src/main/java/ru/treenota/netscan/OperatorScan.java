package ru.treenota.netscan;

final class OperatorScan implements EcmTrial.Input {
    private final Dhcp dhcp;
    private final PppoeDiscovery ppp;
    private final CableRun run;
    private String result;

    OperatorScan(Dhcp dhcp,PppoeDiscovery ppp,CableRun run){
        this.dhcp=dhcp;this.ppp=ppp;this.run=run;
    }

    public int read(byte[] b,int timeout){
        int first=dhcp.read(b,timeout);
        if(dhcp.lanEarly()){
            result=dhcp.summary();
            return first;
        }
        if(run.cancelled()){
            result=OperatorMatch.report(OperatorBook.current,dhcp.collected(),ppp.concentrators(),
                run.link,dhcp.summary(),ppp.summary()==null?"PPPoE · проверка остановлена":ppp.summary());
            return first;
        }
        int second=ppp.read(b,timeout);
        result=OperatorMatch.report(OperatorBook.current,dhcp.collected(),ppp.concentrators(),
            run.link,dhcp.summary(),ppp.summary());
        return Math.max(first,second);
    }

    public String summary(){return result;}
}
