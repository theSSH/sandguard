package sandguardproxy

import (
	"crypto/rand"
	"encoding/base64"
	"encoding/hex"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/netip"
	"net/url"
	"strings"
	"testing"
	"time"

	"golang.org/x/crypto/curve25519"
	"golang.zx2c4.com/wireguard/device"
	"golang.zx2c4.com/wireguard/tun/netstack"
)

type keyPair struct {
	private []byte
	public  []byte
}

func (k keyPair) privateBase64() string { return base64.StdEncoding.EncodeToString(k.private) }
func (k keyPair) publicBase64() string  { return base64.StdEncoding.EncodeToString(k.public) }
func (k keyPair) privateHex() string    { return hex.EncodeToString(k.private) }
func (k keyPair) publicHex() string     { return hex.EncodeToString(k.public) }

func newKeyPair(t *testing.T) keyPair {
	t.Helper()
	private := make([]byte, 32)
	if _, err := rand.Read(private); err != nil {
		t.Fatalf("read random bytes: %v", err)
	}
	// Curve25519 clamping, exactly as wireguard-go does for its own keys.
	private[0] &= 248
	private[31] = (private[31] & 127) | 64

	public, err := curve25519.X25519(private, curve25519.Basepoint)
	if err != nil {
		t.Fatalf("derive public key: %v", err)
	}
	return keyPair{private: private, public: public}
}

// freeUDPPort reserves and releases a UDP port so the test peer can listen on a
// known one: wireguard-go only reports a listen port it was told to use.
func freeUDPPort(t *testing.T) int {
	t.Helper()
	conn, err := net.ListenUDP("udp", &net.UDPAddr{IP: net.IPv4(127, 0, 0, 1)})
	if err != nil {
		t.Fatalf("reserve a udp port: %v", err)
	}
	defer conn.Close()
	return conn.LocalAddr().(*net.UDPAddr).Port
}

// startPeer runs the far side of the tunnel: a second userspace WireGuard
// device serving HTTP on 10.7.0.1:80 from inside its own network stack.
func startPeer(t *testing.T, server, client keyPair, body string) int {
	t.Helper()

	tunDevice, tunnelNet, err := netstack.CreateNetTUN(
		[]netip.Addr{netip.MustParseAddr("10.7.0.1")}, nil, defaultMTU)
	if err != nil {
		t.Fatalf("create peer interface: %v", err)
	}

	port := freeUDPPort(t)
	// newBind, not conn.NewDefaultBind: a test that constrains the path has to
	// constrain the direction the bulk of the bytes travel in, too.
	dev := device.NewDevice(tunDevice, newBind(), newDeviceLogger(device.LogLevelError))
	uapi := fmt.Sprintf(""+
		"private_key=%s\n"+
		"listen_port=%d\n"+
		"public_key=%s\n"+
		"allowed_ip=10.7.0.2/32\n", server.privateHex(), port, client.publicHex())
	if err := dev.IpcSet(uapi); err != nil {
		t.Fatalf("configure peer: %v", err)
	}
	if err := dev.Up(); err != nil {
		t.Fatalf("bring peer up: %v", err)
	}
	t.Cleanup(dev.Close)

	listener, err := tunnelNet.ListenTCP(&net.TCPAddr{Port: 80})
	if err != nil {
		t.Fatalf("listen inside the peer stack: %v", err)
	}
	t.Cleanup(func() { listener.Close() })

	httpServer := &http.Server{Handler: http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("X-Seen-Host", r.Host)
		io.WriteString(w, body)
	})}
	go httpServer.Serve(listener)

	return port
}

// TestTunnelEndToEnd drives the whole stack: a real WireGuard handshake, real
// netstack TCP, and a browser-shaped request through the loopback HTTP proxy.
func TestTunnelEndToEnd(t *testing.T) {
	serverKeys, clientKeys := newKeyPair(t), newKeyPair(t)
	peerPort := startPeer(t, serverKeys, clientKeys, "served through wireguard")

	conf := fmt.Sprintf(""+
		"[Interface]\n"+
		"PrivateKey = %s\n"+
		"Address = 10.7.0.2/32\n"+
		"[Peer]\n"+
		"PublicKey = %s\n"+
		"AllowedIPs = 10.7.0.0/24\n"+
		"Endpoint = 127.0.0.1:%d\n"+
		"PersistentKeepalive = 5\n",
		clientKeys.privateBase64(), serverKeys.publicBase64(), peerPort)

	tunnel, err := Start(conf, NewOptions())
	if err != nil {
		t.Fatalf("Start: %v", err)
	}
	defer tunnel.Stop()

	if err := tunnel.WaitForHandshake(10_000); err != nil {
		t.Fatalf("WaitForHandshake: %v", err)
	}
	if !tunnel.Running() {
		t.Error("tunnel reports itself stopped right after starting")
	}
	if tunnel.ProxyPort() == 0 || tunnel.SocksPort() == 0 {
		t.Fatalf("proxies did not bind: http %d, socks %d", tunnel.ProxyPort(), tunnel.SocksPort())
	}

	proxyURL, err := url.Parse(tunnel.ProxyURL())
	if err != nil {
		t.Fatalf("parse proxy url: %v", err)
	}
	client := &http.Client{
		Transport: &http.Transport{Proxy: http.ProxyURL(proxyURL)},
		Timeout:   15 * time.Second,
	}
	response, err := client.Get("http://10.7.0.1/")
	if err != nil {
		t.Fatalf("request through the tunnel: %v", err)
	}
	defer response.Body.Close()

	body, _ := io.ReadAll(response.Body)
	if got, want := string(body), "served through wireguard"; got != want {
		t.Errorf("body = %q, want %q", got, want)
	}

	probe, err := tunnel.Probe("http://10.7.0.1/", 10_000)
	if err != nil {
		t.Fatalf("Probe: %v", err)
	}
	if got, want := probe, "served through wireguard"; got != want {
		t.Errorf("probe = %q, want %q", got, want)
	}

	if stats := tunnel.Stats(); !strings.Contains(stats, "handshake") || strings.Contains(stats, "pending") {
		t.Errorf("stats = %q, want a completed handshake", stats)
	}

	tunnel.Stop()
	if tunnel.Running() {
		t.Error("tunnel still reports itself running after Stop")
	}
	tunnel.Stop() // idempotent: the session timer and the user can both stop it

	if _, err := client.Get("http://10.7.0.1/"); err == nil {
		t.Error("the proxy still served traffic after the tunnel was stopped")
	}
}

func TestStartRejectsInvalidConfig(t *testing.T) {
	if _, err := Start("[Interface]\nPrivateKey = nope\n", NewOptions()); err == nil {
		t.Fatal("Start accepted an invalid configuration")
	}
}

func TestStartRejectsUnresolvableEndpoint(t *testing.T) {
	keys := newKeyPair(t)
	conf := fmt.Sprintf(""+
		"[Interface]\nPrivateKey = %s\nAddress = 10.7.0.2/32\n"+
		"[Peer]\nPublicKey = %s\nAllowedIPs = 0.0.0.0/0\n"+
		"Endpoint = sandguard-endpoint.invalid:51820\n", keys.privateBase64(), keys.publicBase64())

	if _, err := Start(conf, NewOptions()); err == nil {
		t.Fatal("Start accepted an endpoint that cannot be resolved")
	}
}

// TestTunnelHandshakesWithoutKeepalive covers the profile most peers hand out:
// no PersistentKeepalive. wireguard-go only initiates a handshake on its own for
// peers that have one, so without an explicit kick a session that waits for the
// handshake before loading the page waits forever.
func TestTunnelHandshakesWithoutKeepalive(t *testing.T) {
	serverKeys, clientKeys := newKeyPair(t), newKeyPair(t)
	peerPort := startPeer(t, serverKeys, clientKeys, "no keepalive here")

	conf := fmt.Sprintf(""+
		"[Interface]\n"+
		"PrivateKey = %s\n"+
		"Address = 10.7.0.2/32\n"+
		"[Peer]\n"+
		"PublicKey = %s\n"+
		"AllowedIPs = 10.7.0.0/24\n"+
		"Endpoint = 127.0.0.1:%d\n",
		clientKeys.privateBase64(), serverKeys.publicBase64(), peerPort)

	tunnel, err := Start(conf, NewOptions())
	if err != nil {
		t.Fatalf("Start: %v", err)
	}
	defer tunnel.Stop()

	if err := tunnel.WaitForHandshake(10_000); err != nil {
		t.Fatalf("WaitForHandshake without PersistentKeepalive: %v", err)
	}

	body, err := tunnel.Probe("http://10.7.0.1/", 10_000)
	if err != nil {
		t.Fatalf("Probe: %v", err)
	}
	if got, want := body, "no keepalive here"; got != want {
		t.Errorf("body = %q, want %q", got, want)
	}
}
