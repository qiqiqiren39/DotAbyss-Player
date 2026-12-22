package org.dotabyss.player;

import android.content.Context;
import android.net.nsd.*;
import android.os.*;
import java.net.*;
import java.util.ArrayDeque;
import java.util.function.IntConsumer;

/** Resolve one advertised endpoint belonging to this phone. Never connect to a LAN peer. */
final class LocalDiscovery implements NsdManager.DiscoveryListener {
    static final String PAIR = "_adb-tls-pairing._tcp";
    static final String CONNECT = "_adb-tls-connect._tcp";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final NsdManager nsd;
    private final IntConsumer result;
    private final ArrayDeque<NsdServiceInfo> queue = new ArrayDeque<>();
    private boolean resolving, closed;

    LocalDiscovery(Context context, String type, int seconds, IntConsumer result) {
        nsd = context.getSystemService(NsdManager.class);
        this.result = result;
        main.postDelayed(() -> complete(0), seconds * 1000L);
        try {
            nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, this);
        } catch (RuntimeException e) {
            main.post(() -> complete(0));
        }
    }

    public void onServiceFound(NsdServiceInfo info) {
        main.post(() -> {
            if (closed) return;
            queue.add(info);
            resolveNext();
        });
    }

    // Older Android releases allow only one outstanding resolve at a time.
    private void resolveNext() {
        if (closed || resolving || queue.isEmpty()) return;
        resolving = true;
        try {
            nsd.resolveService(queue.remove(), new NsdManager.ResolveListener() {
                public void onResolveFailed(NsdServiceInfo info, int error) {
                    main.post(() -> resolved(0));
                }
                public void onServiceResolved(NsdServiceInfo info) {
                    InetAddress host = info.getHost();
                    try {
                        if (host != null && NetworkInterface.getByInetAddress(host) != null) {
                            main.post(() -> resolved(info.getPort()));
                            return;
                        }
                    } catch (SocketException ignored) {}
                    main.post(() -> resolved(0));
                }
            });
        } catch (RuntimeException e) {
            main.post(() -> resolved(0));
        }
    }

    private void resolved(int port) {
        resolving = false;
        if (port > 1023 && port <= 65535) complete(port);
        else resolveNext();
    }

    private void complete(int port) {
        if (closed) return;
        close();
        result.accept(port);
    }

    void close() {
        if (closed) return;
        closed = true;
        main.removeCallbacksAndMessages(null);
        try { nsd.stopServiceDiscovery(this); } catch (RuntimeException ignored) {}
    }

    public void onStartDiscoveryFailed(String type, int error) { main.post(() -> complete(0)); }
    public void onServiceLost(NsdServiceInfo info) { main.post(() -> queue.removeIf(
        item -> item.getServiceName().equals(info.getServiceName()))); }
    public void onDiscoveryStarted(String type) {}
    public void onDiscoveryStopped(String type) {}
    public void onStopDiscoveryFailed(String type, int error) {}
}
