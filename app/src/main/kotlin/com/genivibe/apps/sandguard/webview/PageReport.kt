package com.genivibe.apps.sandguard.webview

import org.json.JSONObject

/**
 * Asks the page what the engine is actually giving it.
 *
 * When a site renders differently here than in Chrome on the same phone, the
 * engine version answers nothing - both are Chromium. What differs is the frame
 * the page is laid out in: how tall the viewport is, what the dynamic viewport
 * units resolve to, and what scale the page ended up at. This reports exactly
 * that, from inside the page.
 */
object PageReport {

    fun script(): String = """
        (function () {
          var report = {
            ua: navigator.userAgent,
            dpr: window.devicePixelRatio,
            inner: window.innerWidth + 'x' + window.innerHeight,
            client: document.documentElement.clientWidth + 'x' + document.documentElement.clientHeight,
            scroll: document.documentElement.scrollWidth + 'x' + document.documentElement.scrollHeight,
            visual: window.visualViewport
              ? Math.round(window.visualViewport.width) + 'x' + Math.round(window.visualViewport.height) +
                ' @' + window.visualViewport.scale.toFixed(2)
              : 'none',
            supportsDvh: CSS.supports('height', '100dvh'),
            supportsHas: CSS.supports('selector(:has(*))'),
            viewportMeta: (document.querySelector('meta[name=viewport]') || {}).content || 'none'
          };

          // What the units the page relies on actually resolve to here.
          var probe = document.createElement('div');
          probe.style.cssText = 'position:absolute;top:-9999px;left:0;width:1px;height:100dvh';
          document.body.appendChild(probe);
          function measure(value) {
            probe.style.height = value;
            void probe.offsetHeight; // force layout, or the read is stale
            return getComputedStyle(probe).height;
          }
          report.dvh = measure('100dvh');
          report.vh = measure('100vh');
          report.svh = measure('100svh');
          probe.remove();

          // The shortest of the page's own big containers, which is what a
          // collapsed layout looks like from the outside.
          var shortest = null;
          var blocks = document.querySelectorAll('main, section, div');
          for (var i = 0; i < blocks.length && i < 400; i++) {
            var rect = blocks[i].getBoundingClientRect();
            if (rect.width < window.innerWidth * 0.6) continue;
            if (shortest === null || rect.height < shortest.height) {
              shortest = { height: Math.round(rect.height), cls: (blocks[i].className || '').toString().slice(0, 60) };
            }
          }
          report.shortestWideBlock = shortest ? shortest.height + 'px [' + shortest.cls + ']' : 'none';
          return report;
        })();
    """.trimIndent()

    /** One line, in the order that matters when reading it back. */
    fun readable(json: String?): String {
        val payload = json?.takeIf { it.isNotBlank() && it != "null" } ?: return "unavailable"
        return runCatching {
            val parsed = JSONObject(payload)
            listOf(
                "inner=${parsed.optString("inner")}",
                "client=${parsed.optString("client")}",
                "scroll=${parsed.optString("scroll")}",
                "visual=${parsed.optString("visual")}",
                "dpr=${parsed.optDouble("dpr")}",
                "100vh=${parsed.optString("vh")}",
                "100dvh=${parsed.optString("dvh")}",
                "100svh=${parsed.optString("svh")}",
                "dvhSupported=${parsed.optBoolean("supportsDvh")}",
                "hasSupported=${parsed.optBoolean("supportsHas")}",
                "shortestWideBlock=${parsed.optString("shortestWideBlock")}",
                "viewport=${parsed.optString("viewportMeta")}",
                "ua=${parsed.optString("ua")}",
            ).joinToString("  ")
        }.getOrDefault("unreadable: $payload")
    }
}
