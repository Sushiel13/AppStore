package com.appbucket.tvremote.core;

/** One connected TV, whatever its make. Key codes are Android's; each make translates them. */
public interface TvClient {
    void start();
    void stop();
    void retryNow();
    /** @return false when the key can't be sent, for example because the TV is off */
    boolean key(int code, int direction);
    boolean text(String text);
    boolean open(String app);
}
