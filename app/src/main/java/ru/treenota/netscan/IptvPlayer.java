package ru.treenota.netscan;

import android.content.Context;
import android.view.SurfaceView;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.extractor.DefaultExtractorsFactory;

/** Media3 player for the live MPEG-TS pipe. Diagnostics keep running if decode fails. */
final class IptvPlayer {
    private final Context context;
    private ExoPlayer player;
    private SurfaceView surface;
    private IptvPipe pipe;
    private IptvPlay play;
    SurfaceView view(Context context){
        if(surface==null){
            surface=new SurfaceView(context);
            surface.setBackgroundColor(0xff000000);
        }
        return surface;
    }
    IptvPlayer(Context context){this.context=context.getApplicationContext();}
    void start(IptvPipe pipe,IptvPlay play){
        this.pipe=pipe;
        this.play=play;
        if(player==null){
            player=new ExoPlayer.Builder(context).build();
            player.addListener(new Player.Listener(){
                public void onPlaybackStateChanged(int state){
                    if(play==null)return;
                    if(state==Player.STATE_BUFFERING)play.buffering();
                    if(state==Player.STATE_READY && player!=null && player.getPlayWhenReady())
                        play.playing(System.nanoTime());
                }
                public void onRenderedFirstFrame(){
                    if(play!=null)play.playing(System.nanoTime());
                }
                public void onVideoSizeChanged(VideoSize size){
                    if(play!=null)play.picture(size.width,size.height,0);
                }
                public void onPlayerError(PlaybackException error){
                    if(play==null)return;
                    if(pipe!=null && pipe.encrypted())play.encrypted();
                    else if(error.errorCode==PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
                            || error.errorCode==PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED)
                        play.unsupported();
                    else play.decodeError();
                }
            });
        }
        if(surface!=null)player.setVideoSurfaceView(surface);
        player.setVolume(play.muted?0f:1f);
        DefaultExtractorsFactory extractors=new DefaultExtractorsFactory();
        ProgressiveMediaSource source=new ProgressiveMediaSource.Factory(new IptvDataSource.Factory(pipe),extractors)
            .createMediaSource(MediaItem.fromUri("iptv://live"));
        player.setMediaSource(source);
        player.prepare();
        player.setPlayWhenReady(true);
        play.buffering();
    }
    void restart(IptvPipe pipe,IptvPlay play){
        stopKeepView();
        start(pipe,play);
    }
    void mute(boolean muted){
        if(play!=null)play.muted=muted;
        if(player!=null)player.setVolume(muted?0f:1f);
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
        }
        surface=null;
    }
    void snapshot(){
        if(player==null || play==null)return;
        Format video=player.getVideoFormat();
        Format audio=player.getAudioFormat();
        if(video!=null){
            play.codecs(codec(video.sampleMimeType),null);
            play.picture(video.width,video.height,video.frameRate);
        }
        if(audio!=null)play.codecs(null,codec(audio.sampleMimeType));
        if(player.getVideoDecoderCounters()!=null)
            play.dropped(player.getVideoDecoderCounters().droppedBufferCount);
    }
    private static String codec(String mime){
        if(mime==null)return "";
        if(mime.contains("avc"))return "H.264 / AVC";
        if(mime.contains("hevc"))return "H.265 / HEVC";
        if(mime.contains("mpeg2"))return "MPEG-2 Video";
        if(mime.contains("mp4a") || mime.contains("aac"))return "AAC";
        if(mime.contains("mpeg") && mime.contains("audio"))return "MPEG Audio";
        if(mime.contains("ac3") && !mime.contains("eac3"))return "AC-3";
        if(mime.contains("eac3"))return "E-AC-3";
        return mime;
    }
}
