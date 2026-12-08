package com.genivibe.apps.sandguard.tunnel.fake;

/** Mirrors the generated {@code sandguardproxy.Tunnel}. */
public final class FakeTunnel {
    public boolean stopped;
    public long handshakeWaitMillis = -1;
    public String probedUrl;
    public String handshakeError;

    public String probe(String url, long timeoutMillis) throws Exception {
        probedUrl = url;
        return "203.0.113.9";
    }

    public long proxyPort() {
        return 42001;
    }

    public String proxyURL() {
        return "http://127.0.0.1:42001";
    }

    public boolean running() {
        return !stopped;
    }

    public long socksPort() {
        return 42002;
    }

    public String stats() {
        return "handshake 1s ago, rx 1.0 KiB, tx 2.0 KiB";
    }

    public void stop() {
        stopped = true;
    }

    public void waitForHandshake(long timeoutMillis) throws Exception {
        handshakeWaitMillis = timeoutMillis;
        if (handshakeError != null) throw new Exception(handshakeError);
    }
}
