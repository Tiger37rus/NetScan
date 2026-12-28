package ru.treenota.netscan;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.view.View;

/** A fixed-height dial and history. No synthetic values while resolving or connecting. */
final class SpeedChart extends View {
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path history=new Path();
    private final RectF dial=new RectF();
    private final int ink,accent,up,muted,track;
    private final float dp;
    private final ValueAnimator motion=ValueAnimator.ofFloat(0,1);
    private SpeedJob.Point latest;
    private float speed,from,target;
    private int scale=100,tint;
    private String value="—";
    private LinearGradient fill;
    private final Matrix matrix=new Matrix();
    private final Path line=new Path();
    private float firstProgress;

    SpeedChart(Context context,int ink,int accent,int up,int muted,int track){
        super(context);
        this.ink=ink;this.accent=accent;this.up=up;this.muted=muted;this.track=track;
        tint=accent;
        dp=getResources().getDisplayMetrics().density;
        pen.setTextAlign(Paint.Align.CENTER);pen.setStrokeCap(Paint.Cap.ROUND);
        pen.setStrokeJoin(Paint.Join.ROUND);
        motion.setDuration(240);
        motion.setInterpolator(new android.view.animation.LinearInterpolator());
        motion.addUpdateListener(a->{
            speed=from+(target-from)*a.getAnimatedFraction();
            if(latest==null && a.getAnimatedFraction()>=1f)scale=100;
            value=latest==null?"—":SpeedJob.number(speed);
            invalidate();
        });
        setContentDescription("Шкала скорости");
    }
    void update(SpeedJob.Point[] points){
        SpeedJob.Point next=points.length==0?null:points[points.length-1];
        if(next==latest)return; // Repeated link callbacks must not restart the animation.
        motion.cancel();
        if(next!=null){
            boolean newDirection=latest==null || latest.upload!=next.upload;
            if(newDirection)scale=100;
            tint=next.upload?up:accent;
            for(SpeedJob.Point point:points){
                while(point.mbps>scale && scale<100000)scale*=scale==200?5:2;
            }
        }
        latest=next;
        from=speed;
        target=next==null?0:next.mbps;
        setContentDescription(next==null?"Шкала скорости":
            (next.upload?"Отдача ":"Загрузка ")+SpeedJob.speed(target));
        rebuildHistory(points);
        motion.start();
    }
    private void rebuildHistory(SpeedJob.Point[] points){
        history.reset();fill=null;
        if(points.length<2)return;
        firstProgress=points[0].progress;
        // Coordinates are normalized. New samples extend the line, never stretch it.
        for(int i=0;i<points.length;i++){
            SpeedJob.Point point=points[i];
            float y=1-Math.min(1,point.mbps/scale);
            if(i==0)history.moveTo(point.progress,y);
            else history.lineTo(point.progress,y);
        }
        fill=new LinearGradient(0,0,0,1,(tint&0xffffff)|0x55000000,tint&0xffffff,Shader.TileMode.CLAMP);
    }
    @Override protected void onDetachedFromWindow(){
        motion.cancel();
        super.onDetachedFromWindow();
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
        int max=scale;
        dial.set(cx-r,cy-r,cx+r,cy+r);
        stroke(track,7);c.drawArc(dial,172,196,false,pen);
        if(speed>0){
            stroke(tint,7);c.drawArc(dial,172,196*Math.min(1,speed/max),false,pen);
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
        if(fill==null)return;
        float height=32*dp;
        matrix.setScale(w,height);
        matrix.postTranslate(0,bottom-height);
        history.transform(matrix,line);
        stroke(tint,1.8f);c.drawPath(line,pen);
        line.lineTo(w*latest.progress,bottom);
        line.lineTo(w*firstProgress,bottom);line.close();
        pen.setStyle(Paint.Style.FILL);
        fill.setLocalMatrix(matrix);
        pen.setShader(fill);c.drawPath(line,pen);pen.setShader(null);
    }
}
