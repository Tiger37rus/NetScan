package ru.treenota.netscan;

import android.graphics.*;
import android.graphics.drawable.Drawable;

// All icons share a 24 dp grid.
final class NavIcon extends Drawable {
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    final int kind;
    NavIcon(int kind,int color){
        this.kind=kind;p.setColor(color);p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.8f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
    }
    private void line(Canvas c,float x,float y,float a,float b){c.drawLine(x,y,a,b,p);}
    public void draw(Canvas c){
        c.save();c.translate(getBounds().left,getBounds().top);
        c.scale(getBounds().width()/24f,getBounds().height()/24f);
        switch(kind){
            case 0:
                for(int x:new int[]{3,14})for(int y:new int[]{3,14})c.drawRoundRect(x,y,x+7,y+7,2,2,p);
                break;
            case 1:
                c.drawRoundRect(8,2,16,8,2,2,p);line(c,12,8,12,12);
                line(c,5,12,19,12);line(c,5,12,5,16);line(c,19,12,19,16);
                c.drawRoundRect(2,16,8,22,2,2,p);c.drawRoundRect(16,16,22,22,2,2,p);break;
            case 2:
                Path path=new Path();path.moveTo(2,13);path.lineTo(7,13);path.lineTo(10,4);
                path.lineTo(14,20);path.lineTo(17,11);path.lineTo(22,11);c.drawPath(path,p);break;
            case 3:
                for(int y=5;y<=19;y+=7){
                    int x=y==12?8:16;line(c,3,y,x-2.5f,y);line(c,x+2.5f,y,21,y);c.drawCircle(x,y,2.5f,p);
                }break;
            case 4:
                Path port=new Path();port.moveTo(3,4);port.lineTo(21,4);port.lineTo(21,16);
                port.lineTo(16,16);port.lineTo(16,20);port.lineTo(8,20);port.lineTo(8,16);
                port.lineTo(3,16);port.close();c.drawPath(port,p);
                for(int i=6;i<21;i+=3)line(c,i,5,i,9);break;
            default:line(c,9,6,15,12);line(c,15,12,9,18);
        }
        c.restore();
    }
    public void setAlpha(int a){p.setAlpha(a);}
    public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
    public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
