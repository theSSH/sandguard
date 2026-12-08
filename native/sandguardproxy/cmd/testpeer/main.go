// Command testpeer runs a WireGuard peer you can point the app at while
// developing: a userspace device that serves a page from inside its own tunnel.
//
// It prints a ready-to-import wg-quick profile, so no server, no root, and no
// real VPN account are needed to exercise a full session end to end.
//
//	go run ./cmd/testpeer -endpoint 10.0.2.2:51820   # 10.0.2.2 is the host, seen from an emulator
package main

import (
	"crypto/rand"
	"encoding/base64"
	"encoding/hex"
	"flag"
	"fmt"
	"log"
	"net"
	"net/http"
	"net/netip"
	"os"
	"os/signal"
	"syscall"
	"time"

	"golang.org/x/crypto/curve25519"
	"golang.zx2c4.com/wireguard/conn"
	"golang.zx2c4.com/wireguard/device"
	"golang.zx2c4.com/wireguard/tun/netstack"
)

const (
	peerAddress   = "10.7.0.1"
	clientAddress = "10.7.0.2"
	mtu           = 1420
)

const codePage = `<!doctype html><meta name="viewport" content="width=device-width, initial-scale=1">
<title>verify</title><h1>verification code</h1>
<p>signed in</p>
<div style="height:70vh;background:#eef"></div>
<form method="post" action="/verify">
  <input type="text" id="otp" name="otp" maxlength="6" inputmode="numeric">
  <button type="submit">verify</button>
</form>
<p id="size">size</p>
<script>
  function show() {
    document.getElementById('size').textContent =
      'inner ' + innerWidth + 'x' + innerHeight +
      ' | client ' + document.documentElement.clientWidth + 'x' + document.documentElement.clientHeight +
      ' | visual ' + Math.round(visualViewport.width) + 'x' + Math.round(visualViewport.height);
  }
  show();
  visualViewport.addEventListener('resize', show);
  addEventListener('resize', show);
</script>`

func main() {
	port := flag.Int("port", 51820, "UDP port to listen on")
	endpoint := flag.String("endpoint", "", "endpoint to advertise in the printed profile (default 127.0.0.1:<port>)")
	body := flag.String("body", "sandguard test peer: this page came through the tunnel", "text served at http://10.7.0.1/")
	flag.Parse()

	serverPrivate, serverPublic := generateKeyPair()
	clientPrivate, clientPublic := generateKeyPair()

	tunDevice, tunnelNet, err := netstack.CreateNetTUN(
		[]netip.Addr{netip.MustParseAddr(peerAddress)}, nil, mtu)
	if err != nil {
		log.Fatalf("create interface: %v", err)
	}

	dev := device.NewDevice(tunDevice, conn.NewDefaultBind(), device.NewLogger(device.LogLevelError, "testpeer: "))
	uapi := fmt.Sprintf(""+
		"private_key=%s\n"+
		"listen_port=%d\n"+
		"public_key=%s\n"+
		"allowed_ip=%s/32\n",
		hex.EncodeToString(serverPrivate), *port, hex.EncodeToString(clientPublic), clientAddress)
	if err := dev.IpcSet(uapi); err != nil {
		log.Fatalf("configure: %v", err)
	}
	if err := dev.Up(); err != nil {
		log.Fatalf("bring up: %v", err)
	}
	defer dev.Close()

	listener, err := tunnelNet.ListenTCP(&net.TCPAddr{Port: 80})
	if err != nil {
		log.Fatalf("listen inside the tunnel: %v", err)
	}
	mux := http.NewServeMux()
	mux.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		log.Printf("%s %s from %s", r.Method, r.URL.Path, r.RemoteAddr)
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		fmt.Fprintf(w, "<!doctype html><title>sandguard test peer</title><h1>%s</h1><p>path: %s</p>", *body, r.URL.Path)
	})
	// A page that remembers being visited, in the two places a session can be
	// told to wipe: a cookie the server sets with a real expiry, and local
	// storage. Reopening it says whether either survived.
	mux.HandleFunc("/remember", func(w http.ResponseWriter, r *http.Request) {
		log.Printf("GET /remember from %s (cookie: %q)", r.RemoteAddr, r.Header.Get("Cookie"))
		seen, err := r.Cookie("seen")
		if err != nil {
			http.SetCookie(w, &http.Cookie{
				Name:    "seen",
				Value:   time.Now().Format("15:04:05"),
				Path:    "/",
				Expires: time.Now().Add(30 * 24 * time.Hour),
			})
		}
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		cookie := "none"
		if seen != nil {
			cookie = seen.Value
		}
		fmt.Fprintf(w, `<!doctype html><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>remember</title><style>body{font:17px/1.6 sans-serif;margin:16px}b{font-size:26px}</style>
<p>cookie: <b>%s</b></p>
<p>storage: <b id="s">…</b></p>
<script>
 const had = localStorage.getItem('seen');
 document.getElementById('s').textContent = had || 'none';
 if (!had) localStorage.setItem('seen', new Date().toLocaleTimeString());
</script>`, cookie)
	})

	// A page that keeps talking after it has loaded, so a tunnel rebuilt under
	// a *live* page can be told apart from one that only works on reload: the
	// counter on screen and the peer's log both stop the moment its requests
	// stop arriving.
	mux.HandleFunc("/live", func(w http.ResponseWriter, r *http.Request) {
		log.Printf("GET /live from %s", r.RemoteAddr)
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		fmt.Fprint(w, `<!doctype html><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>live probe</title>
<style>body{font:16px/1.5 sans-serif;margin:16px}
 b{font-size:40px} #err{color:#c00;white-space:pre-wrap}</style>
<p>sent <b id="n">0</b> · ok <b id="ok">0</b></p>
<p id="last">—</p>
<p id="err"></p>
<p><input id="typed" placeholder="type here to prove the page survived"></p>
<script>
let n = 0, ok = 0;
async function ping() {
  n++; document.getElementById('n').textContent = n;
  try {
    const res = await fetch('/ping?n=' + n, { cache: 'no-store' });
    const text = await res.text();
    ok++;
    document.getElementById('ok').textContent = ok;
    document.getElementById('last').textContent = text;
  } catch (e) {
    document.getElementById('err').textContent = 'ping ' + n + ': ' + e;
  }
}
setInterval(ping, 2000);
ping();
</script>`)
	})
	mux.HandleFunc("/ping", func(w http.ResponseWriter, r *http.Request) {
		log.Printf("GET /ping?%s from %s", r.URL.RawQuery, r.RemoteAddr)
		w.Header().Set("Content-Type", "text/plain; charset=utf-8")
		w.Header().Set("Cache-Control", "no-store")
		fmt.Fprintf(w, "ping %s answered at %s", r.URL.Query().Get("n"), time.Now().Format("15:04:05"))
	})

	// A two-step login, the shape that broke autofill in the field: the code
	// field only exists after the password has been accepted, and it calls
	// itself nothing but "otp".
	mux.HandleFunc("/login", func(w http.ResponseWriter, r *http.Request) {
		log.Printf("%s /login from %s", r.Method, r.RemoteAddr)
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		if r.Method != http.MethodPost {
			fmt.Fprint(w, `<!doctype html><title>sign in</title><h1>sign in</h1>
<form method="post" action="/login">
  <input type="text" id="username" name="username" placeholder="ID">
  <input type="password" id="password" name="password" placeholder="Password">
  <button type="submit">next</button>
</form>`)
			return
		}
		_ = r.ParseForm()
		log.Printf("step 1: username=%q password=%q", r.PostForm.Get("username"), r.PostForm.Get("password"))
		// The code field sits below the fold, as it does on the real site:
		// a window that does not shrink when the keyboard opens leaves it
		// under the keyboard with no way to scroll to it.
		fmt.Fprintf(w, `<!doctype html><meta name="viewport" content="width=device-width, initial-scale=1">
<title>verify</title><h1>verification code</h1>
<p>signed in as %s</p>
<div style="height:70vh;background:#eef"></div>
<form method="post" action="/verify">
  <input type="text" id="otp" name="otp" maxlength="6" inputmode="numeric">
  <button type="submit">verify</button>
</form>
<p id="size">size</p>
<script>
  function show() {
    document.getElementById('size').textContent =
      'inner ' + innerWidth + 'x' + innerHeight +
      ' | client ' + document.documentElement.clientWidth + 'x' + document.documentElement.clientHeight +
      ' | visual ' + Math.round(visualViewport.width) + 'x' + Math.round(visualViewport.height);
  }
  show();
  visualViewport.addEventListener('resize', show);
  addEventListener('resize', show);
</script>`, r.PostForm.Get("username"))
	})
	// The two symptoms reported from the field, in one page: a block far wider
	// than the screen (an org chart), and a modal centred in the viewport. A
	// WebView that sizes its layout viewport to its contents rather than to its
	// window reports the document's own size in clientWidth/clientHeight, makes
	// 50vh half the document instead of half the screen, and centres the modal
	// somewhere off screen - leaving only its backdrop in view. The reading is
	// taken after a delay so it reflects the settled layout, not the first pass.
	mux.HandleFunc("/viewport", func(w http.ResponseWriter, r *http.Request) {
		log.Printf("GET /viewport from %s", r.RemoteAddr)
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		fmt.Fprint(w, `<!doctype html><meta name="viewport" content="width=device-width, initial-scale=1">
<title>viewport probe</title>
<style>
  body { margin: 0; font: 16px/1.4 sans-serif; }
  #chart { width: 1800px; height: 240px; background: #cfe; }
  #chart b { font-size: 20px; }
  #backdrop { position: fixed; top: 0; left: 0; right: 0; bottom: 0; background: rgba(0,0,0,.35); }
  #modal { position: fixed; left: 50%; top: 50%; transform: translate(-50%,-50%);
           width: 280px; padding: 24px; background: #f66; border-radius: 8px; }
</style>
<div id="chart"><b>org chart</b> — 1800px wide on purpose</div>
<div id="vh" style="height:50vh"></div>
<div style="height:100%"><div id="pct" style="height:100%"></div></div>
<p id="reading">measuring…</p>
<div id="backdrop"></div>
<div id="modal"><h2>새 권한 신청</h2><p>modal body</p></div>
<script>
  setTimeout(function(){
  var meta = document.querySelector('meta[name=viewport]');
  document.getElementById('reading').textContent = [
    'inner ' + innerWidth + 'x' + innerHeight,
    'client ' + document.documentElement.clientWidth + 'x' + document.documentElement.clientHeight,
    'visual ' + Math.round(visualViewport.width) + 'x' + Math.round(visualViewport.height) + ' @' + visualViewport.scale.toFixed(2),
    'screen ' + screen.width + 'x' + screen.height,
    'outer ' + outerWidth + 'x' + outerHeight,
    'dpr ' + devicePixelRatio,
    'meta ' + (meta ? meta.content : 'none'),
    'chartRect ' + Math.round(document.getElementById('chart').getBoundingClientRect().width),
    'vh50 ' + getComputedStyle(document.getElementById('vh')).height,
    'pct100 ' + getComputedStyle(document.getElementById('pct')).height,
    'modalRect ' + JSON.stringify(document.getElementById('modal').getBoundingClientRect().toJSON())
  ].join(' | ');
  }, 1500);
</script>`)
	})
	// A page that uses exactly the two CSS features the target site depends on,
	// so an engine can be asked what it supports without needing the site.
	mux.HandleFunc("/css-probe", func(w http.ResponseWriter, r *http.Request) {
		log.Printf("GET /css-probe from %s", r.RemoteAddr)
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		fmt.Fprint(w, `<!doctype html><meta name="viewport" content="width=device-width, initial-scale=1">
<title>css probe</title>
<style>
  .panel { flex: none; min-height: 0; max-height: calc(100dvh - 200px); background: #eee; }
  .wrap:has(.drawer) .scroll { height: 123px; }
</style>
<div class="wrap"><div class="drawer"></div><div class="scroll" id="scroll">scroll</div></div>
<div class="panel" id="panel">panel</div>
<pre id="out" style="font-size:16px"></pre>
<script>
  var lines = [
    'ua=' + navigator.userAgent,
    'dvh=' + (CSS.supports('height', '100dvh') ? 'yes' : 'NO'),
    'has=' + (CSS.supports('selector(:has(*))') ? 'yes' : 'NO'),
    'dialog=' + (typeof HTMLDialogElement !== 'undefined' ? 'yes' : 'NO'),
    'panelMaxHeight=' + getComputedStyle(document.getElementById('panel')).maxHeight,
    'scrollHeight=' + getComputedStyle(document.getElementById('scroll')).height
  ];
  document.getElementById('out').textContent = lines.join('\n');
</script>`)
	})
	// The same code page over GET, so the keyboard can be exercised without
	// walking through the form every time.
	mux.HandleFunc("/code", func(w http.ResponseWriter, r *http.Request) {
		log.Printf("GET /code from %s", r.RemoteAddr)
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		fmt.Fprint(w, codePage)
	})
	mux.HandleFunc("/verify", func(w http.ResponseWriter, r *http.Request) {
		_ = r.ParseForm()
		code := r.PostForm.Get("otp")
		log.Printf("step 2: otp=%q", code)
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		fmt.Fprintf(w, "<!doctype html><title>done</title><h1>code received: %s</h1>", code)
	})
	go http.Serve(listener, mux)

	advertised := *endpoint
	if advertised == "" {
		advertised = fmt.Sprintf("127.0.0.1:%d", *port)
	}
	fmt.Printf(""+
		"# sandguard test peer is up on UDP %d, serving http://%s/\n"+
		"[Interface]\n"+
		"PrivateKey = %s\n"+
		"Address = %s/32\n"+
		"\n"+
		"[Peer]\n"+
		"PublicKey = %s\n"+
		"AllowedIPs = 10.7.0.0/24\n"+
		"Endpoint = %s\n",
		*port, peerAddress,
		base64.StdEncoding.EncodeToString(clientPrivate), clientAddress,
		base64.StdEncoding.EncodeToString(serverPublic), advertised)

	signals := make(chan os.Signal, 1)
	signal.Notify(signals, syscall.SIGINT, syscall.SIGTERM)
	<-signals
}

func generateKeyPair() (private, public []byte) {
	private = make([]byte, 32)
	if _, err := rand.Read(private); err != nil {
		log.Fatalf("read random bytes: %v", err)
	}
	private[0] &= 248
	private[31] = (private[31] & 127) | 64

	public, err := curve25519.X25519(private, curve25519.Basepoint)
	if err != nil {
		log.Fatalf("derive public key: %v", err)
	}
	return private, public
}
