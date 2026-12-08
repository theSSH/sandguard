package com.genivibe.apps.sandguard.tunnel.fake;

/**
 * Mirrors the generated {@code sandguardproxy.Options}, including gomobile's
 * widening of Go's {@code int} to a Java {@code long}.
 */
public final class FakeOptions {
    public long proxyPort;
    public long socksPort;
    public long dialTimeoutMillis;
    public boolean verbose;

    public long getProxyPort() {
        return proxyPort;
    }

    public void setProxyPort(long value) {
        proxyPort = value;
    }

    public long getSocksPort() {
        return socksPort;
    }

    public void setSocksPort(long value) {
        socksPort = value;
    }

    public long getDialTimeoutMillis() {
        return dialTimeoutMillis;
    }

    public void setDialTimeoutMillis(long value) {
        dialTimeoutMillis = value;
    }

    public boolean getVerbose() {
        return verbose;
    }

    public void setVerbose(boolean value) {
        verbose = value;
    }
}
