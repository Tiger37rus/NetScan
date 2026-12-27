package ru.treenota.netscan;

import android.content.Context;
import android.graphics.*;
import android.view.Gravity;
import android.widget.*;

final class OperatorBadge {
    static boolean identified(String title){
        return title!=null && title.contains(" · ")
            && !"Оператор не определён".equals(title)
            && !"Несколько возможных операторов".equals(title)
            && !"Локальная сеть".equals(title);
    }

    static boolean render(LinearLayout parent,String line,boolean dark,boolean system){
        OperatorBook book=OperatorBook.current;
        String brand=book.brand(line);
        if(brand==null)return false;
        int split=line.lastIndexOf(" · по ");
        String name=line.substring("Возможно, ".length(),split);
        boolean ac=line.endsWith("AC-Name");
        String detail=ac?"PPPoE · AC-Name · Средняя уверенность":
                (system?"IP Android":"DHCP")+" · "+line.substring(split+6).replace("подсети ","подсеть ")+" · Низкая уверенность";
        paint(parent,brand,name,detail,dark);
        return true;
    }

    static boolean renderIdentified(LinearLayout parent,String title,String confidence,boolean dark){
        if(!identified(title))return false;
        OperatorBook book=OperatorBook.current;
        String brand=book.brandOfTitle(title);
        if(brand==null || brand.isEmpty())brand=title;
        String detail=confidence==null || confidence.isEmpty()?"":
            confidence.substring(0,1).toUpperCase()+confidence.substring(1)+" уверенность";
        paint(parent,brand,title,detail,dark);
        return true;
    }

    private static void paint(LinearLayout parent,String brand,String name,String detail,boolean dark){
        OperatorBook book=OperatorBook.current;
        Context ctx=parent.getContext();
        float density=ctx.getResources().getDisplayMetrics().density;
        int gap=Math.round(12*density),size=Math.round(48*density);
        LinearLayout row=new LinearLayout(ctx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0,gap,0,gap);
        byte[] bytes=book.logo(brand);
        Bitmap bitmap=bytes==null?null:BitmapFactory.decodeByteArray(bytes,0,bytes.length);
        android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(14*density);
        bg.setColor(bitmap!=null?Color.WHITE:dark?0xff23465c:0xffe6f1ff);
        if(bitmap!=null){
            ImageView image=new ImageView(ctx);
            image.setImageBitmap(bitmap);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            image.setBackground(bg);
            row.addView(image,size,size);
        }else{
            TextView initials=new TextView(ctx);
            initials.setText(OperatorBook.initials(brand));
            initials.setTextColor(dark?0xffa4def7:0xff245383);
            initials.setTypeface(Typeface.DEFAULT_BOLD);
            initials.setGravity(Gravity.CENTER);
            initials.setBackground(bg);
            row.addView(initials,size,size);
        }
        LinearLayout text=new LinearLayout(ctx);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setPadding(gap,0,0,0);
        TextView title=new TextView(ctx),source=new TextView(ctx);
        title.setText(name);
        title.setTextSize(18);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(dark?0xffedf6ff:0xff142e46);
        source.setText(detail);
        source.setTextSize(13);
        source.setTextColor(dark?0xffb3c9dc:0xff455f75);
        text.addView(title);
        text.addView(source);
        row.addView(text,new LinearLayout.LayoutParams(0,-2,1));
        parent.addView(row,new LinearLayout.LayoutParams(-1,-2));
    }
}
