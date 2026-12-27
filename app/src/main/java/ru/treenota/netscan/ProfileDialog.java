package ru.treenota.netscan;

import android.app.*;
import android.content.*;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;

final class ProfileDialog {
    private final Activity host;
    private final SharedPreferences store;
    private final Consumer<StaticProfile> check;
    ProfileDialog(Activity host,Consumer<StaticProfile> check){
        this.host=host;
        this.check=check;
        store=host.getSharedPreferences("ipv4_profiles",Context.MODE_PRIVATE);
    }
    void show(){
        List<String> names=new ArrayList<>(store.getAll().keySet());
        Collections.sort(names,String.CASE_INSENSITIVE_ORDER);
        names.add(0,"＋  Новый профиль");
        themed().setTitle("Статический IPv4")
            .setItems(names.toArray(new String[0]),(d,i)->{
                if(i==0 || check==null){edit(i==0?null:names.get(i));return;}
                String name=names.get(i);
                StaticProfile p;
                try {p=new StaticProfile(name,store.getString(name,""));}
                catch(IllegalArgumentException ex){edit(name);return;}
                String[] fields=p.encoded.split(";",-1);
                themed().setTitle(name)
                    .setMessage("IPv4  "+fields[0]+"\nМаска  "+fields[1]+"\nШлюз  "+fields[2]
                        +"\nDNS  "+(fields[3].isEmpty()?"не задан":fields[3])
                        +"\n\nИспользуйте только выделенный вам адрес. Подключение направит трафик приложений через NetScan.")
                    .setPositiveButton("Подключить",(dialog,n)->check.accept(p))
                    .setNeutralButton("Изменить",(dialog,n)->edit(name))
                    .setNegativeButton("Назад",(dialog,n)->show()).show();
            })
            .setNegativeButton("Закрыть",null).show();
    }
    private AlertDialog.Builder themed(){
        boolean night=(host.getResources().getConfiguration().uiMode & 48)==32;
        return new AlertDialog.Builder(host,night?android.R.style.Theme_Material_Dialog_Alert:android.R.style.Theme_Material_Light_Dialog_Alert);
    }
    private void edit(String old){
        ScrollView scroll=new ScrollView(host);
        LinearLayout form=new LinearLayout(host);
        scroll.addView(form);
        form.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(20*host.getResources().getDisplayMetrics().density);
        form.setPadding(pad,pad/2,pad,0);
        boolean night=(host.getResources().getConfiguration().uiMode & 48)==32;
        int ink=night?0xffedf5ff:0xff142942;
        TextView note=new TextView(host);
        note.setText(check==null?"Здесь можно подготовить профиль. Сетью управляет Android.":
            "Укажите свободный адрес и маску. Шлюз и DNS можно оставить пустыми. Пустые поля не заполняются сами. Системная сеть Android не меняется.");
        note.setTextColor(ink);
        form.addView(note);
        String[] captions={"Название","IPv4","Маска подсети","Шлюз (необязательно)","DNS 1 (необязательно)","DNS 2 (необязательно)"};
        String[] data=(old==null?";255.255.255.0;;;":store.getString(old,"")).split(";",-1);
        EditText[] fields=new EditText[6];
        for(int i=0;i<6;i++){
            TextView label=new TextView(host);
            label.setText(captions[i]);
            label.setTextColor(ink);
            form.addView(label);
            EditText field=fields[i]=new EditText(host);
            field.setSingleLine();
            field.setTextColor(ink);
            field.setHintTextColor(night?0xff98aabc:0xff66788c);
            if(i>0)field.setKeyListener(android.text.method.DigitsKeyListener.getInstance("0123456789."));
            field.setText(i==0?old:data.length==5?data[i-1]:"");
            form.addView(field);
        }
        TextView error=new TextView(host);
        error.setTextColor(0xffc62828);
        form.addView(error);
        AlertDialog.Builder builder=themed().setTitle("Профиль IPv4")
            .setView(scroll).setPositiveButton("Сохранить",null).setNegativeButton("Назад",(d,i)->show());
        if(check!=null)builder.setNeutralButton("Подключить",null);
        if(old!=null){
            Button delete=new Button(host);
            delete.setText("Удалить профиль");
            form.addView(delete);
        }
        AlertDialog dialog=builder.show();
        if(old!=null)form.getChildAt(form.getChildCount()-1).setOnClickListener(v->
            themed().setTitle("Удалить «"+old+"»?")
                .setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,i)->{
                    store.edit().remove(old).apply();dialog.dismiss();show();
                }).show());
        for(int which:new int[]{AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEUTRAL}){
            if(which==AlertDialog.BUTTON_NEUTRAL && check==null)continue;
            dialog.getButton(which).setOnClickListener(v->{
                String[] values=new String[5];
                for(int i=0;i<5;i++)values[i]=fields[i+1].getText().toString().trim();
                try{
                    StaticProfile p=new StaticProfile(fields[0].getText().toString(),String.join(";",values));
                    if(which==AlertDialog.BUTTON_NEUTRAL){dialog.dismiss();check.accept(p);return;}
                    if(!p.name.equals(old) && store.contains(p.name))throw new IllegalArgumentException("Название уже занято");
                    SharedPreferences.Editor editor=store.edit();
                    if(old!=null && !old.equals(p.name))editor.remove(old);
                    editor.putString(p.name,p.encoded).apply();
                    dialog.dismiss();show();
                }catch(IllegalArgumentException ex){
                    error.setText(ex.getMessage());scroll.post(()->scroll.smoothScrollTo(0,form.getHeight()));
                }
            });
        }
    }
}
