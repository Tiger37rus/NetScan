package ru.treenota.netscan;

import android.app.*;
import android.content.*;
import android.view.*;
import android.widget.*;
import android.text.InputType;
import java.util.*;
import java.util.function.Consumer;
import java.util.concurrent.*;

final class PppoeProfiles {
    private static final Executor IO=Executors.newSingleThreadExecutor();
    private final Activity host;
    private final SharedPreferences prefs;
    private final Consumer<String> probe;
    private final java.util.function.BiConsumer<String,PppLogin> connect;
    private final boolean diagnostic;
    PppoeProfiles(Activity host,Consumer<String> probe){this(host,probe,null,false);}
    PppoeProfiles(Activity host,Consumer<String> probe,java.util.function.BiConsumer<String,PppLogin> connect){
        this(host,probe,connect,false);
    }
    PppoeProfiles(Activity host,Consumer<String> probe,java.util.function.BiConsumer<String,PppLogin> connect,boolean diagnostic){
        this.connect=connect;
        this.diagnostic=diagnostic;
        this.host=host;this.probe=probe;
        prefs=host.getSharedPreferences("pppoe_profiles",Context.MODE_PRIVATE);
    }
    void show(){
        List<String> names=new ArrayList<>(prefs.getAll().keySet());
        names.remove("preferred");
        Collections.sort(names,String.CASE_INSENSITIVE_ORDER);
        List<String> rows=new ArrayList<>();
        if(probe!=null)rows.add("Проверить линию без профиля");
        rows.add("＋  Новый профиль");
        int offset=rows.size();
        for(String name:names)rows.add("Профиль · "+name);
        themed().setTitle("PPPoE").setItems(rows.toArray(new String[0]),(d,i)->{
            if(i>=offset)load(names.get(i-offset));
            else if(i==offset-1)edit(null,new String[]{"","",""});
            else probe.accept("");
        }).setNegativeButton("Закрыть",null).show();
    }
    private AlertDialog.Builder themed(){
        boolean night=(host.getResources().getConfiguration().uiMode & 48)==32;
        return FormStyle.dialog(host,night);
    }
    private void load(String name){
        IO.execute(()->{
            try{
                String[] data=PppoeVault.open(PppoeVault.key(false),name,prefs.getString(name,""));
                post(()->edit(name,data));
            }catch(Exception e){post(()->remove(name,"Не удалось открыть профиль. Удалить его?",null));}
        });
    }
    private void post(Runnable action){
        host.runOnUiThread(()->{if(!host.isDestroyed() && !host.isFinishing())action.run();});
    }
    private void remove(String name,String title,Dialog parent){
        themed().setTitle(title).setNegativeButton("Отмена",null)
            .setPositiveButton("Удалить",(d,i)->{
                prefs.edit().remove(name).apply();
                if(parent!=null)parent.dismiss();
                show();
            }).show();
    }
    private void edit(String old,String[] data){
        ScrollView scroll=new ScrollView(host);
        LinearLayout form=new LinearLayout(host);
        form.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(20*host.getResources().getDisplayMetrics().density);
        form.setPadding(pad,pad/2,pad,0);
        form.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        scroll.addView(form);
        String saved=prefs.getString("preferred","");
        String[] preferred=saved.split("\n",-1);
        String[] labels={"Название профиля","Логин","Пароль","Имя сервиса (необязательно)","Предпочтительный AC-Name","MAC концентратора (необязательно)"};
        EditText[] fields=new EditText[6];
        CheckBox remember=new CheckBox(host);
        remember.setSaveEnabled(false);
        remember.setText("Сохранить пароль на этом устройстве");
        remember.setChecked(!data[1].isEmpty());
        for(int i=0;i<6;i++){
            boolean night=(host.getResources().getConfiguration().uiMode & 48)==32;
            int ink=night?0xffedf5ff:0xff142942;
            TextView label=new TextView(host);label.setText(labels[i]);label.setTextColor(ink);form.addView(label);
            EditText f=fields[i]=new EditText(host);
            f.setSingleLine();f.setSaveEnabled(false);
            f.setTextColor(ink);f.setHintTextColor(night?0xff98aabc:0xff66788c);
            f.setInputType(InputType.TYPE_CLASS_TEXT | (i==2?InputType.TYPE_TEXT_VARIATION_PASSWORD:InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
            f.setText(i==0?old:i<4?data[i-1]:preferred.length>i-4?preferred[i-4]:"");FormStyle.input(f);form.addView(f);
            if(i==2)form.addView(remember);
        }
        CheckBox reveal=new CheckBox(host);
        reveal.setText("Показать пароль");
        reveal.setSaveEnabled(false);
        reveal.setOnCheckedChangeListener((button,checked)->{
            fields[2].setTransformationMethod(checked?null:android.text.method.PasswordTransformationMethod.getInstance());
            fields[2].setSelection(fields[2].length());
        });
        Button advanced=new Button(host);
        advanced.setAllCaps(false);
        advanced.setText("Дополнительные параметры  ▾");
        form.addView(reveal,form.indexOfChild(remember));
        int firstExtra=form.indexOfChild(fields[3])-1;
        form.addView(advanced,firstExtra);
        int limit=form.getChildCount();
        for(int i=firstExtra+1;i<limit;i++)form.getChildAt(i).setVisibility(View.GONE);
        advanced.setOnClickListener(v->{
            boolean expand=fields[3].getVisibility()!=View.VISIBLE;
            for(int i=firstExtra+1;i<limit;i++)form.getChildAt(i).setVisibility(expand?View.VISIBLE:View.GONE);
            advanced.setText(expand?"Скрыть параметры  ▴":"Дополнительные параметры  ▾");
        });
        TextView info=new TextView(host);
        info.setText("Оставьте сервис пустым, если оператор его не указал. «Проверить» не отправляет логин и пароль. Изменения сохраняются только кнопкой «Сохранить».");
        form.addView(info);
        Button delete=new Button(host);
        if(old!=null){delete.setAllCaps(false);delete.setTextColor(0xffda5963);delete.setBackgroundColor(0);delete.setText("Удалить профиль");form.addView(delete);}
        AlertDialog.Builder builder=themed().setTitle(old==null?"Новый профиль PPPoE":"Изменить PPPoE").setView(scroll)
            .setPositiveButton("Сохранить",null).setNegativeButton("Назад",(d,i)->show());
        if(probe!=null)builder.setNeutralButton("Проверить",null);
        AlertDialog dialog=builder.create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if(connect!=null){
            Button start=new Button(host);
            start.setText(diagnostic?"Проверить подключение к линии":"Подключиться по PPPoE");
            form.addView(start,form.indexOfChild(info)+1);
            start.setOnClickListener(v->{
                String login=fields[1].getText().toString().trim();
                String pass=fields[2].getText().toString();
                String service=fields[3].getText().toString().trim();
                if(login.isEmpty() || login.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>255){
                    fields[1].setError("Логин от 1 до 255 байт");return;
                }
                if(pass.isEmpty() || pass.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>255){
                    fields[2].setError("Пароль от 1 до 255 байт");return;
                }
                if(service.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>255){
                    fields[3].setError("До 255 байт");return;
                }
                String ac=fields[4].getText().toString().trim();
                String mac=fields[5].getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
                if(ac.length()>96){if(fields[3].getVisibility()!=View.VISIBLE)advanced.performClick();fields[4].setError("До 96 символов");return;}
                if(!mac.isEmpty() && !mac.matches("[0-9a-f]{2}(:[0-9a-f]{2}){5}")){
                    fields[5].setError("Формат aa:bb:cc:dd:ee:ff");return;
                }
                prefs.edit().putString("preferred",ac+"\n"+mac).apply();
                CheckBox pap=new CheckBox(host);
                pap.setText("Разрешить PAP для этого входа. Пароль передаётся открытым текстом.");
                themed().setTitle("Войти в сеть PPPoE?")
                    .setMessage(diagnostic
                        ?"Проверка подключения к линии. Интернет телефону не предоставляется. Сессия завершится после проверки. Пароль в журнал не записывается."
                        :"Используйте только доверенную линию провайдера. CHAP-MD5 включён. Сеанс действует внутри NetScan до отключения или сворачивания.")
                    .setView(pap).setNegativeButton("Отмена",null)
                    .setPositiveButton("Войти",(d,i)->{
                        dialog.dismiss();
                        connect.accept(service,new PppLogin(login,pass,pap.isChecked()));
                    }).show();
            });
        }
        dialog.show();
        delete.setOnClickListener(v->remove(old,"Удалить профиль?",dialog));
        for(int id:new int[]{DialogInterface.BUTTON_POSITIVE,DialogInterface.BUTTON_NEUTRAL}){
            if(id==DialogInterface.BUTTON_NEUTRAL && probe==null)continue;
            dialog.getButton(id).setOnClickListener(v->{
                String name=fields[0].getText().toString().trim();
                String login=fields[1].getText().toString().trim();
                String pass=remember.isChecked()?fields[2].getText().toString():"";
                String service=fields[3].getText().toString().trim();
                String ac=fields[4].getText().toString().trim();
                String mac=fields[5].getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
                if(service.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>255){
                    fields[3].setError("До 255 байт");return;
                }
                if(ac.length()>96){if(fields[3].getVisibility()!=View.VISIBLE)advanced.performClick();fields[4].setError("До 96 символов");return;}
                if(!mac.isEmpty() && !mac.matches("[0-9a-f]{2}(:[0-9a-f]{2}){5}")){
                    fields[5].setError("Формат aa:bb:cc:dd:ee:ff");return;
                }
                prefs.edit().putString("preferred",ac+"\n"+mac).apply();
                if(id==DialogInterface.BUTTON_NEUTRAL){dialog.dismiss();probe.accept(service);return;}
                if(name.isEmpty() || name.length()>48){fields[0].setError("От 1 до 48 символов");return;}
                if(!name.equals(old) && prefs.contains(name)){fields[0].setError("Название занято");return;}
                if(login.isEmpty()){fields[1].setError("Введите логин");return;}
                if(remember.isChecked() && pass.isEmpty()){fields[2].setError("Введите пароль или снимите отметку");return;}
                dialog.dismiss();
                IO.execute(()->{
                    try{
                        String value=PppoeVault.seal(PppoeVault.key(true),name,login,pass,service);
                        SharedPreferences.Editor e=prefs.edit();
                        if(old!=null && !old.equals(name))e.remove(old);
                        if(!e.putString(name,value).commit())throw new java.io.IOException();
                        post(this::show);
                    }catch(Exception ex){post(()->Toast.makeText(host,"Не удалось сохранить защищённый профиль",Toast.LENGTH_LONG).show());}
                });
            });
        }
    }
}
