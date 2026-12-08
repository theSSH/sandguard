# The tunnel is reached by name through NativeTunnelBridge, so the generated
# gomobile classes must survive shrinking.
-keep class sandguardproxy.** { *; }
-keep class go.** { *; }

# Compose and AndroidX ship their own rules; nothing else here is reflective.
