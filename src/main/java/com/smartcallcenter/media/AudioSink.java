package com.smartcallcenter.media;

/** Downstream audio channel towards FreeSWITCH (a single mod_audio_fork socket). */
public interface AudioSink {

    void sendPcm(byte[] frame);

    void sendText(String json);

    /** Stop current playback on the FreeSWITCH side and clear its playout buffer. */
    void killAudio();

    boolean isOpen();
}
