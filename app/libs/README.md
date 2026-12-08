`sandguard-proxy.aar` is generated, not committed:

```bash
ANDROID_NDK_HOME=$ANDROID_HOME/ndk/<version> ../native/build-aar.sh
```

Without it the app still builds and runs; starting a session then fails with
"native tunnel is missing" instead of silently sending traffic outside the
tunnel.
