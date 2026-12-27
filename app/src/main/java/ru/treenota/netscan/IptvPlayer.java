package ru.treenota.netscan;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;
import android.view.TextureView;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.extractor.ts.TsExtractor;
import java.util.HashSet;
import java.util.Set;

/** Media3 output for one live MPEG-TS pipe. The receiver is not opened again. */
final class IptvPlayer {
    private final Context context;
    private ExoPlayer player;
    private TextureView texture;
    private IptvPipe pipe;
    private IptvPlay play;
    private long seenPosition=-1;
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
                }
                public boolean onSurfaceTextureDestroyed(SurfaceTexture surface){
                    note("поверхность уничтожена");
                    if(play!=null)play.surface="уничтожена";
                    if(player!=null)player.clearVideoTextureView(texture);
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
        seenPosition=-1;
        if(player==null){
            DefaultTrackSelector selector=new DefaultTrackSelector(context);
            selector.setParameters(selector.buildUponParameters()
                .setPreferredAudioMimeTypes(MimeTypes.AUDIO_MPEG,MimeTypes.AUDIO_AAC,MimeTypes.AUDIO_AC3)
                .setPreferredVideoMimeTypes(MimeTypes.VIDEO_H264,MimeTypes.VIDEO_MPEG2,MimeTypes.VIDEO_H265));
            player=new ExoPlayer.Builder(context).setTrackSelector(selector)
                .setLoadControl(new DefaultLoadControl.Builder()
                    .setBufferDurationsMs(500,2500,250,500).build())
                .build();
            player.setAudioAttributes(new androidx.media3.common.AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),true);
            player.addListener(new Player.Listener(){
                public void onPlaybackStateChanged(int state){
                    if(play==null)return;
                    if(state==Player.STATE_BUFFERING)play.buffering();
                    if(state==Player.STATE_READY)play.buffer="данные у декодера";
                }
                public void onRenderedFirstFrame(){
                    note("первый кадр передан на поверхность");
                    if(play!=null)play.rendered(System.nanoTime());
                }
                public void onVideoSizeChanged(VideoSize size){
                    note("размер видео "+size.width+"×"+size.height);
                    if(play!=null)play.picture(size.width,size.height,0);
                }
                public void onTracksChanged(Tracks tracks){describe(tracks);}
                public void onPlayerError(PlaybackException error){
                    note("ошибка воспроизведения "+error.getErrorCodeName());
                    if(play==null)return;
                    if(pipe!=null && pipe.encrypted())play.encrypted();
                    else if(error.errorCode==PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
                            || error.errorCode==PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED)
                        play.unsupported();
                    else play.decodeError();
                }
            });
            player.addAnalyticsListener(new AnalyticsListener(){
                public void onVideoDecoderInitialized(EventTime time,String name,long duration,long stamp){
                    note("видеодекодер "+name);
                    if(play!=null)play.decoder=name;
                }
                public void onAudioDecoderInitialized(EventTime time,String name,long duration,long stamp){
                    note("аудиодекодер "+name);
                    if(play!=null)play.audioDecoder=name;
                }
                public void onVideoInputFormatChanged(EventTime time,Format format,androidx.media3.exoplayer.DecoderReuseEvaluation reuse){
                    note("формат видео "+codec(format.sampleMimeType));
                    if(play!=null)play.selected(codec(format.sampleMimeType),null);
                }
                public void onAudioInputFormatChanged(EventTime time,Format format,androidx.media3.exoplayer.DecoderReuseEvaluation reuse){
                    note("формат аудио "+codec(format.sampleMimeType));
                    if(play!=null)play.selected(null,codec(format.sampleMimeType));
                }
            });
            note("плеер создан");
        }
        focus();
        bind();
        player.setVolume(play.muted?0f:1f);
        DefaultExtractorsFactory extractors=new DefaultExtractorsFactory()
            .setTsExtractorMode(TsExtractor.MODE_MULTI_PMT);
        ProgressiveMediaSource source=new ProgressiveMediaSource.Factory(new IptvDataSource.Factory(pipe),extractors)
            .createMediaSource(MediaItem.fromUri("iptv://live"));
        player.setMediaSource(source);
        player.prepare();
        player.setPlayWhenReady(true);
        play.buffering();
        note("источник MPEG-TS подключён");
    }
    void restart(IptvPipe pipe,IptvPlay play){
        noted.clear();
        stopKeepView();
        start(pipe,play);
    }
    void mute(boolean muted){
        if(play!=null)play.muted=muted;
        if(player!=null)player.setVolume(muted?0f:1f);
        note(muted?"звук выключен":"звук включён");
    }
    void stopKeepView(){
        if(player!=null){
            player.stop();
            player.clearMediaItems();
        }
    }
    void release(){
        stopKeepView();
        if(player!=null){
            player.release();
            player=null;
            note("плеер освобождён");
        }
        abandon();
        texture=null;
    }
    void snapshot(){
        if(player==null || play==null)return;
        long position=player.getCurrentPosition();
        play.output(System.nanoTime(),position,player.isPlaying());
        if(play.state==IptvPlay.State.PLAYING)note("позиция воспроизведения растёт");
        seenPosition=position;
        Format video=player.getVideoFormat();
        Format audio=player.getAudioFormat();
        if(video!=null){
            play.selected(codec(video.sampleMimeType),null);
            play.picture(video.width,video.height,video.frameRate);
        }
        if(audio!=null)play.selected(null,codec(audio.sampleMimeType));
        if(player.getVideoDecoderCounters()!=null)
            play.dropped(player.getVideoDecoderCounters().droppedBufferCount);
        if(texture!=null)play.surface=texture.isAvailable()?texture.getWidth()+"×"+texture.getHeight():"недоступна";
    }
    void rebind(){bind();}
    private void bind(){
        if(player==null || texture==null || !texture.isAvailable())return;
        player.setVideoTextureView(texture);
        note("поверхность привязана");
        if(play!=null)play.surface=texture.getWidth()+"×"+texture.getHeight();
    }
    private void describe(Tracks tracks){
        StringBuilder video=new StringBuilder();
        StringBuilder audio=new StringBuilder();
        for(Tracks.Group group:tracks.getGroups()){
            for(int i=0;i<group.length;i++){
                if(!group.isTrackSelected(i))continue;
                String name=codec(group.getTrackFormat(i).sampleMimeType);
                if(group.getType()==C.TRACK_TYPE_VIDEO)video.append(video.length()==0?"":", ").append(name);
                if(group.getType()==C.TRACK_TYPE_AUDIO)audio.append(audio.length()==0?"":", ").append(name);
            }
        }
        note("выбранные дорожки · видео "+(video.length()==0?"нет":video)+" · аудио "+(audio.length()==0?"нет":audio));
        if(play!=null)play.selected(video.toString(),audio.toString());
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
    private static String codec(String mime){
        if(mime==null)return "";
        if(mime.contains("avc"))return "H.264 / AVC";
        if(mime.contains("hevc"))return "H.265 / HEVC";
        if(mime.contains("mpeg2"))return "MPEG-2 Video";
        if(mime.contains("mp4a") || mime.contains("aac"))return "AAC";
        if(mime.contains("mpeg") && mime.contains("audio"))return "MPEG Audio";
        if(mime.contains("eac3"))return "E-AC-3";
        if(mime.contains("ac3"))return "AC-3";
        return mime;
    }
}
