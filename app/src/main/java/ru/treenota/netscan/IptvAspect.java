package ru.treenota.netscan;

/** Fits video into a box without stretching. 720×576 is not treated as 4:3 or 16:9 by size alone. */
final class IptvAspect {
    final int width,height;
    IptvAspect(int width,int height){
        this.width=Math.max(0,width);
        this.height=Math.max(0,height);
    }
    static IptvAspect fit(int boxWidth,int boxHeight,int videoWidth,int videoHeight,float pixelRatio){
        if(boxWidth<=0 || boxHeight<=0)return new IptvAspect(0,0);
        if(videoWidth<=0 || videoHeight<=0)return new IptvAspect(boxWidth,boxHeight);
        float ratio=pixelRatio>0?pixelRatio:1f;
        float videoAspect=(videoWidth*ratio)/videoHeight;
        float boxAspect=boxWidth/(float)boxHeight;
        if(videoAspect>boxAspect){
            int height=Math.max(1,Math.round(boxWidth/videoAspect));
            return new IptvAspect(boxWidth,Math.min(boxHeight,height));
        }
        int width=Math.max(1,Math.round(boxHeight*videoAspect));
        return new IptvAspect(Math.min(boxWidth,width),boxHeight);
    }
    static float displayRatio(int videoWidth,int videoHeight,float pixelRatio){
        if(videoWidth<=0 || videoHeight<=0)return 0;
        float ratio=pixelRatio>0?pixelRatio:1f;
        return (videoWidth*ratio)/videoHeight;
    }
}
