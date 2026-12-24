package ru.treenota.netscan;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.hardware.usb.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.UUID;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private final String result = "ru.treenota.netscan.USB." + UUID.randomUUID();
    private UsbManager usb;
    private LinearLayout devices;
    private TextView journal, ethernet;
    private EthernetMonitor monitor;
    private UsbJournal history;
    private UsbDevice pending;
    private boolean busy;
    private boolean registered;
    private int generation;
    private final java.util.Map<String,String> links = new java.util.HashMap<>();
    private final java.util.Map<String,String> results = new java.util.HashMap<>();
    private boolean dark;
    private int ink, accent, surface;

    private android.graphics.drawable.GradientDrawable panel(int color,int radius) {
        android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        return bg;
    }

    private LinearLayout card(LinearLayout parent,int color) {
        LinearLayout box=new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16),dp(10),dp(16),dp(14));
        box.setBackground(panel(color,20));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin=dp(12);
        parent.addView(box,lp);
        return box;
    }

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (result.equals(action)) {
                UsbDevice d = pending;
                pending = null;
                if (d != null) {
                    if (present(d) && usb.hasPermission(d)) {
                        log(id(d) + " · разрешение получено");
                        read(d, false);
                    } else log(id(d) + " · разрешение не получено или USB отключён");
                }
            } else {
                generation++;
                results.clear(); links.clear();
                pending = null;
                log(UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)
                        ? "USB отключён" : "USB подключён");
            }
            scan();
        }
    };

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private TextView label(LinearLayout parent, String title, int size) {
        TextView v = new TextView(this);
        v.setText(title);
        v.setTextSize(size);
        v.setTextColor(ink);
        v.setPadding(0,dp(9),0,dp(7));
        if(size>=18)v.setTypeface(Typeface.DEFAULT_BOLD);
        parent.addView(v);
        return v;
    }

    private Button button(LinearLayout parent, String title, View.OnClickListener click) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(title);
        b.setOnClickListener(click);
        b.setTextSize(15);
        b.setMinHeight(dp(48));
        b.setElevation(0);
        b.setStateListAnimator(null);
        b.setTextColor(accent);
        b.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x22478CF0),
            panel(dark?0xff20374a:0xffeaf3ff,13),null));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin=dp(8);
        parent.addView(b,lp);
        return b;
    }

    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18),dp(12),dp(18),dp(24));
        dark=(getResources().getConfiguration().uiMode & 48)==32;
        ink=dark?0xffedf5ff:0xff142942;
        surface=dark?0xff162534:Color.WHITE;
        accent=dark?0xff9ecbff:0xff1357aa;
        scroll.setBackgroundColor(dark?0xff0c1622:0xfff1f5fa);
        scroll.setFillViewport(true);
        scroll.addView(root);
        setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((v,i) -> {
            v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),
                    i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());
            return i;
        });
        label(root,"NetScan",29);
        devices = new LinearLayout(this);
        devices.setOrientation(LinearLayout.VERTICAL);
        root.addView(devices);
        LinearLayout net=card(root,surface);
        label(net,"Сеть Android",15).setTextColor(accent);
        ethernet=label(net,"Получаем данные…",14);
        ethernet.setTextIsSelectable(true);
        LinearLayout tools=card(root,surface);
        Button toggle=button(tools,"Журнал диагностики  ▾",null);
        LinearLayout details=new LinearLayout(this);
        details.setOrientation(LinearLayout.VERTICAL);
        details.setVisibility(View.GONE);
        tools.addView(details);
        toggle.setOnClickListener(v->{
            boolean open=details.getVisibility()!=View.VISIBLE;
            details.setVisibility(open?View.VISIBLE:View.GONE);
            toggle.setText(open?"Скрыть журнал  ▴":"Журнал диагностики  ▾");
        });
        button(details,"Обновить список USB",v -> scan());
        button(details,"Копировать журнал",v -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(
                    ClipData.newPlainText("NetScan",history.report() + "При копировании: " + monitor.currentStatus()));
            Toast.makeText(this,"Скопировано",Toast.LENGTH_SHORT).show();
        });
        button(details,"Очистить",v -> { history.clear(); journal.setText(history.report()); });
        journal = label(details,"",13);
        label(tools,"NetScan " + BuildConfig.VERSION_NAME + "  ·  Сборка " + BuildConfig.VERSION_CODE,13);
        button(tools,"Проверить обновления",v -> Updates.check(this,(Button)v));
        journal.setTypeface(Typeface.MONOSPACE);
        journal.setTextIsSelectable(true);
        history = new UsbJournal(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE,
                Build.MODEL, Build.VERSION.RELEASE, Build.VERSION.SDK_INT,
                state == null ? null : state.getString("usbLog"));
        journal.setText(history.report());
        if (state != null && state.getBoolean("usbPending"))
            log("Экран восстановлен во время проверки. Проверьте разрешение и повторите чтение USB.");
        usb = getSystemService(UsbManager.class);
        if (usb == null || !getPackageManager().hasSystemFeature(PackageManager.FEATURE_USB_HOST)) {
            usb = null;
            log("USB Host не заявлен системой");
            return;
        }
        IntentFilter filter = new IntentFilter(result);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver,filter,RECEIVER_NOT_EXPORTED);
        else registerReceiver(receiver,filter);
        registered = true;
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("usbLog", history.snapshot());
        state.putBoolean("usbPending", busy || pending != null);
    }

    protected void onActivityResult(int requestCode,int resultCode,Intent data) {
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode==Updates.SAVE) Updates.save(this,resultCode==RESULT_OK && data!=null ? data.getData() : null);
    }

    @Override protected void onStart() {
        super.onStart();
        monitor = new EthernetMonitor(getSystemService(android.net.ConnectivityManager.class),
                value -> ethernet.setText(value.startsWith("Android пока")?"Системного подключения нет":value), this::log);
        monitor.start();
    }

    @Override protected void onStop() {
        monitor.stop();
        super.onStop();
    }

    protected void onResume() { super.onResume(); scan(); polling=true; devices.post(poll); InstallPrompt.resume(this); }
    @Override protected void onPause() { polling=false; devices.removeCallbacks(poll); InstallPrompt.pause(this); super.onPause(); }
    protected void onDestroy() {
        if (registered) unregisterReceiver(receiver);
        super.onDestroy();
    }

    private void log(String line) {
        history.add(line);
        journal.setText(history.report());
    }

    private static String id(UsbDevice d) {
        return Probe.hex(d.getVendorId(),4) + ":" + Probe.hex(d.getProductId(),4);
    }

    private boolean present(UsbDevice d) {
        UsbDevice now = usb.getDeviceList().get(d.getDeviceName());
        return now != null && id(now).equals(id(d));
    }

    private final java.util.Map<String,TextView[]> indicators=new java.util.HashMap<>();
    private boolean polling,readingLink;
    private void showLink(String key){
        TextView[] views=indicators.get(key);
        if(views==null)return;
        String status=links.getOrDefault(key,"Проверяем линк…");
        String[] parts=status.split(" · ",2);
        boolean up=parts[0].contains("Мбит");
        views[0].setText(parts[0].trim());
        views[0].setTextColor(up?(dark?0xff65e3c5:0xff00755c):ink);
        views[1].setText(parts.length>1?parts[1].trim():"");
    }
    private final Runnable poll=new Runnable(){
        public void run(){
            if(!polling)return;
            devices.postDelayed(this,2500);
            if(usb==null || busy || readingLink || pending!=null)return;
            for(UsbDevice d:usb.getDeviceList().values()){
                String key=d.getDeviceName();
                if(!indicators.containsKey(key) || !usb.hasPermission(d))continue;
                int token=generation;
                readingLink=true;
                IO.execute(()->{
                    StringBuilder link=new StringBuilder();
                    try { UsbDeviceConnection c=usb.openDevice(d);
                        if(c!=null)try{
                            byte[] raw=c.getRawDescriptors();
                            if("3100".equals(Probe.revision(raw,d.getVendorId(),d.getProductId()))
                                    && queryByte(c,0x80,8,0)==2 && EcmTrial.union(raw))
                                link.append(RtlLink.check((t,r,v,i,b,m)->c.controlTransfer(t,r,v,i,b,b.length,m),new StringBuilder()));
                        }finally{c.close();}
                    }catch(RuntimeException ignored){}
                    runOnUiThread(()->{
                        readingLink=false;
                        if(!polling || busy || generation!=token || !present(d))return;
                        links.put(key,link.length()==0?"Скорость недоступна":link.toString());
                        showLink(key);
                    });
                });
                break;
            }
        }
    };
    private void dhcpDialog(UsbDevice d){
        new AlertDialog.Builder(this).setTitle("Проверка DHCP")
            .setMessage("Только в своей сети. Можно узнать предложенный адрес или запросить тестовую аренду. После подтверждения NetScan попробует сразу освободить адрес. При сбое аренда может остаться до истечения срока.")
            .setNegativeButton("Отмена",null)
            .setNeutralButton("Только предложение",(dialog,n)->read(d,true,true,true,true))
            .setPositiveButton("Аренда",(dialog,n)->read(d,true,true,false,true)).show();
    }

    private void scan() {
        indicators.clear();
        devices.removeAllViews();
        if (usb == null) { label(devices,"USB Host недоступен",16); return; }
        if (busy || pending != null) {
            label(devices,busy ? "Идёт проверка…" : "Ожидается разрешение…",17);
            return;
        }
        for (UsbDevice d : usb.getDeviceList().values()) {
            String name = Probe.family(d.getVendorId(),d.getProductId());
            LinearLayout box=card(devices,surface);

            label(box,name==null?"Неизвестный адаптер":name.replace(" (образец B)",""),20);
            if (name == null) { label(box,"Устройство пока не поддерживается",15); continue; }
            boolean granted = usb.hasPermission(d);
            boolean rtl=granted && id(d).equals("0BDA:8153");
            if(rtl){
                TextView speed=label(box,"Проверяем линк…",26);
                TextView mode=label(box,"",14);
                indicators.put(d.getDeviceName(),new TextView[]{speed,mode});
                showLink(d.getDeviceName());
            }
            String info=results.get(d.getDeviceName());
            if(!granted)label(box,"Разрешите доступ к адаптеру",15);
            else if(info!=null && !info.endsWith("Сведения получены.")){
                info=info.replaceFirst("^Конфигурация USB [0-9]+[.] ","").replace(" Режим 0 восстановлен.","");
                if(info.contains("IP "))label(box,"Последняя проверка DHCP",13).setTextColor(accent);
                for(String line:info.split("\n"))label(box,line,line.startsWith("IP ")?20:15);
            }
            LinearLayout actions=new LinearLayout(this);
            box.addView(actions);
            Button action=button(actions,rtl?"Проверить DHCP":granted?"Каналы данных":"Разрешить доступ",v -> {
                if(!granted){ request(d); return; }
                if(rtl){dhcpDialog(d);return;}
                confirmChannels(d);
            });
            action.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1.25f));
            if(rtl){
                Button refresh=button(actions,"Линк",v -> read(d,false));
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,0.75f);
                lp.leftMargin=dp(8);
                refresh.setLayoutParams(lp);
            }
            action.setTextColor(Color.WHITE);
            action.setBackground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x44ffffff),panel(0xff1863c6,13),null));
            if(!granted)continue;
            Button expand=button(box,"Диагностика USB  ▾",null);
            expand.setBackgroundColor(Color.TRANSPARENT);
            LinearLayout extra=new LinearLayout(this);
            extra.setOrientation(LinearLayout.VERTICAL);
            box.addView(extra);
            extra.setVisibility(View.GONE);
            expand.setOnClickListener(v->{
                boolean open=extra.getVisibility()==View.GONE;
                extra.setVisibility(open?View.VISIBLE:View.GONE);
                expand.setText(open?"Диагностика USB  ▴":"Диагностика USB  ▾");
            });
            label(extra,"USB  /  "+id(d),13);
            if(rtl){
                button(extra,"Проверить каналы данных",v -> confirmChannels(d));
                button(extra,"Проверить обмен с ПК",v -> new AlertDialog.Builder(this)
                    .setTitle("Проверить переключение USB?")
                    .setMessage("Только в своей тестовой сети. Запустите NETSCAN_RX.bat на ПК. После приёма кода NetScan отправит один ответ с кодом телефона в локальную сеть. Сверьте его на ПК. Связь может прерваться, при сбое переподключите адаптер.")
                    .setNeutralButton("Только режим",(dialog,n)->read(d,true,true,false))
                    .setNegativeButton("Отмена",null)
                    .setPositiveButton("Проверить",(dialog,n)->read(d,true,true,true)).show());
            }
            button(extra,"Считать сведения об адаптере",v -> request(d));
        }
        if (devices.getChildCount()==0) label(devices,"USB-устройства не найдены",17);
    }

    private void confirmChannels(UsbDevice d) {
                new AlertDialog.Builder(this).setTitle(id(d))
                    .setMessage("NetScan проверит доступ к интерфейсу данных без переключения режима и отправки пакетов.")
                    .setNegativeButton("Отмена",null)
                    .setPositiveButton("Проверить",(dialog,n) -> read(d,true)).show();
    }

    private void request(UsbDevice d) {
        if (!present(d)) { scan(); return; }
        if (usb.hasPermission(d)) { read(d,false); return; }
        pending = d;
        scan();
        log(id(d) + " · запрос разрешения");
        try {
            PendingIntent reply = PendingIntent.getBroadcast(this,0,
                new Intent(result).setPackage(getPackageName()),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_CANCEL_CURRENT);
            usb.requestPermission(d,reply);
        } catch (RuntimeException e) {
            pending = null;
            log("Ошибка разрешения · " + e.getClass().getSimpleName());
            scan();
        }
    }

    private void read(UsbDevice d, boolean claim) { read(d,claim,false,false); }

    private void read(UsbDevice d, boolean claim, boolean trial, boolean receive) {
        read(d,claim,trial,receive,false);
    }
    private void read(UsbDevice d, boolean claim, boolean trial, boolean receive, boolean dhcp) {
        if (busy || !present(d) || !usb.hasPermission(d)) {
            log("Обновите список и проверьте разрешение");
            scan();
            return;
        }
        log(id(d) + (claim ? " · проверка прямого доступа" : " · чтение дескрипторов"));
        busy = true;
        scan();
        int token = generation;
        IO.execute(() -> {
            StringBuilder out = new StringBuilder(id(d)).append(" · ")
                    .append(Probe.family(d.getVendorId(),d.getProductId())).append("\n");
            StringBuilder verdict = new StringBuilder();
            StringBuilder link=new StringBuilder();
            try { inspect(d,claim,out,verdict,trial,receive,dhcp,link); }
            catch (RuntimeException e) { out.append("Ошибка · ").append(e.getClass().getSimpleName()); }
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                busy = false;
                if (token != generation || !present(d)) log("USB изменился, повторите проверку");
                else {
                    if(link.length()>0)links.put(d.getDeviceName(),link.toString());
                    else links.remove(d.getDeviceName());
                    String detail=out.toString();
                    if(claim || !results.containsKey(d.getDeviceName()) || detail.contains("Ошибка"))results.put(d.getDeviceName(), verdict.length()==0 || detail.contains("Ошибка") ? UsbOutcome.describe(detail,claim) : verdict.toString());
                    log(detail);
                }
                scan();
            });
        });
    }

    private static int queryByte(UsbDeviceConnection c,int type,int request,int index) {
        byte[] value=new byte[1];
        return c.controlTransfer(type,request,0,index,value,1,1200)==1 ? value[0]&255 : -1;
    }

    private void inspect(UsbDevice d, boolean claim, StringBuilder out, StringBuilder verdict, boolean trial, boolean receive, boolean dhcp, StringBuilder link) {
        out.append("openDevice ");
        UsbDeviceConnection c = usb.openDevice(d);
        if (c == null) { out.append("FAIL"); return; }
        try {
            out.append("OK · дескрипторы ");
            byte[] raw = c.getRawDescriptors();
            String rev = Probe.revision(raw,d.getVendorId(),d.getProductId());
            if (rev == null) { out.append("FAIL"); return; }
            out.append(raw.length).append(" Б · bcdDevice 0x").append(rev)
               .append(" · конфигураций ").append(d.getConfigurationCount()).append("\n");
            int active = queryByte(c,0x80,8,0);
            out.append("GET_CONFIGURATION ").append(active).append("\n");
            DataProbe<UsbInterface> data = new DataProbe<>();
            boolean known=false;
            for (int k=0;k<d.getConfigurationCount();k++) {
                UsbConfiguration cfg = d.getConfiguration(k);
                if (cfg.getId()==active) known=true;
                out.append("Конфигурация ").append(cfg.getId()).append("\n");
                for (int j=0;j<cfg.getInterfaceCount();j++) {
                    UsbInterface i = cfg.getInterface(j);
                    boolean in=false, send=false;
                    out.append(" IF ").append(i.getId()).append(" alt ").append(i.getAlternateSetting())
                       .append(" class/sub ").append(Probe.hex(i.getInterfaceClass(),2))
                       .append("/").append(Probe.hex(i.getInterfaceSubclass(),2)).append("\n");
                    for (int n=0;n<i.getEndpointCount();n++) {
                        UsbEndpoint ep = i.getEndpoint(n);
                        if(ep.getType()==UsbConstants.USB_ENDPOINT_XFER_BULK) {
                            if(ep.getDirection()==UsbConstants.USB_DIR_IN) in=true;
                            else send=true;
                        }
                        out.append("  0x").append(Probe.hex(ep.getAddress(),2))
                           .append(ep.getDirection()==UsbConstants.USB_DIR_IN ? " IN " : " OUT ")
                           .append(new String[]{"Control","Iso","Bulk","Interrupt"}[ep.getType()])
                           .append(" max ").append(ep.getMaxPacketSize()).append("\n");
                    }
                    if(cfg.getId()==active)
                        data.add(i,i.getId(),i.getAlternateSetting(),i.getInterfaceClass(),in,send);
                }
            }
            if(active<=0 || !known) {
                verdict.append(active==0 ? "Адаптер не настроен системой." : "Не удалось прочитать активную конфигурацию USB.");
                return;
            }
            if(id(d).equals("0BDA:8153") && "3100".equals(rev) && active==2 && EcmTrial.union(raw)){
                String status=RtlLink.check((type,req,val,idx,buf,ms)->
                    c.controlTransfer(type,req,val,idx,buf,buf.length,ms),out);
                link.append(status).append("  ·  ").append(
                    new java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.ROOT).format(new java.util.Date()));
            }else if(id(d).equals("0BDA:8153"))link.append("Скорость недоступна в этом режиме");
            verdict.append("Конфигурация USB ").append(active).append(". ");
            if (!claim) { verdict.append("Сведения получены."); return; }
            if (!present(d) || queryByte(c,0x80,8,0)!=active) {
                verdict.append("Устройство изменилось. Повторите проверку.");
                return;
            }
            if(trial) {
                verdict.append(trial(d,c,active,rev,raw,out,receive,dhcp));
                out.append("\n").append(verdict);
                return;
            }
            verdict.append(data.run(new DataProbe.Access<UsbInterface>() {
                public boolean claim(UsbInterface target) { return c.claimInterface(target,false); }
                public int alternate(int id) { return queryByte(c,0x81,10,id); }
                public boolean release(UsbInterface target) { return c.releaseInterface(target); }
            },out));
            out.append("\n").append(verdict);
        } finally {
            c.close();
            out.append("\nСоединение закрыто");
        }
    }

    private String trial(UsbDevice d,UsbDeviceConnection c,int active,String rev,byte[] raw,StringBuilder out,boolean receive, boolean dhcp) {
        String skip="Профиль Realtek не подтверждён. Переключение пропущено.";
        if(!id(d).equals("0BDA:8153") || !"3100".equals(rev) || active!=2 || !EcmTrial.union(raw))return skip;
        UsbInterface zero=null,one=null;
        for(int k=0;k<d.getConfigurationCount();k++) {
            UsbConfiguration cfg=d.getConfiguration(k);
            if(cfg.getId()!=2)continue;
            for(int j=0;j<cfg.getInterfaceCount();j++) {
                UsbInterface i=cfg.getInterface(j);
                if(i.getId()!=1 || i.getInterfaceClass()!=10)continue;
                if(i.getAlternateSetting()==0 && i.getEndpointCount()==0)zero=i;
                if(i.getAlternateSetting()==1 && i.getEndpointCount()==2) {
                    int mask=0;
                    for(int e=0;e<2;e++) {
                        UsbEndpoint ep=i.getEndpoint(e);
                        if(ep.getType()==2)mask|=ep.getAddress()==129?1:ep.getAddress()==2?2:0;
                    }
                    if(mask==3)one=i;
                }
            }
        }
        if(zero==null || one==null)return skip;
        UsbInterface idle=zero, data=one;
        UsbEndpoint input=data.getEndpoint(data.getEndpoint(0).getAddress()==129?0:1);
        UsbEndpoint output=data.getEndpoint(data.getEndpoint(0).getAddress()==2?0:1);
        EcmTrial.Input source=(buffer,timeout)->c.bulkTransfer(input,buffer,buffer.length,timeout);
        LanMarker.Output sink=frame->c.bulkTransfer(output,frame,frame.length,1200);
        return EcmTrial.run(new EcmTrial.Port(){
            public boolean claim(){return c.claimInterface(idle,false);}
            public int current(){return queryByte(c,0x81,10,1);}
            public boolean select(int alt){return c.setInterface(alt==0?idle:data);}
            public boolean release(){return c.releaseInterface(idle);}
        },out,dhcp ? new Dhcp(source,sink,!receive) : receive ? new LanMarker(source,sink) : null);
    }
}

