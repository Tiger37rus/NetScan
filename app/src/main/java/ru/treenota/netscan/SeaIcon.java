package ru.treenota.netscan;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** NetScan controls in a 24 unit grid. */
final class SeaIcon extends Drawable {
    enum Shape { BACK, SETTINGS, MORE, ADD, PREVIOUS, NEXT, PLAY, STOP, SOUND, MUTED, EXPAND, SHRINK, TV, SCAN, SERVER, UPDATE }
    private final Shape shape;
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    SeaIcon(Shape shape,int color){
        this.shape=shape;
        pen.setColor(color);
        pen.setStrokeCap(Paint.Cap.ROUND);
        pen.setStrokeJoin(Paint.Join.ROUND);
        pen.setStrokeWidth(1.9f);
    }
    private void stroke(Canvas c,float... xy){
        Path path=new Path();
        path.moveTo(xy[0],xy[1]);
        for(int i=2;i<xy.length;i+=2)path.lineTo(xy[i],xy[i+1]);
        c.drawPath(path,pen);
    }
    @Override public void draw(Canvas c){
        c.save();
        Rect r=getBounds();
        c.translate(r.left,r.top);
        c.scale(r.width()/24f,r.height()/24f);
        pen.setStyle(Paint.Style.STROKE);
        switch(shape){
            case BACK: stroke(c,10,5,3,12,10,19);stroke(c,3,12,21,12);break;
            case ADD: stroke(c,4,12,20,12);stroke(c,12,4,12,20);break;
            case MORE:
                pen.setStyle(Paint.Style.FILL);
                for(int x=5;x<=19;x+=7)c.drawCircle(x,12,1.65f,pen);
                break;
            case SETTINGS:
                c.drawCircle(12,12,7.5f,pen);c.drawCircle(12,12,3,pen);
                for(int i=0;i<8;i++){stroke(c,12,2,12,4);c.rotate(45,12,12);}break;
            case PREVIOUS: case NEXT: case PLAY:
                if(shape==Shape.PREVIOUS)c.scale(-1,1,12,12);
                if(shape!=Shape.PLAY)stroke(c,19,5,19,19);
                pen.setStyle(Paint.Style.FILL);
                stroke(c,6,4,shape==Shape.PLAY?20:17,12,6,20,6,4);break;
            case STOP: pen.setStyle(Paint.Style.FILL);c.drawRoundRect(5,5,19,19,2,2,pen);break;
            case SOUND: case MUTED:
                stroke(c,3,9,7,9,12,5,12,19,7,15,3,15,3,9);
                if(shape==Shape.MUTED){stroke(c,16,10,21,15);stroke(c,16,15,21,10);}
                else{c.drawArc(6,6,18,18,-40,80,false,pen);c.drawArc(2,2,22,22,-42,84,false,pen);}break;
            case EXPAND: case SHRINK: case SCAN:
                for(int i=0;i<4;i++){
                    if(shape==Shape.SHRINK)stroke(c,3,8,8,8,8,3);
                    else stroke(c,3,8,3,3,8,3);
                    c.rotate(90,12,12);
                }
                if(shape==Shape.SCAN)stroke(c,4,12,20,12);
                break;
            case TV: c.drawRoundRect(2,4,22,17,2,2,pen);stroke(c,8,21,16,21);break;
            case SERVER:
                for(int y=4;y<=14;y+=10){c.drawRoundRect(3,y,21,y+6,1,1,pen);stroke(c,6,y+3,8,y+3);}break;
            case UPDATE: c.drawArc(4,4,20,20,-55,295,false,pen);stroke(c,20,3,20,9,14,9);break;
        }
        c.restore();
    }
    @Override public void setAlpha(int a){pen.setAlpha(a);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter f){pen.setColorFilter(f);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
