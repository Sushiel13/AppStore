package com.appbucket.tvremote;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import com.appbucket.tvremote.core.Dialer;
import com.appbucket.tvremote.core.Identity;
import com.appbucket.tvremote.core.LgPairing;
import com.appbucket.tvremote.core.Pairing;
import com.appbucket.tvremote.core.RemoteClient;
import java.io.IOException;
import java.net.Inet4Address;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Finds TVs in two ways: by listening for their announcements, and, because many home routers
 * block those, by knocking on every address of the home network. All methods run on the main thread.
 */
final class Finder {
    interface Found {
        /**
         * @param service the announced name or an LG TV's id, or "" when not known
         * @param kind "lg", or "" for Android TV
         */
        void tv(String host, String name, String service, String mac, String kind);
        void finished();
    }

    private static final String TYPE = "_androidtvremote2._tcp";

    private final Context context;
    private final NsdManager nsd;
    private final Found found;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayDeque<NsdServiceInfo> toResolve = new ArrayDeque<>();
    private final Set<String> seen = new HashSet<>();
    private WifiManager.MulticastLock lock;
    private NsdManager.DiscoveryListener listening;
    private ExecutorService knocking;
    private boolean resolving;
    private int round;

    Finder(Context c, Found found) {
        context = c.getApplicationContext();
        nsd = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
        this.found = found;
    }

    void start(Identity me) {
        stop();
        int mine = round;
        try {
            lock = ((WifiManager) context.getSystemService(Context.WIFI_SERVICE)).createMulticastLock("find-tv");
            lock.setReferenceCounted(false);
            lock.acquire();
        } catch (RuntimeException ignored) { }

        listening = new NsdManager.DiscoveryListener() {
            @Override public void onServiceFound(NsdServiceInfo s) {
                main.post(() -> {
                    if (mine != round) return;
                    toResolve.add(s);
                    resolveNext();
                });
            }
            @Override public void onServiceLost(NsdServiceInfo s) { }
            @Override public void onDiscoveryStarted(String t) { }
            @Override public void onDiscoveryStopped(String t) { }
            @Override public void onStartDiscoveryFailed(String t, int e) {
                main.post(() -> { if (mine == round) listening = null; });
            }
            @Override public void onStopDiscoveryFailed(String t, int e) { }
        };
        try {
            nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, listening);
        } catch (RuntimeException e) {
            listening = null;
        }

        ExecutorService pool = Executors.newFixedThreadPool(96);
        knocking = pool;
        Dialer dialer = Net.dialer(context);
        new Thread(() -> {
            // Announcements usually arrive first and carry the TV's real name.
            try { Thread.sleep(1200); } catch (InterruptedException e) { return; }
            try {
                Set<String> all = Net.neighbours();
                for (String ip : all) pool.execute(() -> knock(dialer, me, ip, mine));
                for (int port : new int[] {3001, 3000}) {
                    for (String ip : all) pool.execute(() -> knockLg(dialer, me, ip, port, mine));
                }
                pool.shutdown();
                pool.awaitTermination(25, TimeUnit.SECONDS);
            } catch (Exception ignored) { }
            main.post(() -> { if (mine == round) found.finished(); });
        }, "find-tv").start();
    }

    private void knock(Dialer dialer, Identity me, String ip, int mine) {
        try {
            dialer.open(ip, RemoteClient.PORT, 900).close();
        } catch (IOException e) {
            return;
        }
        String[] who = {"", ""};
        try { who = Pairing.identify(dialer, me, ip); } catch (Exception ignored) { }
        String name = who[0], mac = who[1];
        main.post(() -> {
            if (mine == round) found.tv(ip, seen.contains(ip) ? "" : name, "", mac, "");
        });
    }

    private void knockLg(Dialer dialer, Identity me, String ip, int port, int mine) {
        try {
            dialer.open(ip, port, 900).close();
            String[] who = LgPairing.identify(dialer, me, ip); // Other things use these ports too.
            main.post(() -> { if (mine == round) found.tv(ip, who[0], who[1], "", "lg"); });
        } catch (Exception ignored) { }
    }

    @SuppressWarnings("deprecation")
    private void resolveNext() {
        if (resolving || toResolve.isEmpty()) return;
        resolving = true; // Older Android versions can only look up one at a time.
        int mine = round;
        nsd.resolveService(toResolve.poll(), new NsdManager.ResolveListener() {
            @Override public void onResolveFailed(NsdServiceInfo s, int e) { done(null); }
            @Override public void onServiceResolved(NsdServiceInfo s) { done(s); }

            private void done(NsdServiceInfo s) {
                main.post(() -> {
                    resolving = false;
                    if (mine == round && s != null && s.getHost() instanceof Inet4Address) {
                        String ip = s.getHost().getHostAddress();
                        seen.add(ip);
                        found.tv(ip, s.getServiceName(), s.getServiceName(), "", "");
                    }
                    resolveNext();
                });
            }
        });
    }

    void stop() {
        round++;
        toResolve.clear();
        seen.clear();
        if (listening != null) try { nsd.stopServiceDiscovery(listening); } catch (RuntimeException ignored) { }
        listening = null;
        if (knocking != null) knocking.shutdownNow();
        knocking = null;
        if (lock != null && lock.isHeld()) lock.release();
        lock = null;
    }
}
