package ru.treenota.netscan;

/** Playback state is separate from packet diagnostics. Invented codec values are not stored. */
final class IptvPlay {
    enum State { IDLE, WAITING, RECEIVING, BUFFERING, PLAYING, DECODE, INTERRUPTED, ENCRYPTED, UNSUPPORTED }
    State state=State.IDLE;
    boolean muted,fullscreen;
    String tableVideo="",tableAudio="",allVideo="",allAudio="",playerVideo="",playerAudio="";
    String audioTracks="ещё не получены",audioChoice="дорожка ещё не выбиралась";
    int videoWidth,videoHeight;
    float pixelRatio=1f;
    String decoder="не запускался",audioDecoder="не запускался",buffer="нет",drop="нет";
    String resolution="нет",fps="нет",firstFrame="нет",position="нет",surface="нет";
    long positionMs=-1;
    long startedNs;
    void start(long now){
        startedNs=now;
        state=State.WAITING;
        tableVideo=tableAudio=allVideo=allAudio=playerVideo=playerAudio="";
        audioTracks="ещё не получены";
        audioChoice="дорожка ещё не выбиралась";
        videoWidth=videoHeight=0;
        pixelRatio=1f;
        decoder="готовится";
        audioDecoder="не запускался";
        buffer="ожидание потока";
        firstFrame="нет";
        position="нет";
        positionMs=-1;
        surface="нет";
    }
    void stop(){
        state=State.IDLE;
        decoder="остановлен";
        buffer="нет";
        fullscreen=false;
    }
    void receiving(){if(state==State.WAITING || state==State.BUFFERING)state=State.RECEIVING;}
    void buffering(){if(state!=State.IDLE && state!=State.DECODE && state!=State.UNSUPPORTED)state=State.BUFFERING;buffer="буферизация";}
    void rendered(long now){
        if(firstFrame.equals("нет") && startedNs>0)firstFrame=((now-startedNs)/1_000_000L)+" мс";
        if(state==State.BUFFERING || state==State.RECEIVING || state==State.WAITING)state=State.BUFFERING;
        buffer="кадр декодирован";
    }
    void output(long now,long positionMs,boolean playing){
        boolean unknown=positionMs<0;
        boolean moving=!unknown && this.positionMs>=0 && positionMs>this.positionMs+200;
        this.positionMs=positionMs;
        position=unknown?"не определена":positionMs+" мс";
        if(playing && (moving || (unknown && !firstFrame.equals("нет")))){
            state=State.PLAYING;
            buffer="воспроизведение идёт";
            if(firstFrame.equals("нет") && startedNs>0)firstFrame=((now-startedNs)/1_000_000L)+" мс";
            return;
        }
        if(state!=State.DECODE && state!=State.UNSUPPORTED && state!=State.ENCRYPTED && state!=State.INTERRUPTED && state!=State.IDLE)
            state=State.BUFFERING;
    }
    void decodeError(){state=State.DECODE;decoder="ошибка декодирования";}
    void unsupported(){state=State.UNSUPPORTED;decoder="формат не поддержан";}
    void interrupted(){if(state!=State.IDLE)state=State.INTERRUPTED;}
    void encrypted(){if(state!=State.IDLE)state=State.ENCRYPTED;}
    void table(String video,String audio){
        if(video!=null && !video.isEmpty())tableVideo=video;
        if(audio!=null && !audio.isEmpty())tableAudio=audio;
    }
    void all(String video,String audio){
        if(video!=null && !video.isEmpty())allVideo=video;
        if(audio!=null && !audio.isEmpty())allAudio=audio;
    }
    void selected(String video,String audio){
        if(video!=null && !video.isEmpty())playerVideo=video;
        if(audio!=null && !audio.isEmpty())playerAudio=audio;
    }
    void picture(int width,int height,float frameRate){
        picture(width,height,frameRate,pixelRatio);
    }
    void picture(int width,int height,float frameRate,float ratio){
        if(width>0 && height>0){
            videoWidth=width;
            videoHeight=height;
            resolution=width+"×"+height;
        }
        if(ratio>0)pixelRatio=ratio;
        if(frameRate>0)fps=String.valueOf(Math.round(frameRate));
    }
    void dropped(int frames){if(frames>=0)drop=String.valueOf(frames);}
    String title(){
        if(state==State.WAITING)return "Ожидание multicast-потока";
        if(state==State.RECEIVING)return "Поток принимается";
        if(state==State.BUFFERING)return "Буферизация";
        if(state==State.PLAYING)return "Воспроизведение";
        if(state==State.DECODE)return "Ошибка декодирования";
        if(state==State.INTERRUPTED)return "Поток прерван";
        if(state==State.ENCRYPTED)return "Обнаружены признаки шифрования";
        if(state==State.UNSUPPORTED)return "Неподдерживаемый формат";
        return "Воспроизведение остановлено";
    }
    String report(){
        return title()+"\n"
            +"Позиция плеера "+position+"\n"
            +"Поверхность "+surface+"\n"
            +"Видео во всём потоке "+(allVideo.isEmpty()?"ещё не определено":allVideo)+"\n"
            +"Аудио во всём потоке "+(allAudio.isEmpty()?"ещё не определено":allAudio)+"\n"
            +"Видео выбранной программы "+(tableVideo.isEmpty()?"ещё не определено":tableVideo)+"\n"
            +"Аудио выбранной программы "+(tableAudio.isEmpty()?"ещё не определено":tableAudio)+"\n"
            +"Видео выбрано плеером "+(playerVideo.isEmpty()?"ещё не выбрано":playerVideo)+"\n"
            +"Аудио выбрано плеером "+(playerAudio.isEmpty()?"ещё не выбрано":playerAudio)+"\n"
            +"Аудиодорожки LibVLC "+audioTracks+"\n"
            +"Выбор аудио "+audioChoice+"\n"
            +"Соотношение сторон "+(videoWidth>0?String.format(java.util.Locale.US,"%.3f",IptvAspect.displayRatio(videoWidth,videoHeight,pixelRatio)):"нет")+"\n"
            +"Разрешение "+resolution+"\n"
            +"Частота кадров "+fps+"\n"
            +"Первый кадр "+firstFrame+"\n"
            +"Видеодекодер "+decoder+"\n"
            +"Аудиодекодер "+audioDecoder+"\n"
            +"Буфер "+buffer+"\n"
            +"Пропущенные кадры "+drop+"\n";
    }
}
