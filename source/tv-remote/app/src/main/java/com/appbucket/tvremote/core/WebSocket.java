package com.appbucket.tvremote.core;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

/** The client side of a WebSocket (RFC 6455), as much of it as LG TVs use. */
final class WebSocket implements Closeable {
    private static final int MAX = 8 << 20;

    private final Socket socket;
    private final InputStream in;
    private final SecureRandom random = new SecureRandom();

    /** Upgrades a connected socket. The socket is closed when that fails. */
    WebSocket(Socket socket, String host, int port, String path) throws IOException {
        this.socket = socket;
        try {
            byte[] nonce = new byte[16];
            random.nextBytes(nonce);
            StringBuilder key = new StringBuilder();
            String abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
            // Base64 by hand: java.util.Base64 is missing before Android 8.
            for (int i = 0; i < 15; i += 3) {
                int v = (nonce[i] & 255) << 16 | (nonce[i + 1] & 255) << 8 | nonce[i + 2] & 255;
                for (int s = 18; s >= 0; s -= 6) key.append(abc.charAt(v >> s & 63));
            }
            key.append(abc.charAt((nonce[15] & 255) >> 2)).append(abc.charAt((nonce[15] & 3) << 4)).append("==");
            socket.getOutputStream().write(("GET " + path + " HTTP/1.1\r\nHost: " + host + ":" + port
                    + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: " + key
                    + "\r\nSec-WebSocket-Version: 13\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            in = new BufferedInputStream(socket.getInputStream());
            String status = line();
            if (!status.startsWith("HTTP/1.1 101")) throw new IOException("not a WebSocket: " + status);
            for (int n = 0; !line().isEmpty(); n++) if (n > 100) throw new IOException("too many headers");
        } catch (IOException | RuntimeException e) {
            socket.close();
            throw e;
        }
    }

    private String line() throws IOException {
        StringBuilder b = new StringBuilder();
        for (int c; (c = read()) != '\n'; ) {
            if (c != '\r') b.append((char) c);
            if (b.length() > 8192) throw new IOException("header too long");
        }
        return b.toString();
    }

    private int read() throws IOException {
        int c = in.read();
        if (c < 0) throw new EOFException("closed by TV");
        return c;
    }

    void send(String text) throws IOException {
        frame(1, text.getBytes(StandardCharsets.UTF_8));
    }

    void ping() throws IOException {
        frame(9, new byte[0]);
    }

    private synchronized void frame(int op, byte[] data) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream(data.length + 14);
        o.write(0x80 | op);
        if (data.length < 126) {
            o.write(0x80 | data.length);
        } else if (data.length < 65536) {
            o.write(0x80 | 126);
            o.write(data.length >> 8);
            o.write(data.length);
        } else {
            o.write(0x80 | 127);
            for (int s = 56; s >= 0; s -= 8) o.write((int) ((long) data.length >> s));
        }
        byte[] mask = new byte[4];
        random.nextBytes(mask);
        o.write(mask, 0, 4);
        for (int i = 0; i < data.length; i++) o.write(data[i] ^ mask[i & 3]);
        socket.getOutputStream().write(o.toByteArray());
        socket.getOutputStream().flush();
    }

    /** The next text message. Pings are answered, pongs skipped. */
    String receive() throws IOException {
        ByteArrayOutputStream message = new ByteArrayOutputStream();
        while (true) {
            int b0 = read(), b1 = read(), op = b0 & 15;
            long len = b1 & 127;
            if (len >= 126) {
                int n = len == 126 ? 2 : 8;
                len = 0;
                while (n-- > 0) len = len << 8 | read();
            }
            if ((b1 & 128) != 0 || len < 0 || len + message.size() > MAX) throw new IOException("bad frame");
            byte[] data = new byte[(int) len];
            for (int off = 0, n; off < data.length; off += n) {
                n = in.read(data, off, data.length - off);
                if (n < 0) throw new EOFException("closed by TV");
            }
            if (op == 8) throw new EOFException("closed by TV");
            if (op == 9) frame(10, data);
            if (op >= 8) continue;
            message.write(data, 0, data.length);
            if ((b0 & 128) != 0) return new String(message.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    void timeout(int ms) throws IOException {
        socket.setSoTimeout(ms);
    }

    @Override public void close() {
        try { socket.close(); } catch (IOException ignored) { }
    }
}
