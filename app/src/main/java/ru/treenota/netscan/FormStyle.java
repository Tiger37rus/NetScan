package ru.treenota.netscan;

import android.graphics.drawable.GradientDrawable;
import android.widget.*;
import android.app.*;
import android.view.*;
import android.graphics.drawable.InsetDrawable;

final class FormStyle {
    static AlertDialog.Builder dialog(Activity host,boolean night){
        int theme=night?android.R.style.Theme_Material_Dialog_Alert:android.R.style.Theme_Material_Light_Dialog_Alert;
        return new AlertDialog.Builder(host,theme){
            @Override public AlertDialog create(){
                AlertDialog sheet=super.create();
                float d=host.getResources().getDisplayMetrics().density;
                GradientDrawable bg=new GradientDrawable();
                bg.setColor(night?0xff162538:0xffffffff);
                bg.setCornerRadius(20*d);
                Window window=sheet.getWindow();
                if(window!=null)window.setBackgroundDrawable(new InsetDrawable(bg,Math.round(10*d)));
                sheet.setOnShowListener(ignored->{
                    for(int id:new int[]{-1,-2,-3}){
                        Button b=sheet.getButton(id);
                        if(b==null)continue;
                        b.setAllCaps(false);
                        b.setTextColor(night?0xff91caff:0xff1259ad);
                        b.setMinHeight(Math.round(48*d));
                    }
                });
                return sheet;
            }
        };
    }
    static void input(EditText field){
        float unit=field.getResources().getDisplayMetrics().density;
        boolean night=(field.getResources().getConfiguration().uiMode & 48)==32;
        GradientDrawable box=new GradientDrawable();
        box.setCornerRadius(10*unit);
        box.setColor(night?0xff182434:0xfff4f7fb);
        box.setStroke(Math.max(1,Math.round(unit)),night?0xff48607c:0xffafc0d4);
        field.setBackground(box);
        field.setTextSize(16);
        field.setMinHeight(Math.round(48*unit));
        int pad=Math.round(12*unit);
        field.setPadding(pad,pad/2,pad,pad/2);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.setMargins(0,pad/2,0,pad);
        field.setLayoutParams(lp);
    }
}
