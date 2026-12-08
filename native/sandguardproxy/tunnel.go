package sandguardproxy

import (
	"context"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/netip"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"

	"golang.zx2c4.com/wireguard/conn"
	"golang.zx2c4.com/wireguard/device"
	"golang.zx2c4.com/wireguard/tun/netstack"
)

// Options tunes a tunnel. Zero values are replaced by the defaults below, so
// callers (including the gomobile binding) can pass a fresh Options and only
// set what they care about.
type Options struct {
	// ProxyPort and SocksPort are loopback ports; 0 picks a free one.
	// Names avoid a leading acronym so the generated Java accessors stay
	// predictable for the Kotlin bridge.
	ProxyPort int
	SocksPort int
	// DialTimeoutMillis bounds a single connection attempt through the tunnel.
	DialTimeoutMillis int
	// Verbose mirrors wireguard-go's handshake chatter into the log sink.
	Verbose bool
	// MTU overrides the profile's own MTU. The Android side lowers it when
	// another VPN owns the default route, because the tunnel's packets then
	// have to fit inside that VPN's tunnel as well.
	MTU int
}

// NewOptions returns the default options. gomobile bindings cannot construct
// Go structs directly, so this is the entry point for the Android side.
func NewOptions() *Options { return &Options{} }

const (
	defaultDialTimeout = 20 * time.Second
	loopback           = "127.0.0.1"
)

// newBind is a seam for tests that need to constrain the path the tunnel's own
// packets travel over.
var newBind = func() conn.Bind { return conn.NewDefaultBind() }

// Tunnel is a running userspace WireGuard interface plus the loopback proxies
// that expose it. It never claims the system VPN slot.
type Tunnel struct {
	device     *device.Device
	net        *netstack.Net
	httpServer *http.Server
	httpLn     net.Listener
	socks      *socksServer
	socksLn    net.Listener

	client    *http.Client
	endpoints []string

	mu      sync.Mutex
	stopped bool
}

// Start brings up a tunnel from a wg-quick configuration and returns once the
// proxies are accepting connections. It does not wait for a handshake; call
// WaitForHandshake if the caller wants to fail fast on a dead peer.
func Start(configText string, opts *Options) (*Tunnel, error) {
	if opts == nil {
		opts = NewOptions()
	}
	cfg, err := ParseConfig(configText)
	if err != nil {
		return nil, err
	}

	dialTimeout := defaultDialTimeout
	if opts.DialTimeoutMillis > 0 {
		dialTimeout = time.Duration(opts.DialTimeoutMillis) * time.Millisecond
	}

	// Endpoint hostnames resolve on the system network (WARP, Wi-Fi, LTE);
	// wireguard-go's bind only understands literal addresses.
	resolveCtx, cancel := context.WithTimeout(context.Background(), dialTimeout)
	defer cancel()
	resolved, err := resolveEndpoints(resolveCtx, cfg)
	if err != nil {
		return nil, err
	}
	uapi, err := cfg.UAPI(resolved)
	if err != nil {
		return nil, err
	}

	mtu := effectiveMTU(cfg, opts)
	tunDevice, tunnelNet, err := netstack.CreateNetTUN(cfg.LocalAddrs(), cfg.DNS, mtu)
	if err != nil {
		return nil, fmt.Errorf("create userspace interface: %w", err)
	}

	logLevel := device.LogLevelError
	if opts.Verbose {
		logLevel = device.LogLevelVerbose
	}
	dev := device.NewDevice(tunDevice, newBind(), newDeviceLogger(logLevel))
	if err := dev.IpcSet(uapi); err != nil {
		dev.Close()
		return nil, fmt.Errorf("apply configuration: %w", err)
	}
	if err := dev.Up(); err != nil {
		dev.Close()
		return nil, fmt.Errorf("bring tunnel up: %w", err)
	}
	initiateHandshakes(dev, cfg)

	resolvedEndpoints := make([]string, 0, len(resolved))
	for original, address := range resolved {
		if original == address {
			resolvedEndpoints = append(resolvedEndpoints, address)
		} else {
			resolvedEndpoints = append(resolvedEndpoints, fmt.Sprintf("%s (%s)", original, address))
		}
	}
	sort.Strings(resolvedEndpoints)

	t := &Tunnel{device: dev, net: tunnelNet, endpoints: resolvedEndpoints}

	t.httpLn, err = net.Listen("tcp", net.JoinHostPort(loopback, strconv.Itoa(opts.ProxyPort)))
	if err != nil {
		dev.Close()
		return nil, fmt.Errorf("listen for the HTTP proxy: %w", err)
	}
	t.socksLn, err = net.Listen("tcp", net.JoinHostPort(loopback, strconv.Itoa(opts.SocksPort)))
	if err != nil {
		t.httpLn.Close()
		dev.Close()
		return nil, fmt.Errorf("listen for the SOCKS proxy: %w", err)
	}

	t.httpServer = &http.Server{Handler: newHTTPProxyHandler(tunnelNet, dialTimeout)}
	go func() {
		if err := t.httpServer.Serve(t.httpLn); err != nil && !errors.Is(err, http.ErrServerClosed) {
			logf("http proxy stopped: %v", err)
		}
	}()

	t.socks = newSocksServer(t.socksLn, tunnelNet, dialTimeout)
	go t.socks.serve()

	t.client = &http.Client{
		Transport: &http.Transport{DialContext: tunnelNet.DialContext},
		Timeout:   dialTimeout,
	}

	logf("tunnel up: %s, mtu %d, http proxy on %d, socks proxy on %d", cfg.Summary(), mtu, t.ProxyPort(), t.SocksPort())
	go t.reportStats()
	return t, nil
}

// ProxyPort is the loopback port of the HTTP proxy WebView should point at.
func (t *Tunnel) ProxyPort() int { return listenerPort(t.httpLn) }

// SocksPort is the loopback port of the SOCKS5 proxy.
func (t *Tunnel) SocksPort() int { return listenerPort(t.socksLn) }

// ProxyURL is the value the Android side feeds to ProxyConfig.
func (t *Tunnel) ProxyURL() string {
	return "http://" + net.JoinHostPort(loopback, strconv.Itoa(t.ProxyPort()))
}

// Running reports whether Stop has been called.
func (t *Tunnel) Running() bool {
	t.mu.Lock()
	defer t.mu.Unlock()
	return !t.stopped
}

// Stop tears the tunnel down. It is safe to call more than once, which matters
// because both the session timer and the user's close button race for it.
func (t *Tunnel) Stop() {
	t.mu.Lock()
	if t.stopped {
		t.mu.Unlock()
		return
	}
	t.stopped = true
	t.mu.Unlock()

	shutdownCtx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
	defer cancel()
	_ = t.httpServer.Shutdown(shutdownCtx)
	t.socks.close()
	t.device.Close()
	logf("tunnel down")
}

// reportStats leaves a trail while the session runs. A session that loads a page
// and then dies looks like this in the log: tx keeps climbing, rx stops - the
// tunnel is sending and nothing is coming back.
func (t *Tunnel) reportStats() {
	ticker := time.NewTicker(15 * time.Second)
	defer ticker.Stop()
	var lastRx, lastTx int64
	stalledFor := 0
	for range ticker.C {
		if !t.Running() {
			return
		}
		rx, tx := t.RxBytes(), t.TxBytes()
		logf("tunnel: %s", t.Stats())

		// Sending without receiving is the signature of a tunnel that is up and
		// carrying nothing: the peer answers handshakes but no data comes back.
		if rx == lastRx && tx > lastTx {
			stalledFor += 15
			logf("tunnel: nothing received for %ds while still sending", stalledFor)
		} else {
			stalledFor = 0
		}
		lastRx, lastTx = rx, tx
	}
}

// WaitForHandshake blocks until the peer has completed a handshake, so the app
// can show a real failure instead of a page that silently never loads.
func (t *Tunnel) WaitForHandshake(timeoutMillis int) error {
	deadline := time.Now().Add(time.Duration(timeoutMillis) * time.Millisecond)
	for {
		if !t.Running() {
			return errors.New("tunnel was stopped")
		}
		done, err := t.handshakeComplete()
		if err != nil {
			return err
		}
		if done {
			return nil
		}
		if time.Now().After(deadline) {
			// tx>0 with rx==0 is the common shape of a bad endpoint, a blocked
			// UDP port, or a key the peer does not know, so report the counters.
			return fmt.Errorf(
				"no WireGuard handshake within %dms: the peer at %s never answered (%s); check the endpoint, the keys, and whether UDP is reachable",
				timeoutMillis, strings.Join(t.endpoints, ", "), t.Stats(),
			)
		}
		time.Sleep(100 * time.Millisecond)
	}
}

func (t *Tunnel) handshakeComplete() (bool, error) {
	state, err := t.ipcGet()
	if err != nil {
		return false, err
	}
	for _, line := range strings.Split(state, "\n") {
		value, ok := strings.CutPrefix(strings.TrimSpace(line), "last_handshake_time_sec=")
		if !ok {
			continue
		}
		if seconds, err := strconv.ParseInt(value, 10, 64); err == nil && seconds > 0 {
			return true, nil
		}
	}
	return false, nil
}

// Stats renders a short, secret-free status line for the session UI.
func (t *Tunnel) Stats() string {
	state, err := t.ipcGet()
	if err != nil {
		return "unavailable: " + err.Error()
	}
	var rx, tx int64
	var handshake int64
	for _, line := range strings.Split(state, "\n") {
		key, value, ok := strings.Cut(strings.TrimSpace(line), "=")
		if !ok {
			continue
		}
		number, err := strconv.ParseInt(value, 10, 64)
		if err != nil {
			continue
		}
		switch key {
		case "rx_bytes":
			rx += number
		case "tx_bytes":
			tx += number
		case "last_handshake_time_sec":
			if number > handshake {
				handshake = number
			}
		}
	}
	if handshake == 0 {
		return fmt.Sprintf("handshake pending, rx %s, tx %s", humanBytes(rx), humanBytes(tx))
	}
	age := time.Since(time.Unix(handshake, 0)).Truncate(time.Second)
	return fmt.Sprintf("handshake %s ago, rx %s, tx %s", age, humanBytes(rx), humanBytes(tx))
}

// RxBytes and TxBytes expose the counters the Android side samples to notice a
// tunnel that is sending but no longer receiving - the shape of a session that
// looks connected and carries nothing.
func (t *Tunnel) RxBytes() int64 { return t.counter("rx_bytes") }

// TxBytes is the sent counterpart of RxBytes.
func (t *Tunnel) TxBytes() int64 { return t.counter("tx_bytes") }

func (t *Tunnel) counter(name string) int64 {
	state, err := t.ipcGet()
	if err != nil {
		return 0
	}
	var total int64
	for _, line := range strings.Split(state, "\n") {
		key, value, ok := strings.Cut(strings.TrimSpace(line), "=")
		if !ok || key != name {
			continue
		}
		if number, err := strconv.ParseInt(value, 10, 64); err == nil {
			total += number
		}
	}
	return total
}

func (t *Tunnel) ipcGet() (string, error) {
	var b strings.Builder
	if err := t.device.IpcGetOperation(&b); err != nil {
		return "", err
	}
	return b.String(), nil
}

// Probe fetches a URL through the tunnel and returns the first 256 bytes of the
// body. The app uses it against an echo-IP service to show the exit address.
func (t *Tunnel) Probe(url string, timeoutMillis int) (string, error) {
	ctx, cancel := context.WithTimeout(context.Background(), time.Duration(timeoutMillis)*time.Millisecond)
	defer cancel()

	request, err := http.NewRequestWithContext(ctx, http.MethodGet, url, nil)
	if err != nil {
		return "", err
	}
	response, err := t.client.Do(request)
	if err != nil {
		return "", err
	}
	defer response.Body.Close()

	body, err := io.ReadAll(io.LimitReader(response.Body, 256))
	if err != nil {
		return "", err
	}
	return strings.TrimSpace(string(body)), nil
}

// ValidateConfig reports whether a pasted or imported profile is usable,
// without starting anything.
func ValidateConfig(text string) error {
	_, err := ParseConfig(text)
	return err
}

// ConfigSummary describes a profile for the import screen. It never returns key
// material.
func ConfigSummary(text string) (string, error) {
	cfg, err := ParseConfig(text)
	if err != nil {
		return "", err
	}
	return cfg.Summary(), nil
}

// PathOverhead is what each byte of tunnelled payload costs on the wire: an
// IPv4 header and a UDP header (28) plus WireGuard's own transport header and
// Poly1305 tag (32).
const PathOverhead = 28 + device.MessageTransportSize

// SafeMTU is the ceiling this app applies regardless of what the link claims.
//
// A phone's link MTU is not the path MTU: cellular networks routinely carry
// less than the 1500 they advertise, and the shortfall only shows up on
// full-size packets - the page loads, and then the first large response hangs.
// 1280 leaves 60 bytes of headroom under a 1340 byte path, which every mobile
// path in practice carries.
const SafeMTU = 1280

// MTUForOuterPath returns the largest tunnel MTU whose packets still fit inside
// a path of outerMTU bytes - the value the Android side derives from the active
// network's link MTU, which is the *VPN's* MTU whenever one is connected - and
// never more than SafeMTU.
func MTUForOuterPath(outerMTU int) int {
	mtu := outerMTU - PathOverhead
	if mtu < 576 {
		return 576
	}
	if mtu > SafeMTU {
		return SafeMTU
	}
	return mtu
}

// effectiveMTU decides how large the tunnel's own packets may get.
//
// Every byte of payload becomes a UDP datagram 60 bytes larger, and that
// datagram has to survive the path to the peer. When another VPN owns the
// default route - Cloudflare WARP, a corporate client - that path runs inside
// its tunnel, whose own MTU is often 1280. Packets that do not fit are dropped
// silently: the handshake still succeeds (it is tiny), and then nothing loads.
//
// An explicit Options.MTU wins, then the profile's, then a conservative default.
func effectiveMTU(cfg *Config, opts *Options) int {
	switch {
	case opts != nil && opts.MTU > 0:
		return opts.MTU
	case cfg.MTU > 0:
		return cfg.MTU
	default:
		return defaultMTU
	}
}

func resolveEndpoints(ctx context.Context, cfg *Config) (map[string]string, error) {
	resolver := &net.Resolver{}
	resolved := make(map[string]string, len(cfg.Peers))
	for _, endpoint := range cfg.Endpoints() {
		if _, exists := resolved[endpoint]; exists {
			continue
		}
		if _, err := netip.ParseAddrPort(endpoint); err == nil {
			resolved[endpoint] = endpoint
			continue
		}
		host, port, err := net.SplitHostPort(endpoint)
		if err != nil {
			return nil, fmt.Errorf("endpoint %q: %w", endpoint, err)
		}
		addrs, err := resolver.LookupNetIP(ctx, "ip", host)
		if err != nil || len(addrs) == 0 {
			return nil, fmt.Errorf("resolve endpoint %q: %w", endpoint, err)
		}
		resolved[endpoint] = net.JoinHostPort(addrs[0].Unmap().String(), port)
	}
	return resolved, nil
}

// initiateHandshakes asks every peer for a session key right away.
//
// wireguard-go initiates a handshake only when there is traffic to send, or on
// Up() for peers that carry PersistentKeepalive. Most profiles do not, and a
// tunnel that reports readiness before loading a page cannot wait for the
// browser to generate that first packet - it would report a timeout on a
// perfectly good profile. Failures are logged rather than fatal: the handshake
// is retried by the device's own timers, and WaitForHandshake is the thing that
// decides whether the tunnel came up.
func initiateHandshakes(dev *device.Device, cfg *Config) {
	for i, peer := range cfg.Peers {
		key, err := decodeKey(peer.PublicKey)
		if err != nil {
			continue
		}
		var publicKey device.NoisePublicKey
		copy(publicKey[:], key)

		devicePeer := dev.LookupPeer(publicKey)
		if devicePeer == nil {
			logf("peer %d was not configured on the device", i+1)
			continue
		}
		if err := devicePeer.SendHandshakeInitiation(false); err != nil {
			logf("peer %d: handshake initiation: %v", i+1, err)
		}
	}
}

func newDeviceLogger(level int) *device.Logger {
	logger := &device.Logger{
		Verbosef: func(string, ...any) {},
		Errorf:   func(format string, args ...any) { logf("wireguard: "+format, args...) },
	}
	if level >= device.LogLevelVerbose {
		logger.Verbosef = func(format string, args ...any) { logf("wireguard: "+format, args...) }
	}
	return logger
}

func listenerPort(listener net.Listener) int {
	if listener == nil {
		return 0
	}
	if addr, ok := listener.Addr().(*net.TCPAddr); ok {
		return addr.Port
	}
	return 0
}

func humanBytes(n int64) string {
	const unit = 1024
	if n < unit {
		return fmt.Sprintf("%d B", n)
	}
	div, exp := int64(unit), 0
	for size := n / unit; size >= unit; size /= unit {
		div *= unit
		exp++
	}
	return fmt.Sprintf("%.1f %ciB", float64(n)/float64(div), "KMGT"[exp])
}
