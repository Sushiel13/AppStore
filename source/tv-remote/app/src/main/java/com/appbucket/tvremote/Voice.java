package com.appbucket.tvremote;

import android.annotation.SuppressLint;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import com.appbucket.tvremote.core.RemoteClient;
import java.util.Arrays;

/** Streams the phone's microphone to the TV while the user is speaking. */
final class Voice {
    private static final int RATE = 8000, CHUNK = 8192, MAX_SECONDS = 15;

    private volatile boolean on = true;

    @SuppressLint("MissingPermission") // The activity asks before it creates this.
    Voice(RemoteClient client, int session, Runnable ended) {
        new Thread(() -> {
            AudioRecord mic = null;
            try {
                int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                mic = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, CHUNK * 2));
                mic.startRecording();
                byte[] buf = new byte[CHUNK];
                int fill = 0, sent = 0;
                while (on && sent < RATE * 2 * MAX_SECONDS) {
                    int n = mic.read(buf, fill, Math.min(1600, CHUNK - fill));
                    if (n <= 0) break;
                    fill += n;
                    if (fill == CHUNK) {
                        client.voiceData(session, buf.clone());
                        sent += fill;
                        fill = 0;
                    }
                }
                if (fill > 0) {
                    Arrays.fill(buf, fill, CHUNK, (byte) 0); // Short pieces make some TVs hang up.
                    client.voiceData(session, buf);
                }
            } catch (RuntimeException ignored) {
                // Microphone busy or missing: the TV just hears nothing.
            } finally {
                if (mic != null) mic.release();
                client.endVoice(session);
                ended.run();
            }
        }, "voice").start();
    }

    void stop() { on = false; }
}
