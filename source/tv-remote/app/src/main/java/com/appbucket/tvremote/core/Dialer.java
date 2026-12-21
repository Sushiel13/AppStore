package com.appbucket.tvremote.core;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.GeneralSecurityException;
import java.security.cert.X509Certificate;
import javax.net.ssl.SSLSocket;

/** Opens a plain connection to the TV. Android replaces this with one that always uses Wi-Fi. */
public interface Dialer {
    Socket open(String host, int port, int timeoutMs) throws IOException;

    Dialer PLAIN = (host, port, timeoutMs) -> {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, port), timeoutMs);
        } catch (IOException e) {
            s.close();
            throw e;
        }
        return s;
    };

    /** Connects and finishes the TLS handshake. */
    static SSLSocket tls(Dialer d, Identity me, String host, int port) throws IOException, GeneralSecurityException {
        Socket raw = d.open(host, port, 5000);
        try {
            raw.setTcpNoDelay(true);
            raw.setSoTimeout(10000);
            SSLSocket s = (SSLSocket) me.tls().getSocketFactory().createSocket(raw, host, port, true);
            s.setUseClientMode(true);
            s.startHandshake();
            return s;
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            raw.close();
            throw e;
        }
    }

    static X509Certificate peer(SSLSocket s) throws IOException {
        return (X509Certificate) s.getSession().getPeerCertificates()[0];
    }
}
