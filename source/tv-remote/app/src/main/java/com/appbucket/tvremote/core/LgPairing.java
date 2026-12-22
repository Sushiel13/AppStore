package com.appbucket.tvremote.core;

import java.io.Closeable;
import java.io.IOException;
import java.security.GeneralSecurityException;

/** First-time pairing with an LG TV: its owner allows the phone on the TV, or types the TV's PIN on the phone. */
public final class LgPairing implements Closeable {
    /** The owner said no, or didn't answer in time. */
    public static final class Refused extends IOException {
        Refused(String why) { super(why); }
    }

    private final LgLink link;
    private Object answer;
    /** After {@link #await}: what to keep for later connections. */
    public String key = "", certificate = "";
    public final String name, id;

    /** Connects and makes the TV show its question or PIN. */
    public LgPairing(Dialer dialer, Identity me, String host, boolean pin) throws IOException, GeneralSecurityException {
        link = LgLink.open(dialer, me, host, "");
        name = link.name;
        id = link.id;
        try {
            answer = link.register("", pin ? "PIN" : "PROMPT");
            if (Json.str(answer, "type").equals("error")) throw new Refused(Json.str(answer, "error"));
            link.ws.timeout(130000); // The TV gives up after 2 minutes.
        } catch (IOException | RuntimeException e) {
            link.close();
            throw e;
        }
    }

    /** Sends the PIN from the TV screen. The verdict comes from {@link #await}. */
    public void submit(String pin) throws IOException {
        link.request("pin", "pairing/setPin", Json.obj("pin", pin));
    }

    /**
     * Waits for the verdict.
     * @return true when paired, false when the PIN was wrong and can be typed again
     */
    public boolean await() throws IOException {
        while (true) {
            String type = Json.str(answer, "type"), from = Json.str(answer, "id");
            if (type.equals("registered")) {
                key = Json.str(answer, "payload", "client-key");
                if (key.isEmpty()) throw new IOException("TV gave no key");
                certificate = link.fingerprint;
                return true;
            }
            if (type.equals("error")) {
                answer = null;
                if (from.equals("pin")) return false;
                throw new Refused("refused");
            }
            answer = link.receive();
        }
    }

    @Override public void close() { link.close(); }

    /** {name, id} of the LG TV at this address. Fails when there is none. Shows nothing on the TV. */
    public static String[] identify(Dialer d, Identity me, String host) throws IOException, GeneralSecurityException {
        try (LgLink l = LgLink.open(d, me, host, "")) {
            return new String[] {l.name, l.id};
        }
    }
}
