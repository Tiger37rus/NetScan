package ru.treenota.netscan;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;
import android.view.TextureView;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.interfaces.IMedia;
import org.videolan.libvlc.interfaces.IVLCVout;

/** LibVLC output for one live MPEG-TS pipe. The receiver is not opened again. */
final class IptvPlayer {
    private final Context context;
    private LibVLC lib;
    private MediaPlayer player;
    private TextureView texture;
    private IptvFeed feed;
    private IptvPipe pipe;
    private IptvPlay play;
    private boolean viewsAttached;
    private final Set<String> noted=new HashSet<>();
    private AudioFocusRequest focus;
    IptvPlayer(Context context){this.context=context;}
    TextureView view(Context context){
        if(texture==null){
            texture=new TextureView(context);
            texture.setOpaque(true);
            texture.setSurfaceTextureListener(new TextureView.SurfaceTextureListener(){
                public void onSurfaceTextureAvailable(SurfaceTexture surface,int width,int height){
                    note("поверхность создана "+width+"×"+height);
                    if(play!=null)play.surface=width+"×"+height;
                    bind();
                }
                public void onSurfaceTextureSizeChanged(SurfaceTexture surface,int width,int height){
                    if(play!=null)play.surface=width+"×"+height;
                    if(player!=null)player.getVLCVout().setWindowSize(width,height);
                    fit();
                }
                public boolean onSurfaceTextureDestroyed(SurfaceTexture surface){
                    note("поверхность уничтожена");
                    if(play!=null)play.surface="уничтожена";
                    detach();
                    return true;
                }
                public void onSurfaceTextureUpdated(SurfaceTexture surface){}
            });
        }
        return texture;
    }
    void start(IptvPipe pipe,IptvPlay play){
        this.pipe=pipe;
        this.play=play;
        if(lib==null){
            ArrayList<String> options=new ArrayList<>();
            options.add("--network-caching=800");
            options.add("--file-caching=800");
            options.add("--live-caching=800");
            lib=new LibVLC(context.getApplicationContext(),options);
            note("LibVLC "+LibVLC.version());
        }
        if(player==null){
            player=new MediaPlayer(lib);
            player.setEventListener(this::event);
            player.setVideoScale(MediaPlayer.ScaleType.SURFACE_BEST_FIT);
            note("плеер создан");
        }
        focus();
        bind();
        stopFeed();
        try{
            feed=new IptvFeed(pipe);
            Media media=new Media(lib,feed.open());
            media.addOption(":demux=ts");
            media.setHWDecoderEnabled(true,false);
            player.setMedia(media);
            media.release();
            player.setVolume(play.muted?0:100);
            player.play();
            play.buffering();
            note("источник MPEG-TS подключён");
        }catch(Exception error){
            note("ошибка запуска LibVLC");
            play.decodeError();
        }
    }
    void restart(IptvPipe pipe,IptvPlay play){
        noted.clear();
        stopKeepView();
        start(pipe,play);
    }
    void mute(boolean muted){
        if(play!=null)play.muted=muted;
        if(player!=null)player.setVolume(muted?0:100);
        note(muted?"звук выключен":"звук включён");
    }
    void stopKeepView(){
        if(player!=null)player.stop();
        stopFeed();
    }
    void release(){
        stopKeepView();
        detach();
        if(player!=null){
            player.release();
            player=null;
            note("плеер освобождён");
        }
        if(lib!=null){
            lib.release();
            lib=null;
        }
        abandon();
        texture=null;
    }
    void snapshot(){
        if(player==null || play==null)return;
        long position=player.getTime();
        play.output(System.nanoTime(),position,player.isPlaying());
        if(play.state==IptvPlay.State.PLAYING)note("позиция воспроизведения растёт");
        describe();
        if(texture!=null)play.surface=texture.isAvailable()?texture.getWidth()+"×"+texture.getHeight():"недоступна";
    }
    void rebind(){bind();fit();}
    void fit(){
        if(texture==null || !(texture.getParent() instanceof FrameLayout))return;
        FrameLayout box=(FrameLayout)texture.getParent();
        int boxWidth=box.getWidth(),boxHeight=box.getHeight();
        if(boxWidth<=0 || boxHeight<=0)return;
        int videoWidth=play==null?0:play.videoWidth;
        int videoHeight=play==null?0:play.videoHeight;
        float ratio=play==null?1f:play.pixelRatio;
        IptvAspect fitted=IptvAspect.fit(boxWidth,boxHeight,videoWidth,videoHeight,ratio);
        texture.setLayoutParams(new FrameLayout.LayoutParams(fitted.width,fitted.height,android.view.Gravity.CENTER));
        if(player!=null)player.getVLCVout().setWindowSize(boxWidth,boxHeight);
    }
    private void bind(){
        if(player==null || texture==null || !texture.isAvailable())return;
        IVLCVout vout=player.getVLCVout();
        if(viewsAttached){
            vout.detachViews();
            viewsAttached=false;
        }
        vout.setVideoView(texture);
        vout.attachViews();
        viewsAttached=true;
        note("поверхность привязана");
        if(play!=null)play.surface=texture.getWidth()+"×"+texture.getHeight();
        fit();
    }
    private void detach(){
        if(player==null || !viewsAttached)return;
        player.getVLCVout().detachViews();
        viewsAttached=false;
    }
    private void event(MediaPlayer.Event event){
        if(play==null)return;
        if(event.type==MediaPlayer.Event.Opening)play.buffering();
        if(event.type==MediaPlayer.Event.Buffering){
            play.buffer="буферизация "+Math.round(event.getBuffering())+"%";
            note("буферизация");
        }
        if(event.type==MediaPlayer.Event.Playing){
            note("воспроизведение началось");
            play.buffer="данные у декодера";
        }
        if(event.type==MediaPlayer.Event.Vout && event.getVoutCount()>0){
            note("изображение выводится");
            play.rendered(System.nanoTime());
        }
        if(event.type==MediaPlayer.Event.ESAdded || event.type==MediaPlayer.Event.ESSelected)describe();
        if(event.type==MediaPlayer.Event.EncounteredError){
            note("ошибка воспроизведения");
            if(pipe!=null && pipe.encrypted())play.encrypted();
            else play.decodeError();
        }
        if(event.type==MediaPlayer.Event.EndReached){
            note("живой поток LibVLC остановился");
            play.interrupted();
        }
    }
    private void describe(){
        if(player==null || play==null)return;
        IMedia media=player.getMedia();
        StringBuilder video=new StringBuilder();
        StringBuilder audio=new StringBuilder();
        StringBuilder found=new StringBuilder();
        int audioCount=0;
        int firstAudio=-1;
        if(media!=null){
            for(int i=0;i<media.getTrackCount();i++){
                IMedia.Track track=media.getTrack(i);
                if(track==null)continue;
                String name=codec(track.codec,track.originalCodec);
                if(track.type==IMedia.Track.Type.Video){
                    video.append(video.length()==0?"":", ").append(name);
                    if(track instanceof IMedia.VideoTrack){
                        IMedia.VideoTrack picture=(IMedia.VideoTrack)track;
                        float ratio=picture.sarDen>0?picture.sarNum/(float)picture.sarDen:1f;
                        play.picture(picture.width,picture.height,
                            picture.frameRateDen>0?picture.frameRateNum/(float)picture.frameRateDen:0,ratio);
                        note("размер видео "+picture.width+"×"+picture.height+" · пиксель "+ratio);
                    }
                    play.decoder="LibVLC · аппаратный при доступности";
                }
                if(track.type==IMedia.Track.Type.Audio){
                    audioCount++;
                    if(firstAudio<0)firstAudio=track.id;
                    found.append(found.length()==0?"":"; ").append(name);
                    play.audioDecoder="LibVLC";
                }
            }
            media.release();
        }
        int selectedAudio=player.getAudioTrack();
        if(selectedAudio<0 && firstAudio>=0){
            player.setAudioTrack(firstAudio);
            selectedAudio=player.getAudioTrack();
            note("аудиодорожка выбрана автоматически");
        }
        MediaPlayer.TrackDescription[] audioTracks=player.getAudioTracks();
        if(audioTracks!=null)for(MediaPlayer.TrackDescription track:audioTracks){
            if(track.id==selectedAudio)audio.append(track.name==null?"":track.name);
        }
        play.audioTracks=audioCount==0?"LibVLC ещё не открыл аудиодорожку":found.toString();
        play.audioChoice=selectedAudio<0?"аудиодорожка не выбрана":"выбрана дорожка "+selectedAudio;
        if(video.length()>0)play.selected(codecName(video.toString()),null);
        if(audio.length()>0)play.selected(null,codecName(audio.toString()));
        note("дорожки LibVLC · видео "+(video.length()==0?"нет":video)+" · аудио "+(audioCount==0?"нет":found));
        note("выбранные дорожки · видео "+(video.length()==0?"нет":video)+" · аудио "+(audio.length()==0?"нет":audio));
        fit();
        logVolume();
    }
    private void stopFeed(){
        if(feed!=null){
            feed.close();
            feed=null;
        }
    }
    private void logVolume(){
        AudioManager audio=(AudioManager)context.getSystemService(Context.AUDIO_SERVICE);
        if(audio==null)return;
        note("громкость музыки "+audio.getStreamVolume(AudioManager.STREAM_MUSIC)+" из "+audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            +(play!=null && play.muted?" · звук выключен в плеере":""));
    }
    private void focus(){
        AudioManager audio=(AudioManager)context.getSystemService(Context.AUDIO_SERVICE);
        if(audio==null)return;
        if(Build.VERSION.SDK_INT>=26){
            focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                .build();
            audio.requestAudioFocus(focus);
        }else audio.requestAudioFocus(null,AudioManager.STREAM_MUSIC,AudioManager.AUDIOFOCUS_GAIN);
    }
    private void abandon(){
        AudioManager audio=(AudioManager)context.getSystemService(Context.AUDIO_SERVICE);
        if(audio==null || focus==null || Build.VERSION.SDK_INT<26)return;
        audio.abandonAudioFocusRequest(focus);
        focus=null;
    }
    private void note(String line){
        if(line==null || !noted.add(line))return;
        LinkHub.note("Плеер · "+line);
    }
    private static String codec(String codec,String original){
        String value=((codec==null?"":codec)+" "+(original==null?"":original)).toLowerCase();
        return codecName(value);
    }
    private static String codecName(String value){
        if(value==null)return "";
        String mime=value.toLowerCase();
        if(mime.contains("h264") || mime.contains("avc") || mime.contains("h.264"))return "H.264 / AVC";
        if(mime.contains("hevc") || mime.contains("h265") || mime.contains("h.265"))return "H.265 / HEVC";
        if(mime.contains("mpgv") || mime.contains("mp2v") || mime.contains("mpeg2") || mime.contains("mpeg-2"))return "MPEG-2 Video";
        if(mime.contains("mp4a") || mime.contains("aac"))return mime.contains("latm")?"AAC LATM":"AAC";
        if(mime.contains("mpga") || mime.contains("mp3") || mime.contains("mpeg audio") || mime.contains("mp2"))return "MPEG Audio";
        if(mime.contains("eac3") || mime.contains("e-ac-3"))return "E-AC-3";
        if(mime.contains("ac3") || mime.contains("ac-3"))return "AC-3";
        return value.trim();
    }
}
