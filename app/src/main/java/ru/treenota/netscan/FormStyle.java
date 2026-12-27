package ru.treenota.netscan;

import android.graphics.drawable.GradientDrawable;
import android.widget.*;

final class FormStyle {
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
