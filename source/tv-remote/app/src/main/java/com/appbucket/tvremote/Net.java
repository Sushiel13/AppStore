package com.appbucket.tvremote;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import com.appbucket.tvremote.core.Dialer;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Home-network helpers. */
final class Net {
    private Net() { }

    /** The Wi-Fi (or cable) network, even when the phone prefers mobile data because Wi-Fi has no internet. */
    static Network lan(Context c) {
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        for (Network n : cm.getAllNetworks()) {
            NetworkCapabilities k = cm.getNetworkCapabilities(n);
            if (k == null || k.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
            if (k.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || k.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return n;
        }
        return null;
    }

    static Dialer dialer(Context c) {
        Context app = c.getApplicationContext();
        return (host, port, timeoutMs) -> {
            Network n = lan(app);
            Socket s = new Socket();
            try {
                // A VPN or ad blocker may forbid choosing the network. Then the normal route is used.
                if (n != null) try { n.bindSocket(s); } catch (IOException ignored) {
                    s.close();
                    s = new Socket();
                }
                s.connect(new InetSocketAddress(host, port), timeoutMs);
                return s;
            } catch (IOException e) {
                s.close();
                throw e;
            }
        };
    }

    /** This phone's home-network addresses, including when the TV is using the phone's own hotspot. */
    static List<InterfaceAddress> localAddresses() {
        List<InterfaceAddress> r = new ArrayList<>();
        try {
            for (NetworkInterface i : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                String name = i.getName();
                if (!i.isUp() || i.isLoopback() || i.isPointToPoint() || name.startsWith("rmnet")
                        || name.startsWith("ccmni") || name.startsWith("tun") || name.startsWith("dummy")) continue;
                for (InterfaceAddress a : i.getInterfaceAddresses()) {
                    if (a.getAddress() instanceof Inet4Address && a.getAddress().isSiteLocalAddress()) r.add(a);
                }
            }
        } catch (IOException ignored) { }
        return r;
    }

    /** The 254 neighbours of each local address. */
    static Set<String> neighbours() {
        Set<String> r = new LinkedHashSet<>();
        Set<String> mine = new LinkedHashSet<>();
        for (InterfaceAddress a : localAddresses()) {
            String ip = a.getAddress().getHostAddress();
            mine.add(ip);
            String base = ip.substring(0, ip.lastIndexOf('.') + 1);
            for (int i = 1; i < 255; i++) r.add(base + i);
        }
        r.removeAll(mine);
        return r;
    }

    /** Wake-on-LAN, for TVs that leave the network while switched off. */
    static void wake(String mac) {
        String[] parts = mac.split("[:-]");
        if (parts.length != 6) return;
        byte[] p = new byte[102];
        for (int i = 0; i < 6; i++) p[i] = (byte) 0xFF;
        for (int i = 6; i < p.length; i++) p[i] = (byte) Integer.parseInt(parts[i % 6], 16);
        List<InetAddress> to = new ArrayList<>();
        try { to.add(InetAddress.getByName("255.255.255.255")); } catch (IOException ignored) { }
        for (InterfaceAddress a : localAddresses()) if (a.getBroadcast() != null) to.add(a.getBroadcast());
        for (InetAddress a : to) {
            try (DatagramSocket s = new DatagramSocket()) {
                s.setBroadcast(true);
                for (int i = 0; i < 3; i++) s.send(new DatagramPacket(p, p.length, a, 9));
            } catch (IOException ignored) { }
        }
    }
}
