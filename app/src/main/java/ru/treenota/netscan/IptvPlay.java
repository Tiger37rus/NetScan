package ru.treenota.netscan;

/** Playback state is separate from packet diagnostics. Invented codec values are not stored. */
final class IptvPlay {
    enum State { IDLE, WAITING, RECEIVING, BUFFERING, PLAYING, DECODE, INTERRUPTED, ENCRYPTED, UNSUPPORTED }
    State state=State.IDLE;
    boolean muted,fullscreen;
    String video="",audio="",decoder="не запускался",buffer="нет",drop="нет";
    String resolution="нет",fps="нет",firstFrame="нет";
    long startedNs;
    void start(long now){
        startedNs=now;
        state=State.WAITING;
        video=audio="";
        decoder="готовится";
        buffer="ожидание потока";
        firstFrame="нет";
    }
    void stop(){
        state=State.IDLE;
        decoder="остановлен";
        buffer="нет";
        fullscreen=false;
    }
    void receiving(){if(state==State.WAITING || state==State.BUFFERING)state=State.RECEIVING;}
    void buffering(){if(state!=State.IDLE && state!=State.DECODE && state!=State.UNSUPPORTED)state=State.BUFFERING;buffer="буферизация";}
    void playing(long now){
        state=State.PLAYING;
        decoder="работает";
        buffer="достаточно данных";
        if(firstFrame.equals("нет") && startedNs>0)firstFrame=((now-startedNs)/1_000_000L)+" мс";
    }
    void decodeError(){state=State.DECODE;decoder="ошибка декодирования";}
    void unsupported(){state=State.UNSUPPORTED;decoder="формат не поддержан";}
    void interrupted(){if(state!=State.IDLE)state=State.INTERRUPTED;}
    void encrypted(){if(state!=State.IDLE)state=State.ENCRYPTED;}
    void codecs(String video,String audio){
        if(video!=null && !video.isEmpty())this.video=video;
        if(audio!=null && !audio.isEmpty())this.audio=audio;
    }
    void picture(int width,int height,float frameRate){
        if(width>0 && height>0)resolution=width+"×"+height;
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
            +"Видеокодек "+(video.isEmpty()?"ещё не определён":video)+"\n"
            +"Аудиокодек "+(audio.isEmpty()?"ещё не определён":audio)+"\n"
            +"Разрешение "+resolution+"\n"
            +"Частота кадров "+fps+"\n"
            +"Первый кадр "+firstFrame+"\n"
            +"Декодер "+decoder+"\n"
            +"Буфер "+buffer+"\n"
            +"Пропущенные кадры "+drop+"\n";
    }
}
