package com.genivibe.apps.sandguard.tunnel.fake;

/** Mirrors the generated {@code sandguardproxy.Sandguardproxy} entry point. */
public abstract class FakeEntry {
    public static FakeTunnel lastTunnel;
    public static FakeOptions lastOptions;
    public static String lastConfig;
    public static FakeLogger logger;
    public static String startError;

    public static void reset() {
        lastTunnel = null;
        lastOptions = null;
        lastConfig = null;
        logger = null;
        startError = null;
    }

    public static String configSummary(String configText) throws Exception {
        return "10.7.0.2/32 via vpn.example.com:51820";
    }

    public static FakeOptions newOptions() {
        return new FakeOptions();
    }

    public static void setLogger(FakeLogger value) {
        logger = value;
    }

    public static FakeTunnel start(String configText, FakeOptions options) throws Exception {
        if (startError != null) throw new Exception(startError);
        lastConfig = configText;
        lastOptions = options;
        lastTunnel = new FakeTunnel();
        return lastTunnel;
    }

    public static void validateConfig(String configText) throws Exception {
        if (!configText.contains("[Interface]")) throw new Exception("[Interface] is missing");
    }
}
