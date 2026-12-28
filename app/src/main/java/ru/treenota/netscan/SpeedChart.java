package ru.treenota.netscan;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

final class SpeedChart extends View {
    private final Paint line=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid=new Paint(Paint.ANTI_ALIAS_FLAG);
    private float[] samples=new float[0];
    SpeedChart(Context context,int accent,int muted){
        super(context);
        line.setColor(accent);line.setStrokeWidth(4f);line.setStyle(Paint.Style.STROKE);
        grid.setColor(muted);grid.setStrokeWidth(1f);
    }
    void setSamples(float[] next){samples=next==null?new float[0]:next;invalidate();}
    @Override protected void onDraw(Canvas canvas){
        int w=getWidth(),h=getHeight();
        if(w<=0 || h<=0)return;
        canvas.drawLine(0,h-1,w,h-1,grid);
        canvas.drawLine(0,h/2,w,h/2,grid);
        if(samples.length<2)return;
        float max=1f;
        for(float sample:samples)if(sample>max)max=sample;
        float step=w/(float)(samples.length-1);
        float x=0,y=h-(samples[0]/max)*(h-8)-4;
        for(int i=1;i<samples.length;i++){
            float nx=i*step,ny=h-(samples[i]/max)*(h-8)-4;
            canvas.drawLine(x,y,nx,ny,line);
            x=nx;y=ny;
        }
    }
}
