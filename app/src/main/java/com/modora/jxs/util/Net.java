package com.modora.jxs.util;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Dns;
import okhttp3.EventListener;
import okhttp3.Handshake;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;

/**
 * One shared HTTP stack. Tries IPv4 first (broken IPv6 is a common cause of long stalls) and
 * records DNS / connect / TLS / server-wait timings so slow requests can be diagnosed.
 */
public final class Net {
    private Net() {}

    public static final class Timing {
        public volatile long dns = -1, tcp = -1, tls = -1, wait = -1;
        public final long startNs = System.nanoTime();
        public volatile long firstNs = -1;

        public void markFirst() { if (firstNs < 0) firstNs = System.nanoTime(); }
        public long firstMs() { return firstNs < 0 ? -1 : (firstNs - startNs) / 1_000_000; }
        public long totalMs() { return (System.nanoTime() - startNs) / 1_000_000; }

        private static String f(long ms) { return ms < 1000 ? ms + "ms" : String.format("%.1fs", ms / 1000.0); }

        public String summary() {
            StringBuilder sb = new StringBuilder();
            if (dns >= 0) sb.append("dns ").append(f(dns));
            if (tcp >= 0) sb.append(" | connect ").append(f(tcp));
            if (tls >= 0) sb.append(" | tls ").append(f(tls));
            if (wait >= 0) sb.append(" | server ").append(f(wait));
            if (sb.length() == 0) sb.append("connection reused");
            return sb.toString().trim();
        }
    }

    private static final Dns IPV4_FIRST = new Dns() {
        @Override
        public List<InetAddress> lookup(String hostname) throws java.net.UnknownHostException {
            List<InetAddress> all = Dns.SYSTEM.lookup(hostname);
            List<InetAddress> v4 = new ArrayList<>(), v6 = new ArrayList<>();
            for (InetAddress a : all) if (a instanceof Inet4Address) v4.add(a); else v6.add(a);
            v4.addAll(v6);
            return v4;
        }
    };

    private static final class Listener extends EventListener {
        private final Timing t;
        private long dnsT, tcpT, tlsT, reqEnd;

        Listener(Timing t) { this.t = t; }

        @Override public void dnsStart(Call c, String d) { dnsT = System.nanoTime(); }
        @Override public void dnsEnd(Call c, String d, List<InetAddress> l) {
            if (t != null) t.dns = (System.nanoTime() - dnsT) / 1_000_000;
        }
        @Override public void connectStart(Call c, InetSocketAddress a, Proxy p) { tcpT = System.nanoTime(); }
        @Override public void secureConnectStart(Call c) { tlsT = System.nanoTime(); }
        @Override public void secureConnectEnd(Call c, Handshake h) {
            if (t != null) t.tls = (System.nanoTime() - tlsT) / 1_000_000;
        }
        @Override public void connectEnd(Call c, InetSocketAddress a, Proxy p, Protocol pr) {
            if (t != null) {
                long total = (System.nanoTime() - tcpT) / 1_000_000;
                t.tcp = Math.max(0, total - Math.max(0, t.tls));
            }
        }
        @Override public void requestHeadersEnd(Call c, Request r) { reqEnd = System.nanoTime(); }
        @Override public void requestBodyEnd(Call c, long n) { reqEnd = System.nanoTime(); }
        @Override public void responseHeadersStart(Call c) {
            if (t != null && reqEnd != 0) t.wait = (System.nanoTime() - reqEnd) / 1_000_000;
        }
    }

    private static OkHttpClient base;
    private static String baseSig = "";

    public static synchronized OkHttpClient client(int connectSec, int readSec) {
        String sig = Prefs.ipv4First() + "|" + Prefs.http1();
        if (base == null || !sig.equals(baseSig)) {
            OkHttpClient.Builder b = new OkHttpClient.Builder()
                    .eventListenerFactory(call -> new Listener(call.request().tag(Timing.class)));
            if (Prefs.ipv4First()) b.dns(IPV4_FIRST);
            if (Prefs.http1()) b.protocols(Collections.singletonList(Protocol.HTTP_1_1));
            base = b.build();
            baseSig = sig;
        }
        return base.newBuilder()
                .connectTimeout(connectSec, TimeUnit.SECONDS)
                .readTimeout(readSec, TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .build();
    }

    public static String explain(Throwable e) {
        if (e instanceof java.net.SocketTimeoutException)
            return "Timed out. The network is slow or the endpoint is blocked. Try a VPN or another provider.";
        if (e instanceof java.net.UnknownHostException)
            return "Cannot resolve the host. Check the base URL and your internet connection.";
        if (e instanceof javax.net.ssl.SSLException)
            return "TLS error: " + e.getMessage();
        if (e instanceof IOException && e.getMessage() != null) return e.getMessage();
        return String.valueOf(e);
    }
}
