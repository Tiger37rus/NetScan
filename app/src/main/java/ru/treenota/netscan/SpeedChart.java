package ru.treenota.netscan;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** A fixed-height dial and history. No synthetic values while resolving or connecting. */
final class SpeedChart extends View {
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path history=new Path();
    private final RectF dial=new RectF();
    private final int ink,accent,muted,track;
    private final float dp;
    private float[] samples=new float[0];
    private float speed,peak;
    private String value="—";
    SpeedChart(Context context,int ink,int accent,int muted,int track){
        super(context);
        this.ink=ink;this.accent=accent;this.muted=muted;this.track=track;
        dp=getResources().getDisplayMetrics().density;
        pen.setTextAlign(Paint.Align.CENTER);pen.setStrokeCap(Paint.Cap.ROUND);
        pen.setStrokeJoin(Paint.Join.ROUND);
    }
    void update(double mbps,float[] values){
        speed=(float)mbps;value=SpeedJob.number(mbps);
        samples=values;peak=Math.max(1,speed);
        for(float point:values)peak=Math.max(peak,point);
        setContentDescription(mbps>0?value+" Мбит/с":"Скорость ещё не измерена");
        invalidate();
    }
    private void stroke(int color,float width){
        pen.setColor(color);pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(width*dp);
    }
    private void text(Canvas c,String label,float x,float y,float size,int color,boolean bold){
        pen.setStyle(Paint.Style.FILL);pen.setColor(color);pen.setTextSize(size);
        pen.setTypeface(bold?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
        c.drawText(label,x,y-(pen.ascent()+pen.descent())/2,pen);
    }
    @Override protected void onDraw(Canvas c){
        float w=getWidth(),h=getHeight(),cx=w/2;
        float r=Math.min(cx-10*dp,(h-56*dp)/1.16f);
        if(r<=0)return;
        float cy=r+9*dp;
        int max=100;
        while(peak>max && max<100000)max*=max==200?5:2;
        dial.set(cx-r,cy-r,cx+r,cy+r);
        stroke(track,7);c.drawArc(dial,172,196,false,pen);
        if(speed>0){
            stroke(accent,7);c.drawArc(dial,172,196*Math.min(1,speed/max),false,pen);
        }
        for(int i=0;i<=20;i++){
            double angle=Math.toRadians(172+i*9.8);
            float x=(float)Math.cos(angle),y=(float)Math.sin(angle);
            boolean major=i%5==0;
            float a=r-9*dp,b=a-(major?6:3)*dp;
            stroke(major?muted:track,major?1.6f:1);
            c.drawLine(cx+a*x,cy+a*y,cx+b*x,cy+b*y,pen);
            if(major)text(c,String.valueOf(max*i/20),cx+(r-28*dp)*x,cy+(r-28*dp)*y,
                Math.min(11*dp,r*0.105f),muted,false);
        }
        float size=Math.min(34*dp,r*0.31f);
        pen.setTypeface(Typeface.DEFAULT_BOLD);pen.setTextSize(size);
        size*=Math.min(1,(r*1.04f)/Math.max(1,pen.measureText(value)));
        text(c,value,cx,cy-r*0.23f,size,ink,true);
        text(c,"Мбит/с",cx,cy+3*dp,Math.min(13*dp,r*0.13f),muted,false);
        float bottom=h-3*dp;
        stroke(track,1);c.drawLine(0,bottom,w,bottom,pen);
        if(samples.length<2)return;
        history.reset();
        for(int i=0;i<samples.length;i++){
            float x=w*i/(samples.length-1),y=bottom-32*dp*samples[i]/peak;
            if(i==0)history.moveTo(x,y);else history.lineTo(x,y);
        }
        stroke(accent,1.8f);c.drawPath(history,pen);
        history.lineTo(w,bottom);history.lineTo(0,bottom);history.close();
        pen.setStyle(Paint.Style.FILL);
        pen.setShader(new LinearGradient(0,bottom-32*dp,0,bottom,
            (accent&0xffffff)|0x55000000,accent&0xffffff,Shader.TileMode.CLAMP));
        c.drawPath(history,pen);pen.setShader(null);
    }
}
