package ru.treenota.netscan;

import android.hardware.usb.UsbConfiguration;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Read-only AX88179B diagnostic snapshot. No writes, claim or resets. */
final class AsixSnap {
    static final class Field {
        final String key,value,decode;
        final boolean counter;
        Field(String key,String value,String decode,boolean counter){
            this.key=key;this.value=value==null?"":value;this.decode=decode==null?"":decode;this.counter=counter;
        }
    }
    final String stage,device;
    final long monoMs;
    final List<Field> fields=new ArrayList<>();
    AsixSnap(String stage,String device,long monoMs){
        this.stage=stage==null?"":stage;
        this.device=device==null?"":device;
        this.monoMs=monoMs;
    }
    void add(String key,String value){add(key,value,"",false);}
    void add(String key,String value,String decode){add(key,value,decode,false);}
    void counter(String key,String value){add(key,value,"",true);}
    void add(String key,String value,String decode,boolean counter){
        fields.add(new Field(key,value,decode,counter));
    }
    String text(){
        StringBuilder s=new StringBuilder();
        s.append("Снимок AX88179B · ").append(stage).append(" · ").append(monoMs).append(" мс · ").append(device).append('\n');
        for(Field field:fields){
            s.append(field.key).append(" · ").append(field.value);
            if(!field.decode.isEmpty())s.append(" · ").append(field.decode);
            if(field.counter)s.append(" · счётчик или время");
            s.append('\n');
        }
        return s.toString();
    }
    static AsixSnap capture(String stage,UsbDevice device,UsbDeviceConnection c,boolean claimed){
        AsixSnap snap=new AsixSnap(stage,device==null?"":device.getDeviceName(),System.nanoTime()/1_000_000L);
        if(device==null){
            snap.add("USB","недоступно");
            return snap;
        }
        snap.add("VID/PID",Probe.hex(device.getVendorId(),4)+":"+Probe.hex(device.getProductId(),4));
        snap.add("Конфигураций",String.valueOf(device.getConfigurationCount()));
        snap.add("Класс устройства",Probe.hex(device.getDeviceClass(),2));
        snap.add("Захват интерфейса",claimed?"уже выполнен ранее":"нет");
        byte[] raw=c==null?null:c.getRawDescriptors();
        String rev=raw==null?null:Probe.revision(raw,device.getVendorId(),device.getProductId());
        snap.add("bcdDevice",rev==null?"недоступно":"0x"+rev);
        snap.add("Дескрипторы",raw==null?"недоступно":raw.length+" Б");
        int active=c==null?-1:query(c);
        snap.add("GET_CONFIGURATION",active<0?"недоступно":String.valueOf(active));
        for(int k=0;k<device.getConfigurationCount();k++){
            UsbConfiguration cfg=device.getConfiguration(k);
            snap.add("Конфигурация "+cfg.getId(),"интерфейсов "+cfg.getInterfaceCount());
            for(int j=0;j<cfg.getInterfaceCount();j++){
                UsbInterface iface=cfg.getInterface(j);
                snap.add("IF "+cfg.getId()+"/"+iface.getId()+" alt "+iface.getAlternateSetting(),
                    Probe.hex(iface.getInterfaceClass(),2)+"/"+Probe.hex(iface.getInterfaceSubclass(),2));
                for(int n=0;n<iface.getEndpointCount();n++){
                    UsbEndpoint ep=iface.getEndpoint(n);
                    snap.add("EP "+Probe.hex(ep.getAddress(),2),
                        (ep.getDirection()==0x80?"IN ":"OUT ")+ep.getType()+" max "+ep.getMaxPacketSize());
                }
            }
        }
        if(c==null){
            snap.add("Регистры","недоступно: соединение USB не открыто");
            return snap;
        }
        int power=readPower(c), bmcr=readPhy(c,AsixPhy.BMCR), physr=readPhy(c,AsixPhy.PHYSR);
        snap.add("PHY power",hex(power,2),power<0?"чтение не удалось":((power&2)!=0?"PHY включён":"PHY выключен"));
        snap.add("BMCR",hex(bmcr,4),bmcr<0?"чтение не удалось":bmcrText(bmcr));
        snap.add("PHYSR",hex(physr,4),physr<0?"чтение не удалось":AsixGuard.phyStatus(2,physr));
        snap.add("BMSR","не читается","чтение может сбросить признак обрыва линка");
        int chip=read8(c,0x05), rx=read16(c,0x0b), medium=read16(c,0x22), monitor=read8(c,0x24);
        int link=read8(c,0x02), path=read8(c,0xb7), txhdr=read8(c,0xcc);
        snap.add("Версия чипа",hex(chip,2),chip<0?"чтение не удалось":"chip "+AsixFrame.chip(chip));
        snap.add("RX_CTL",hex(rx,4),rx<0?"чтение не удалось":rxText(rx));
        snap.add("MEDIUM",hex(medium,4),medium<0?"чтение не удалось":mediumText(medium));
        snap.add("MONITOR",hex(monitor,2),monitor<0?"чтение не удалось":monitorText(monitor));
        snap.add("USB link",hex(link,2),link<0?"чтение не удалось":usbLinkText(link));
        snap.add("PATH",hex(path,2),path<0?"чтение не удалось":pathText(path));
        snap.add("TX_HDR",hex(txhdr,2),txhdr<0?"чтение не удалось":((txhdr&1)!=0?"контрольная сумма TX включена":"контрольная сумма TX выключена"));
        int txcoe=read8(c,0x35), rxcoe=read8(c,0x34), bfm=read8(c,0x0e);
        snap.add("TXCOE",hex(txcoe,2),coeText(txcoe,true));
        snap.add("RXCOE",hex(rxcoe,2),coeText(rxcoe,false));
        snap.add("BULK IN",bulk(c),"таблица агрегации приёма");
        snap.add("PAUSE",hex(read8(c,0x54),2)+"/"+hex(read8(c,0x55),2),"нижний/верхний уровень паузы");
        snap.add("BFM",hex(bfm,2),bfmText(bfm));
        snap.add("CDC ECM",hex(read8(c,0xb0),2));
        snap.add("CDC delay",hex(read8(c,0xb5),2));
        snap.add("RX CDC",hex(read8(c,0xc0),2));
        snap.add("AUTODETACH",hex(readAutodetach(c),4));
        snap.add("Прошивка",firmware(c));
        snap.add("HW EC",hex(readBl(c,0xfb),2));
        int lpm=readUsbDc(c,0x3404);
        snap.add("USB_DC 3404",lpm<0?"недоступно":Probe.hex(lpm,8),"чтение без записи; биты энергосбережения USB");
        snap.add("WAKEUP","не читается","официальный драйвер только записывает этот регистр");
        snap.add("EEPROM/SROM","не читается","чтение EEPROM в диагностике не выполняется");
        snap.add("MAC RX STATUS CDC","не читается","официальный драйвер этот регистр только записывает");
        byte[] mac=new byte[6];
        int macRc=c.controlTransfer(0xc0,0x01,0x10,6,mac,6,800);
        snap.add("MAC",macRc==6?AsixPort.macText(mac):"чтение не удалось");
        snap.add("Буфер приёма NetScan","48 КБ","программный буфер приложения, не аппаратная очередь");
        snap.add("Очередь UsbRequest","1, 2, 4 или 8 слотов","по умолчанию 4, только в асинхронном режиме");
        snap.add("Аппаратные счётчики ошибок","недоступны","официальный драйвер использует программную статистику, безопасные аппаратные счётчики в изученных исходниках не выделены");
        snap.add("Аппаратные очереди USB","недоступны","Android не показывает внутренние очереди контроллера");
        snap.counter("Время снимка",snap.monoMs+" мс");
        String timeline=AsixSnapStore.timelineText();
        if(!timeline.isEmpty())snap.counter("Последовательность USB",timeline.trim());
        return snap;
    }
    static void software(AsixSnap snap,int tx,int rx,int rxOk,int rxSilent,int rxErrors,int txErrors,long lastRxAgo,long lastTxAgo){
        if(snap==null)return;
        snap.counter("Кадры TX",String.valueOf(tx));
        snap.counter("Кадры RX",String.valueOf(rx));
        snap.counter("Успешных Bulk IN",String.valueOf(rxOk));
        snap.counter("Bulk IN без данных",String.valueOf(rxSilent));
        snap.counter("Отклонённых Bulk IN",String.valueOf(rxErrors));
        snap.counter("Ошибок Bulk OUT",String.valueOf(txErrors));
        snap.counter("Последний RX",lastRxAgo<0?"нет":lastRxAgo+" мс назад");
        snap.counter("Последний TX",lastTxAgo<0?"нет":lastTxAgo+" мс назад");
    }
    static String compare(AsixSnap a,AsixSnap b){
        if(a==null || b==null)return "Для сравнения нужны оба образца А и Б.";
        StringBuilder same=new StringBuilder(), diff=new StringBuilder(), counters=new StringBuilder();
        Map<String,Field> left=index(a), right=index(b);
        String first="";
        for(String key:left.keySet()){
            Field fa=left.get(key), fb=right.get(key);
            if(fb==null){
                diff.append(key).append(" · только в А · ").append(fa.value).append('\n');
                if(first.isEmpty())first=a.stage;
                continue;
            }
            boolean changed=!fa.value.equals(fb.value);
            String line=key+" · А "+fa.value+" · Б "+fb.value;
            if(!fa.decode.isEmpty() || !fb.decode.isEmpty())
                line+=" · А "+fa.decode+" · Б "+fb.decode;
            line+='\n';
            if(fa.counter || fb.counter)counters.append(changed?"различие · ":"совпало · ").append(line);
            else if(changed){
                diff.append(line);
                if(first.isEmpty())first=a.stage+" → "+b.stage;
            }else same.append(line);
        }
        for(String key:right.keySet())if(!left.containsKey(key)){
            diff.append(key).append(" · только в Б · ").append(right.get(key).value).append('\n');
            if(first.isEmpty())first=b.stage;
        }
        StringBuilder s=new StringBuilder();
        s.append("Сравнение AX88179B · А ").append(a.stage).append(" · Б ").append(b.stage).append('\n');
        s.append("Первое различие · ").append(first.isEmpty()?"нет":first).append('\n');
        s.append("Состояния не оцениваются как удачные или неудачные.\n");
        s.append("Совпадающие параметры\n").append(same.length()==0?"нет\n":same);
        s.append("Различающиеся параметры\n").append(diff.length()==0?"нет\n":diff);
        s.append("Счётчики и время\n").append(counters.length()==0?"нет\n":counters);
        return s.toString();
    }
    static String rxText(int value){
        StringBuilder s=new StringBuilder();
        bit(s,value,0x0080,"START");
        bit(s,value,0x0020,"AP");
        bit(s,value,0x0010,"AM");
        bit(s,value,0x0008,"AB");
        bit(s,value,0x0004,"HA8B");
        bit(s,value,0x0002,"AMALL");
        bit(s,value,0x0001,"PRO");
        bit(s,value,0x0100,"DROPCRC");
        bit(s,value,0x0200,"IPE");
        return s.length()==0?"STOP":s.toString().trim();
    }
    static String mediumText(int value){
        StringBuilder s=new StringBuilder();
        bit(s,value,0x0001,"GIGA");
        bit(s,value,0x0002,"FULL");
        bit(s,value,0x0010,"RXFLOW");
        bit(s,value,0x0020,"TXFLOW");
        bit(s,value,0x0100,"RECEIVE");
        bit(s,value,0x0200,"PS");
        bit(s,value,0x8040,"JUMBO");
        return s.length()==0?"нет известных битов":s.toString().trim();
    }
    static String usbLinkText(int value){
        StringBuilder s=new StringBuilder();
        bit(s,value,0x04,"USB3");
        bit(s,value,0x02,"USB2 HS");
        bit(s,value,0x01,"USB FS");
        return s.length()==0?"нет известных битов":s.toString().trim();
    }
    private static String monitorText(int value){
        StringBuilder s=new StringBuilder();
        bit(s,value,0x02,"RWLC");
        bit(s,value,0x04,"RWMP");
        bit(s,value,0x08,"RWWF");
        bit(s,value,0x10,"RW_FLAG");
        return s.length()==0?"нет известных битов":s.toString().trim();
    }
    private static String pathText(int value){
        StringBuilder s=new StringBuilder();
        bit(s,value,0x01,"RX ready");
        bit(s,value,0x02,"TX ready");
        return s.length()==0?"пути не готовы":s.toString().trim();
    }
    private static String coeText(int value,boolean tx){
        if(value<0)return "чтение не удалось";
        StringBuilder s=new StringBuilder();
        bit(s,value,0x01,"IP");
        bit(s,value,0x02,"TCP");
        bit(s,value,0x04,"UDP");
        bit(s,value,0x08,"ICMP");
        bit(s,value,0x10,"IGMP");
        bit(s,value,0x20,"TCPV6");
        bit(s,value,0x40,"UDPV6");
        bit(s,value,0x80,tx?"ICMV6":"ICMV6");
        return s.length()==0?(tx?"TX checksum выключен":"RX checksum выключен"):s.toString().trim();
    }
    private static String bfmText(int value){
        if(value<0)return "чтение не удалось";
        StringBuilder s=new StringBuilder();
        bit(s,value,0x02,"TX_QUEUE_CFG");
        bit(s,value,0x08,"TX_QUEUE_SET");
        bit(s,value,0x10,"Q1_FC");
        bit(s,value,0x20,"Q2_FC");
        bit(s,value,0x80,"XGMII");
        return s.length()==0?"нет известных битов":s.toString().trim();
    }
    private static String bmcrText(int value){
        StringBuilder s=new StringBuilder();
        bit(s,value,0x1000,"AN");
        bit(s,value,0x0800,"POWER_DOWN");
        bit(s,value,0x0200,"AN_RESTART");
        return s.length()==0?"нет известных битов":s.toString().trim();
    }
    private static void bit(StringBuilder s,int value,int mask,String name){
        if((value&mask)!=0)s.append(name).append(' ');
    }
    private static Map<String,Field> index(AsixSnap snap){
        Map<String,Field> map=new LinkedHashMap<>();
        for(Field field:snap.fields)map.put(field.key,field);
        return map;
    }
    private static int query(UsbDeviceConnection c){
        byte[] value=new byte[1];
        return c.controlTransfer(0x80,8,0,0,value,1,1200)==1?value[0]&255:-1;
    }
    private static int readPower(UsbDeviceConnection c){
        byte[] raw=new byte[1];
        try{return c.controlTransfer(0xc0,0x31,0,0,raw,1,800)==1?raw[0]&255:-1;}
        catch(RuntimeException e){return -1;}
    }
    private static int readPhy(UsbDeviceConnection c,int reg){
        byte[] raw=new byte[2];
        try{
            int n=c.controlTransfer(0xc0,0x02,3,reg,raw,2,800);
            if(n!=2)return -1;
            int v=(raw[0]&255)|((raw[1]&255)<<8);
            return v==65535?-2:v;
        }catch(RuntimeException e){return -1;}
    }
    private static int read8(UsbDeviceConnection c,int reg){
        byte[] raw=new byte[1];
        try{return c.controlTransfer(0xc0,0x01,reg,1,raw,1,800)==1?raw[0]&255:-1;}
        catch(RuntimeException e){return -1;}
    }
    private static int read16(UsbDeviceConnection c,int reg){
        byte[] raw=new byte[2];
        try{return c.controlTransfer(0xc0,0x01,reg,2,raw,2,800)==2?(raw[0]&255)|((raw[1]&255)<<8):-1;}
        catch(RuntimeException e){return -1;}
    }
    private static int readAutodetach(UsbDeviceConnection c){
        byte[] raw=new byte[2];
        try{
            int n=c.controlTransfer(0xc0,0xc0,0,0,raw,2,800);
            if(n==2)return (raw[0]&255)|((raw[1]&255)<<8);
            if(n==1)return raw[0]&255;
            return -1;
        }catch(RuntimeException e){return -1;}
    }
    private static String bulk(UsbDeviceConnection c){
        byte[] raw=new byte[5];
        try{
            int n=c.controlTransfer(0xc0,0x01,0x2e,5,raw,5,800);
            if(n!=5)return "чтение не удалось";
            return Probe.hex(raw[0]&255,2)+" "+Probe.hex(raw[1]&255,2)+" "+Probe.hex(raw[2]&255,2)+" "+Probe.hex(raw[3]&255,2)+" "+Probe.hex(raw[4]&255,2);
        }catch(RuntimeException e){return "чтение не удалось";}
    }
    private static String firmware(UsbDeviceConnection c){
        StringBuilder s=new StringBuilder();
        for(int i=0;i<3;i++){
            int v=readBl(c,0xfd+i);
            if(i>0)s.append('.');
            s.append(v<0?"?":String.valueOf(v));
        }
        int sw=readBl(c,0xfc);
        s.append(" · SW ").append(sw<0?"недоступно":String.valueOf(sw));
        return s.toString();
    }
    private static int readBl(UsbDeviceConnection c,int value){
        byte[] raw=new byte[1];
        try{return c.controlTransfer(0xc0,0x2a,value,1,raw,1,800)==1?raw[0]&255:-1;}
        catch(RuntimeException e){return -1;}
    }
    private static int readUsbDc(UsbDeviceConnection c,int value){
        byte[] raw=new byte[4];
        try{
            if(c.controlTransfer(0xc0,0x81,value,0,raw,4,800)!=4)return -1;
            return (raw[0]&255)|((raw[1]&255)<<8)|((raw[2]&255)<<16)|((raw[3]&255)<<24);
        }catch(RuntimeException e){return -1;}
    }
    private static String hex(int value,int width){return value<0?"недоступно":Probe.hex(value,width);}
}
