package ru.treenota.netscan;

import android.app.*;
import ru.treenota.netscan.SeaIcon.Shape;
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
    private static final ExecutorService EXPORT = Executors.newSingleThreadExecutor();
    private final String result = "ru.treenota.netscan.USB." + UUID.randomUUID();
    private UsbManager usb;
    private LinearLayout devices;
    private TextView journal, ethernet;
    private EthernetMonitor monitor;
    private Button operator;
    private final java.util.Map<String,Integer> configs=new java.util.HashMap<>();
    private final java.util.Map<String,String> revs=new java.util.HashMap<>();
    private final java.util.Map<String,String> macs=new java.util.concurrent.ConcurrentHashMap<>();
    private boolean experimental;
    private final AsixRxChoice rxChoice=new AsixRxChoice();
    private void configuration(String key,int config){
        Integer old=configs.put(key,config);
        if(!Integer.valueOf(config).equals(old))scan();
    }
    private UsbJournal history;
    private TrialLog trial;
    private UsbDevice pending;
    private enum Task {
        INFO("сведения"), CHANNELS("каналы USB"), MODE("режим ECM"), PC("обмен с ПК"),
        ONLINE("подключение PPPoE"), SESSION("тест сеанса PPPoE"), AUTH("проверка PPPoE"), PPPOE("проверка PPPoE"), STATIC("проверка статического IP"), CONNECT("подключение DHCP"), OPERATOR("определение оператора"), OFFER("предложение DHCP"), LINE("проверка линии"),
        ASIX_STATE("состояние AX88179B"), ASIX_CLAIM("захват AX88179B"), ASIX_RECOVER("восстановление PHY"), ASIX_FRAMES("кадры AX88179B"), ASIX_WATCH("наблюдение USB 5 минут"), LAN_CHECK("проверка DHCP без VPN"), USB_RATE("испытание USB без VPN"), IPTV("IPTV / Multicast");
        final String title;
        Task(String title) { this.title=title; }
    }
    private CableRun activeRun;
    private TextView progressText,liveState,liveTitle;
    private LinkState.Phase shownPhase;
    private Button repeatPing;
    private final java.util.ArrayList<Button> probeButtons=new java.util.ArrayList<>();
    private String lastPppDevice;
    private boolean usbGone;
    private long shownLink;
    private String earlyResult="";
    private void displayStage(String stage){
        if(progressText==null)return;
        progressText.setText(stage);
        if(repeatPing!=null && activeRun!=null){
            repeatPing.setEnabled(activeRun.ready && !activeRun.cancelled());
        }
        for(Button probe:probeButtons){
            probe.setEnabled(activeRun!=null && activeRun.ready && !activeRun.cancelled());
        }
    }
    private final java.util.Map<String,String> checkedAt=new java.util.HashMap<>();
    private final java.util.Set<String> stale=new java.util.HashSet<>();
    private final java.util.Map<String,TextView> resultLabels=new java.util.HashMap<>();
    private boolean busy;
    private boolean registered;
    private int generation;
    private final java.util.Map<String,String> links = new java.util.HashMap<>();
    private final ResultBoard board=new ResultBoard();
    private final EngineerGate engineerGate=new EngineerGate();
    private boolean engineerOn,engineerOpen;
    private int originSection;
    private TextView versionLine;
    private Button engineerButton;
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
        box.setBackground(panel(color,16));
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
                        if(iptvPending){iptvPending=false;if(iptvScanPending){iptvScanPending=false;if(iptvScanManual)startIptvScan();else startIptvAuto();}else startIptv();}
                        else read(d,Task.INFO);
                    } else log(id(d) + " · разрешение не получено или USB отключён");
                }
            } else {
                generation++;
                lastPppDevice=null; configs.clear(); revs.clear(); macs.clear(); board.clearAll(); links.clear(); checkedAt.clear(); stale.clear();
                if(activeRun!=null)activeRun.cancel();
                boolean detached=UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action);
                usbGone=detached;
                int listed=usb==null?0:usb.getDeviceList().size();
                log((detached?"USB detach":"USB attach")+" · "+(System.nanoTime()/1000000L)
                    +" мс · устройств "+listed
                    +" · соединение "+(busy?"занято":"свободно"));
                if(detached && (LinkHub.keepsActivity() || UsbOwner.busy())){
                    LinkHub.set(new LinkState(LinkState.Phase.LINK_LOST,LinkHub.snapshot().kind,
                        LinkHub.snapshot().profile,"",LinkHub.snapshot().ipv4,LinkHub.snapshot().dns,
                        LinkHub.snapshot().link,"USB-адаптер недоступен. Повторный вход сам не выполняется.",
                        LinkHub.snapshot().mtu,LinkHub.snapshot().startedAt,LinkHub.snapshot().rx,LinkHub.snapshot().tx,
                        false,LinkHub.snapshot().params,false,false,false));
                    PppVpnService.requestStop(MainActivity.this);
                    log("Аварийное отключение запрошено. Повторный вход сам не выполняется.");
                }
                pending = null;
                log(detached ? "USB-адаптер недоступен" : "USB подключён");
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
        v.setPadding(0,dp(size>=18?9:6),0,dp(6));
        v.setLineSpacing(dp(2),1f);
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
            panel(dark?0xff203248:0xffeaf3ff,13),null));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin=dp(8);
        parent.addView(b,lp);
        return b;
    }

    private static final String[] TABS={"Главная","Сеть","Проверки","Настройки"};
    private final Button[] tabs=new Button[4];
    private int section;
    private ScrollView scroll;
    private TextView heading;
    private LinearLayout tools,profiles,net,dev,root,shell,navBar;
    private int savedOrientation=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
    private int savedUi;
    private boolean wide;
    private NavIcon icon(int kind,int color,int size){
        NavIcon d=new NavIcon(kind,color);d.setBounds(0,0,dp(size),dp(size));return d;
    }
    private void navigation(LinearLayout shell,int background){
        wide=getResources().getConfiguration().screenWidthDp>=640;
        shell.setOrientation(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        shell.setBackgroundColor(background);
        LinearLayout bar=navBar=new LinearLayout(this);
        bar.setOrientation(wide?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(surface);
        bar.setPadding(dp(4),dp(6),dp(4),dp(6));
        for(int i=0;i<tabs.length;i++){
            int index=i;
            Button b=tabs[i]=new Button(this);
            b.setAllCaps(false);b.setText(TABS[i]);b.setTextSize(wide?13:11);
            b.setTypeface(Typeface.DEFAULT_BOLD);b.setMinWidth(0);b.setMinimumWidth(0);
            b.setPadding(0,dp(7),0,dp(7));b.setCompoundDrawablePadding(dp(4));
            b.setStateListAnimator(null);b.setGravity(Gravity.CENTER);
            b.setOnClickListener(v->select(index));
            bar.addView(b,wide?new LinearLayout.LayoutParams(-1,dp(82)):new LinearLayout.LayoutParams(0,-2,1));
        }
        if(wide)bar.setGravity(Gravity.CENTER_VERTICAL);
        if(wide)shell.addView(bar,new LinearLayout.LayoutParams(dp(114),-1));
        shell.addView(scroll,wide?new LinearLayout.LayoutParams(0,-1,1):new LinearLayout.LayoutParams(-1,0,1));
        if(!wide)shell.addView(bar,new LinearLayout.LayoutParams(-1,-2));
    }
    private void select(int target){
        if(target!=2 && speedPicking)closeSpeedPicker();
        if(target!=2){stopIptvUi();iptvOpen=false;iptvScanOpen=false;speedOpen=false;}
        section=target;
        for(int i=0;i<tabs.length;i++){
            boolean active=section==i;
            int color=active?accent:dark?0xffb0bfd0:0xff506277;
            Button b=tabs[i];b.setSelected(active);b.setTextColor(color);
            b.setCompoundDrawables(null,icon(i,color,22),null,null);
            b.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x22478cf0),
                panel(active?(dark?0xff203c58:0xffe6f1ff):Color.TRANSPARENT,16),null));
        }
        heading.setCompoundDrawables(icon(engineerOpen?3:section==0?4:section,accent,25),null,null,null);
        heading.setText(engineerOpen?"Инженерное меню":iptvOpen && section==2?"IPTV":speedOpen && section==2?"Скорость":section==0?"NetScan":section==1?"Подключение":TABS[section]);
        heading.setVisibility((iptvOpen || speedOpen) && section==2?View.GONE:View.VISIBLE);
        net.setVisibility(!engineerOpen && section==1?View.VISIBLE:View.GONE);
        tools.setVisibility(!engineerOpen && section==3?View.VISIBLE:View.GONE);
        profiles.setVisibility(!engineerOpen && section==1?View.VISIBLE:View.GONE);
        devices.setVisibility(engineerOpen || section!=3?View.VISIBLE:View.GONE);
        if(engineerButton!=null)engineerButton.setVisibility(engineerOn && !engineerOpen?View.VISIBLE:View.GONE);
        scan();
        scroll.scrollTo(0,0);
    }
    private SeaIcon glyph(Shape shape,int tint,int size){
        SeaIcon icon=new SeaIcon(shape,tint);
        icon.setBounds(0,0,dp(size),dp(size));
        return icon;
    }
    private ImageButton control(LinearLayout parent,Shape shape,String description,View.OnClickListener listener){
        ImageButton b=new ImageButton(this);
        b.setImageDrawable(glyph(shape,accent,22));
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        b.setPadding(dp(13),dp(13),dp(13),dp(13));
        b.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x33478cf0),null,panel(Color.WHITE,24)));
        b.setContentDescription(description);
        b.setOnClickListener(listener);
        parent.addView(b,new LinearLayout.LayoutParams(dp(48),dp(48)));
        return b;
    }
    private void action(LinearLayout parent,String text,boolean enabled,View.OnClickListener click){
        Button b=button(parent,text,click);
        b.setEnabled(enabled);
        b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        b.setPadding(dp(12),dp(10),dp(10),dp(10));
        b.setTextColor(enabled?ink:dark?0xff98aabc:0xff66788c);
        b.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x22478cf0),
            panel(dark?0xff203248:0xfff3f7fc,12),null));
        Shape symbol=text.startsWith("IPTV")?Shape.TV:text.contains("оператора")?Shape.SCAN:
            text.contains("DHCP")?Shape.SERVER:text.contains("обновления")?Shape.UPDATE:null;
        b.setCompoundDrawablePadding(dp(12));
        b.setCompoundDrawables(symbol==null?null:glyph(symbol,enabled?accent:0xff8194aa,20),null,
            enabled?icon(5,accent,16):null,null);
    }
    private AlertDialog.Builder dialog(){
        return FormStyle.dialog(this,dark);
    }
    private Button primary(LinearLayout parent,String title,View.OnClickListener click){
        Button b=button(parent,title,click);
        b.setTextColor(Color.WHITE);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x44ffffff),panel(0xff1666c5,14),null));
        return b;
    }

    protected void onCreate(Bundle state) {
        boolean night=(getResources().getConfiguration().uiMode & 48)==32;
        setTheme(night?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(state);
        OperatorSync.load(this);
        scroll = new ScrollView(this);
        LinearLayout root = this.root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18),dp(12),dp(18),dp(24));
        dark=(getResources().getConfiguration().uiMode & 48)==32;
        ink=dark?0xffedf5ff:0xff142942;
        surface=dark?0xff162538:Color.WHITE;
        accent=dark?0xff8bc4ff:0xff1357aa;
        int background=dark?0xff0b1524:0xfff1f5fa;
        scroll.setBackgroundColor(background);
        getWindow().setStatusBarColor(background);
        getWindow().setNavigationBarColor(background);
        if(!dark)getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        scroll.setFillViewport(true);
        scroll.addView(root);
        LinearLayout shell=this.shell=new LinearLayout(this);
        navigation(shell,background);
        if(wide){
            int margin=Math.max(dp(28),(getResources().getDisplayMetrics().widthPixels-dp(820))/2);
            root.setPadding(margin,dp(22),margin,dp(32));
        }
        viewport=new FrameLayout(this);
        viewport.addView(shell,new FrameLayout.LayoutParams(-1,-1));
        viewport.setBackgroundColor(background);
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        viewport.setOnApplyWindowInsetsListener((v,insets)->{
            windowInsets=insets;
            applyWindowSpacing();
            return insets;
        });
        viewport.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(r-l==or-ol && b-t==ob-ot)return;
            applyWindowSpacing();
            refreshWindowSpacing();
        });
        setContentView(viewport);
        heading=label(root,"NetScan",23);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setCompoundDrawablePadding(dp(10));
        heading.setCompoundDrawables(icon(4,accent,28),null,null,null);
        devices = new LinearLayout(this);
        devices.setOrientation(LinearLayout.VERTICAL);

        root.addView(devices);
        net=card(root,surface);
        net.setVisibility(View.GONE);
        label(net,"Системный Ethernet",18);
        ethernet=label(net,"Получаем данные…",14);
        ethernet.setTextIsSelectable(true);
        operator=button(net,"Определить оператора",v -> {
            ScrollView pane=new ScrollView(this);
            LinearLayout content=new LinearLayout(this);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setPadding(dp(20),dp(10),dp(20),dp(12));
            content.setBackgroundColor(surface);
            for(String line:monitor.operatorInfo().split("\n"))
                if(!OperatorBadge.render(content,line,dark,true))label(content,line,15);
            pane.addView(content);
            dialog().setTitle("Оператор Ethernet").setView(pane)
                .setPositiveButton("Закрыть",null).show();
        });
        profiles=card(root,surface);
        label(profiles,"Управление профилями",18);
        action(profiles,"Профили IPv4",true,v->new ProfileDialog(this,null).show());
        action(profiles,"Профили PPPoE",true,v->new PppoeProfiles(this).show());
        tools=new LinearLayout(this);
        tools.setOrientation(LinearLayout.VERTICAL);
        root.addView(tools);
        LinearLayout appBox=card(tools,surface);
        LinearLayout dataBox=card(tools,surface);
        LinearLayout supportBox=card(tools,surface);
        label(dataBox,"База операторов",18);
        label(supportBox,"Диагностика",18);
        label(appBox,"NetScan",18);
        versionLine=label(appBox,BuildConfig.VERSION_NAME+"  ·  Сборка "+BuildConfig.VERSION_CODE,14);
        versionLine.setTextColor(accent);
        versionLine.setOnClickListener(v->tapEngineer());
        action(appBox,"Проверить обновления",true,v -> Updates.check(this,(Button)v));
        TextView book=label(dataBox,OperatorBook.current.status(),14);
        action(dataBox,"Синхронизировать",true,v->OperatorSync.refresh(this,(Button)v,book));
        engineerButton=button(supportBox,"Инженерное меню",v->openEngineer());
        engineerOn=getSharedPreferences(EngineerGate.PREFS,0).getBoolean(EngineerGate.KEY,false);
        engineerButton.setVisibility(engineerOn?View.VISIBLE:View.GONE);
        Button toggle=button(supportBox,"Журнал диагностики  ▾",null);
        toggle.setBackgroundColor(Color.TRANSPARENT);
        LinearLayout details=new LinearLayout(this);
        details.setOrientation(LinearLayout.VERTICAL);
        details.setVisibility(View.GONE);
        supportBox.addView(details);
        toggle.setOnClickListener(v->{
            boolean open=details.getVisibility()!=View.VISIBLE;
            details.setVisibility(open?View.VISIBLE:View.GONE);
            toggle.setText(open?"Скрыть журнал  ▴":"Журнал диагностики  ▾");
        });
        LinearLayout journalActions=new LinearLayout(this);
        journalActions.setOrientation(LinearLayout.HORIZONTAL);
        details.addView(journalActions);
        Button share=button(journalActions,"Поделиться",v -> exportJournal(true));
        share.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        Button clear=button(journalActions,"Очистить",v -> dialog()
            .setTitle("Очистить журнал?")
            .setMessage("Будут удалены записи на этом телефоне. Пароли туда не записываются.")
            .setNegativeButton("Отмена",null)
            .setPositiveButton("Очистить",(d,i)->{ history.clear(); if(trial!=null)trial.clear(); journal.setText(history.report()); }).show());
        clear.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        journal = label(details,"",13);
        journal.setTypeface(Typeface.MONOSPACE);
        journal.setTextIsSelectable(true);
        dev=new LinearLayout(this);
        dev.setOrientation(LinearLayout.VERTICAL);
        history = new UsbJournal(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE,
                Build.MODEL, Build.VERSION.RELEASE, Build.VERSION.SDK_INT,
                state == null ? null : state.getString("usbLog"));
        trial=new TrialLog(new java.io.File(getFilesDir(),"netscan-trial.log"));
        trial.load();
        journal.setText(history.report());
        noteExit();
        if (state != null && state.getBoolean("usbPending"))
            log("Экран восстановлен во время проверки. Проверьте разрешение и повторите чтение USB.");
        usb = getSystemService(UsbManager.class);
        iptvOpen=state!=null && state.getBoolean("iptvOpen");
        select(state==null?0:state.getInt("section",0));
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
        state.putInt("section",section);
        state.putBoolean("iptvOpen",iptvOpen);
        state.putString("usbLog", history.snapshot());
        state.putBoolean("usbPending", busy || pending != null);
    }

    protected void onActivityResult(int requestCode,int resultCode,Intent data) {
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode==Updates.SAVE) Updates.save(this,resultCode==RESULT_OK && data!=null ? data.getData() : null);
        if(requestCode==37){
            if(staticVpn){
                staticVpn=false;
                if(resultCode==RESULT_OK)startStatic(true);
                else{
                    Toast.makeText(this,"Разрешение VPN не выдано. Приложения Android не получат этот адрес.",Toast.LENGTH_LONG).show();
                    startStatic(false);
                }
                return;
            }
            if(dhcpAsix || dhcpVpn){
                if(resultCode==RESULT_OK)startDhcp(true);
                else{
                    Toast.makeText(this,"Разрешение VPN не выдано. Останется только аренда DHCP.",Toast.LENGTH_LONG).show();
                    startDhcp(false);
                }
                return;
            }
            if(resultCode==RESULT_OK)startLink(true);
            else{
                Toast.makeText(this,"Разрешение VPN не выдано. Интернет Android не включён.",Toast.LENGTH_LONG).show();
                startLink(false);
            }
        }
    }

    @Override protected void onStart() {
        super.onStart();
        monitor = new EthernetMonitor(getSystemService(android.net.ConnectivityManager.class),
                value -> {
                    ethernet.setText(value);
                    operator.setVisibility(monitor.connected()?View.VISIBLE:View.GONE);
                    if(!busy && pending==null && section!=3)scan();
                }, this::log);
        monitor.start();
        scan();
        devices.post(clock);
        log("Экран открыт · "+SystemClock.elapsedRealtime()+" мс");
    }
    private final Runnable clock=new Runnable(){
        public void run(){
            if(isDestroyed())return;
            devices.postDelayed(this,1000);
            flushJournal();
            if(progressText!=null && LinkHub.releasing)
                progressText.setText(LinkHub.releaseText(System.nanoTime()));
            else if(activeRun!=null && progressText!=null && (activeRun.mode==CableRun.Mode.CHECK || activeRun.mode==CableRun.Mode.RATE))
                progressText.setText(activeRun.mode==CableRun.Mode.RATE
                    ?DiagClock.rate(activeRun.uiStarted,SystemClock.elapsedRealtime(),activeRun.lastStage)
                    :DiagClock.line(activeRun.uiStarted,SystemClock.elapsedRealtime(),activeRun.lastStage));
            LinkState nowState=LinkHub.snapshot();
            if(liveTitle!=null)liveTitle.setText(nowState.title().replace("NetScan · ",""));
            if(liveState!=null)liveState.setText(nowState.detail(System.currentTimeMillis()));
            if(nowState.phase!=shownPhase){shownPhase=nowState.phase;scan();}
            else if(iptvOpen && (iptvLiveNow() || iptvScanRunning() || (iptvScanOpen && !iptvSearchSettled)))refreshIptvLive();
            else if(speedOpen)refreshSpeedLive();
        }
    };
    private final java.util.function.Consumer<LinkState> linkListener=state->runOnUiThread(()->{
        if(!isDestroyed() && !isFinishing()){
            flushJournal();
            long now=SystemClock.elapsedRealtime();
            boolean phaseChanged=state!=null && state.phase!=shownPhase;
            if(!phaseChanged && state!=null && state.phase==LinkState.Phase.CONNECTED && now-shownLink<800)return;
            shownLink=now;
            if(state!=null)shownPhase=state.phase;
            if(!phaseChanged && this.speedOpen && this.speedChart!=null && NetLink.ready(LinkHub.run,state)){
                refreshSpeedLive();return;
            }
            scan();
        }
    });

    @Override protected void onStop() {
        log("Экран скрыт · "+SystemClock.elapsedRealtime()+" мс · USB "+(UsbOwner.busy()?"занят":"свободен"));
        if(activeRun!=null && !activeRun.keepAcrossPause && !LinkHub.keepsActivity())activeRun.cancel();
        LinkHub.forget(linkListener);
        LinkHub.forgetJournal(journalFlush);
        monitor.stop();
        super.onStop();
    }

    @Override protected void onResume() {
        super.onResume();
        refreshWindowSpacing();
        log("Экран снова открыт · "+SystemClock.elapsedRealtime()+" мс");
        ApkCleanup.afterStart(this,BuildConfig.VERSION_CODE);
        LinkHub.listen(linkListener);
        LinkHub.listenJournal(journalFlush);
        flushJournal();
        scan();
        polling=true;
        devices.post(poll);
        InstallPrompt.resume(this);
    }
    @Override protected void onPause() {
        log("Экран на паузе · "+SystemClock.elapsedRealtime()+" мс");
        polling=false; devices.removeCallbacks(poll); InstallPrompt.pause(this); super.onPause();
    }
    protected void onDestroy() {
        holdScreen(false);
        if(devices!=null){devices.removeCallbacks(clock);devices.removeCallbacks(speedTick);}
        LinkHub.forgetJournal(journalFlush);
        log("Экран закрыт · "+SystemClock.elapsedRealtime()+" мс");
        if(manualLogin!=null){manualLogin.clear();manualLogin=null;}
        if(linkLogin!=null && !LinkHub.keepsActivity()){linkLogin.clear();linkLogin=null;}
        if (registered) unregisterReceiver(receiver);
        super.onDestroy();
    }

    private final Runnable journalFlush=()->runOnUiThread(this::flushJournal);
    private void flushJournal(){
        if(history==null || LinkHub.lastJournal==null || LinkHub.lastJournal.isEmpty())return;
        history.addPrepared(LinkHub.lastJournal);
        if(trial!=null)trial.add(LinkHub.lastJournal);
        if(journal!=null)journal.setText(history.report());
        LinkHub.lastJournal="";
    }
    private void log(String line) {
        history.add(line);
        if(trial!=null)trial.add(java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"))+"  "+line);
        if(journal!=null)journal.setText(history.report());
    }
    private void noteExit(){
        if(Build.VERSION.SDK_INT<30)return;
        try{
            android.app.ActivityManager am=getSystemService(android.app.ActivityManager.class);
            if(am==null)return;
            java.util.List<android.app.ApplicationExitInfo> list=am.getHistoricalProcessExitReasons(getPackageName(),0,3);
            for(android.app.ApplicationExitInfo info:list){
                log("Предыдущий выход · причина "+info.getReason()
                    +" · "+info.getDescription()
                    +" · "+info.getTimestamp());
            }
        }catch(RuntimeException ignored){}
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
    private int nextDevice;
    private static String time(){
        return new java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.ROOT).format(new java.util.Date());
    }
    private void markResult(String key){
        TextView heading=resultLabels.get(key);
        if(heading==null)return;
        int pane=engineerOpen?ResultBoard.ENGINEER:section;
        boolean old=stale.contains(key) || board.stale(pane,key);
        heading.setText(getString(old ? R.string.link_changed_at : R.string.test_at,board.time(pane,key)));
        heading.setTextColor(old?(dark?0xffffc277:0xff904700):accent);
    }

    private void updateLink(String key,String status){
        String previous=links.put(key,status);
        if(previous!=null && !previous.equals(status)){
            stale.add(key);
            board.markStale(key);
            markResult(key);
        }
        showLink(key);
    }

    private void showLink(String key){
        TextView[] views=indicators.get(key);
        if(views==null)return;
        String status=links.getOrDefault(key,"Проверяем линк…");
        boolean up=LinkSight.physicalUp(status);
        boolean down=LinkSight.physicalDown(status);
        int color=up?0xff70f1ce:down?0xffffc277:0xffc8ebf5;
        views[2].setText(up?"●  Линк активен":down?"●  Нет линка":"●");
        views[2].setTextColor(color);
        views[0].setTextSize(up?32:22);
        views[0].setText(LinkSight.speed(status));
        views[0].setTextColor(up?0xff70f1ce:down?0xffffc277:Color.WHITE);
        views[1].setText(LinkSight.duplex(status));
    }
    private final Runnable poll=new Runnable(){
        public void run(){
            if(!polling)return;
            devices.postDelayed(this,2500);
            if(usb==null || busy || readingLink || pending!=null || UsbOwner.busy() || LinkHub.keepsActivity())return;
            java.util.List<UsbDevice> list=new java.util.ArrayList<>(usb.getDeviceList().values());
            for(int j=0;j<list.size();j++){
                nextDevice=(nextDevice+1)%list.size();
                UsbDevice d=list.get(nextDevice);
                String key=d.getDeviceName();
                if(!usb.hasPermission(d) || Probe.family(d.getVendorId(),d.getProductId())==null
                        || (!indicators.containsKey(key) && configs.containsKey(key)))continue;
                int token=generation;
                readingLink=true;
                IO.execute(()->{
                    StringBuilder link=new StringBuilder();
                    int[] config={-1};
                    String[] rev={null};
                    String[] mac={null};
                    try { UsbDeviceConnection c=usb.openDevice(d);
                        if(c!=null)try{
                            byte[] raw=c.getRawDescriptors();
                            rev[0]=Probe.revision(raw,d.getVendorId(),d.getProductId());
                            config[0]=queryByte(c,0x80,8,0);
                            link.append(AdapterLink.read(id(d),rev[0],
                                    config[0],config[0]==2 && EcmTrial.union(raw),
                                    (t,r,v,i,b,m)->c.controlTransfer(t,r,v,i,b,b.length,m),new StringBuilder()));
                            if("0200".equals(rev[0]) && config[0]==1){
                                byte[] rawMac=AsixPort.readMac(c);
                                if(rawMac!=null)mac[0]=AsixPort.macText(rawMac);
                            }
                        }finally{c.close();}
                    }catch(RuntimeException ignored){}
                    runOnUiThread(()->{
                        readingLink=false;
                        if(!polling || busy || generation!=token || !present(d))return;
                        boolean changed=false;
                        if(rev[0]!=null && !rev[0].equals(revs.get(key))){revs.put(key,rev[0]);changed=true;}
                        if(mac[0]!=null && !mac[0].equals(macs.get(key))){macs.put(key,mac[0]);changed=true;}
                        if(config[0]>0)configuration(key,config[0]);
                        String current=link.length()==0?"Скорость недоступна":link.toString();
                        if(!LinkSight.physicalUp(current) && !LinkSight.physicalDown(current) && current.equals("Скорость недоступна"))
                            current="Проверяем линк…";
                        String previous=links.get(key);
                        if(!current.equals(previous))log(id(d)+" · "+current);
                        updateLink(key,current);
                        if(changed)scan();
                    });
                });
                break;
            }
        }
    };
    private void lineDialog(UsbDevice d){
        dialog().setTitle("Проверить линию?")
            .setMessage("Подключите кабель своего роутера. NetScan запросит временный адрес, проверит шлюз по ARP и отправит три Ping. Используется MAC адаптера, если он доступен.\n\nОбычно это занимает 10–30 секунд. В конце приложение попробует вернуть адрес. При обрыве аренда может остаться до истечения срока.")
            .setNegativeButton("Отмена",null)
            .setPositiveButton("Начать",(dialog,n)->read(d,Task.LINE)).show();
    }

    private void pppoeTest(UsbDevice device,String service){
        if(!CompatPolicy.pppoeAuthAllowed(compat(device,revs.get(device.getDeviceName())))){
            read(device,Task.PPPOE,null,service);
            return;
        }
        dialog().setTitle("Проверка PPPoE")
            .setMessage("«Линия» проверит ответ концентратора. «Тест сеанса» откроет сеанс, проверит согласование LCP и запросит завершение. Используйте на свободной линии. Логин и пароль не передаются.")
            .setNeutralButton("Отмена",null)
            .setNegativeButton("Линия",(d,i)->read(device,Task.PPPOE,null,service))
            .setPositiveButton("Тест сеанса",(d,i)->read(device,Task.SESSION,null,service)).show();
    }

    private UsbDevice manualDevice;
    private String manualService;
    private PppLogin manualLogin;
    private void openPppoe(UsbDevice device){
        boolean diagnostic=CompatPolicy.diagnosticPppoe(compat(device,revs.get(device.getDeviceName())));
        SharedPreferences vault=getSharedPreferences("pppoe_profiles",0);
        java.util.List<String> names=new java.util.ArrayList<>(vault.getAll().keySet());
        names.remove("preferred");
        java.util.Collections.sort(names,String.CASE_INSENSITIVE_ORDER);
        SharedPreferences ui=getSharedPreferences("connection_ui",0);
        ScrollView body=new ScrollView(this);
        LinearLayout form=new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(22),dp(10),dp(22),dp(12));
        body.addView(form);
        if(!names.isEmpty())label(form,"Профиль",14);
        RadioGroup choices=new RadioGroup(this);
        choices.setOrientation(LinearLayout.VERTICAL);
        choices.setSaveEnabled(false);
        for(int i=0;i<=names.size();i++){
            RadioButton row=new RadioButton(this);
            row.setId(View.generateViewId());
            row.setSaveEnabled(false);
            row.setText(i==names.size()?"Разовый вход без сохранения":names.get(i));
            row.setTextColor(i==names.size()?accent:ink);
            row.setTextSize(16);
            row.setMinHeight(dp(48));
            row.setPadding(dp(10),0,dp(6),0);
            choices.addView(row,new RadioGroup.LayoutParams(-1,-2));
        }
        form.addView(choices);
        if(names.size()<=1)choices.check(choices.getChildAt(0).getId());
        java.util.function.IntSupplier selection=()->{
            int id=choices.getCheckedRadioButtonId();
            if(id==View.NO_ID)return -1;
            return choices.indexOfChild(choices.findViewById(id));
        };
        LinearLayout once=new LinearLayout(this);
        once.setOrientation(LinearLayout.VERTICAL);
        once.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        form.addView(once);
        EditText user=field(once,"Логин","");
        EditText pass=field(once,"Пароль","");
        EditText serviceField=field(once,"Имя сервиса (необязательно)","");
        for(EditText f:new EditText[]{user,pass,serviceField}){
            f.setSingleLine();
            f.setSaveEnabled(false);
            f.setInputType(android.text.InputType.TYPE_CLASS_TEXT | (f==pass?
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD:android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
        }
        once.setVisibility(names.isEmpty()?View.VISIBLE:View.GONE);
        if(names.isEmpty())label(form,"Сохранить профиль можно в разделе «Сеть» → «Управление профилями».",13);
        TextView selectedProfile=label(form,"",14);
        selectedProfile.setTextColor(accent);
        CheckBox vpn=new CheckBox(this);
        vpn.setText("Интернет на телефоне через VPN");
        vpn.setChecked(ui.getBoolean("vpn",false));
        if(diagnostic)label(form,"Только проверка входа. Сеанс завершится после проверки.",14);
        else form.addView(vpn);
        String[] preferred=vault.getString("preferred","").split("\\n",-1);
        String ac=preferred[0],mac=preferred.length>1?preferred[1]:"";
        java.util.List<String> modes=new java.util.ArrayList<>();
        modes.add("Автоматически");
        modes.add("Выбрать из списка");
        if(!ac.isEmpty())modes.add(ac);
        label(form,"Концентратор",14);
        Spinner mode=new Spinner(this);
        mode.setMinimumHeight(dp(48));
        mode.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,modes));
        form.addView(mode);
        label(form,"CHAP-MD5 · Подключайтесь только к доверенной линии.",14);
        CheckBox pap=new CheckBox(this);
        pap.setSaveEnabled(false);
        pap.setText("Разрешить PAP один раз — пароль передаётся открытым текстом");
        form.addView(pap);
        AlertDialog sheet=dialog().setTitle("PPPoE").setView(body)
            .setPositiveButton(diagnostic?"Проверить вход":"Подключиться",null)
            .setNegativeButton("Отмена",null).create();
        sheet.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if(!diagnostic)button(form,"Проверить линию без входа",v->{
            String service=selection.getAsInt()==names.size()?serviceField.getText().toString().trim():"";
            if(bytes(service)>255){serviceField.setError("До 255 байт");return;}
            sheet.dismiss();pppoeTest(device,service);
        });
        sheet.setOnDismissListener(d->{user.setText("");pass.setText("");serviceField.setText("");});
        sheet.show();
        Button go=sheet.getButton(DialogInterface.BUTTON_POSITIVE);
        Runnable refreshChoice=()->{
            int at=selection.getAsInt();
            boolean temporary=at==names.size();
            selectedProfile.setText(at<0?"Выберите профиль для подключения":
                temporary?"Разовый вход":"Выбран профиль · "+names.get(at));
            go.setEnabled(at>=0);
            user.setVisibility(temporary?View.VISIBLE:View.GONE);
            serviceField.setVisibility(temporary?View.VISIBLE:View.GONE);
            once.setVisibility(temporary?View.VISIBLE:View.GONE);
        };
        choices.setOnCheckedChangeListener((group,id)->{
            user.setText("");pass.setText("");serviceField.setText("");
            user.setError(null);pass.setError(null);serviceField.setError(null);
            pap.setChecked(false);
            refreshChoice.run();
        });
        refreshChoice.run();
        go.setOnClickListener(v->{
            int index=selection.getAsInt();
            if(index<0)return;
            boolean temporary=index==names.size();
            String name=temporary?"":names.get(index);
            boolean online=!diagnostic && vpn.isChecked(),allowPap=pap.isChecked();
            int choice=mode.getSelectedItemPosition();
            java.util.function.Consumer<String[]> launch=data->{
                if(!sheet.isShowing() || isFinishing() || isDestroyed())return;
                for(int j=0;j<choices.getChildCount();j++)choices.getChildAt(j).setEnabled(true);
                go.setEnabled(true);
                if(index!=selection.getAsInt() || online!=(!diagnostic && vpn.isChecked())
                        || allowPap!=pap.isChecked() || choice!=mode.getSelectedItemPosition())return;
                if(data[0].isEmpty() || bytes(data[0])>255 || bytes(data[1])>255 || bytes(data[2])>255){
                    Toast.makeText(this,"Проверьте поля профиля в разделе «Сеть»",Toast.LENGTH_LONG).show();return;
                }
                String password=data[1];
                if(password.isEmpty()){
                    if(once.getVisibility()!=View.VISIBLE){
                        pass.setText("");
                        user.setVisibility(View.GONE);
                        serviceField.setVisibility(View.GONE);
                        once.setVisibility(View.VISIBLE);
                    }
                    password=pass.getText().toString();
                    if(password.isEmpty() || bytes(password)>255){
                        pass.requestFocus();pass.setError("Введите пароль на один вход (до 255 байт)");return;
                    }
                }
                sheet.dismiss();
                String sessionName=temporary?"Разовый вход":name;
                if(!diagnostic)ui.edit().putBoolean("vpn",online).apply();
                PppLogin login=new PppLogin(data[0],password,allowPap);
                if(choice==1){
                    manualQuickVpn=online;manualProfileName=sessionName;
                    manualDevice=device;manualService=data[2];manualLogin=login;
                    read(device,Task.PPPOE,null,data[2]);
                }else quickLink(device,data[2],login,new PppTarget(choice==2?
                    PppTarget.Mode.PREFERRED:PppTarget.Mode.AUTO,choice==2?ac:"",choice==2?mac:""),online,sessionName);
            };
            if(temporary){
                String login=user.getText().toString().trim();
                String service=serviceField.getText().toString().trim();
                if(login.isEmpty() || bytes(login)>255){user.setError("Введите логин (до 255 байт)");return;}
                if(bytes(service)>255){serviceField.setError("До 255 байт");return;}
                launch.accept(new String[]{login,"",service});
                return;
            }
            go.setEnabled(false);
            for(int j=0;j<choices.getChildCount();j++)choices.getChildAt(j).setEnabled(false);
            IO.execute(()->{
                try{
                    String[] data=PppoeVault.open(PppoeVault.key(false),name,vault.getString(name,""));
                    runOnUiThread(()->launch.accept(data));
                }catch(Exception e){runOnUiThread(()->{
                    if(sheet.isShowing()){for(int j=0;j<choices.getChildCount();j++)choices.getChildAt(j).setEnabled(true);go.setEnabled(true);Toast.makeText(this,"Не удалось открыть профиль",Toast.LENGTH_LONG).show();}
                });}
            });
        });
    }
    private static int bytes(String value){return value.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;}
    private boolean manualQuickVpn;
    private String manualProfileName="";
    private void quickLink(UsbDevice device,String service,PppLogin login,PppTarget target,boolean online,String sessionName){
        if(CompatPolicy.diagnosticPppoe(compat(device,revs.get(device.getDeviceName())))){
            read(device,Task.AUTH,null,service,login,target);
            return;
        }
        linkDevice=device;linkService=service;linkLogin=login;linkTarget=target;
        linkProfile=sessionName;
        if(online)prepareVpn();else startLink(false);
    }
    private void showManual(UsbDevice device,java.util.List<PppoeDiscovery.Seen> found){
        boolean quick=manualQuickVpn;manualQuickVpn=false;
        String sessionName=manualProfileName;manualProfileName="";
        PppLogin login=manualLogin;
        String service=manualService;
        manualLogin=null;manualDevice=null;manualService=null;
        if(login==null)return;
        if(found==null || found.isEmpty()){
            login.clear();
            Toast.makeText(this,"Концентраторы не ответили",Toast.LENGTH_LONG).show();
            return;
        }
        String[] rows=new String[found.size()];
        for(int i=0;i<found.size();i++){
            PppoeDiscovery.Seen seen=found.get(i);
            rows[i]=(seen.name.isEmpty()?seen.rawName:seen.name)+" · "+seen.mac;
        }
        dialog().setTitle("Выберите концентратор")
            .setItems(rows,(d,i)->{
                PppoeDiscovery.Seen seen=found.get(i);
                PppTarget selected=new PppTarget(PppTarget.Mode.MANUAL,
                    seen.rawName.isEmpty()?seen.name:seen.rawName,seen.mac);
                quickLink(device,service,login,selected,quick,sessionName);
            }).setNegativeButton("Отмена",(d,i)->login.clear())
            .setOnCancelListener(d->login.clear()).show();
    }

    private UsbDevice linkDevice;
    private String linkService,linkProfile;
    private PppLogin linkLogin;
    private PppTarget linkTarget;
    private void prepareVpn(){
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},38);
        Intent prepare=android.net.VpnService.prepare(this);
        if(prepare!=null)startActivityForResult(prepare,37);
        else if(staticVpn)startStatic(true);
        else if(dhcpAsix || dhcpVpn)startDhcp(true);
        else startLink(true);
    }
    private void startLink(boolean internet){
        if(linkDevice==null || linkLogin==null)return;
        if(!startHold(linkDevice,CableRun.Mode.ONLINE,null,linkProfile)){linkLogin.clear();linkLogin=null;return;}
        LinkHub.pendingInternet=internet;
        LinkHub.pendingLogin=linkLogin;
        LinkHub.pendingTarget=linkTarget;
        LinkHub.pendingService=linkService==null?"":linkService;
        linkLogin=null;
        startForegroundService(new Intent(this,PppVpnService.class));
        scan();
    }
    private boolean startHold(UsbDevice device,CableRun.Mode mode,StaticProfile profile,String name){
        if(LinkHub.keepsActivity() || UsbOwner.busy() || busy){
            Toast.makeText(this,"Предыдущее подключение ещё закрывается. Подождите несколько секунд и повторите.",Toast.LENGTH_LONG).show();
            return false;
        }
        if(device==null || !present(device) || !usb.hasPermission(device)){
            Toast.makeText(this,usb!=null && usb.getDeviceList().isEmpty()
                ?"USB-адаптер недоступен. Его нет в списке Android. Извлеките и снова подключите USB."
                :"USB-адаптер недоступен. Обновите список и разрешите доступ.",Toast.LENGTH_LONG).show();
            return false;
        }
        if(!CompatPolicy.longAllowed(compat(device,revs.get(device.getDeviceName())))){
            limited();
            return false;
        }
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},38);
        LinkHub.pendingDevice=device.getDeviceName();
        LinkHub.pendingMode=mode;
        LinkHub.pendingStatic=profile;
        LinkHub.pendingProfile=name==null?"":name;
        LinkHub.pendingInternet=dhcpWantInternet;
        dhcpWantInternet=false;
        String rev=revs.get(device.getDeviceName());
        LinkHub.pendingRevision=rev==null?"":rev;
        LinkHub.systemEthernet=monitor!=null && monitor.connected();
        boolean classic=DhcpInternet.classic(device.getVendorId(),device.getProductId(),LinkHub.pendingRevision);
        LinkHub.allowForce=forceOwn(device,rev) || (classic && LinkHub.forceAutonomous);
        if(mode!=CableRun.Mode.ONLINE)startForegroundService(new Intent(this,PppVpnService.class));
        scan();
        return true;
    }
    private void showLink(){
        LinkState state=LinkHub.snapshot();
        LinearLayout box=card(devices,surface);
        liveTitle=label(box,state.title().replace("NetScan · ",""),22);
        liveTitle.setTypeface(Typeface.DEFAULT_BOLD);
        liveTitle.setTextColor(state.phase==LinkState.Phase.CONNECTED?(dark?0xff70f1ce:0xff007460):
            state.phase==LinkState.Phase.ERROR?(dark?0xffff9292:0xffac2934):ink);
        liveState=label(box,state.detail(System.currentTimeMillis()),15);
        liveState.setLineSpacing(dp(5),1f);
        liveState.setTextIsSelectable(true);
        if(state.kind==LinkState.Kind.PPPOE && state.phase==LinkState.Phase.CONNECTED && !state.androidPath)
            label(box,"Интернет Android не включён. Сеанс работает внутри NetScan.",14);
        if(state.kind==LinkState.Kind.STATIC && state.phase==LinkState.Phase.CONNECTED && !state.androidPath)
            label(box,"Статический адрес назначен. Передача приложениям Android не включена.",14);
        if(state.kind==LinkState.Kind.STATIC && state.phase==LinkState.Phase.CONNECTED && state.androidPath && !state.internet)
            label(box,"Локальный доступ может работать и без подтверждённого интернета.",14);
        if(state.kind==LinkState.Kind.DHCP && state.phase==LinkState.Phase.CONNECTED && !state.androidPath)
            label(box,"Аренда получена. Интернет Android не включён.",14);
        if(state.phase==LinkState.Phase.WAIT_LINK)
            label(box,"Кабель отключён. Аренда и VPN сохранены. Отправка кадров приостановлена.",14);
        if(state.phase==LinkState.Phase.RECOVERING)
            label(box,"Линк восстановлен. Проверяем аренду и шлюз.",14);
        if("Xiaomi".equalsIgnoreCase(Build.MANUFACTURER))
            label(box,"Для работы в фоне отключите ограничения батареи для NetScan.",13);
        if(state.active())button(box,"Отключиться",v->PppVpnService.requestStop(this));
        else{
            button(box,"Закрыть",v->{liveState=null;liveTitle=null;LinkHub.set(LinkState.idle());scan();});
            if(state.phase==LinkState.Phase.LINK_LOST){
                label(box,usb.getDeviceList().isEmpty()
                    ?"USB-адаптер недоступен. Android не видит его. Без root восстановить можно только физическим переподключением USB."
                    :"Адаптер снова виден. Можно закрыть это сообщение и начать новое подключение.",14);
            }
        }
    }

    private boolean dhcpAsix,dhcpVpn,dhcpWantInternet,staticVpn;
    private StaticProfile staticProfile;
    private IptvChannel iptvChannel;
    private boolean iptvPending,iptvOpen,iptvDiag,iptvFull,iptvScanOpen,iptvScanPending;
    private boolean speedOpen;
    private boolean speedPicking,speedRefreshing;
    private EditText speedQuery;
    private LinearLayout speedRows;
    private android.text.TextWatcher speedFilter;
    private SpeedJob speedJob;
    private TextView speedDown,speedUp,speedDelay,speedStage,speedServer,speedServerTitle;
    private LinearLayout speedChoice;
    private ImageView speedArrow;
    private SpeedChart speedChart;
    private Button speedStart;
    private java.util.List<IperfCatalog.Server> speedServers=java.util.List.of();
    private boolean speedAuto=true;
    private String speedHost="",speedManualHost="";
    private int speedPort=5201;
    private IptvList iptvBook;
    private IptvPlayer iptvPlayer;
    private TextView iptvStateView,iptvReportView,iptvPlayView,iptvScanView;
    private TextView miniErrors,miniRate,miniResolution;
    private LinearLayout iptvQualityBox;
    private TextView iptvQualityTitle,iptvQualityDetail;
    private String iptvPlayKey="";
    private IptvScanJob iptvScanJob;
    private IptvAutoJob iptvAutoJob;
    private boolean iptvScanManual;
    private String iptvScanStart="239.1.1.1",iptvScanEnd="239.1.1.254",iptvScanPort="1234",iptvScanWait="200";
    private int iptvScanShown,iptvSearchSeq;
    private boolean iptvSearchSettled,iptvGroupsOpen;
    private final IptvDialogNav iptvDialogs=new IptvDialogNav();
    private AlertDialog iptvSettingsDialog,iptvNetDialog,iptvIgmpDialog;
    private boolean iptvNetBack,iptvIgmpBack;
    private void offerStatic(UsbDevice device,StaticProfile profile){
        String rev=revs.get(device.getDeviceName());
        boolean classic=DhcpInternet.classic(device.getVendorId(),device.getProductId(),rev);
        boolean system=monitor!=null && monitor.connected();
        if(classic && system && !LinkHub.forceAutonomous){
            dialog().setTitle("Штатное подключение")
                .setMessage("Android уже обслуживает Ethernet. Автономный статический IP для этого адаптера доступен только через инженерный режим.")
                .setPositiveButton("Понятно",null).show();
            return;
        }
        if(classic && system){
            dialog().setTitle("Принудительный автономный режим")
                .setMessage("Штатный Ethernet будет временно отключён, пока NetScan держит адаптер. После отключения управление должно вернуться Android. Если сеть не появится, переподключите адаптер.")
                .setNegativeButton("Отмена",null)
                .setPositiveButton("Продолжить",(v,i)->askStaticVpn(device,profile)).show();
            return;
        }
        askStaticVpn(device,profile);
    }
    private void askStaticVpn(UsbDevice device,StaticProfile profile){
        linkDevice=device;
        staticProfile=profile;
        staticVpn=true;
        dialog().setTitle("Статический IP")
            .setMessage("NetScan назначит указанный адрес и может направить трафик приложений через USB. Android попросит разрешение VPN. Если шлюз не задан, будет доступна только локальная подсеть.")
            .setPositiveButton("Подключить",(v,i)->prepareVpn())
            .setNegativeButton("Отмена",(v,i)->staticVpn=false)
            .setOnCancelListener(v->staticVpn=false).show();
    }
    private void startStatic(boolean internet){
        UsbDevice device=linkDevice;
        StaticProfile profile=staticProfile;
        staticProfile=null;
        dhcpWantInternet=internet;
        if(profile!=null)startHold(device,CableRun.Mode.STATIC,profile,profile.name);
    }
    private void connection(UsbDevice device){
        if(!CompatPolicy.longAllowed(compat(device,revs.get(device.getDeviceName())))){
            limited();
            return;
        }
        String rev=revs.get(device.getDeviceName());
        boolean asix=device.getVendorId()==0x0B95 && device.getProductId()==0x1790;
        boolean classic=DhcpInternet.classic(device.getVendorId(),device.getProductId(),rev);
        boolean system=monitor!=null && monitor.connected();
        boolean force=classic && LinkHub.forceAutonomous;
        if(EthernetChoice.systemDhcp(system,force)){
            String status=monitor==null?"":monitor.currentStatus();
            if(ethernet!=null && ethernet.getText()!=null)status=ethernet.getText().toString();
            dialog().setTitle("Штатное подключение")
                .setMessage(EthernetChoice.systemText(status))
                .setPositiveButton("Понятно",null).show();
            return;
        }
        if(DhcpInternet.rtl(device.getVendorId(),device.getProductId()) || classic){
            if(classic && system){
                dialog().setTitle("Принудительный автономный режим")
                    .setMessage("Штатный Ethernet будет временно отключён, пока NetScan держит адаптер. После отключения управление должно вернуться Android. Если сеть не появится, переподключите адаптер.")
                    .setNegativeButton("Отмена",null)
                    .setPositiveButton("Продолжить",(v,i)->offerDhcp(device,classic)).show();
                return;
            }
            offerDhcp(device,classic);
            return;
        }
        if(!asix){
            dialog().setTitle("Подключить DHCP?")
                .setMessage("NetScan будет продлевать аренду и в фоне. Интернет Android через DHCP на этом адаптере в этой сборке не включается.")
                .setNegativeButton("Отмена",null)
                .setPositiveButton("Подключить",(v,i)->startHold(device,CableRun.Mode.CONNECT,null,"")).show();
            return;
        }
        offerDhcp(device,false);
    }
    private void offerDhcp(UsbDevice device,boolean classic){
        linkDevice=device;
        dhcpVpn=true;
        dhcpAsix=!classic && device.getVendorId()==0x0B95;
        dialog().setTitle("Интернет через DHCP")
            .setMessage("NetScan получит адрес у роутера и может направить интернет телефона через USB. Android попросит разрешение VPN. Wi-Fi и мобильная сеть не должны подменять это подключение.")
            .setPositiveButton("Включить интернет",(v,i)->prepareVpn())
            .setNegativeButton("Только аренда",(v,i)->startDhcp(false))
            .setOnCancelListener(v->{dhcpVpn=false;dhcpAsix=false;}).show();
    }
    private void startDhcp(boolean internet){
        UsbDevice device=linkDevice;
        dhcpAsix=false;
        dhcpVpn=false;
        dhcpWantInternet=internet;
        startHold(device,CableRun.Mode.CONNECT,null,"");
    }

    private void showProgress(){
        LinearLayout box=card(devices,surface);
        repeatPing=null;
        probeButtons.clear();
        if(activeRun!=null && activeRun.profile!=null){
            StaticProfile p=activeRun.profile;
            label(box,p.name,22).setTypeface(Typeface.DEFAULT_BOLD);
            String[] fields=p.encoded.split(";",-1);
            resultRow(box,"IPv4",fields[0]);
            resultRow(box,"Маска",fields[1]);
            resultRow(box,"Шлюз",fields[2].isEmpty()?"не задан":fields[2]);
        }else if(activeRun!=null && activeRun.mode==CableRun.Mode.ONLINE){
            label(box,"PPPoE",22).setTypeface(Typeface.DEFAULT_BOLD);
        }else{
            ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
            bar.setIndeterminate(true);
            box.addView(bar,new LinearLayout.LayoutParams(-1,dp(8)));
        }
        progressText=label(box,LinkHub.releasing?LinkHub.releaseText(System.nanoTime()):busy?"Подключаемся к адаптеру…":"Разрешите доступ к USB",17);
        progressText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        if(earlyResult!=null && !earlyResult.isEmpty())label(box,earlyResult,14);
        if(busy){
            button(box,"Поделиться журналом",v->exportJournal(true));
        }
        if(activeRun!=null){
            if(activeRun.profile!=null || activeRun.mode==CableRun.Mode.ONLINE){
                if(activeRun.mode==CableRun.Mode.ONLINE){
                    probeButtons.add(button(box,"Ping узла PPP",v->{if(activeRun!=null)activeRun.request(CableRun.Probe.PEER);}));
                    probeButtons.add(button(box,"Ping внешнего IP",v->{if(activeRun!=null)activeRun.request(CableRun.Probe.EXTERNAL);}));
                    probeButtons.add(button(box,"Проверить DNS",v->{if(activeRun!=null)activeRun.request(CableRun.Probe.DNS);}));
                    probeButtons.add(button(box,"Проверить HTTPS",v->{if(activeRun!=null)activeRun.request(CableRun.Probe.HTTPS);}));
                    for(Button probe:probeButtons)probe.setEnabled(false);
                }else{
                    repeatPing=button(box,"Повторить Ping шлюза",v->{
                        v.setEnabled(false);
                        if(activeRun!=null)activeRun.requestPing();
                    });
                    repeatPing.setEnabled(false);
                }
            }
            if(!activeRun.lastStage.isEmpty())displayStage(activeRun.lastStage);
            if(activeRun.mode==CableRun.Mode.IPTV){
                button(box,"Продолжить ожидание",v->{if(activeRun!=null)activeRun.iptvContinue=true;});
            }
            button(box,activeRun.mode==CableRun.Mode.CHECK || activeRun.mode==CableRun.Mode.RATE || activeRun.mode==CableRun.Mode.IPTV?"Отменить проверку":activeRun.mode==CableRun.Mode.ONLINE || activeRun.profile!=null || activeRun.mode==CableRun.Mode.CONNECT?"Отключиться":"Остановить",v->{
                LinkHub.note("Запрос отмены");
                if(activeRun!=null)activeRun.cancel();
                LinkHub.haltIo=true;
                LinkHub.stopRequested=true;
                v.setEnabled(false);
                displayStage(LinkHub.releasing?LinkHub.releaseText(System.nanoTime()):"Завершаем проверку и освобождаем адаптер…");
            });
        }
    }

    private void resultRow(LinearLayout box,String name,String value){
        LinearLayout row=new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        box.addView(row);
        TextView key=label(row,name,14);
        key.setTextColor(accent);
        key.setPadding(0,dp(5),dp(5),dp(5));
        key.setLayoutParams(new LinearLayout.LayoutParams(0,-2,0.38f));
        TextView text=label(row,value,15);
        text.setTextIsSelectable(true);
        text.setGravity(Gravity.END);
        text.setPadding(0,dp(5),0,dp(5));
        text.setLayoutParams(new LinearLayout.LayoutParams(0,-2,0.62f));
    }

    private void showResult(LinearLayout box, String key){
        int pane=engineerOpen?ResultBoard.ENGINEER:section;
        String info=board.visible(pane,key);
        if(info==null || info.endsWith("Сведения получены."))return;
        info=info.replaceFirst("^Конфигурация USB [0-9]+[.] ","").replace(" Режим 0 восстановлен.","");
        View line=new View(this);
        line.setBackgroundColor(dark?0xff304454:0xffdae4ee);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(1));
        lp.topMargin=dp(15);
        box.addView(line,lp);
        LinearLayout head=new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        box.addView(head,new LinearLayout.LayoutParams(-1,-2));
        TextView stamp=label(head,"",13);
        stamp.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        resultLabels.put(key,stamp);
        markResult(key);
        Button close=new Button(this);
        close.setAllCaps(false);
        close.setText("✕");
        close.setTextSize(18);
        close.setMinWidth(dp(48));
        close.setMinHeight(dp(48));
        close.setPadding(dp(8),dp(4),dp(8),dp(4));
        close.setTextColor(ink);
        close.setBackgroundColor(Color.TRANSPARENT);
        close.setContentDescription("Закрыть результат");
        close.setOnClickListener(v->{
            board.close(pane,key);
            scan();
        });
        head.addView(close,new LinearLayout.LayoutParams(dp(48),dp(48)));
        if(info.startsWith("Локальная сеть")){
            showLanResult(box,info);
            return;
        }
        if(info.contains("Оператор · ") || info.startsWith("DHCP · обнаружено") || info.startsWith("PPPoE · обнаружено")){
            showScanResult(box,info);
            return;
        }
        if(info.startsWith("Предложение DHCP")){
            showOffer(box,info);
            return;
        }
        for(String item:info.split("\n")){
            if(OperatorBadge.render(box,item,dark,false))continue;
            String[] pair=item.split(" ",2);
            if(pair.length==2 && java.util.Arrays.asList("IP","Маска","Шлюз","DNS","Сервер").contains(pair[0]))
                resultRow(box,pair[0],pair[1]);
            else if(item.startsWith("Срок аренды "))resultRow(box,"Аренда",item.substring("Срок аренды ".length()));
            else if(item.startsWith("CIDR "))resultRow(box,"CIDR",item.substring(5));
            else if(item.startsWith("Аренда "))resultRow(box,"Аренда",item.substring(7));
            else if(item.startsWith("MAC "))resultRow(box,"MAC",item.substring(4));
            else if(item.startsWith("Ответ DHCP "))resultRow(box,"Ответ DHCP",item.substring(11));
            else if(item.startsWith("Линк "))resultRow(box,"Линк",item.substring(5));
            else if(item.startsWith("ARP  •  "))resultRow(box,"ARP",item.substring("ARP  •  ".length()));
            else if(item.startsWith("Ping  •  ")){
                String value=item.substring("Ping  •  ".length()).replace("в среднем ","ср. ").replace(" мс"," мс");
                TextView ping=label(box,getString(R.string.ping_result,value),16);
                ping.setTypeface(Typeface.DEFAULT_BOLD);
                ping.setTextColor(accent);
                ping.setPadding(dp(10),dp(10),dp(10),dp(10));
                ping.setBackground(panel(dark?0xff203248:0xffeaf3ff,12));
                LinearLayout.LayoutParams lpPing=new LinearLayout.LayoutParams(-1,-2);
                lpPing.topMargin=dp(8);
                ping.setLayoutParams(lpPing);
            }
            else if(item.equals("DHCPRELEASE передан в USB."))label(box,"Запрос на возврат адреса отправлен через USB.",13);
            else label(box,item,15);
        }
    }

    private void showLanResult(LinearLayout box,String info){
        label(box,"Локальная сеть",22).setTypeface(Typeface.DEFAULT_BOLD);
        label(box,"Вероятно, абонентское устройство",15).setTextColor(accent);
        label(box,"Обнаружены признаки подключения через роутер, модем или другое локальное сетевое устройство. Определить оператора в данном тесте невозможно.",14);
        label(box,"Подключите кабель провайдера напрямую к адаптеру.",14);
        for(String item:info.split("\n")){
            String[] pair=item.split(" ",2);
            if(pair.length==2 && java.util.Arrays.asList("IP","Маска","Шлюз","DNS","Сервер","MAC").contains(pair[0]))
                resultRow(box,pair[0],pair[1]);
            else if(item.equals("Поиск PPPoE не выполнялся."))label(box,item,13);
        }
    }

    private void fillDev(){
        LinearLayout usbBox=card(devices,surface);
        label(usbBox,"USB-адаптеры",18).setTextColor(accent);
        action(usbBox,"Обновить список USB-адаптеров",true,v->{
            log("Список USB · устройств "+(usb==null?0:usb.getDeviceList().size())
                +" · "+SystemClock.elapsedRealtime()+" мс");
            scan();
        });
        LinearLayout linkBox=null,netBox=null,expBox=null;
        if(usb!=null){
            for(UsbDevice d:usb.getDeviceList().values()){
                if(Probe.family(d.getVendorId(),d.getProductId())==null)continue;
                boolean granted=usb.hasPermission(d);
                String key=d.getDeviceName();
                boolean rtl=granted && id(d).equals("0BDA:8153") && configs.getOrDefault(key,0)==2;
                boolean asix=granted && id(d).equals("0B95:1790") && "0200".equals(revs.get(key)) && configs.getOrDefault(key,0)==1;
                boolean asixClassic=granted && id(d).equals("0B95:1790") && "0100".equals(revs.get(key));
                boolean diagnostic=compat(d,revs.get(key))==CompatPolicy.Mode.DIAGNOSTIC;
                boolean direct=rtl||asix;
                if(linkBox==null){linkBox=card(devices,surface);label(linkBox,"Физический линк и PHY",18).setTextColor(accent);}
                label(linkBox,id(d)+" · "+Probe.family(d.getVendorId(),d.getProductId()),14);
                action(linkBox,"Сведения об адаптере",true,v->request(d));
                if(granted)action(linkBox,"Обновить линк",true,v->read(d,Task.INFO));
                if(!granted)continue;
                if(asix){
                    action(linkBox,"Состояние без захвата",true,v->read(d,Task.ASIX_STATE));
                    action(linkBox,"Захват без записи",true,v->asixDiag(d,Task.ASIX_CLAIM));
                    action(linkBox,"Восстановление PHY",true,v->asixDiag(d,Task.ASIX_RECOVER));
                    action(linkBox,"Кадры после восстановления",true,v->asixDiag(d,Task.ASIX_FRAMES));
                }
                action(linkBox,"Проверить каналы данных",true,v->confirmChannels(d));
                if(netBox==null){netBox=card(devices,surface);label(netBox,"Сетевые испытания",18).setTextColor(accent);}
                action(netBox,"Проверить линию с арендой",direct && !diagnostic,v->lineDialog(d));
                action(netBox,"Проверить PPPoE",direct,v->pppoeTest(d,""));
                if(asix && !diagnostic){
                    action(netBox,"Проверка DHCP без VPN",true,v->read(d,Task.LAN_CHECK));
                    action(netBox,"Испытание USB без VPN",true,v->read(d,Task.USB_RATE));
                }
                if(asix)action(netBox,"Наблюдение USB 5 минут",true,v->watchUsb(d));
                if(rtl)action(netBox,"Испытание USB без VPN",true,v->read(d,Task.USB_RATE));
                action(netBox,"Проверить обмен с ПК",rtl,v -> dialog()
                    .setTitle("Проверить переключение USB?")
                    .setMessage("Только в своей тестовой сети. Запустите NETSCAN_RX.bat на ПК. После приёма кода NetScan отправит один ответ с кодом телефона в локальную сеть. Сверьте его на ПК. Связь может прерваться, при сбое переподключите адаптер.")
                    .setNeutralButton("Только режим",(dialog,n)->read(d,Task.MODE))
                    .setNegativeButton("Отмена",null)
                    .setPositiveButton("Проверить",(dialog,n)->read(d,Task.PC)).show());
                if(asix || asixClassic){
                    if(expBox==null){expBox=card(devices,surface);label(expBox,"Экспериментальные режимы",18).setTextColor(accent);}
                    if(asix)action(expBox,rxChoice.label(),true,v->{rxChoice.tap();scan();});
                    if(asixClassic){
                        action(expBox,experimental?"Экспериментальный захват включён":"Экспериментальный захват USB",true,v->{experimental=!experimental;scan();});
                        if(experimental)action(expBox,"Испытание USB без VPN",true,v->read(d,Task.USB_RATE));
                        action(expBox,LinkHub.forceAutonomous?"Принудительный автономный режим включён":"Принудительный автономный режим",true,v->toggleForce());
                    }
                }
                showResult(linkBox,key);
            }
        }
        LinearLayout journalBox=card(devices,surface);
        label(journalBox,"Журнал и технические данные",18).setTextColor(accent);
        action(journalBox,"Сохранить журнал",true,v->exportJournal(false));
        action(journalBox,"Копировать последнее испытание",true,v->copyLastTrial());
        action(devices,"Назад к настройкам",true,v->closeEngineer());
        action(devices,"Выключить инженерное меню",true,v->disableEngineer());
        if(busy || pending!=null)showProgress();
    }

    private void tapEngineer(){
        if(engineerOn)return;
        String message=engineerGate.tap(SystemClock.elapsedRealtime());
        if(message.isEmpty())return;
        Toast.makeText(this,message,Toast.LENGTH_SHORT).show();
        if(EngineerGate.enabledAfterTap(message)){
            engineerOn=true;
            getSharedPreferences(EngineerGate.PREFS,0).edit().putBoolean(EngineerGate.KEY,true).apply();
            select(3);
        }
    }

    private void openEngineer(){
        if(!engineerOn)return;
        engineerOpen=true;
        select(3);
    }

    private void closeEngineer(){
        engineerOpen=false;
        select(3);
    }

    private void toggleForce(){
        if(LinkHub.forceAutonomous){
            LinkHub.forceAutonomous=false;
            scan();
            return;
        }
        dialog().setTitle("Принудительный автономный режим")
            .setMessage("Этот режим только для сравнения. Штатный Ethernet будет временно отключён, когда вы начнёте подключение. Сам режим подключение не запускает. После перезапуска приложения он выключится.")
            .setNegativeButton("Отмена",null)
            .setPositiveButton("Включить",(d,i)->{LinkHub.forceAutonomous=true;scan();}).show();
    }
    private void disableEngineer(){
        engineerOpen=false;
        engineerOn=false;
        engineerGate.reset();
        LinkHub.forceAutonomous=false;
        getSharedPreferences(EngineerGate.PREFS,0).edit().putBoolean(EngineerGate.KEY,false).apply();
        select(3);
    }

    @Override public void onBackPressed(){
        if(engineerOpen){closeEngineer();return;}
        if(iptvFull){leaveFull();return;}
        if(iptvDiag){iptvDiag=false;scan();return;}
        if(iptvScanOpen){stopIptvScan();iptvScanOpen=false;scan();return;}
        if(iptvOpen){stopIptvUi();iptvOpen=false;select(2);return;}
        if(speedPicking){exitSpeedPicker(false);return;}
        if(speedOpen){speedOpen=false;select(2);return;}
        super.onBackPressed();
    }

    private void showOffer(LinearLayout box,String info){
        label(box,"Ответ DHCP",18);
        label(box,"Аренда не запрашивалась",13).setTextColor(accent);
        java.util.List<String> extra=new java.util.ArrayList<>();
        for(String item:info.split("\n")){
            if(item.equals("Предложение DHCP") || item.equals("Аренда не запрошена."))continue;
            String[] pair=item.split(" ",2);
            if(pair.length==2 && java.util.Arrays.asList("IP","Маска","CIDR","Шлюз","DNS","Сервер","Аренда","MAC","Линк").contains(pair[0]))
                resultRow(box,pair[0],pair[1]);
            else if(item.startsWith("Ответ DHCP "))resultRow(box,"Ответ DHCP",item.substring(11));
            else extra.add(item);
        }
        if(!extra.isEmpty()){
            Button toggle=button(box,"Дополнительные параметры  ▾",null);
            toggle.setBackgroundColor(Color.TRANSPARENT);
            LinearLayout more=new LinearLayout(this);
            more.setOrientation(LinearLayout.VERTICAL);
            more.setVisibility(View.GONE);
            box.addView(more);
            for(String line:extra)label(more,line,13);
            toggle.setOnClickListener(v->{
                boolean open=more.getVisibility()!=View.VISIBLE;
                more.setVisibility(open?View.VISIBLE:View.GONE);
                toggle.setText(open?"Скрыть параметры  ▴":"Дополнительные параметры  ▾");
            });
        }
        button(box,"Копировать результат",v->{
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("NetScan DHCP",info));
            Toast.makeText(this,"Скопировано",Toast.LENGTH_SHORT).show();
        });
    }

    private void showScanResult(LinearLayout box,String info){
        String title=null,confidence=null,reason=null,link=null;
        java.util.List<String> dhcp=new java.util.ArrayList<>(),ppp=new java.util.ArrayList<>();
        java.util.List<String> details=new java.util.ArrayList<>();
        int dhcpCount=0,pppCount=0;
        for(String item:info.split("\n")){
            if(item.startsWith("Оператор · "))title=item.substring("Оператор · ".length());
            else if(item.startsWith("Уверенность · "))confidence=item.substring("Уверенность · ".length());
            else if(item.startsWith("Признаки · "))reason=item.substring("Признаки · ".length());
            else if(item.startsWith("Физическое подключение · "))link=item.substring("Физическое подключение · ".length());
            else if(item.startsWith("DHCP · обнаружено предложений ")){
                try{dhcpCount=Integer.parseInt(item.substring("DHCP · обнаружено предложений ".length()).trim());}
                catch(NumberFormatException ignored){}
            }else if(item.startsWith("DHCP-предложение · ")){
                String[] parts=item.split(" · ");
                dhcp.add(parts.length>1?parts[1]:item);
                details.add(item);
            }else if(item.startsWith("PPPoE · обнаружено концентраторов ")){
                try{pppCount=Integer.parseInt(item.substring("PPPoE · обнаружено концентраторов ".length()).trim());}
                catch(NumberFormatException ignored){}
            }else if(item.startsWith("PPPoE-концентратор · ")){
                String[] parts=item.split(" · ");
                ppp.add(parts.length>1?parts[1]:item);
                details.add(item);
            }else if(item.startsWith("Концентратор отсутствует") || item.startsWith("Возможно, ")
                    || item.startsWith("Нет совпадения") || item.startsWith("Несколько совпадений")
                    || item.startsWith("Кадров ") || item.startsWith("Ретранслятор ")
                    || item.startsWith("Сервис · ") || item.startsWith("Окно проверки")
                    || item.startsWith("Узел · "))
                details.add(item);
            else if(!item.equals("Аренда не запрошена.") && !item.equals("Сеанс не открывался.")
                    && !item.equals("Аренда не запрашивалась. Сеанс PPPoE не открывался.")
                    && !item.startsWith("Подходящего предложения") && !item.startsWith("За время проверки")
                    && !item.startsWith("DHCP · нет") && !item.startsWith("PPPoE · нет"))
                details.add(item);
        }
        if(title!=null){
            if(!OperatorBadge.renderIdentified(box,title,confidence,dark)){
                TextView name=label(box,title,20);
                name.setTypeface(Typeface.DEFAULT_BOLD);
                if(confidence!=null)label(box,confidence.substring(0,1).toUpperCase()+confidence.substring(1)+" уверенность",14).setTextColor(accent);
            }
            if(reason!=null)details.add(0,reason);
        }
        if(dhcpCount>0 || info.contains("DHCP ·")){
            resultRow(box,"DHCP",dhcpCount>0?"Предложений · "+dhcpCount:"Нет ответа");
            if(!dhcp.isEmpty())label(box,android.text.TextUtils.join("\n",dhcp),14).setTextIsSelectable(true);
        }
        if(pppCount>0 || info.contains("PPPoE ·")){
            resultRow(box,"PPPoE",pppCount>0?"Концентраторов · "+pppCount:"Нет ответа");
            if(!ppp.isEmpty())label(box,android.text.TextUtils.join("\n",ppp),14).setTextIsSelectable(true);
        }
        if(link!=null)resultRow(box,"Линк",link);
        if(!details.isEmpty()){
            Button toggle=button(box,"Подробности  ▾",null);
            toggle.setBackgroundColor(Color.TRANSPARENT);
            LinearLayout extra=new LinearLayout(this);
            extra.setOrientation(LinearLayout.VERTICAL);
            extra.setVisibility(View.GONE);
            box.addView(extra);
            for(String line:details)label(extra,line,13);
            toggle.setOnClickListener(v->{
                boolean open=extra.getVisibility()!=View.VISIBLE;
                extra.setVisibility(open?View.VISIBLE:View.GONE);
                toggle.setText(open?"Скрыть подробности  ▴":"Подробности  ▾");
            });
        }
    }

    private void fillChecks(){
        book();
        if(iptvOpen){
            fillIptv();
            return;
        }
        if(speedOpen){
            fillSpeed();
            return;
        }
        LinearLayout box=card(devices,surface);
        action(box,"IPTV и мультикаст",true,v->{iptvOpen=true;select(2);});
        if(speedAllowed())action(box,"Скорость интернета",true,v->{speedOpen=true;select(2);});
    }
    private boolean speedAllowed(){
        if(usb==null)return true;
        for(UsbDevice d:usb.getDeviceList().values())
            if(!CompatPolicy.speedtestAllowed(compat(d,revs.get(d.getDeviceName()))))return false;
        return true;
    }
    private TextView speedLabel(LinearLayout box,String text,int size,int tint){
        TextView view=label(box,text,size);
        view.setPadding(0,dp(2),0,dp(2));view.setTextColor(tint);
        return view;
    }
    private TextView speedMetric(LinearLayout row,String title,int tint){
        LinearLayout cell=new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);cell.setGravity(Gravity.CENTER_HORIZONTAL);
        row.addView(cell,new LinearLayout.LayoutParams(0,-2,1));
        TextView caption=speedLabel(cell,title,14,tint);
        caption.setTypeface(Typeface.DEFAULT_BOLD);caption.setGravity(Gravity.CENTER);
        TextView value=speedLabel(cell,"—",21,ink);
        value.setGravity(Gravity.CENTER);
        speedLabel(cell,"Мбит/с",12,dark?0xffb0bfd0:0xff506277).setGravity(Gravity.CENTER);
        return value;
    }
    private void fillSpeed(){
        devices.removeCallbacks(speedTick);
        speedChart=null;speedStart=null;
        if(speedServers.isEmpty())speedServers=SpeedStore.load(this);
        if(speedPicking){fillSpeedPicker();return;}
        LinearLayout top=new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        devices.addView(top);
        control(top,Shape.BACK,"Назад",v->{speedOpen=false;select(2);});
        label(top,"Скорость интернета",20).setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        LinkState state=LinkHub.snapshot();
        CableRun run=LinkHub.run;
        int muted=dark?0xffb0bfd0:0xff506277;
        int good=dark?0xff73dfc2:0xff08745e;
        int track=dark?0xff304760:0xffdce7f3;
        LinearLayout info=card(devices,surface);
        if(!NetLink.ready(run,state)){
            boolean waiting=state.phase==LinkState.Phase.WAIT_LINK || state.phase==LinkState.Phase.RECOVERING;
            speedLabel(info,waiting?"Ожидание линии":"Нет активного подключения",17,ink).setTypeface(Typeface.DEFAULT_BOLD);
            speedLabel(info,waiting?"Проверьте кабель и дождитесь восстановления связи.":"Подключите USB-адаптер и выберите подключение в разделе «Сеть».",14,muted);
            primary(info,"Перейти в «Сеть»",v->select(1));
            return;
        }
        if(run.speed!=null && !run.speed.done)speedJob=run.speed;
        else if(speedJob!=run.speed)speedJob=null;
        String profile=state.kind==LinkState.Kind.DHCP || state.profile.isEmpty()?"":" · "+state.profile;
        speedLabel(info,"✓  "+NetLink.kind(state)+profile,16,good).setTypeface(Typeface.DEFAULT_BOLD);
        String adapter="USB Ethernet";
        if(usb!=null && LinkHub.pendingDevice!=null){
            UsbDevice d=usb.getDeviceList().get(LinkHub.pendingDevice);
            String model=d==null?null:Probe.family(d.getVendorId(),d.getProductId());
            if(model!=null)adapter=model;
        }
        speedLabel(info,run.ipv4+" · "+adapter,14,ink);
        speedLabel(info,(state.link.isEmpty()?"":state.link+" · ")+"Замер без VPN",13,muted);
        LinearLayout box=card(devices,surface);
        speedChart=new SpeedChart(this,ink,dark?0xff70baff:accent,good,muted,track);
        box.addView(speedChart,new LinearLayout.LayoutParams(-1,dp(180)));
        speedStage=speedLabel(box,"",14,accent);
        speedStage.setGravity(Gravity.CENTER);
        speedStage.setMinLines(2);
        speedStage.setTypeface(Typeface.DEFAULT_BOLD);
        speedStage.setPadding(0,dp(5),0,dp(6));
        LinearLayout metrics=new LinearLayout(this);
        metrics.setGravity(Gravity.CENTER_VERTICAL);
        box.addView(metrics,new LinearLayout.LayoutParams(-1,-2));
        speedDown=speedMetric(metrics,"↓  Загрузка",accent);
        View divider=new View(this);divider.setBackgroundColor(track);
        metrics.addView(divider,new LinearLayout.LayoutParams(dp(1),dp(48)));
        speedUp=speedMetric(metrics,"↑  Отдача",good);
        speedDelay=speedLabel(box,"",14,muted);speedDelay.setGravity(Gravity.CENTER);
        speedDelay.setPadding(0,dp(6),0,0);
        speedStart=primary(devices,"Начать проверку",v->toggleSpeed());
        speedChoice=card(devices,surface);
        speedChoice.setOrientation(LinearLayout.HORIZONTAL);speedChoice.setGravity(Gravity.CENTER_VERTICAL);
        ImageView mark=new ImageView(this);mark.setImageDrawable(glyph(Shape.SERVER,accent,22));
        speedChoice.addView(mark,new LinearLayout.LayoutParams(dp(24),dp(24)));
        LinearLayout description=new LinearLayout(this);description.setOrientation(LinearLayout.VERTICAL);
        description.setPadding(dp(12),0,dp(8),0);
        speedChoice.addView(description,new LinearLayout.LayoutParams(0,-2,1));
        speedServerTitle=speedLabel(description,"Сервер измерения",15,ink);
        speedServerTitle.setTypeface(Typeface.DEFAULT_BOLD);
        speedServer=speedLabel(description,"",14,muted);
        speedServer.setSingleLine(true);
        speedServer.setEllipsize(android.text.TextUtils.TruncateAt.END);
        speedArrow=new ImageView(this);speedArrow.setImageDrawable(icon(5,accent,16));
        speedChoice.addView(speedArrow,new LinearLayout.LayoutParams(dp(16),dp(16)));
        speedChoice.setOnClickListener(v->chooseSpeedServer());
        speedChoice.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x22478cf0),panel(surface,16),null));
        refreshSpeedLive();
    }
    private String serverLine(){
        if(speedJob!=null && !speedJob.server.isEmpty())
            return (speedJob.auto?"Авто · ":"")+speedJob.server;
        if(speedAuto)return "Автоматический выбор";
        if(!speedManualHost.isEmpty())return speedManualHost+":"+speedPort;
        for(IperfCatalog.Server s:speedServers)if(s.host.equals(speedHost) && s.firstPort()==speedPort)return s.title();
        return speedHost+":"+speedPort;
    }
    private void toggleSpeed(){
        if(speedJob!=null && !speedJob.done){speedJob.stop=true;refreshSpeedLive();return;}
        CableRun run=LinkHub.run;
        if(!NetLink.ready(run,LinkHub.snapshot())){
            Toast.makeText(this,"Сначала откройте подключение в разделе «Сеть».",Toast.LENGTH_LONG).show();
            return;
        }
        if(speedServers.isEmpty())speedServers=SpeedStore.load(this);
        java.util.List<IperfCatalog.Server> order=IperfCatalog.autoOrder(speedServers);
        SpeedJob job=new SpeedJob();
        job.auto=speedAuto;
        if(speedAuto){
            if(order.isEmpty()){Toast.makeText(this,"Список серверов пуст.",Toast.LENGTH_LONG).show();return;}
            IperfCatalog.Server server=order.get(0);
            job.server=server.title();job.host=server.host;job.port=server.firstPort();
        }else if(!speedManualHost.isEmpty()){
            job.manual=true;job.host=speedManualHost;job.port=speedPort;job.server=speedManualHost+":"+speedPort;
        }else{
            job.host=speedHost;job.port=speedPort;job.server=speedHost+":"+speedPort;
            for(IperfCatalog.Server s:order)if(s.host.equals(speedHost) && s.firstPort()==speedPort)job.server=s.title();
        }
        if(run.speed!=null && !run.speed.done){speedJob=run.speed;refreshSpeedLive();return;}
        run.speedCatalog=order;
        speedJob=job;
        run.speed=job;
        if(run!=LinkHub.run || !NetLink.ready(run,LinkHub.snapshot())){
            job.stop=true;scan();return;
        }
        LinkHub.note("Speedtest · старт · "+NetLink.kind(LinkHub.snapshot())+" · "+job.server+" · подключение не закрывается");
        refreshSpeedLive();
    }
    private void chooseSpeedServer(){
        if(speedJob!=null && !speedJob.done)return;
        speedPicking=true;
        select(2);
    }
    private void closeSpeedPicker(){
        speedPicking=false;
        android.view.inputmethod.InputMethodManager keyboard=getSystemService(android.view.inputmethod.InputMethodManager.class);
        if(keyboard!=null)keyboard.hideSoftInputFromWindow(devices.getWindowToken(),0);
        speedQuery=null;speedRows=null;speedFilter=null;
    }
    private void exitSpeedPicker(boolean changed){
        if(changed)speedJob=null;
        closeSpeedPicker();
        select(2);
    }
    private void fillSpeedPicker(){
        LinearLayout top=new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        devices.addView(top);
        control(top,Shape.BACK,"Назад",v->exitSpeedPicker(false));
        label(top,"Сервер измерения",19).setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        control(top,Shape.UPDATE,"Обновить список",v->refreshSpeedCatalog());
        serverRow(devices,"Автоматически","Подобрать доступный сервер",speedAuto,v->{
            speedAuto=true;speedManualHost="";exitSpeedPicker(true);
        });
        boolean custom=!speedAuto && !speedManualHost.isEmpty();
        serverRow(devices,"Свой адрес",custom?speedManualHost+":"+speedPort:"Указать сервер и порт",custom,v->askSpeedHost());
        EditText query=speedQuery=new EditText(this);
        query.setHint("Город, оператор или адрес");
        query.setContentDescription("Поиск по списку серверов");
        query.setSingleLine(true);query.setTextSize(15);query.setTextColor(ink);
        query.setHintTextColor(dark?0xffb0bfd0:0xff506277);
        query.setPadding(dp(14),dp(12),dp(14),dp(12));
        query.setBackground(panel(dark?0xff203248:0xffe3edf8,14));
        query.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        LinearLayout.LayoutParams input=new LinearLayout.LayoutParams(-1,-2);
        input.topMargin=dp(16);devices.addView(query,input);
        speedRows=new LinearLayout(this);speedRows.setOrientation(LinearLayout.VERTICAL);
        devices.addView(speedRows,new LinearLayout.LayoutParams(-1,-2));
        showSpeedServers();
    }
    private void serverRow(LinearLayout parent,String title,String detail,boolean selected,View.OnClickListener click){
        int bg=selected?(dark?0xff193b59:0xffddecff):surface;
        LinearLayout row=card(parent,bg);
        row.setOrientation(LinearLayout.HORIZONTAL);row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14),dp(9),dp(12),dp(9));
        row.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x22478cf0),panel(bg,14),null));
        LinearLayout text=new LinearLayout(this);text.setOrientation(LinearLayout.VERTICAL);
        row.addView(text,new LinearLayout.LayoutParams(0,-2,1));
        speedLabel(text,title,16,selected?accent:ink).setTypeface(Typeface.DEFAULT_BOLD);
        speedLabel(text,detail,13,dark?0xffb0bfd0:0xff506277);
        if(selected){
            TextView mark=speedLabel(row,"✓",19,accent);
            mark.setPadding(dp(8),0,0,0);mark.setContentDescription("Выбрано");
        }
        row.setSelected(selected);row.setFocusable(true);row.setOnClickListener(click);
    }
    private void showSpeedServers(){
        if(speedFilter!=null)speedQuery.removeTextChangedListener(speedFilter);
        speedRows.removeAllViews();
        java.util.List<IperfCatalog.Server> list=new java.util.ArrayList<>(speedServers);
        java.text.Collator order=java.text.Collator.getInstance(new java.util.Locale("ru"));
        list.sort((a,b)->{
            int city=order.compare(a.cityName(),b.cityName());
            return city!=0?city:order.compare(a.brand(),b.brand());
        });
        // Keep the selected endpoint visible even after a catalog update.
        if(!speedAuto && speedManualHost.isEmpty()){
            int chosen=-1;
            for(int i=0;i<list.size();i++){
                IperfCatalog.Server item=list.get(i);
                if(item.host.equals(speedHost) && item.firstPort()==speedPort){chosen=i;break;}
            }
            if(chosen>=0)list.add(0,list.remove(chosen));
            else list.add(0,new IperfCatalog.Server("Выбранный сервер","—",speedHost,new int[]{speedPort}));
        }
        for(IperfCatalog.Server server:list){
            boolean selected=!speedAuto && speedManualHost.isEmpty() && server==list.get(0);
            String title=server.city.equals("—")?server.brand():server.cityName()+" · "+server.brand();
            serverRow(speedRows,title,server.endpoint(),selected,v->{
                speedAuto=false;speedManualHost="";speedHost=server.host;speedPort=server.firstPort();
                exitSpeedPicker(true);
            });
        }
        TextView empty=label(speedRows,"По вашему запросу серверов нет",15);
        empty.setGravity(Gravity.CENTER);
        LinearLayout rows=speedRows;
        speedFilter=new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void afterTextChanged(android.text.Editable s){}
            public void onTextChanged(CharSequence s,int start,int before,int count){
                String query=s.toString();
                int shown=0;
                for(int i=0;i<list.size();i++){
                    boolean match=list.get(i).matches(query);
                    rows.getChildAt(i).setVisibility(match?View.VISIBLE:View.GONE);
                    if(match)shown++;
                }
                empty.setVisibility(shown==0?View.VISIBLE:View.GONE);
            }
        };
        speedQuery.addTextChangedListener(speedFilter);
        speedFilter.onTextChanged(speedQuery.getText(),0,0,0);
    }
    private void askSpeedHost(){
        LinearLayout form=new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(8),dp(8),dp(8),dp(8));
        EditText host=new EditText(this);host.setHint("Адрес сервера");host.setText(speedManualHost);
        EditText port=new EditText(this);port.setHint("Порт");port.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        port.setText(String.valueOf(speedPort<=0?5201:speedPort));
        label(form,"Адрес сервера",14);form.addView(host);label(form,"Порт",14);form.addView(port);
        host.setSingleLine(true);port.setSingleLine(true);
        AlertDialog editor=dialog().setTitle("Свой сервер").setView(form)
            .setPositiveButton("Сохранить",null).setNegativeButton("Отмена",null).show();
        editor.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v->{
            String name=host.getText().toString().trim();
            int value=0;
            try{value=Integer.parseInt(port.getText().toString().trim());}catch(NumberFormatException ignored){}
            if(!IperfCatalog.hostOk(name)){host.setError("Проверьте адрес сервера");return;}
            if(value<1 || value>65535){port.setError("Укажите порт от 1 до 65535");return;}
            speedAuto=false;speedManualHost=name;speedHost=name;speedPort=value;
            editor.dismiss();exitSpeedPicker(true);
        });
    }
    private void refreshSpeedCatalog(){
        if(speedRefreshing)return;
        speedRefreshing=true;
        Toast.makeText(this,"Обновляю список серверов. Это не измерение скорости.",Toast.LENGTH_SHORT).show();
        IO.execute(()->{
            String text=SpeedStore.refresh(this);
            runOnUiThread(()->{
                speedRefreshing=false;
                if(isDestroyed() || isFinishing())return;
                speedServers=SpeedStore.load(this);
                Toast.makeText(this,text,Toast.LENGTH_LONG).show();
                log(text+" · каталог не идёт через измерение USB");
                if(speedPicking && speedRows!=null)showSpeedServers();
            });
        });
    }
    private final Runnable speedTick=this::refreshSpeedLive;
    private static void speedText(TextView view,String text){
        if(!text.contentEquals(view.getText()))view.setText(text);
    }
    private void refreshSpeedLive(){
        if(!speedOpen || speedChart==null || speedStart==null || isDestroyed())return;
        devices.removeCallbacks(speedTick);
        SpeedJob job=speedJob;
        boolean active=job!=null && !job.done;
        boolean stopping=active && job.stop;
        boolean error=job!=null && job.done && !job.reason.isEmpty() && !"Остановлено".equals(job.reason);
        speedChart.update(job==null?new SpeedJob.Point[0]:job.chart());
        speedText(speedDown,job==null?"—":SpeedJob.number(job.downMbps));
        speedText(speedUp,job==null?"—":SpeedJob.number(job.upMbps));
        speedText(speedDelay,"Задержка TCP  ·  "+(job==null || job.rttMs<=0?"—":job.rttMs+" мс"));
        speedText(speedStage,job==null?"Готово к проверке":stopping?"Останавливаем…":
            job.done && job.reason.isEmpty()?"Проверка завершена":job.stage);
        speedStage.setTextColor(error?(dark?0xffffba85:0xffa43a11):
            active && job.downBytes>0?(dark?0xff73dfc2:0xff08745e):accent);
        speedText(speedServerTitle,error && job.reason.startsWith("Сервер занят")?
            "Выбрать другой сервер":"Сервер измерения");
        speedText(speedServer,serverLine());
        speedChoice.setEnabled(!active);
        speedArrow.setVisibility(active?View.INVISIBLE:View.VISIBLE);
        speedStart.setEnabled(!stopping);
        speedText(speedStart,active?"Остановить":job==null?"Начать проверку":"Повторить проверку");
        if(active && !isFinishing() && hasWindowFocus())devices.postDelayed(speedTick,200);
    }
    private void fillIptv(){
        if(iptvFull){if(cinema!=null)viewport.removeView(cinema);cinema=new FrameLayout(this);
            viewport.addView(cinema,new FrameLayout.LayoutParams(-1,-1));
            playerControls(cinema,true);ensurePlayer();return;}
        if(iptvDiag){fillIptvDiag();return;}
        if(iptvScanOpen){fillIptvScan();return;}
        LinearLayout top=new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        devices.addView(top);
        control(top,Shape.BACK,"Назад",v->{stopIptvUi();iptvOpen=false;select(2);});
        TextView name=label(top,"IPTV",20);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        control(top,Shape.SETTINGS,"Настройки IPTV",v->iptvSettings());
        FrameLayout stage=new FrameLayout(this);
        devices.addView(stage,new LinearLayout.LayoutParams(-1,dp(190)));
        stage.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int h=(r-l)*9/16;
            if(h>0 && v.getLayoutParams().height!=h){
                ViewGroup.LayoutParams lp=v.getLayoutParams();lp.height=h;v.setLayoutParams(lp);
            }
        });
        playerControls(stage,false);
        if(iptvChannel!=null)label(devices,iptvChannel.name,18).setTypeface(Typeface.DEFAULT_BOLD);
        else label(devices,"Канал не выбран",16);
        LinearLayout mini=card(devices,dark?0xff193b59:0xffddecff);
        mini.setPadding(dp(12),dp(7),dp(12),dp(7));
        LinearLayout first=new LinearLayout(this),second=new LinearLayout(this);
        first.setBaselineAligned(false);second.setBaselineAligned(false);
        mini.addView(first,new LinearLayout.LayoutParams(-1,-2));
        mini.addView(second,new LinearLayout.LayoutParams(-1,-2));
        iptvStateView=miniCell(first,16,6,Gravity.START);
        iptvStateView.setTypeface(Typeface.DEFAULT_BOLD);
        miniErrors=miniCell(first,13,4,Gravity.END);
        iptvPlayView=miniCell(second,13,43,Gravity.START);
        miniRate=miniCell(second,13,33,Gravity.CENTER);
        miniResolution=miniCell(second,13,24,Gravity.END);
        updateMini();
        button(devices,"Подробная диагностика",v->{iptvDiag=true;scan();});
        if(iptvLiveNow() && liveWait())
            button(devices,"Продолжить ожидание",v->{if(LinkHub.run!=null)LinkHub.run.iptvContinue=true;if(activeRun!=null)activeRun.iptvContinue=true;});
        LinearLayout head=new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        devices.addView(head);
        TextView title=label(head,"Каналы",18);
        title.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        control(head,Shape.MORE,"Импорт и экспорт M3U",v->iptvMenu());
        control(head,Shape.ADD,"Добавить канал",v->editChannel(null));
        if(iptvBook.channels.isEmpty())label(devices,"Каналов пока нет. Нажмите +, чтобы добавить.",14);
        for(IptvChannel channel:iptvBook.channels){
            boolean selected=iptvChannel!=null && iptvChannel.key().equals(channel.key());
            LinearLayout row=new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
            lp.topMargin=dp(6);
            devices.addView(row,lp);
            row.setBackground(panel(selected?(dark?0xff193b59:0xffddecff):surface,12));
            LinearLayout entry=new LinearLayout(this);
            entry.setOrientation(LinearLayout.VERTICAL);
            entry.setPadding(dp(14),dp(10),0,dp(10));
            row.addView(entry,new LinearLayout.LayoutParams(0,-2,1));
            TextView channelTitle=label(entry,channel.name,16);
            channelTitle.setPadding(0,0,0,0);
            channelTitle.setTypeface(Typeface.DEFAULT_BOLD);
            if(selected){
                channelTitle.setTextColor(accent);
                channelTitle.setCompoundDrawablePadding(dp(6));
                channelTitle.setCompoundDrawables(glyph(Shape.TV,accent,16),null,null,null);
            }
            TextView address=label(entry,(channel.kind==IptvChannel.Kind.RTP?"rtp://@":"udp://@")
                +channel.group+":"+channel.port,13);
            address.setTextColor(dark?0xffafc3d9:0xff4a6078);
            address.setPadding(0,dp(2),0,0);
            entry.setSelected(selected);
            entry.setOnClickListener(v->pickChannel(channel));
            entry.setOnLongClickListener(v->{channelMenu(channel);return true;});
            control(row,Shape.MORE,"Меню канала "+channel.name,v->channelMenu(channel));
        }
        ensurePlayer();
    }
    private LinearLayout overlayBar(){
        LinearLayout overlay=new LinearLayout(this);
        overlay.setOrientation(LinearLayout.HORIZONTAL);
        overlay.setGravity(Gravity.CENTER);
        overlay.setBackgroundColor(0x66000000);
        overlay.setPadding(dp(6),dp(4),dp(6),dp(4));
        return overlay;
    }
    private FrameLayout viewport,cinema;
    private void playerControls(FrameLayout stage,boolean full){
        stage.setBackgroundColor(Color.BLACK);
        attachPlayer(stage,full);
        stage.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(iptvPlayer!=null && (r-l!=or-ol || b-t!=ob-ot))iptvPlayer.fit();
        });
        LinearLayout bar=overlayBar();
        stage.addView(bar,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        compact(bar,Shape.PREVIOUS,v->stepChannel(-1));
        compact(bar,iptvLiveNow()?Shape.STOP:Shape.PLAY,v->{if(iptvLiveNow()){stopIptvUi();scan();}else startIptv();});
        compact(bar,Shape.NEXT,v->stepChannel(1));
        compact(bar,livePlay()!=null && livePlay().muted?Shape.MUTED:Shape.SOUND,v->toggleMute());
        compact(bar,full?Shape.SHRINK:Shape.EXPAND,v->{if(full)leaveFull();else enterFull();});
        String[] labels={"Предыдущий канал",iptvLiveNow()?"Стоп":"Смотреть","Следующий канал",
            livePlay()!=null && livePlay().muted?"Включить звук":"Выключить звук",full?"Свернуть":"Во весь экран"};
        for(int i=0;i<5;i++)bar.getChildAt(i).setContentDescription(labels[i]);
        Runnable hide=()->{if(iptvLiveNow() && !bar.hasFocus())bar.setVisibility(View.INVISIBLE);};
        if(iptvLiveNow())bar.postDelayed(hide,3200);
        GestureDetector gestures=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onSingleTapConfirmed(MotionEvent e){
                bar.removeCallbacks(hide);
                bar.setVisibility(bar.getVisibility()==View.VISIBLE && iptvLiveNow()?View.INVISIBLE:View.VISIBLE);
                if(bar.getVisibility()==View.VISIBLE)bar.postDelayed(hide,3200);
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e){
                if(stage.isAttachedToWindow()){if(full)leaveFull();else enterFull();}
                return true;
            }
        });
        stage.setOnTouchListener((v,e)->gestures.onTouchEvent(e));
    }
    private WindowInsets windowInsets;
    private int savedBarsBehavior;
    private boolean controllerUsed;
    private void applyWindowSpacing(){
        WindowInsets i=windowInsets;
        if(iptvFull || i==null)return;
        int left,top,right,bottom,sl=0,st=0,sr=0,sb=0;
        if(Build.VERSION.SDK_INT>=30){
            android.graphics.Insets bars=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.ime());
            left=bars.left;top=bars.top;right=bars.right;bottom=bars.bottom;
            android.graphics.Insets safe=i.getInsets(WindowInsets.Type.displayCutout());
            sl=safe.left;st=safe.top;sr=safe.right;sb=safe.bottom;
        }else{
            left=i.getSystemWindowInsetLeft();top=i.getSystemWindowInsetTop();
            right=i.getSystemWindowInsetRight();bottom=i.getSystemWindowInsetBottom();
            if(Build.VERSION.SDK_INT>=28 && i.getDisplayCutout()!=null){
                DisplayCutout cut=i.getDisplayCutout();
                sl=cut.getSafeInsetLeft();st=cut.getSafeInsetTop();
                sr=cut.getSafeInsetRight();sb=cut.getSafeInsetBottom();
            }
        }
        boolean phone=getResources().getConfiguration().smallestScreenWidthDp<600 && !isInMultiWindowMode();
        int[] pad=WindowSpacing.resolve(viewport.getWidth(),viewport.getHeight(),phone,
                left,top,right,bottom,sl,st,sr,sb);
        shell.setPadding(pad[0],pad[1],pad[2],pad[3]);
    }
    private void refreshWindowSpacing(){
        if(viewport==null)return;
        viewport.postOnAnimation(()->{
            if(iptvFull || !viewport.isAttachedToWindow())return;
            viewport.requestApplyInsets();
            applyWindowSpacing();
        });
    }
    private void enterFull(){
        if(iptvFull)return;
        savedOrientation=getRequestedOrientation();
        savedUi=getWindow().getDecorView().getSystemUiVisibility();
        iptvFull=true;
        shell.setVisibility(View.GONE);
        controllerUsed=Build.VERSION.SDK_INT>=30 && getWindow().getInsetsController()!=null;
        if(Build.VERSION.SDK_INT>=30 && controllerUsed){
            WindowInsetsController controller=getWindow().getInsetsController();
            savedBarsBehavior=controller.getSystemBarsBehavior();
            controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            controller.hide(WindowInsets.Type.systemBars());
        }else{
            getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_FULLSCREEN
                |View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                |View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        scan();
    }
    private void leaveFull(){
        if(!iptvFull)return;
        iptvFull=false;
        if(cinema!=null){viewport.removeView(cinema);cinema=null;}
        if(Build.VERSION.SDK_INT>=30 && controllerUsed && getWindow().getInsetsController()!=null){
            WindowInsetsController controller=getWindow().getInsetsController();
            controller.setSystemBarsBehavior(savedBarsBehavior);
            controller.show(WindowInsets.Type.systemBars());
        }else getWindow().getDecorView().setSystemUiVisibility(savedUi);
        windowInsets=null;
        shell.setPadding(0,0,0,0);
        shell.setVisibility(View.VISIBLE);
        setRequestedOrientation(savedOrientation);
        viewport.requestApplyInsets();
        refreshWindowSpacing();
        scan();
    }
    @Override public void onConfigurationChanged(android.content.res.Configuration config){
        super.onConfigurationChanged(config);
        if(viewport==null)return;
        viewport.requestLayout();
        refreshWindowSpacing();
    }
    private void compact(LinearLayout row,Shape shape,View.OnClickListener click){
        ImageButton b=control(row,shape,"",click);
        b.setImageDrawable(glyph(shape,Color.WHITE,24));
        b.setPadding(dp(10),dp(12),dp(10),dp(12));
        b.setLayoutParams(new LinearLayout.LayoutParams(0,dp(48),1));
    }
    private void fillIptvDiag(){
        LinearLayout top=new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        devices.addView(top);
        control(top,Shape.BACK,"Назад",v->{iptvDiag=false;scan();});
        label(top,"Подробная диагностика",18).setTypeface(Typeface.DEFAULT_BOLD);
        iptvQualityBox=card(devices,dark?0xff193b59:0xffddecff);
        iptvQualityTitle=label(iptvQualityBox,"",18);
        iptvQualityDetail=label(iptvQualityBox,"",14);
        iptvQualityDetail.setPadding(0,0,0,0);
        iptvReportView=label(card(devices,surface),"",14);
        iptvReportView.setLineSpacing(dp(3),1f);
        iptvReportView.setText(styledReport());
        iptvReportView.setTextIsSelectable(true);
    }
    private boolean iptvScanRunning(){
        if(iptvScanJob!=null && iptvScanJob.running && !iptvScanJob.done)return true;
        if(iptvAutoJob!=null && iptvAutoJob.running && !iptvAutoJob.done)return true;
        CableRun run=activeRun!=null?activeRun:LinkHub.run;
        if(run!=null && run.iptvScan!=null && run.iptvScan.running && !run.iptvScan.done)return true;
        return run!=null && run.iptvAuto!=null && run.iptvAuto.running && !run.iptvAuto.done;
    }
    private EditText labeledField(LinearLayout form,String caption,String value){
        TextView title=label(form,caption,13);
        title.setPadding(0,dp(8),0,0);
        EditText edit=new EditText(this);
        edit.setText(value==null?"":value);
        edit.setTextColor(ink);
        edit.setHintTextColor(dark?0xff98aabc:0xff66788c);
        FormStyle.input(edit);form.addView(edit);
        return edit;
    }
    private void fillIptvScan(){
        LinearLayout top=new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        devices.addView(top);
        control(top,Shape.BACK,"Назад",v->{stopIptvScan();iptvScanOpen=false;scan();});
        TextView name=label(top,"Поиск каналов",20);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        modeButton(devices,"Автоматический поиск",IptvSearchView.autoSelected(iptvScanManual),v->{
            if(!iptvScanRunning()){iptvScanManual=false;scan();}
        });
        modeButton(devices,"Ручной поиск",IptvSearchView.manualSelected(iptvScanManual),v->{
            if(!iptvScanRunning()){iptvScanManual=true;scan();}
        });
        if(iptvScanManual)fillManualScan();
        else fillAutoScan();
    }
    private void fillManualScan(){
        label(devices,"Экспериментальный поиск. Диапазон задаёте вы. Это не список каналов оператора.",14);
        LinearLayout form=card(devices,surface);
        EditText start=labeledField(form,"Начальный IP-адрес",iptvScanStart);
        EditText end=labeledField(form,"Конечный IP-адрес",iptvScanEnd);
        EditText port=labeledField(form,"UDP-порт",iptvScanPort);
        EditText wait=labeledField(form,"Время ожидания (мс)",iptvScanWait);
        boolean running=iptvScanRunning();
        start.setEnabled(!running);end.setEnabled(!running);port.setEnabled(!running);wait.setEnabled(!running);
        button(devices,IptvSearchView.actionLabel(running),v->{
            if(iptvScanRunning()){stopIptvScan();scan();return;}
            iptvScanStart=start.getText().toString();
            iptvScanEnd=end.getText().toString();
            iptvScanPort=port.getText().toString();
            iptvScanWait=wait.getText().toString();
            askIptvScan();
        });
        iptvScanView=label(card(devices,surface),iptvScanJob==null?"Поиск ещё не запускался":iptvScanJob.report(System.currentTimeMillis()),14);
        iptvScanView.setLineSpacing(dp(3),1f);
        if(iptvScanJob!=null){
            java.util.List<IptvScanHit> hits=iptvScanJob.hits();
            iptvScanShown=hits.size();
            java.util.List<IptvScanHit> confirmed=new java.util.ArrayList<>();
            java.util.List<IptvScanHit> unknown=new java.util.ArrayList<>();
            for(IptvScanHit hit:hits)if(hit.mpeg)confirmed.add(hit);else unknown.add(hit);
            if(!confirmed.isEmpty()){
                label(devices,"Подтверждённые MPEG-TS",16).setTypeface(Typeface.DEFAULT_BOLD);
                for(IptvScanHit hit:confirmed)scanHitRow(hit);
                if(iptvScanJob.done)
                    button(devices,"Добавить все найденные каналы",v->addScanHits(confirmed));
            }
            if(!unknown.isEmpty()){
                label(devices,"UDP без распознанного формата",16).setTypeface(Typeface.DEFAULT_BOLD);
                for(IptvScanHit hit:unknown)scanHitRow(hit);
            }
        }
    }
    private void fillAutoScan(){
        label(devices,"Сначала быстрый поиск по объявлениям сети и известным адресам. Затем подробная проверка всех кандидатов — до 1,5 с на канал.",14);
        boolean running=iptvScanRunning();
        button(devices,IptvSearchView.actionLabel(running),v->{
            if(iptvScanRunning()){stopIptvScan();scan();return;}
            askIptvAuto();
        });
        iptvScanView=label(card(devices,surface),iptvAutoJob==null?"Поиск ещё не запускался":iptvAutoJob.report(System.currentTimeMillis()),14);
        iptvScanView.setLineSpacing(dp(3),1f);
        if(iptvAutoJob==null || !iptvAutoJob.done)return;
        java.util.List<IptvAutoHit> streams=IptvSearchView.cards(iptvAutoJob.streams());
        java.util.List<IptvAutoHint> groups=IptvSearchView.unconfirmedGroups(iptvAutoJob.streams(),iptvAutoJob.groups());
        java.util.List<IptvAutoService> services=iptvAutoJob.services();
        if(!streams.isEmpty()){
            label(devices,"Найденные IPTV-потоки",16).setTypeface(Typeface.DEFAULT_BOLD);
            for(IptvAutoHit hit:streams)autoHitRow(hit);
        }
        if(!iptvAutoJob.confirmedHits().isEmpty())
            button(devices,"Добавить все найденные каналы",v->addScanHits(iptvAutoJob.confirmedHits()));
        if(IptvSearchView.showGroups(groups)){
            button(devices,IptvSearchView.groupsCaption(iptvGroupsOpen,groups.size()),v->{
                iptvGroupsOpen=!iptvGroupsOpen;
                scan();
            });
            if(iptvGroupsOpen){
                for(IptvAutoHint hint:groups)
                    label(devices,(hint.port>0?hint.group+":"+hint.port:hint.group)+" · "+hint.origin,13);
            }
        }
        if(IptvSearchView.showServices(services)){
            label(devices,"Плейлисты и сервисы",16).setTypeface(Typeface.DEFAULT_BOLD);
            for(IptvAutoService service:services){
                LinearLayout box=card(devices,surface);
                label(box,service.name,16).setTypeface(Typeface.DEFAULT_BOLD);
                label(box,(service.playlist?"Плейлист":"Сервис")+" · "+service.origin,13);
                if(!service.url.isEmpty())label(box,service.url,13);
                if(!service.group.isEmpty())label(box,service.group+(service.port>0?":"+service.port:""),13);
                if(service.playlist && !service.url.isEmpty())
                    button(box,"Просмотреть и импортировать",v->askImportFoundPlaylist(service.url));
            }
        }
    }
    private void accessLine(LinearLayout box,IptvServiceInfo.Access access){
        String text=access==IptvServiceInfo.Access.UNKNOWN?"Шифрование не определено":access.text;
        TextView status=label(box,text,13);
        if(access==IptvServiceInfo.Access.FLAGGED)status.setTextColor(dark?0xffffc277:0xff904700);
        else if(access==IptvServiceInfo.Access.CLEAR)status.setTextColor(dark?0xff70f1ce:0xff007460);
        else status.setTextColor(dark?0xffafc3d9:0xff4a6078);
    }
    private void resultTitle(LinearLayout box,IptvScanHit hit){
        String title=hit.title(book());
        label(box,title,16).setTypeface(Typeface.DEFAULT_BOLD);
        if(!title.equals(hit.key())){
            IptvChannel saved=book().find(hit.key());
            boolean own=saved!=null && saved.name.equals(title);
            label(box,hit.key()+(own?" · Имя из списка":" · Имя из сети"),13)
                .setTextColor(dark?0xffafc3d9:0xff4a6078);
        }
    }
    private void autoHitRow(IptvAutoHit hit){
        LinearLayout box=card(devices,surface);
        IptvScanHit result=hit.scanHit();
        resultTitle(box,result);
        String rate=hit.bps>0?(hit.bps>=1_000_000?String.format(java.util.Locale.US,"%.1f Мбит/с",hit.bps/1_000_000f):(hit.bps/1000)+" кбит/с"):"битрейт ещё не измерен";
        label(box,hit.format+" · "+rate+(hit.sourceIp.isEmpty()?"":" · "+hit.sourceIp)+" · "+hit.origin,13);
        if(hit.mpeg)accessLine(box,result.access);
        else label(box,"Поток не подтверждён",13).setTextColor(dark?0xffafc3d9:0xff4a6078);
        button(box,"Смотреть",v->playScanHit(hit.scanHit()));
        button(box,"Добавить в плейлист",v->addScanHit(hit.scanHit()));
    }
    private void scanHitRow(IptvScanHit hit){
        LinearLayout box=card(devices,surface);
        resultTitle(box,hit);
        String rate=hit.bps>0?(hit.bps>=1_000_000?String.format(java.util.Locale.US,"%.1f Мбит/с",hit.bps/1_000_000f):(hit.bps/1000)+" кбит/с"):"битрейт ещё не измерен";
        label(box,hit.format+" · "+rate,13);
        if(hit.mpeg)accessLine(box,hit.access);
        button(box,"Смотреть",v->playScanHit(hit));
        button(box,"Добавить в плейлист",v->addScanHit(hit));
    }
    private void askIptvScan(){
        if(iptvScanRunning()){
            Toast.makeText(this,"Поиск уже идёт",Toast.LENGTH_LONG).show();
            return;
        }
        try{IptvScan.parse(iptvScanStart,iptvScanEnd,iptvScanPort,iptvScanWait);}
        catch(RuntimeException e){
            Toast.makeText(this,e.getMessage()==null?"Проверьте диапазон, порт и время ожидания":e.getMessage(),Toast.LENGTH_LONG).show();
            return;
        }
        if(iptvLiveNow()){
            dialog().setTitle("Остановить воспроизведение?")
                .setMessage("Поиск и просмотр не могут одновременно использовать адаптер.")
                .setNegativeButton("Отмена",null)
                .setPositiveButton("Остановить и искать",(d,i)->{stopIptvUi();startIptvScan();}).show();
            return;
        }
        startIptvScan();
    }
    private void startIptvScan(){
        IptvScan range;
        try{range=IptvScan.parse(iptvScanStart,iptvScanEnd,iptvScanPort,iptvScanWait);}
        catch(RuntimeException e){
            Toast.makeText(this,e.getMessage()==null?"Проверьте параметры поиска":e.getMessage(),Toast.LENGTH_LONG).show();
            return;
        }
        iptvSearchSeq++;
        iptvSearchSettled=false;
        iptvGroupsOpen=false;
        iptvScanJob=new IptvScanJob(range,System.currentTimeMillis());
        iptvScanJob.generation=iptvSearchSeq;
        iptvScanShown=0;
        iptvOpen=true;
        iptvScanOpen=true;
        iptvScanManual=true;
        CableRun live=LinkHub.run;
        if(LinkHub.keepsActivity() && live!=null && (live.mode==CableRun.Mode.STATIC || live.mode==CableRun.Mode.CONNECT)){
            if(live.ipv4==null || live.ipv4.isEmpty()){
                Toast.makeText(this,"Нет адреса IPv4. Произвольный адрес не подставлен.",Toast.LENGTH_LONG).show();
                iptvScanJob.finish(System.currentTimeMillis(),"Нет адреса IPv4. Произвольный адрес не подставлен.");
                return;
            }
            live.iptv=null;live.iptvLive=false;
            live.igmpMode=igmpMode();
            live.iptvScan=iptvScanJob;
            live.iptvWantFilter=true;
            log("Поиск IPTV использует текущее подключение "+live.ipv4);
            scan();
            return;
        }
        if(LinkHub.keepsActivity() || busy || UsbOwner.busy()){
            Toast.makeText(this,live!=null && live.mode==CableRun.Mode.ONLINE
                ?"PPPoE не принимает multicast-поток. Для IPTV нужен DHCP или статический IP."
                :"Сначала завершите текущее подключение",Toast.LENGTH_LONG).show();
            iptvScanJob.finish(System.currentTimeMillis(),"Сначала завершите текущее подключение");
            return;
        }
        StaticProfile profile=iptvProfile();
        String net=getSharedPreferences(IptvLibrary.PREFS,0).getString("net","dhcp");
        if(net!=null && !net.equals("dhcp") && profile==null){
            Toast.makeText(this,"Сохранённый статический профиль не найден",Toast.LENGTH_LONG).show();
            iptvScanJob.finish(System.currentTimeMillis(),"Сохранённый статический профиль не найден");
            return;
        }
        UsbDevice rtl=null,classic=null,asixB=null;
        if(usb!=null)for(UsbDevice d:usb.getDeviceList().values()){
            String rev=revs.get(d.getDeviceName());
            if(d.getVendorId()==0x0BDA && d.getProductId()==0x8153)rtl=d;
            else if(DhcpInternet.classic(d.getVendorId(),d.getProductId(),rev))classic=d;
            else if(DhcpInternet.ax88179b(d.getVendorId(),d.getProductId(),rev))asixB=d;
        }
        boolean system=monitor!=null && monitor.connected();
        IptvPath.Kind path=IptvPath.choose(rtl!=null,classic!=null,rtl==null && classic==null && asixB!=null,system,LinkHub.forceAutonomous);
        if(path==IptvPath.Kind.UNAVAILABLE){
            board.put(ResultBoard.CHECKS,"iptv",IptvMeter.unavailable()+(asixB!=null?"Ограниченный режим AX88179B не менялся.\n":"Подключите Ethernet-адаптер.\n"),time());
            iptvScanJob.finish(System.currentTimeMillis(),"Адаптер недоступен");
            scan();
            return;
        }
        if(path==IptvPath.Kind.SYSTEM){startIptvScanSystem();return;}
        UsbDevice device=path==IptvPath.Kind.RTL?rtl:classic;
        if(device==null){Toast.makeText(this,"Подключите Ethernet-адаптер",Toast.LENGTH_LONG).show();iptvScanJob.finish(System.currentTimeMillis(),"Адаптер недоступен");return;}
        if(!usb.hasPermission(device)){iptvPending=true;iptvScanPending=true;request(device);return;}
        if(path==IptvPath.Kind.CLASSIC_USB && system){
            dialog().setTitle("Принудительный автономный режим")
                .setMessage("Штатный Ethernet будет временно отключён, пока NetScan держит адаптер. После проверки управление должно вернуться Android.")
                .setNegativeButton("Отмена",(d,i)->{iptvScanJob.finish(System.currentTimeMillis(),"Поиск остановлен");scan();})
                .setPositiveButton("Продолжить",(v,i)->read(device,Task.IPTV,profile)).show();
            return;
        }
        read(device,Task.IPTV,profile);
    }
    private void startIptvScanSystem(){
        originSection=ResultBoard.CHECKS;
        int token=iptvSearchSeq;
        CableRun run=new CableRun(CableRun.Mode.IPTV,stage->runOnUiThread(()->{
            if(token==iptvSearchSeq && progressText!=null && activeRun!=null && !activeRun.cancelled())displayStage(stage);
        }));
        run.iptvScan=iptvScanJob;
        run.keepAcrossPause=true;
        activeRun=run;
        busy=true;
        holdScreen(true);
        scan();
        IO.execute(()->{
            String text;
            try{
                text=IptvScanSystem.open(monitor==null?null:monitor.network(),
                    monitor==null?"":monitor.iface(),
                    monitor==null?"":monitor.ipv4(),run);
            }catch(RuntimeException e){text=IptvMeter.unavailable()+IptvSocket.reason(e)+"\n";}
            String result=text;
            runOnUiThread(()->{
                if(token!=iptvSearchSeq)return;
                busy=false;activeRun=null;holdScreen(false);
                board.put(ResultBoard.CHECKS,"iptv",result,time());
                log(result);
                scan();
            });
        });
    }
    private void playScanHit(IptvScanHit hit){
        if(iptvScanRunning()){
            Toast.makeText(this,"Сначала остановите поиск",Toast.LENGTH_LONG).show();
            return;
        }
        IptvChannel saved=book().find(hit.key());
        iptvChannel=saved!=null?saved:hit.channel();
        iptvScanOpen=false;
        startIptv();
    }
    private void addScanHit(IptvScanHit hit){
        if(book().find(hit.key())!=null){
            Toast.makeText(this,"Этот адрес уже есть в списке",Toast.LENGTH_LONG).show();
            return;
        }
        book().channels.add(hit.channel());
        saveIptv();
        Toast.makeText(this,"Канал добавлен",Toast.LENGTH_SHORT).show();
        scan();
    }
    private void addScanHits(java.util.List<IptvScanHit> hits){
        int added=IptvScan.addConfirmed(book(),hits);
        saveIptv();
        Toast.makeText(this,added==0?"Новых каналов нет":"Добавлено каналов: "+added,Toast.LENGTH_LONG).show();
        scan();
    }
    private TextView miniCell(LinearLayout row,int sp,int weight,int gravity){
        TextView text=label(row,"",sp);
        text.setLines(1);
        text.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.setGravity(Gravity.CENTER_VERTICAL|gravity);
        text.setPadding(0,0,0,0);
        text.setAutoSizeTextTypeUniformWithConfiguration(11,sp,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        int height=Math.round((sp+10)*getResources().getDisplayMetrics().scaledDensity);
        text.setLayoutParams(new LinearLayout.LayoutParams(0,height,weight));
        return text;
    }
    private void updateMini(){
        IptvMini info=new IptvMini(iptvReportText(),livePlay(),iptvChannel==null?null:iptvChannel.key(),iptvLiveNow());
        int amber=dark?0xffffc277:0xff854300;
        iptvStateView.setText(info.status);
        iptvStateView.setTextColor(IptvQuality.warning(info.status)?amber:
            IptvQuality.OK.equals(info.status)?(dark?0xff70f1ce:0xff006450):accent);
        miniErrors.setText(info.errors);
        miniErrors.setTextColor(info.hasErrors?amber:ink);
        iptvPlayView.setText(info.playback);
        iptvPlayView.setTextColor(info.warning?amber:ink);
        miniRate.setText(info.rate);
        miniResolution.setText(info.resolution);
    }
    private String lineOf(String report,String prefix){
        if(report==null)return "";
        for(String line:report.split("\n"))if(line.startsWith(prefix))return line.substring(prefix.length()).trim();
        return "";
    }
    private CharSequence styledReport(){
        IptvDiagnostics info=new IptvDiagnostics(iptvReportText());
        iptvQualityBox.setVisibility(info.status.isEmpty()?View.GONE:View.VISIBLE);
        iptvQualityTitle.setText(info.status);
        boolean warning=IptvQuality.warning(info.status);
        iptvQualityTitle.setTextColor(info.status.equals(IptvQuality.OK)?(dark?0xff70f1ce:0xff006450):
            warning?(dark?0xffffc277:0xff854300):accent);
        iptvQualityDetail.setText(info.detail);
        android.text.SpannableString report=new android.text.SpannableString(info.text(livePlay()));
        java.util.regex.Matcher titles=java.util.regex.Pattern.compile(
            "(?m)^(Сеть|Multicast и IGMP|Качество потока|Видео и аудио|Декодирование|Обнаруженные UDP-потоки)$").matcher(report);
        while(titles.find()){
            int a=titles.start(),b=titles.end(),flags=android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
            report.setSpan(new android.text.style.StyleSpan(Typeface.BOLD),a,b,flags);
            report.setSpan(new android.text.style.ForegroundColorSpan(accent),a,b,flags);
            report.setSpan(new android.text.style.RelativeSizeSpan(1.16f),a,b,flags);
        }
        return report;
    }
    private void attachPlayer(android.view.ViewGroup parent,boolean full){
        if(iptvPlayer==null)iptvPlayer=new IptvPlayer(this);
        android.view.TextureView texture=iptvPlayer.view(this);
        if(texture.getParent()!=null)((android.view.ViewGroup)texture.getParent()).removeView(texture);
        parent.addView(texture,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        texture.post(()->{if(iptvPlayer!=null)iptvPlayer.rebind();});
    }
    private boolean iptvLiveNow(){
        if(busy && activeRun!=null && activeRun.mode==CableRun.Mode.IPTV && !activeRun.cancelled())return true;
        CableRun live=LinkHub.run;
        return live!=null && (live.iptvLive || live.iptv!=null) && (live.mode==CableRun.Mode.IPTV
            || live.mode==CableRun.Mode.STATIC || live.mode==CableRun.Mode.CONNECT);
    }
    private boolean liveWait(){
        CableRun run=activeRun!=null?activeRun:LinkHub.run;
        return run!=null && run.iptvReport!=null && run.iptvReport.contains("Можно продолжить ожидание");
    }
    private IptvPlay livePlay(){
        if(activeRun!=null && activeRun.mode==CableRun.Mode.IPTV)return activeRun.iptvPlay;
        return LinkHub.run==null?null:LinkHub.run.iptvPlay;
    }
    private IptvPipe livePipe(){
        if(activeRun!=null && activeRun.mode==CableRun.Mode.IPTV)return activeRun.iptvPipe;
        return LinkHub.run==null?null:LinkHub.run.iptvPipe;
    }
    private String iptvStateText(){
        IptvPlay play=livePlay();
        if(play!=null && play.state!=IptvPlay.State.IDLE)return play.title();
        CableRun run=activeRun!=null?activeRun:LinkHub.run;
        if(run!=null && run.iptvReport!=null && !run.iptvReport.isEmpty())return run.iptvReport.split("\n",2)[0];
        return "Воспроизведение остановлено";
    }
    private String iptvPlayText(){
        IptvPlay play=livePlay();
        if(play==null)return "Видеокодек ещё не определён\nАудиокодек ещё не определён";
        return play.report();
    }
    private String iptvReportText(){
        CableRun run=activeRun!=null?activeRun:LinkHub.run;
        String report=run==null?"":run.mode==CableRun.Mode.IPTV?run.lastStage:run.iptvReport;
        if(report==null || report.isEmpty())report=board.visible(ResultBoard.CHECKS,"iptv");
        return report==null?"":report;
    }
    private void refreshIptvLive(){
        if(iptvPlayer!=null)iptvPlayer.snapshot();
        if(iptvStateView!=null && !iptvFull && !iptvDiag && !iptvScanOpen)updateMini();
        if(iptvDiag && iptvReportView!=null)iptvReportView.setText(styledReport());
        if(iptvScanOpen && iptvScanView!=null && iptvScanManual && iptvScanJob!=null && iptvScanJob.current(iptvSearchSeq))
            iptvScanView.setText(iptvScanJob.report(System.currentTimeMillis()));
        if(iptvScanOpen && iptvScanView!=null && !iptvScanManual && iptvAutoJob!=null && iptvAutoJob.current(iptvSearchSeq))
            iptvScanView.setText(iptvAutoJob.report(System.currentTimeMillis()));
        if(iptvScanOpen && iptvScanManual && iptvScanJob!=null && iptvScanJob.hits().size()!=iptvScanShown)scan();
        if(iptvScanJob!=null && iptvScanJob.done){
            CableRun live=LinkHub.run;
            if(live!=null && live.iptvScan==iptvScanJob){live.iptvScan=null;if(live.iptv==null && live.iptvAuto==null)live.iptvWantFilter=false;}
            rememberFound(iptvScanJob);
        }
        if(iptvAutoJob!=null && iptvAutoJob.done){
            CableRun live=LinkHub.run;
            if(live!=null && live.iptvAuto==iptvAutoJob){live.iptvAuto=null;if(live.iptv==null && live.iptvScan==null)live.iptvWantFilter=false;}
            rememberAuto(iptvAutoJob);
        }
        boolean finished=iptvScanManual?iptvScanJob!=null && iptvScanJob.done:iptvAutoJob!=null && iptvAutoJob.done;
        if(iptvScanOpen && finished && !iptvScanRunning() && !iptvSearchSettled){
            iptvSearchSettled=true;
            scan();
        }
        ensurePlayer();
    }
    private void ensurePlayer(){
        if(!iptvLiveNow())return;
        IptvPipe pipe=livePipe();
        IptvPlay play=livePlay();
        if(pipe==null || play==null || iptvChannel==null)return;
        if(iptvPlayer==null)iptvPlayer=new IptvPlayer(this);
        if(!iptvChannel.key().equals(iptvPlayKey)){
            iptvPlayKey=iptvChannel.key();
            iptvPlayer.restart(pipe,play);
        }
    }
    private void pickChannel(IptvChannel channel){
        iptvChannel=channel;
        if(iptvLiveNow()){
            if(activeRun!=null && activeRun.mode==CableRun.Mode.IPTV)activeRun.iptv=channel;
            if(LinkHub.run!=null && (LinkHub.run.iptvLive || LinkHub.run.iptv!=null))LinkHub.run.iptv=channel;
            scan();
            return;
        }
        CableRun live=LinkHub.run;
        if(LinkHub.keepsActivity() && live!=null && (live.mode==CableRun.Mode.STATIC || live.mode==CableRun.Mode.CONNECT)){
            startIptv();
            return;
        }
        scan();
    }
    private void stepChannel(int delta){
        if(iptvBook==null || iptvBook.channels.isEmpty())return;
        int at=0;
        if(iptvChannel!=null)for(int i=0;i<iptvBook.channels.size();i++)
            if(iptvBook.channels.get(i).key().equals(iptvChannel.key()))at=i;
        at=(at+delta+iptvBook.channels.size())%iptvBook.channels.size();
        pickChannel(iptvBook.channels.get(at));
    }
    private void toggleMute(){
        IptvPlay play=livePlay();
        boolean muted=play==null || !play.muted;
        if(play!=null)play.muted=muted;
        if(iptvPlayer!=null)iptvPlayer.mute(muted);
        scan();
    }
    private void stopIptvUi(){
        if(iptvFull)leaveFull();
        iptvFull=false;
        iptvDiag=false;
        iptvPlayKey="";
        if(iptvPlayer!=null)iptvPlayer.release();
        iptvPlayer=null;
        CableRun live=LinkHub.run;
        if(live!=null && live.mode!=CableRun.Mode.IPTV && (live.iptvLive || live.iptv!=null)){
            live.iptv=null;live.iptvLive=false;live.iptvWantFilter=false;
        }
        stopIptvScan();
        if(activeRun!=null && activeRun.mode==CableRun.Mode.IPTV){
            activeRun.cancel();
            LinkHub.haltIo=true;
        }
    }
    private void stopIptvScan(){
        CableRun live=LinkHub.run;
        if(live!=null && live.iptvScan!=null && live.mode!=CableRun.Mode.IPTV){
            live.iptvScan.cancelled=true;
            // The Ethernet reader releases the group on its next pump or in finally.
            live.iptvScan=null;
        }
        if(live!=null && live.iptvAuto!=null && live.mode!=CableRun.Mode.IPTV){
            live.iptvAuto.cancelled=true;
            live.iptvAuto=null;
        }
        if(activeRun!=null && (activeRun.iptvScan!=null || activeRun.iptvAuto!=null)){
            activeRun.cancel();
            LinkHub.haltIo=true;
        }
        if(iptvScanJob!=null && !iptvScanJob.done){
            iptvScanJob.cancelled=true;
            iptvScanJob.finish(System.currentTimeMillis(),"Поиск остановлен");
        }
        if(iptvAutoJob!=null && !iptvAutoJob.done){
            iptvAutoJob.cancelled=true;
            iptvAutoJob.finish(System.currentTimeMillis(),"Поиск остановлен");
        }
        iptvSearchSettled=true;
    }
    private void rememberFound(IptvScanJob job){
        if(job==null)return;
        StringBuilder saved=new StringBuilder(getSharedPreferences(IptvLibrary.PREFS,0).getString("found",""));
        for(IptvScanHit hit:job.hits()){
            if(!hit.mpeg)continue;
            if(saved.indexOf(hit.key())>=0)continue;
            if(saved.length()>0)saved.append(',');
            saved.append(hit.key());
        }
        getSharedPreferences(IptvLibrary.PREFS,0).edit().putString("found",saved.toString()).apply();
    }
    private void rememberAuto(IptvAutoJob job){
        if(job==null)return;
        String extra=IptvAutoPlan.save(job.streams());
        if(extra.isEmpty())return;
        String saved=getSharedPreferences(IptvLibrary.PREFS,0).getString("found","");
        if(saved==null)saved="";
        for(String item:extra.split(",")){
            if(item.isEmpty() || saved.contains(item))continue;
            saved=saved.isEmpty()?item:saved+","+item;
        }
        getSharedPreferences(IptvLibrary.PREFS,0).edit().putString("found",saved).apply();
    }
    private void askIptvAuto(){
        if(iptvScanRunning()){
            Toast.makeText(this,"Поиск уже идёт",Toast.LENGTH_LONG).show();
            return;
        }
        if(iptvLiveNow()){
            dialog().setTitle("Остановить воспроизведение?")
                .setMessage("Поиск и просмотр не могут одновременно использовать адаптер.")
                .setNegativeButton("Отмена",null)
                .setPositiveButton("Остановить и искать",(d,i)->{stopIptvUi();startIptvAuto();}).show();
            return;
        }
        startIptvAuto();
    }
    private void startIptvAuto(){
        iptvSearchSeq++;
        iptvSearchSettled=false;
        iptvGroupsOpen=false;
        iptvAutoJob=new IptvAutoJob(System.currentTimeMillis());
        iptvAutoJob.generation=iptvSearchSeq;
        iptvAutoJob.planned.addAll(IptvAutoPlan.candidates(book(),
            getSharedPreferences(IptvLibrary.PREFS,0).getString("found",""),iptvAutoJob));
        iptvOpen=true;
        iptvScanOpen=true;
        iptvScanManual=false;
        CableRun live=LinkHub.run;
        if(LinkHub.keepsActivity() && live!=null && (live.mode==CableRun.Mode.STATIC || live.mode==CableRun.Mode.CONNECT)){
            if(live.ipv4==null || live.ipv4.isEmpty()){
                Toast.makeText(this,"Нет адреса IPv4. Произвольный адрес не подставлен.",Toast.LENGTH_LONG).show();
                iptvAutoJob.finish(System.currentTimeMillis(),"Нет адреса IPv4. Произвольный адрес не подставлен.");
                return;
            }
            live.iptv=null;live.iptvLive=false;
            live.igmpMode=igmpMode();
            live.iptvAuto=iptvAutoJob;
            live.iptvWantFilter=true;
            log("Автоматический поиск IPTV использует текущее подключение "+live.ipv4);
            scan();
            return;
        }
        if(LinkHub.keepsActivity() || busy || UsbOwner.busy()){
            Toast.makeText(this,live!=null && live.mode==CableRun.Mode.ONLINE
                ?"PPPoE не принимает multicast-поток. Для IPTV нужен DHCP или статический IP."
                :"Сначала завершите текущее подключение",Toast.LENGTH_LONG).show();
            iptvAutoJob.finish(System.currentTimeMillis(),"Сначала завершите текущее подключение");
            return;
        }
        StaticProfile profile=iptvProfile();
        String net=getSharedPreferences(IptvLibrary.PREFS,0).getString("net","dhcp");
        if(net!=null && !net.equals("dhcp") && profile==null){
            Toast.makeText(this,"Сохранённый статический профиль не найден",Toast.LENGTH_LONG).show();
            iptvAutoJob.finish(System.currentTimeMillis(),"Сохранённый статический профиль не найден");
            return;
        }
        UsbDevice rtl=null,classic=null,asixB=null;
        if(usb!=null)for(UsbDevice d:usb.getDeviceList().values()){
            String rev=revs.get(d.getDeviceName());
            if(d.getVendorId()==0x0BDA && d.getProductId()==0x8153)rtl=d;
            else if(DhcpInternet.classic(d.getVendorId(),d.getProductId(),rev))classic=d;
            else if(DhcpInternet.ax88179b(d.getVendorId(),d.getProductId(),rev))asixB=d;
        }
        boolean system=monitor!=null && monitor.connected();
        IptvPath.Kind path=IptvPath.choose(rtl!=null,classic!=null,rtl==null && classic==null && asixB!=null,system,LinkHub.forceAutonomous);
        if(path==IptvPath.Kind.UNAVAILABLE){
            board.put(ResultBoard.CHECKS,"iptv",IptvMeter.unavailable()+(asixB!=null?"Ограниченный режим AX88179B не менялся.\n":"Подключите Ethernet-адаптер.\n"),time());
            iptvAutoJob.finish(System.currentTimeMillis(),"Адаптер недоступен");
            scan();
            return;
        }
        if(path==IptvPath.Kind.SYSTEM){startIptvAutoSystem();return;}
        UsbDevice device=path==IptvPath.Kind.RTL?rtl:classic;
        if(device==null){Toast.makeText(this,"Подключите Ethernet-адаптер",Toast.LENGTH_LONG).show();iptvAutoJob.finish(System.currentTimeMillis(),"Адаптер недоступен");return;}
        if(!usb.hasPermission(device)){iptvPending=true;iptvScanPending=true;request(device);return;}
        if(path==IptvPath.Kind.CLASSIC_USB && system){
            dialog().setTitle("Принудительный автономный режим")
                .setMessage("Штатный Ethernet будет временно отключён, пока NetScan держит адаптер. После проверки управление должно вернуться Android.")
                .setNegativeButton("Отмена",(d,i)->{iptvAutoJob.finish(System.currentTimeMillis(),"Поиск остановлен");scan();})
                .setPositiveButton("Продолжить",(v,i)->read(device,Task.IPTV,profile)).show();
            return;
        }
        read(device,Task.IPTV,profile);
    }
    private void startIptvAutoSystem(){
        originSection=ResultBoard.CHECKS;
        int token=iptvSearchSeq;
        CableRun run=new CableRun(CableRun.Mode.IPTV,stage->runOnUiThread(()->{
            if(token==iptvSearchSeq && progressText!=null && activeRun!=null && !activeRun.cancelled())displayStage(stage);
        }));
        run.iptvAuto=iptvAutoJob;
        run.keepAcrossPause=true;
        activeRun=run;
        busy=true;
        holdScreen(true);
        scan();
        IO.execute(()->{
            String text;
            try{
                text=IptvAutoSystem.open(monitor==null?null:monitor.network(),
                    monitor==null?"":monitor.iface(),
                    monitor==null?"":monitor.ipv4(),run);
            }catch(RuntimeException e){text=IptvMeter.unavailable()+IptvSocket.reason(e)+"\n";}
            String result=text;
            runOnUiThread(()->{
                if(token!=iptvSearchSeq)return;
                busy=false;activeRun=null;holdScreen(false);
                board.put(ResultBoard.CHECKS,"iptv",result,time());
                log(result);
                scan();
            });
        });
    }
    private void askImportFoundPlaylist(String url){
        if(!IptvDiscover.playlistUrl(url)){
            Toast.makeText(this,"Эта ссылка не похожа на IPTV-плейлист",Toast.LENGTH_LONG).show();
            return;
        }
        dialog().setTitle("Импортировать плейлист?")
            .setMessage(url)
            .setNegativeButton("Отмена",null)
            .setPositiveButton("Импортировать",(d,i)->importFoundPlaylist(url)).show();
    }
    private void importFoundPlaylist(String url){
        IO.execute(()->{
            String text="";
            String error="";
            try{
                java.net.HttpURLConnection c=(java.net.HttpURLConnection)new java.net.URL(url).openConnection();
                c.setConnectTimeout(4000);c.setReadTimeout(4000);
                c.setInstanceFollowRedirects(false);
                int code=c.getResponseCode();
                if(code!=200)error="Плейлист сейчас недоступен";
                else{
                    java.io.InputStream in=c.getInputStream();
                    java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
                    byte[] buf=new byte[1024];
                    int n,total=0;
                    while((n=in.read(buf))>0 && total<200_000){out.write(buf,0,n);total+=n;}
                    text=out.toString("UTF-8");
                }
                c.disconnect();
            }catch(Exception e){error="Плейлист не удалось открыть с этого телефона";}
            String body=text,fail=error;
            runOnUiThread(()->{
                if(!fail.isEmpty()){Toast.makeText(this,fail,Toast.LENGTH_LONG).show();return;}
                java.util.List<IptvChannel> channels=IptvM3u.parse(body);
                if(channels.isEmpty()){
                    Toast.makeText(this,"В ответе нет multicast-каналов IPTV",Toast.LENGTH_LONG).show();
                    return;
                }
                dialog().setTitle("Найденные каналы")
                    .setMessage("Добавить каналов: "+channels.size()+"?")
                    .setNegativeButton("Отмена",null)
                    .setPositiveButton("Добавить",(d,i)->{
                        for(IptvChannel channel:channels)if(book().find(channel.key())==null)book().channels.add(channel);
                        saveIptv();scan();
                    }).show();
            });
        });
    }
    private IptvList book(){
        if(iptvBook==null)iptvBook=IptvLibrary.load(getSharedPreferences(IptvLibrary.PREFS,0));
        return iptvBook;
    }
    private IptvChannel selectedChannel(){
        if(iptvChannel==null)return null;
        IptvChannel found=book().find(iptvChannel.key());
        return found!=null?found:iptvChannel;
    }
    private void saveIptv(){IptvLibrary.save(getSharedPreferences(IptvLibrary.PREFS,0),book());}
    private void iptvMenu(){
        dialog().setTitle("IPTV").setItems(new String[]{"Импорт M3U","Экспорт M3U"},(d,i)->{
            if(i==0)importM3u();else exportM3u();
        }).show();
    }
    private void channelMenu(IptvChannel channel){
        dialog().setTitle(channel.name).setItems(new String[]{"Смотреть","Изменить","Удалить"},(d,i)->{
            if(i==0){if(iptvLiveNow())pickChannel(channel);else{iptvChannel=channel;startIptv();}}
            else if(i==1)editChannel(channel);
            else deleteChannel(channel);
        }).show();
    }
    private EditText field(LinearLayout form,String hint,String value){
        EditText edit=new EditText(this);
        edit.setHint(hint);
        edit.setText(value==null?"":value);
        edit.setTextColor(ink);
        edit.setHintTextColor(dark?0xff98aabc:0xff66788c);
        FormStyle.input(edit);form.addView(edit);
        return edit;
    }
    private void editChannel(IptvChannel existing){
        LinearLayout form=new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20),dp(8),dp(20),dp(8));
        EditText name=field(form,"Название канала",existing==null?"":existing.name);
        if(existing!=null && iptvLiveNow()){
            String report=iptvReportText();
            String suggestion=lineOf(report,"Название в потоке · ");
            if(existing.key().equals(lineOf(report,"Адрес ")) && !suggestion.isEmpty() && !suggestion.equals(existing.name))
                button(form,"Взять название «"+suggestion+"»",v->name.setText(suggestion));
        }
        String current=existing==null?"":(existing.kind==IptvChannel.Kind.RTP?"rtp://@":"udp://@")+existing.group+":"+existing.port;
        EditText address=field(form,"Адрес, например udp://@ или rtp://@",current);
        LinearLayout extra=new LinearLayout(this);
        extra.setOrientation(LinearLayout.VERTICAL);
        extra.setVisibility(existing!=null && (!existing.source.isEmpty() || !existing.comment.isEmpty())?View.VISIBLE:View.GONE);
        form.addView(extra);
        EditText source=field(extra,"Источник, необязательно",existing==null?"":existing.source);
        EditText comment=field(extra,"Комментарий, необязательно",existing==null?"":existing.comment);
        Button more=button(form,"Дополнительно",v->extra.setVisibility(extra.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE));
        more.setVisibility(extra.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE);
        AlertDialog editor=dialog().setTitle(existing==null?"Новый канал":"Канал").setView(form)
            .setNegativeButton("Отмена",null)
            .setPositiveButton("Сохранить",null).show();
        editor.getButton(-1).setOnClickListener(v->{
                try{
                    IptvChannel parsed=IptvM3u.parseAddress(name.getText().toString(),address.getText().toString());
                    if(parsed==null)throw new IllegalArgumentException("Нужен адрес udp://@ или rtp://@");
                    IptvChannel channel=new IptvChannel(parsed.name,parsed.group,parsed.port,parsed.kind,
                        source.getText().toString(),comment.getText().toString());
                    for(IptvChannel item:book().channels){
                        if(item!=existing && item.key().equals(channel.key())){
                            address.setError("Адрес уже используется каналом «"+item.name+"»");address.requestFocus();return;
                        }
                    }
                    if(existing!=null){
                        int at=book().channels.indexOf(existing);
                        if(at<0)for(int n=0;n<book().channels.size();n++)if(book().channels.get(n).key().equals(existing.key()))at=n;
                        if(at>=0)book().channels.set(at,channel);else book().channels.add(channel);
                    }else book().channels.add(channel);
                    iptvChannel=channel;
                    saveIptv();editor.dismiss();scan();
                }catch(RuntimeException e){
                    Toast.makeText(this,e.getMessage()==null?"Проверьте название и адрес":e.getMessage(),Toast.LENGTH_LONG).show();
                }
            });
    }
    private void deleteChannel(IptvChannel channel){
        dialog().setTitle("Удалить канал?")
            .setMessage(channel.name)
            .setNegativeButton("Отмена",null)
            .setPositiveButton("Удалить",(d,i)->{
                book().channels.removeIf(item->item.key().equals(channel.key()));
                if(iptvChannel!=null && iptvChannel.key().equals(channel.key()))iptvChannel=null;
                saveIptv();scan();
            }).show();
    }
    private void importM3u(){
        EditText edit=new EditText(this);
        edit.setHint("Вставьте текст M3U");
        edit.setMinLines(6);
        edit.setTextColor(ink);
        edit.setHintTextColor(dark?0xff98aabc:0xff66788c);
        dialog().setTitle("Импорт M3U").setView(edit)
            .setNegativeButton("Отмена",null)
            .setPositiveButton("Импорт",(d,i)->{
                java.util.List<IptvChannel> channels=IptvM3u.parse(edit.getText().toString());
                if(channels.isEmpty()){
                    Toast.makeText(this,"Подходящих multicast-адресов нет",Toast.LENGTH_LONG).show();
                    return;
                }
                for(IptvChannel channel:channels)if(book().find(channel.key())==null)book().channels.add(channel);
                saveIptv();scan();
            }).show();
    }
    private void exportM3u(){
        Intent send=new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT,IptvM3u.export(book()));
        startActivity(Intent.createChooser(send,"Экспорт M3U"));
    }
    private String iptvNetLabel(){
        String saved=getSharedPreferences(IptvLibrary.PREFS,0).getString("net","dhcp");
        return "dhcp".equals(saved)?"Сеть · автоматический DHCP":"Сеть · "+saved;
    }
    private void iptvSettings(){
        if(iptvSettingsDialog!=null && iptvSettingsDialog.isShowing())return;
        if(iptvDialogs.current()==IptvDialogNav.Screen.NET || iptvDialogs.current()==IptvDialogNav.Screen.IGMP)return;
        if(iptvDialogs.current()==IptvDialogNav.Screen.NONE && !iptvDialogs.openSettings())return;
        LinearLayout body=iptvSheet("Настройки IPTV",false,null);
        body.addView(iptvMenuRow(Shape.SCAN,IptvSearchView.SETTINGS_SEARCH,v->{
            closeIptvDialogs();
            iptvScanOpen=true;
            scan();
        }));
        body.addView(iptvMenuRow(Shape.SERVER,IptvSearchView.SETTINGS_NET,v->{
            closeIptvDialogs();
            pickIptvNet();
        }));
        body.addView(iptvMenuRow(Shape.SETTINGS,IptvSearchView.SETTINGS_IGMP,v->{
            closeIptvDialogs();
            pickIptvIgmp();
        }));
        ScrollView settingsScroll=new ScrollView(this);
        settingsScroll.addView(body);
        iptvSettingsDialog=dialog().setView(settingsScroll).create();
        iptvSettingsDialog.setOnDismissListener(d->{
            if(iptvDialogs.current()==IptvDialogNav.Screen.SETTINGS)iptvDialogs.close();
            iptvSettingsDialog=null;
        });
        iptvSettingsDialog.show();
    }
    private IptvMembership.Mode igmpMode(){
        return IptvMembership.Mode.read(getSharedPreferences(IptvLibrary.PREFS,0).getString("igmp_mode","AUTO"));
    }
    private void pickIptvIgmp(){
        if(iptvIgmpDialog!=null && iptvIgmpDialog.isShowing())return;
        if(iptvDialogs.current()!=IptvDialogNav.Screen.IGMP && !iptvDialogs.openIgmp())return;
        LinearLayout body=iptvSheet("Версия IGMP",true,v->backFromIptvIgmp());
        LinearLayout versions=new LinearLayout(this);
        versions.setOrientation(LinearLayout.VERTICAL);
        body.addView(versions,new LinearLayout.LayoutParams(-1,-2));
        showIgmpModes(versions);
        TextView hint=label(body,"Для следующего запуска IPTV или поиска через USB. На системном Ethernet версию выбирает Android.",13);
        hint.setTextColor(dark?0xffafc3d9:0xff4a6078);
        hint.setPadding(dp(12),dp(8),dp(12),0);
        iptvIgmpBack=false;
        iptvIgmpDialog=dialog().setView(body).create();
        iptvIgmpDialog.setOnCancelListener(d->iptvIgmpBack=true);
        iptvIgmpDialog.setOnDismissListener(d->{
            iptvIgmpDialog=null;
            if(iptvIgmpBack && iptvDialogs.backFromIgmp()){
                iptvIgmpBack=false;
                iptvSettings();
            }else if(iptvDialogs.current()==IptvDialogNav.Screen.IGMP)iptvDialogs.close();
        });
        iptvIgmpDialog.show();
    }
    private void backFromIptvIgmp(){
        iptvIgmpBack=true;
        if(iptvIgmpDialog!=null)iptvIgmpDialog.cancel();
        else if(iptvDialogs.backFromIgmp())iptvSettings();
    }
    private void showIgmpModes(LinearLayout row){
        row.removeAllViews();
        IptvMembership.Mode selected=igmpMode();
        for(IptvMembership.Mode mode:IptvMembership.Mode.values()){
            boolean active=mode==selected;
            String title=mode==IptvMembership.Mode.AUTO?"Авто":mode==IptvMembership.Mode.V2?"v2":"v3";
            Button b=modeButton(row,title,active,v->{
                getSharedPreferences(IptvLibrary.PREFS,0).edit().putString("igmp_mode",mode.name()).apply();
                showIgmpModes(row);
            });
            b.setSelected(active);
            b.setContentDescription(mode.title+(active?", выбрано":""));
        }
    }
    private Button modeButton(LinearLayout parent,String title,boolean selected,View.OnClickListener click){
        Button b=button(parent,IptvSearchView.modeCaption(title,selected),click);
        if(selected){
            b.setTextColor(Color.WHITE);
            b.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x44ffffff),
                panel(0xff1666c5,13),null));
        }
        return b;
    }
    private void pickIptvNet(){
        if(iptvNetDialog!=null && iptvNetDialog.isShowing())return;
        if(iptvDialogs.current()!=IptvDialogNav.Screen.NET && !iptvDialogs.openNet())return;
        android.content.SharedPreferences store=getSharedPreferences("ipv4_profiles",0);
        java.util.ArrayList<String> names=new java.util.ArrayList<>(store.getAll().keySet());
        java.util.Collections.sort(names,String.CASE_INSENSITIVE_ORDER);
        names.add(0,"Автоматический DHCP");
        LinearLayout body=iptvSheet("IP-конфигурация IPTV",true,v->backFromIptvNet());
        ScrollView scroll=new ScrollView(this);
        LinearLayout list=new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        for(int i=0;i<names.size();i++){
            final int index=i;
            final String name=names.get(i);
            list.addView(iptvMenuRow(i==0?Shape.SERVER:Shape.SETTINGS,name,v->{
                getSharedPreferences(IptvLibrary.PREFS,0).edit().putString("net",index==0?"dhcp":name).apply();
                closeIptvDialogs();
                scan();
            }));
        }
        body.addView(scroll,new LinearLayout.LayoutParams(-1,-2));
        iptvNetBack=false;
        iptvNetDialog=dialog().setView(body).create();
        iptvNetDialog.setOnCancelListener(d->iptvNetBack=true);
        iptvNetDialog.setOnDismissListener(d->{
            iptvNetDialog=null;
            if(iptvNetBack && iptvDialogs.backFromNet()){
                iptvNetBack=false;
                iptvSettings();
            }else if(iptvDialogs.current()==IptvDialogNav.Screen.NET)iptvDialogs.close();
        });
        iptvNetDialog.show();
    }
    private void backFromIptvNet(){
        iptvNetBack=true;
        if(iptvNetDialog!=null)iptvNetDialog.cancel();
        else if(iptvDialogs.backFromNet())iptvSettings();
    }
    private void closeIptvDialogs(){
        iptvNetBack=false;
        iptvIgmpBack=false;
        iptvDialogs.close();
        if(iptvNetDialog!=null){iptvNetDialog.dismiss();iptvNetDialog=null;}
        if(iptvIgmpDialog!=null){iptvIgmpDialog.dismiss();iptvIgmpDialog=null;}
        if(iptvSettingsDialog!=null){iptvSettingsDialog.dismiss();iptvSettingsDialog=null;}
    }
    private LinearLayout iptvSheet(String title,boolean back,View.OnClickListener onBack){
        LinearLayout body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(8),dp(8),dp(8),dp(12));
        LinearLayout head=new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(8),dp(4),dp(8),dp(8));
        if(back){
            ImageButton arrow=new ImageButton(this);
            arrow.setImageDrawable(glyph(Shape.BACK,accent,22));
            arrow.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33478cf0),null,panel(Color.TRANSPARENT,24)));
            arrow.setContentDescription("Назад");
            arrow.setOnClickListener(onBack);
            head.addView(arrow,new LinearLayout.LayoutParams(dp(48),dp(48)));
        }
        TextView name=label(head,title,20);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setTextColor(ink);
        name.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        body.addView(head);
        View line=new View(this);
        line.setBackgroundColor(dark?0xff48607c:0xffafc0d4);
        LinearLayout.LayoutParams rule=new LinearLayout.LayoutParams(-1,Math.max(1,dp(1)));
        rule.leftMargin=dp(8);rule.rightMargin=dp(8);rule.bottomMargin=dp(12);
        body.addView(line,rule);
        return body;
    }
    private LinearLayout iptvMenuRow(Shape shape,String title,View.OnClickListener click){
        LinearLayout row=new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12),dp(10),dp(12),dp(10));
        row.setMinimumHeight(dp(48));
        row.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x22478cf0),
            panel(dark?0xff203248:0xfff3f7fc,12),null));
        ImageView mark=new ImageView(this);
        mark.setImageDrawable(glyph(shape,accent,20));
        row.addView(mark,new LinearLayout.LayoutParams(dp(24),dp(24)));
        TextView text=label(row,title,16);
        text.setTextColor(ink);
        LinearLayout.LayoutParams grow=new LinearLayout.LayoutParams(0,-2,1);
        grow.leftMargin=dp(12);
        text.setLayoutParams(grow);
        ImageView next=new ImageView(this);
        next.setImageDrawable(icon(5,accent,16));
        row.addView(next,new LinearLayout.LayoutParams(dp(16),dp(16)));
        row.setOnClickListener(click);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin=dp(6);
        lp.leftMargin=dp(8);
        lp.rightMargin=dp(8);
        row.setLayoutParams(lp);
        return row;
    }
    private StaticProfile iptvProfile(){
        String saved=getSharedPreferences(IptvLibrary.PREFS,0).getString("net","dhcp");
        if(saved==null || saved.equals("dhcp"))return null;
        String encoded=getSharedPreferences("ipv4_profiles",0).getString(saved,"");
        try{return new StaticProfile(saved,encoded);}
        catch(RuntimeException e){return null;}
    }
    private void startIptv(){
        if(iptvScanRunning()){
            Toast.makeText(this,"Сначала остановите поиск каналов",Toast.LENGTH_LONG).show();
            return;
        }
        IptvChannel channel=selectedChannel();
        if(channel==null){
            Toast.makeText(this,"Выберите канал",Toast.LENGTH_LONG).show();
            return;
        }
        iptvChannel=channel;
        iptvOpen=true;
        CableRun live=LinkHub.run;
        if(LinkHub.keepsActivity() && live!=null && (live.mode==CableRun.Mode.STATIC || live.mode==CableRun.Mode.CONNECT)){
            if(live.ipv4==null || live.ipv4.isEmpty()){
                Toast.makeText(this,"Нет адреса IPv4. Произвольный адрес не подставлен.",Toast.LENGTH_LONG).show();
                return;
            }
            live.igmpMode=igmpMode();
            live.iptv=channel;
            live.iptvContinue=false;
            live.iptvWantFilter=true;
            log("IPTV использует текущее подключение "+live.ipv4);
            scan();
            return;
        }
        if(LinkHub.keepsActivity() || busy || UsbOwner.busy()){
            Toast.makeText(this,live!=null && live.mode==CableRun.Mode.ONLINE
                ?"PPPoE не принимает multicast-поток. Для IPTV нужен DHCP или статический IP."
                :"Сначала завершите текущее подключение",Toast.LENGTH_LONG).show();
            return;
        }
        StaticProfile profile=iptvProfile();
        String net=getSharedPreferences(IptvLibrary.PREFS,0).getString("net","dhcp");
        if(net!=null && !net.equals("dhcp") && profile==null){
            Toast.makeText(this,"Сохранённый статический профиль не найден",Toast.LENGTH_LONG).show();
            return;
        }
        UsbDevice rtl=null,classic=null,asixB=null;
        if(usb!=null)for(UsbDevice d:usb.getDeviceList().values()){
            String rev=revs.get(d.getDeviceName());
            if(d.getVendorId()==0x0BDA && d.getProductId()==0x8153)rtl=d;
            else if(DhcpInternet.classic(d.getVendorId(),d.getProductId(),rev))classic=d;
            else if(DhcpInternet.ax88179b(d.getVendorId(),d.getProductId(),rev))asixB=d;
        }
        boolean system=monitor!=null && monitor.connected();
        IptvPath.Kind path=IptvPath.choose(rtl!=null,classic!=null,rtl==null && classic==null && asixB!=null,system,LinkHub.forceAutonomous);
        if(path==IptvPath.Kind.UNAVAILABLE){
            board.put(ResultBoard.CHECKS,"iptv",IptvMeter.unavailable()+(asixB!=null?"Ограниченный режим AX88179B не менялся.\n":"Подключите Ethernet-адаптер.\n"),time());
            scan();
            return;
        }
        if(path==IptvPath.Kind.SYSTEM){startIptvSystem(channel);return;}
        UsbDevice device=path==IptvPath.Kind.RTL?rtl:classic;
        if(device==null){Toast.makeText(this,"Подключите Ethernet-адаптер",Toast.LENGTH_LONG).show();return;}
        if(!usb.hasPermission(device)){iptvPending=true;request(device);return;}
        if(path==IptvPath.Kind.CLASSIC_USB && system){
            dialog().setTitle("Принудительный автономный режим")
                .setMessage("Штатный Ethernet будет временно отключён, пока NetScan держит адаптер. После проверки управление должно вернуться Android.")
                .setNegativeButton("Отмена",null)
                .setPositiveButton("Продолжить",(v,i)->read(device,Task.IPTV,profile)).show();
            return;
        }
        read(device,Task.IPTV,profile);
    }
    private void startIptvSystem(IptvChannel channel){
        originSection=ResultBoard.CHECKS;
        CableRun run=new CableRun(CableRun.Mode.IPTV,stage->runOnUiThread(()->{
            if(progressText!=null && activeRun!=null && !activeRun.cancelled())displayStage(stage);
        }));
        run.iptv=channel;
        run.keepAcrossPause=true;
        activeRun=run;
        busy=true;
        holdScreen(true);
        scan();
        IO.execute(()->{
            String text;
            try{
                text=IptvSystem.open(monitor==null?null:monitor.network(),
                    monitor==null?"":monitor.iface(),
                    monitor==null?"":monitor.ipv4(),run);
            }catch(RuntimeException e){text=IptvMeter.unavailable()+IptvSocket.reason(e)+"\n";}
            String result=text;
            runOnUiThread(()->{
                busy=false;activeRun=null;holdScreen(false);
                board.put(ResultBoard.CHECKS,"iptv",result,time());
                board.put(ResultBoard.CHECKS,"system-ethernet",result,time());
                log(result);
                scan();
            });
        });
    }

    private void scan() {
        // Link updates must not recreate the search field or close its keyboard.
        if(speedPicking && speedRows!=null && speedRows.getParent()==devices && !engineerOpen)return;
        indicators.clear();
        resultLabels.clear();
        if(iptvPlayer!=null){
            android.view.TextureView texture=iptvPlayer.view(this);
            if(texture.getParent()!=null)((android.view.ViewGroup)texture.getParent()).removeView(texture);
        }
        devices.removeAllViews();
        if(engineerOpen){
            fillDev();
            return;
        }
        if (usb == null) { label(devices,"USB Host недоступен",16); return; }
        if (section==1 && LinkHub.keepsActivity()) {
            showLink();
            return;
        }
        if (section==1 && (LinkHub.snapshot().phase==LinkState.Phase.ERROR
                || LinkHub.snapshot().phase==LinkState.Phase.LINK_LOST)) {
            showLink();
        }
        if(section==2){
            if(busy && activeRun!=null && activeRun.mode==CableRun.Mode.IPTV)iptvOpen=true;
            fillChecks();
            return;
        }
        if (busy || pending != null) {
            if(pending!=null || engineerOpen || section==originSection){
                showProgress();
                return;
            }
        }else progressText=null;
        if(busy || pending!=null){
            progressText=null;
        }
        for (UsbDevice d : usb.getDeviceList().values()) {
            String name = Probe.family(d.getVendorId(),d.getProductId());
            LinearLayout box=card(devices,surface);

            String key=d.getDeviceName();
            if (name == null) {
                if(section==0){
                    label(box,"Неизвестное USB-устройство",17);
                    label(box,id(d)+"  ·  Пока не поддерживается",14);
                }
                continue;
            }
            boolean granted=usb.hasPermission(d);
            boolean rtl=granted && id(d).equals("0BDA:8153") && configs.getOrDefault(key,0)==2;
            boolean asix=granted && id(d).equals("0B95:1790") && "0200".equals(revs.get(key)) && configs.getOrDefault(key,0)==1;
            boolean asixClassic=granted && id(d).equals("0B95:1790") && "0100".equals(revs.get(key));
            CompatPolicy.Mode compat=compat(d,revs.get(key));
            boolean diagnostic=compat==CompatPolicy.Mode.DIAGNOSTIC;
            boolean systemMode=compat==CompatPolicy.Mode.SYSTEM;
            boolean forceClassic=asixClassic && LinkHub.forceAutonomous;
            boolean classicOwn=asixClassic && (!systemMode || forceClassic);
            boolean direct=(rtl||asix) && !systemMode;
            boolean nativeMode=granted && configs.getOrDefault(key,0)==1;
            if("0200".equals(revs.get(key)))name="ASIX AX88179B";
            else if("0100".equals(revs.get(key)))name="ASIX AX88179";
            String mac=macs.get(key);

            if(LinkHub.keepsActivity() && key.equals(LinkHub.pendingDevice) && !LinkHub.snapshot().link.isEmpty())
                links.put(key,LinkHub.snapshot().link);
            if(granted && section==0){
                LinearLayout hero=card(box,0xff123752);
                ((LinearLayout.LayoutParams)hero.getLayoutParams()).topMargin=dp(4);
                hero.setPadding(dp(16),dp(12),dp(16),dp(12));
                hero.setBackground(new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                    new int[]{0xff173f63,0xff0b3440}));
                ((android.graphics.drawable.GradientDrawable)hero.getBackground()).setCornerRadius(dp(16));
                LinearLayout top=new LinearLayout(this);
                top.setGravity(Gravity.CENTER_VERTICAL);
                hero.addView(top);
                TextView model=label(top,name,15);
                model.setTextColor(0xffc0dcfb);
                model.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
                TextView lamp=label(top,"",13);
                TextView speed=label(hero,"",30);
                speed.setPadding(0,dp(2),0,0);
                TextView mode=label(hero,"",15);
                mode.setTextColor(0xffc8ebf5);
                indicators.put(key,new TextView[]{speed,mode,lamp});
                showLink(key);
            }else if(section==0)label(box,name.replace(" (образец B)",""),20);
            if(!granted)primary(box,"Разрешить доступ по USB",v->request(d));
            boolean system=monitor!=null && monitor.connected();
            String reason=!granted?AdapterSight.text(AdapterSight.State.NEED_PERMISSION):nativeMode?
                (system?"Сетью управляет Android. Параметры доступны в разделе «Сеть».":"Системный Ethernet Android отсутствует."):
                "Для прямого доступа нужен совместимый режим адаптера.";
            if(section==0 && granted)resultRow(box,"Режим",CompatPolicy.title(compat));
            if(section==0 && mac!=null)resultRow(box,"MAC",mac);
            if(section==0 && granted && diagnostic){
                label(box,"Диагностический режим",15).setTextColor(accent);
                label(box,"Ограниченная совместимость с устройством",13);
            }
            if(section==0 && granted && !LinkSight.physicalUp(links.get(key)) && LinkSight.physicalDown(links.get(key)))
                label(box,AdapterSight.text(AdapterSight.State.NO_LINK),13);
            if(section==0){
                if(!direct)label(box,reason,14);
                if((direct||classicOwn) && !diagnostic)primary(box,"Подключиться",v->select(1));
                else if(!diagnostic)primary(box,"Открыть подключение",v->select(1));
                label(box,"Быстрые проверки",18);
                action(box,"Определить оператора",direct||classicOwn||system,v->{
                    if(direct||classicOwn)read(d,Task.OPERATOR);else operator.performClick();
                });
                action(box,"Проверить DHCP",direct||classicOwn,v->read(d,Task.OFFER));
                showResult(box,key);
                continue;
            }
            if(section==1){
                label(box,"Способ подключения",18);
                label(box,name+" · "+CompatPolicy.title(compat),13).setTextColor(accent);
                if(UiPolicy.showLongConnect(compat)){
                    action(box,"DHCP автоматически",direct || classicOwn || (asixClassic && systemMode),v->connection(d));
                    action(box,"Статический IP",direct || classicOwn || (asixClassic && systemMode),v->new ProfileDialog(this,p->offerStatic(d,p)).show());
                    action(box,"PPPoE",direct,v->openPppoe(d));

                }else if(direct){
                    action(box,"PPPoE",true,v->openPppoe(d));
                    label(box,"Проверка подключения к линии",13);
                }
                showResult(box,key);
            }
        }
        if (devices.getChildCount()==0) {
            LinearLayout empty=card(devices,surface);
            if(section==1){
                label(empty,"Подключите адаптер, чтобы выбрать способ подключения.",15);
                return;
            }
            if(monitor!=null && monitor.connected()){
                label(empty,"Ethernet подключён",21);
                primary(empty,"Параметры сети",v->select(1));
                return;
            }
            label(empty,usbGone?AdapterSight.text(AdapterSight.State.USB_UNAVAILABLE):AdapterSight.text(AdapterSight.State.USB_ABSENT),21);
            label(empty,usbGone
                ?"Телефон перестал видеть USB-адаптер. Переподключите его и проверьте разъём."
                :"Вставьте USB-адаптер Ethernet в устройство и подключите сетевой кабель.",15);
        }
    }

    private void confirmChannels(UsbDevice d) {
                dialog().setTitle(id(d))
                    .setMessage("NetScan проверит доступ к интерфейсу данных без переключения режима и отправки пакетов.")
                    .setNegativeButton("Отмена",null)
                    .setPositiveButton("Проверить",(dialog,n) -> read(d,Task.CHANNELS)).show();
    }

    private void request(UsbDevice d) {
        if (!present(d)) { scan(); return; }
        if (usb.hasPermission(d)) { read(d,Task.INFO); return; }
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

    private void read(UsbDevice d, Task task) { read(d,task,null); }

    private void read(UsbDevice d, Task task, StaticProfile profile) {read(d,task,profile,"");}

    private void read(UsbDevice d, Task task, StaticProfile profile,String service) {
        read(d,task,profile,service,null);
    }

    private void read(UsbDevice d,Task task,StaticProfile profile,String service,PppLogin login){
        read(d,task,profile,service,login,null);
    }
    private void read(UsbDevice d,Task task,StaticProfile profile,String service,PppLogin login,PppTarget target){
        if (busy || LinkHub.keepsActivity() || UsbOwner.busy() || !present(d) || !usb.hasPermission(d)) {
            if(login!=null)login.clear();
            log("Обновите список и проверьте разрешение");
            scan();
            return;
        }
        if(!allowTask(d,task)){
            if(login!=null)login.clear();
            return;
        }
        originSection=ResultBoard.origin(task.name(),engineerOpen);
        log(id(d)+" · "+task.title);
        CableRun.Mode mode=task==Task.ONLINE?CableRun.Mode.ONLINE:
                task==Task.AUTH?CableRun.Mode.AUTH:
                task==Task.SESSION?CableRun.Mode.SESSION:
                task==Task.PPPOE?CableRun.Mode.PPPOE:
                task==Task.STATIC?CableRun.Mode.STATIC:
                task==Task.LINE?CableRun.Mode.GATEWAY:
                task==Task.CONNECT?CableRun.Mode.CONNECT:
                task==Task.OPERATOR?CableRun.Mode.OPERATOR:
                task==Task.OFFER?CableRun.Mode.OFFER:
                task==Task.ASIX_WATCH?CableRun.Mode.WATCH:
                task==Task.LAN_CHECK?CableRun.Mode.CHECK:
                task==Task.USB_RATE?CableRun.Mode.RATE:
                task==Task.IPTV?CableRun.Mode.IPTV:null;
        int token=generation;
        CableRun run=mode==null?null:new CableRun(mode,stage->runOnUiThread(()->{
            if(generation==token && progressText!=null && activeRun!=null && !activeRun.cancelled())
                displayStage(stage);
        }),profile,service);
        if(run!=null){
            run.login=login;run.target=target;
            if(task==Task.ASIX_WATCH || task==Task.LAN_CHECK || task==Task.USB_RATE || task==Task.IPTV)run.keepAcrossPause=true;
            if(task==Task.IPTV){
                run.igmpMode=igmpMode();
                run.iptv=iptvChannel;
                if(iptvScanJob!=null && !iptvScanJob.done)run.iptvScan=iptvScanJob;
                if(iptvAutoJob!=null && !iptvAutoJob.done)run.iptvAuto=iptvAutoJob;
            }
            if(task==Task.LAN_CHECK){
                run.deadlineNs=System.nanoTime()+55_000_000_000L;
                run.uiStarted=SystemClock.elapsedRealtime();
                log("=== Испытание "+System.currentTimeMillis());
            }
            if(task==Task.USB_RATE){
                run.uiStarted=SystemClock.elapsedRealtime();
                log("=== Испытание USB "+System.currentTimeMillis());
            }
            if(task==Task.CONNECT && d.getVendorId()==0x0B95 && d.getProductId()==0x1790)run.lan=true;
            if(mode==CableRun.Mode.ONLINE || mode==CableRun.Mode.AUTH || mode==CableRun.Mode.SESSION || mode==CableRun.Mode.PPPOE){
                run.marks=new LinkMarks(System.nanoTime());
                run.marks.mark("Начало подключения");
            }
        }
        LinkHub.haltIo=false;
        LinkHub.stallUsb=task!=Task.USB_RATE;
        LinkHub.stopOnTxError=task==Task.USB_RATE;
        if(run!=null)LinkHub.run=run;
        if(!UsbOwner.acquire("diag")){
            if(login!=null)login.clear();
            log("USB занят активным подключением NetScan");
            scan();
            return;
        }
        activeRun=run;
        busy = true;
        holdScreen(run!=null && ScreenHold.forWatch(run.mode));
        scan();
        IO.execute(() -> {
            StringBuilder out = new StringBuilder(id(d)).append(" · ")
                    .append(journalModel(d)).append("\n");
            StringBuilder verdict = new StringBuilder();
            StringBuilder link=new StringBuilder();
            try { inspect(d,task,out,verdict,run,link,token); }
            catch (RuntimeException e) { out.append("Ошибка · ").append(e.getClass().getSimpleName()); }
            finally {
                if(login!=null)login.clear();
                LinkHub.haltIo=false;LinkHub.stopRequested=false;LinkHub.stallUsb=true;LinkHub.stopOnTxError=false;LinkHub.asyncRx=false;LinkHub.rxSlots=AsixRxDepth.DEFAULT;LinkHub.rxRecover=false;LinkHub.xferMode=AsixXferMode.SYNC;LinkHub.pulse=null;LinkHub.run=null;LinkHub.endRelease();
                UsbOwner.release("diag");
            }
            java.util.List<PppoeDiscovery.Seen> found=run==null?java.util.List.of():run.discovered;
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) {
                    holdScreen(false);
                    return;
                }
                busy = false;
                activeRun=null;
                earlyResult="";
                holdScreen(false);
                if (token != generation || !present(d)) log("USB изменился, повторите проверку");
                else {
                    if(link.length()>0)updateLink(d.getDeviceName(),link.toString());
                    else links.remove(d.getDeviceName());
                    if(task!=Task.INFO)lastPppDevice=task==Task.ONLINE?d.getDeviceName():null;
                    String detail=out.toString();
                    if(task!=Task.INFO || verdict.length()==0 || detail.contains("Ошибка")){
                        stale.remove(d.getDeviceName());
                        checkedAt.put(d.getDeviceName(),time());
                        board.put(originSection,d.getDeviceName(), verdict.length()==0 || detail.contains("Ошибка")
                                ? UsbOutcome.describe(detail,task!=Task.INFO) : verdict.toString(),time());
                    }
                    log(detail);
                    if(task==Task.LAN_CHECK || task==Task.USB_RATE)log(JournalExport.header(BuildConfig.VERSION_NAME,BuildConfig.VERSION_CODE,
                        String.valueOf(token),time(),"сейчас",verdict.toString(),detail));
                }
                scan();
                if(manualLogin!=null && task==Task.PPPOE){
                    if(token!=generation || !present(d)){
                        manualLogin.clear();manualLogin=null;manualDevice=null;manualService=null;
                    }else showManual(d,found);
                }
            });
        });
    }

    private static int queryByte(UsbDeviceConnection c,int type,int request,int index) {
        byte[] value=new byte[1];
        return c.controlTransfer(type,request,0,index,value,1,1200)==1 ? value[0]&255 : -1;
    }

    private void inspect(UsbDevice d, Task task, StringBuilder out, StringBuilder verdict, CableRun run, StringBuilder link,int token) {
        out.append("USB список · ").append(usb.getDeviceList().size())
           .append(" · разрешение ").append(usb.hasPermission(d)?"есть":"нет").append("\n");
        out.append("openDevice ");
        UsbDeviceConnection c = usb.openDevice(d);
        if (c == null) { out.append("FAIL"); return; }
        out.append("OK · соединение открыто\n");
        try {
            out.append("дескрипторы ");
            byte[] raw = c.getRawDescriptors();
            String rev = Probe.revision(raw,d.getVendorId(),d.getProductId());
            if (rev == null) { out.append("FAIL"); return; }
            out.append(raw.length).append(" Б · bcdDevice 0x").append(rev)
               .append(" · конфигураций ").append(d.getConfigurationCount()).append("\n");
            runOnUiThread(()->{if(!isDestroyed() && token==generation && present(d))revs.put(d.getDeviceName(),rev);});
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
            runOnUiThread(()->{
                if(!isDestroyed() && token==generation && present(d))configuration(d.getDeviceName(),active);
            });
            String status=AdapterLink.read(id(d),rev,active,active==2 && EcmTrial.union(raw),
                    (type,req,val,idx,buf,ms)->c.controlTransfer(type,req,val,idx,buf,buf.length,ms),out);
            link.append(status);
            if(run!=null)run.link=status;
            boolean asixB="0B95:1790".equals(id(d)) && "0200".equals(rev);
            boolean asixClassic="0B95:1790".equals(id(d)) && "0100".equals(rev);
            if(run!=null && status.equals(RtlLink.DOWN) && !asixB && !asixClassic){
                verdict.append("Нет линка. Подключите кабель и дождитесь согласования скорости.");
                out.append(verdict);
                return;
            }
            verdict.append("Конфигурация USB ").append(active).append(". ");
            if (task==Task.ASIX_STATE) {
                verdict.append(AsixPort.readState(c,d,out));
                String after=AdapterLink.read(id(d),rev,active,false,
                    (type,req,val,idx,buf,ms)->c.controlTransfer(type,req,val,idx,buf,buf.length,ms),out);
                link.setLength(0);
                link.append(after);
                out.append("PHY после проверки · ").append(after).append("\n");
                out.append("\n").append(verdict);
                return;
            }
            if (task==Task.INFO) {
                if("0200".equals(rev) && active==1){
                    byte[] mac=AsixPort.readMac(c);
                    if(mac!=null){
                        String text=AsixPort.macText(mac);
                        out.append("MAC адаптера · ").append(text).append("\n");
                        runOnUiThread(()->{if(!isDestroyed() && token==generation && present(d))macs.put(d.getDeviceName(),text);});
                    }else out.append("MAC адаптера недоступен\n");
                }
                verdict.append("Сведения получены.");
                return;
            }
            if (!present(d) || queryByte(c,0x80,8,0)!=active) {
                verdict.append("Устройство изменилось. Повторите проверку.");
                return;
            }
            if(task!=Task.CHANNELS) {
                verdict.append(trial(d,c,active,rev,raw,out,task,run));
                if(task==Task.USB_RATE)showTrialResult(verdict.toString());
                if(task!=Task.USB_RATE){
                    String after=freshLink(d,c,rev,active,raw,out,asixB);
                    link.setLength(0);
                    link.append(after);
                    out.append("PHY после проверки · ").append(after).append(" · свежее чтение\n");
                }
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
            long shutAt=System.nanoTime();
            c.close();
            out.append("\nСоединение закрыто");
            if(task==Task.USB_RATE){
                out.append(" · connection.close · ").append((System.nanoTime()-shutAt)/1000000L).append(" мс");
                boolean listed=present(d);
                out.append("\nАдаптер в списке Android · ").append(listed?"да":"нет");
                out.append("\n").append(reopen(d));
            }
        }
    }

    private String reopen(UsbDevice d){
        if(!present(d))return "Повторное открытие · адаптер отсутствует в списке";
        UsbDevice now=usb.getDeviceList().get(d.getDeviceName());
        if(now==null || !usb.hasPermission(now))return "Повторное открытие · нет устройства или разрешения";
        UsbDeviceConnection again=usb.openDevice(now);
        if(again==null)return "Повторное открытие · openDevice не удалось";
        try{
            UsbInterface target=null;
            for(int i=0;i<now.getInterfaceCount();i++){
                UsbInterface candidate=now.getInterface(i);
                if(candidate.getId()==0){target=candidate;break;}
            }
            if(target==null)return "Повторное открытие · интерфейс 0 не найден";
            boolean claimed=again.claimInterface(target,false);
            if(!claimed && forceOwn(now,revs.get(now.getDeviceName())))claimed=again.claimInterface(target,true);
            if(!claimed)return "Повторное открытие · захват интерфейса не удался";
            again.releaseInterface(target);
            return "Повторное открытие · удалось";
        }catch(RuntimeException e){
            return "Повторное открытие · ошибка";
        }finally{
            again.close();
        }
    }

    private String trial(UsbDevice d,UsbDeviceConnection c,int active,String rev,byte[] raw,StringBuilder out,Task task,CableRun run) {
        if(id(d).equals("0B95:1790")){
            if(AsixClassic.revision(rev))return classicTrial(d,c,rev,out,run,task);
            if(task==Task.ASIX_WATCH)return watchTrial(d,c,rev,out,run);
            return asixTrial(d,c,active,rev,out,run,task);
        }
        String skip="Профиль Realtek не подтверждён. Переключение пропущено.";
        if(!id(d).equals("0BDA:8153") || !"3100".equals(rev) || active!=2 || !EcmTrial.union(raw))return skip;
        UsbInterface zero=null,one=null,control=null;
        for(int k=0;k<d.getConfigurationCount();k++) {
            UsbConfiguration cfg=d.getConfiguration(k);
            if(cfg.getId()!=2)continue;
            for(int j=0;j<cfg.getInterfaceCount();j++) {
                UsbInterface i=cfg.getInterface(j);
                if(i.getId()==0 && i.getAlternateSetting()==0 && i.getInterfaceClass()==2
                        && i.getInterfaceSubclass()==6)control=i;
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
        UsbInterface idle=zero, data=one, management=control;
        UsbEndpoint input=data.getEndpoint(data.getEndpoint(0).getAddress()==129?0:1);
        UsbEndpoint output=data.getEndpoint(data.getEndpoint(0).getAddress()==2?0:1);
        EcmTrace trace=new EcmTrace();
        EcmTrial.Input source=(buffer,timeout)->{
            long start=System.nanoTime();
            int n=c.bulkTransfer(input,buffer,buffer.length,timeout);
            trace.received(buffer,n,timeout,System.nanoTime()-start);
            return n;
        };
        LanMarker.Output sink=frame->{
            int n=c.bulkTransfer(output,frame,frame.length,1200);
            trace.sent(frame,n);
            if(LinkHub.stopOnTxError && n!=frame.length)LinkHub.haltIo=true;
            return n;
        };
        EcmTrial.Input test=null;
        if (run!=null) {
            if(run.cancelled())return "Проверка остановлена.";
            byte[] mac=EcmAddress.read(raw,(index,lang,b)->c.controlTransfer(0x80,6,0x0300|index,lang,b,b.length,650));
            out.append(mac!=null?"MAC из ECM\n":"Временный MAC\n");
            test=(run.mode==CableRun.Mode.ONLINE || run.mode==CableRun.Mode.AUTH || run.mode==CableRun.Mode.PPPOE || run.mode==CableRun.Mode.SESSION)?new PppoeDiscovery(source,sink,run,mac,System::nanoTime):
                run.mode==CableRun.Mode.STATIC?run.profile.check(source,sink,run,mac):
                run.mode==CableRun.Mode.IPTV && run.profile!=null?(run.iptvAuto!=null
                    ?new IptvAutoSession(source,sink,run,mac,run.profile.local,System::nanoTime).input()
                    :run.iptvScan!=null
                    ?new IptvScanSession(source,sink,run,mac,run.profile.local,System::nanoTime).input()
                    :new IptvSession(source,sink,run,mac,run.profile.local,System::nanoTime).input()):
                new Dhcp(source,sink,run,mac,System::nanoTime);
            if(run.mode==CableRun.Mode.OPERATOR){
                Dhcp dhcp=(Dhcp)test;
                test=new OperatorScan(dhcp,new PppoeDiscovery(source,sink,run,mac,System::nanoTime),run);
            }
        } else if(task==Task.PC) test=new LanMarker(source,sink);
        EcmTrial.Input selected=test;
        if(selected!=null && run!=null)test=new EcmTrial.Input(){
            public int read(byte[] buffer,int timeout){
                boolean claimed=false;
                try{
                    try{
                        claimed=management!=null && c.claimInterface(management,false);
                        if(claimed){
                            // CDC ECM SET_ETHERNET_PACKET_FILTER: directed and broadcast.
                            int filter=run!=null && run.mode==CableRun.Mode.IPTV?0x0e:0x0c;
                            int rc=c.controlTransfer(0x21,0x43,filter,0,null,0,600);
                            out.append(" · ECM filter 0x").append(Integer.toHexString(filter)).append("=").append(rc==0?"OK":"отказ");
                        }else out.append(" · ECM filter недоступен");
                    }catch(RuntimeException e){out.append(" · ECM filter не установлен");}
                    return selected.read(buffer,timeout);
                }finally{
                    if(claimed)out.append(" · IF0 release=").append(c.releaseInterface(management));
                }
            }
            public String summary(){return selected.summary();}
        };
        try{return EcmTrial.run(new EcmTrial.Port(){
            public boolean claim(){return c.claimInterface(idle,false);}
            public int current(){return queryByte(c,0x81,10,1);}
            public boolean select(int alt){return c.setInterface(alt==0?idle:data);}
            public boolean release(){return c.releaseInterface(idle);}
        },out,test);}finally{if(selected!=null)out.append(trace.report());}
    }
    private String freshLink(UsbDevice d,UsbDeviceConnection c,String rev,int active,byte[] raw,StringBuilder out,boolean asixB){
        String after=AdapterLink.read(id(d),rev,active,active==2 && EcmTrial.union(raw),
            (type,req,val,idx,buf,ms)->c.controlTransfer(type,req,val,idx,buf,buf.length,ms),out);
        if(!asixB || after.contains("Мбит/с"))return after;
        out.append("После освобождения USB линк может вернуться сам. Ждём ограниченное автосогласование.\n");
        for(int i=0;i<8;i++){
            try{Thread.sleep(500);}catch(InterruptedException e){Thread.currentThread().interrupt();return after;}
            after=AdapterLink.read(id(d),rev,active,false,
                (type,req,val,idx,buf,ms)->c.controlTransfer(type,req,val,idx,buf,buf.length,ms),out);
            if(after.contains("Мбит/с")){
                out.append("Линк вернулся без переподключения USB.\n");
                return after;
            }
        }
        out.append("Линк не вернулся за ограниченное ожидание.\n");
        return after;
    }
    private String journalModel(UsbDevice d){
        if(id(d).equals("0B95:1790")){
            String rev=revs.get(d.getDeviceName());
            return rev==null?"ASIX":AsixGuard.model(rev);
        }
        return Probe.family(d.getVendorId(),d.getProductId());
    }
    private void asixDiag(UsbDevice d,Task task){
        if(!forceOwn(d,revs.get(d.getDeviceName()))){
            log("Включите экспериментальный захват и повторите.");
            return;
        }
        read(d,task);
    }
    private String completeJournal(){
        flushJournal();
        String stored=trial==null?"":trial.full();
        String body=JournalExport.pendingAndStored(stored,LinkHub.lastJournal);
        if(body.contains("NetScan "+BuildConfig.VERSION_NAME))return body;
        return JournalExport.header(BuildConfig.VERSION_NAME,BuildConfig.VERSION_CODE,"журнал",time(),"","экспорт",body)+body;
    }
    private void copyLastTrial(){
        String text=JournalExport.lastTrial(completeJournal());
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("NetScan",text));
        Toast.makeText(this,text.isEmpty()?"Журнал пуст":"Последнее испытание скопировано",Toast.LENGTH_SHORT).show();
    }
    private void exportJournal(boolean share){
        final String full=completeJournal();
        EXPORT.execute(()->{
            java.io.File file=new java.io.File(getCacheDir(),"netscan-journal.txt");
            try(java.io.FileOutputStream out=new java.io.FileOutputStream(file)){
                out.write(full.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                android.net.Uri uri=ApkCleanup.publish(this,file,"netscan-journal-"+System.currentTimeMillis()+".txt");
                runOnUiThread(()->{
                    if(isDestroyed())return;
                    Toast.makeText(this,"Журнал сохранён: Загрузки/NetScan",Toast.LENGTH_LONG).show();
                    if(share)startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND)
                        .setType("text/plain").putExtra(Intent.EXTRA_STREAM,uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),"Поделиться журналом"));
                });
            }catch(Exception ignored){
                java.io.File fallback=new java.io.File(getExternalFilesDir(null),"netscan-journal.txt");
                try(java.io.FileOutputStream out=new java.io.FileOutputStream(fallback)){
                    out.write(full.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    runOnUiThread(()->{if(!isDestroyed())Toast.makeText(this,"Журнал сохранён: "+fallback.getAbsolutePath(),Toast.LENGTH_LONG).show();});
                }catch(Exception second){
                    runOnUiThread(()->{if(!isDestroyed())Toast.makeText(this,"Не удалось сохранить журнал",Toast.LENGTH_LONG).show();});
                }
            }
        });
    }
    private void holdScreen(boolean keep){
        if(getWindow()==null)return;
        if(keep)getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    private void watchUsb(UsbDevice d){
        if(!forceOwn(d,revs.get(d.getDeviceName()))){log("Включите экспериментальный захват и повторите.");return;}
        read(d,Task.ASIX_WATCH);
        if(activeRun!=null)activeRun.keepAcrossPause=true;
    }
    private String watchTrial(UsbDevice d,UsbDeviceConnection c,String rev,StringBuilder out,CableRun run){
        if(!AsixPort.revision(rev))return "Это AX88179, не AX88179B. Драйвер для этой ревизии в сборке не включён.";
        if(run==null)return "Наблюдение не запущено.";
        applyRxChoice();
        out.append("Режим приёма · ").append(rxChoice.label()).append("\n");
        AsixPort port=AsixPort.attach(c,d,forceOwn(d,rev),false,out,AsixPort.Step.WATCH);
        if(port==null)return "Не удалось открыть AX88179B для наблюдения.";
        try{
            out.append("Наблюдение без DHCP, PPPoE и VPN.\n");
            String result=port.watch(run,()->usb.getDeviceList().size());
            out.append(port.diag);
            return result;
        }finally{
            port.close();
            out.append("Интерфейс USB освобождён\n");
        }
    }
    private String classicIptv(UsbDevice d,UsbDeviceConnection c,StringBuilder out,CableRun run){
        boolean system=monitor!=null && monitor.connected();
        if(system && !LinkHub.forceAutonomous)
            return "Штатный Ethernet не перехватывается. Для своего драйвера включите инженерный автономный режим.";
        if(run==null || run.mode!=CableRun.Mode.IPTV)return "Проверка IPTV не запускалась.";
        if(run.cancelled())return "Проверка остановлена.";
        AsixClassic port=AsixClassic.attach(c,d,true,false,out);
        if(port==null)return "Не удалось открыть AX88179 для IPTV.";
        try{
            out.append("MAC адаптера · ").append(AsixPort.macText(port.mac)).append("\n");
            macs.put(d.getDeviceName(),AsixPort.macText(port.mac));
            if(!AsixGuard.networkAllowed(port.link))
                return "Физический линк не восстановлен. Сетевой обмен не запускался.";
            EcmTrial.Input test=run.profile!=null
                ?(run.iptvAuto!=null
                    ?new IptvAutoSession(port.input(),port.output(),run,port.mac,run.profile.local,System::nanoTime).input()
                    :run.iptvScan!=null
                    ?new IptvScanSession(port.input(),port.output(),run,port.mac,run.profile.local,System::nanoTime).input()
                    :new IptvSession(port.input(),port.output(),run,port.mac,run.profile.local,System::nanoTime).input())
                :new Dhcp(port.input(),port.output(),run,port.mac,System::nanoTime);
            return port.run(test);
        }finally{
            port.close();
            out.append("Интерфейс USB освобождён\n");
        }
    }
    private String classicTrial(UsbDevice d,UsbDeviceConnection c,String rev,StringBuilder out,CableRun run,Task task){
        if(!AsixClassic.revision(rev))return "Ревизия не AX88179.";
        if(task==Task.IPTV)return classicIptv(d,c,out,run);
        if(task!=Task.USB_RATE)return "Для AX88179 в этой сборке доступно только испытание USB без VPN.";
        if(!experimental)return "Включите экспериментальный захват. Штатный Ethernet не переключается сам.";
        if(run==null || run.mode!=CableRun.Mode.RATE)return "Обмен не запускался.";
        if(run.cancelled())return "Проверка остановлена.";
        AsixClassic port=AsixClassic.attach(c,d,experimental,false,out);
        if(port==null)return experimental
            ?"Не удалось открыть AX88179 даже с экспериментальным захватом."
            :"Обычный захват USB отклонён. Включите экспериментальный захват и повторите.";
        try{
            out.append("MAC адаптера · ").append(AsixPort.macText(port.mac)).append("\n");
            macs.put(d.getDeviceName(),AsixPort.macText(port.mac));
            if(!AsixGuard.networkAllowed(port.link))
                return "Физический линк не восстановлен. Сетевой обмен не запускался.";
            String result=port.run(new Dhcp(port.input(),port.output(),run,port.mac,System::nanoTime));
            out.append(port.rateReport());
            showTrialResult(result+"\n"+port.rateReport());
            return result;
        }finally{
            port.close();
            out.append("Интерфейс USB освобождён\n");
            out.append(port.diag);
        }
    }
    private void applyRxChoice(){
        LinkHub.xferMode=rxChoice.mode;
        LinkHub.asyncRx=rxChoice.async;
        LinkHub.rxSlots=rxChoice.depth;
        LinkHub.rxRecover=rxChoice.recover;
    }
    private CompatPolicy.Mode compat(UsbDevice d,String rev){
        boolean system=monitor!=null && monitor.connected();
        int vendor=d==null?0:d.getVendorId();
        int product=d==null?0:d.getProductId();
        return CompatPolicy.mode(vendor,product,rev,Build.MANUFACTURER,Build.MODEL,Build.DEVICE,Build.VERSION.SDK_INT,system);
    }
    private boolean forceOwn(UsbDevice d,String rev){
        if(d==null)return experimental;
        CompatPolicy.Mode mode=compat(d,rev);
        if(CompatPolicy.forceClaim(d.getVendorId(),d.getProductId(),rev,mode))return true;
        return experimental;
    }
    private void limited(){
        Toast.makeText(this,CompatPolicy.LIMITED,Toast.LENGTH_LONG).show();
        log(CompatPolicy.LIMITED);
    }
    private boolean allowTask(UsbDevice d,Task task){
        String rev=d==null?null:revs.get(d.getDeviceName());
        if(CompatPolicy.allowed(compat(d,rev),task==null?null:task.name()))return true;
        limited();
        return false;
    }
    private String asixTrial(UsbDevice d,UsbDeviceConnection c,int active,String rev,StringBuilder out,CableRun run){
        return asixTrial(d,c,active,rev,out,run,null);
    }
    private String asixTrial(UsbDevice d,UsbDeviceConnection c,int active,String rev,StringBuilder out,CableRun run,Task task){
        if(!AsixPort.revision(rev))return "Это AX88179, не AX88179B. Драйвер для этой ревизии в сборке не включён.";
        if(task==Task.IPTV)return IptvMeter.unavailable()+"Ограниченный режим AX88179B не менялся.";
        if(active!=1)return "Нужна конфигурация USB 1.";
        if(run!=null && run.cancelled())return "Проверка остановлена.";
        applyRxChoice();
        out.append("Режим приёма · ").append(rxChoice.label()).append("\n");
        boolean force=forceOwn(d,rev);
        if(task==Task.ASIX_CLAIM)return AsixPort.diagnose(c,d,force,AsixPort.Step.CLAIM,out);
        if(task==Task.ASIX_RECOVER)return AsixPort.diagnose(c,d,force,AsixPort.Step.RECOVER,out);
        AsixPort port=AsixPort.attach(c,d,force,false,out);
        if(port==null){
            if(out.toString().contains("физический линк не восстановлен"))
                return "Физический линк не восстановлен. Сетевой обмен не запускался.";
            return force
                ?"Не удалось открыть AX88179B даже с экспериментальным захватом."
                :"Обычный захват USB отклонён. Включите экспериментальный захват и повторите.";
        }
        try{
            String mac=AsixPort.macText(port.mac);
            out.append("MAC адаптера · ").append(mac).append("\n");
            macs.put(d.getDeviceName(),mac);
            if(!AsixGuard.networkAllowed(port.link))
                return "Физический линк не восстановлен. Сетевой обмен не запускался.";
            EcmTrial.Input source=port.input();
            LanMarker.Output sink=port.output();
            EcmTrial.Input test;
            if(task==Task.ASIX_FRAMES){
                CableRun frames=new CableRun(CableRun.Mode.OFFER,stage->{},null,"");
                test=new Dhcp(source,sink,frames,port.mac,System::nanoTime);
                return port.run(test);
            }
            if(run==null)return "Обмен не запускался.";
            if(run.mode==CableRun.Mode.ONLINE || run.mode==CableRun.Mode.AUTH || run.mode==CableRun.Mode.PPPOE || run.mode==CableRun.Mode.SESSION)
                test=new PppoeDiscovery(source,sink,run,port.mac,System::nanoTime);
            else if(run.mode==CableRun.Mode.STATIC)test=run.profile.check(source,sink,run,port.mac);
            else test=new Dhcp(source,sink,run,port.mac,System::nanoTime);
            if(run.mode==CableRun.Mode.OPERATOR){
                Dhcp dhcp=(Dhcp)test;
                test=new OperatorScan(dhcp,new PppoeDiscovery(source,sink,run,port.mac,System::nanoTime),run);
            }
            if(task==Task.USB_RATE)port.snapshotDuringTrial("во время нагрузочного испытания · начало");
            String result=port.run(test);
            if(task==Task.USB_RATE)port.snapshotDuringTrial("во время нагрузочного испытания · конец");

            if(run.marks!=null)out.append(run.marks.report());
            if(task==Task.USB_RATE)out.append(port.rateReport());
            if(task==Task.USB_RATE)showTrialResult(result+"\n"+port.rateReport());
            return result;
        }finally{
            port.close();
            out.append("Интерфейс USB освобождён\n");
            if(task==Task.USB_RATE)out.append(port.diag);
        }
    }
    private void showTrialResult(String text){
        if(text==null || text.isEmpty())return;
        runOnUiThread(()->{
            if(isDestroyed() || isFinishing())return;
            earlyResult=text;
            log(text);
            displayStage(LinkHub.releasing?LinkHub.releaseText(System.nanoTime()):"Испытание закончено. Освобождаем USB…");
            scan();
        });
    }
}

