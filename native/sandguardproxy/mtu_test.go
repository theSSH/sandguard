package sandguardproxy

import (
	"fmt"
	"strings"
	"sync/atomic"
	"testing"

	"golang.zx2c4.com/wireguard/conn"
)

// constrainedPath is the shape of the problem this file exists for: another VPN
// owns the default route, so the tunnel's own datagrams travel inside *its*
// tunnel, and anything too large for that path is dropped without a word.
//
// Both ends of the test share one path, and each device still gets its own
// socket - a Bind cannot be opened twice.
type constrainedPath struct {
	outerMTU int
	dropped  atomic.Int64
}

type cappedBind struct {
	conn.Bind
	path *constrainedPath
}

func (b *cappedBind) Send(bufs [][]byte, endpoint conn.Endpoint) error {
	kept := make([][]byte, 0, len(bufs))
	for _, buf := range bufs {
		if len(buf)+28 > b.path.outerMTU { // 28 = IPv4 + UDP headers
			b.path.dropped.Add(1)
			continue
		}
		kept = append(kept, buf)
	}
	if len(kept) == 0 {
		return nil
	}
	return b.Bind.Send(kept, endpoint)
}

func withConstrainedPath(t *testing.T, outerMTU int) *constrainedPath {
	t.Helper()
	path := &constrainedPath{outerMTU: outerMTU}
	original := newBind
	newBind = func() conn.Bind { return &cappedBind{Bind: conn.NewDefaultBind(), path: path} }
	t.Cleanup(func() { newBind = original })
	return path
}

func TestMTUForOuterPath(t *testing.T) {
	// A phone inside Cloudflare WARP reports a 1280 byte link.
	if got, want := MTUForOuterPath(1280), 1220; got != want {
		t.Errorf("MTUForOuterPath(1280) = %d, want %d", got, want)
	}
	// An ethernet-sized link is capped anyway: what it advertises is not what
	// the path between here and the peer necessarily carries.
	if got, want := MTUForOuterPath(1500), SafeMTU; got != want {
		t.Errorf("MTUForOuterPath(1500) = %d, want the %d ceiling", got, want)
	}
	// Nonsense from the platform must not produce an unusable interface.
	if got := MTUForOuterPath(0); got != 576 {
		t.Errorf("MTUForOuterPath(0) = %d, want the 576 floor", got)
	}
}

func TestOptionsMTUWinsOverTheProfile(t *testing.T) {
	cfg, err := ParseConfig(sampleConf) // MTU = 1380
	if err != nil {
		t.Fatalf("ParseConfig: %v", err)
	}
	if got := effectiveMTU(cfg, &Options{MTU: 1220}); got != 1220 {
		t.Errorf("effectiveMTU with an override = %d, want 1220", got)
	}
	if got := effectiveMTU(cfg, NewOptions()); got != 1380 {
		t.Errorf("effectiveMTU from the profile = %d, want 1380", got)
	}
	cfg.MTU = 0
	if got := effectiveMTU(cfg, NewOptions()); got != defaultMTU {
		t.Errorf("effectiveMTU with nothing set = %d, want %d", got, defaultMTU)
	}
}

// TestTunnelStallsOnAnOversizedMTU reproduces the failure seen with WARP
// connected: the handshake completes because handshake packets are tiny, and
// then a full-size response never arrives.
func TestTunnelStallsOnAnOversizedMTU(t *testing.T) {
	const outerMTU = 1280 // what WARP's tunnel offers

	// The cap has to be in place before the peer is built: both ends of this
	// test share the constrained path.
	path := withConstrainedPath(t, outerMTU)
	serverKeys, clientKeys := newKeyPair(t), newKeyPair(t)
	peerPort := startPeer(t, serverKeys, clientKeys, strings.Repeat("payload ", 40_000))

	conf := fmt.Sprintf(""+
		"[Interface]\nPrivateKey = %s\nAddress = 10.7.0.2/32\nMTU = 1420\n"+
		"[Peer]\nPublicKey = %s\nAllowedIPs = 10.7.0.0/24\nEndpoint = 127.0.0.1:%d\n",
		clientKeys.privateBase64(), serverKeys.publicBase64(), peerPort)

	tunnel, err := Start(conf, NewOptions())
	if err != nil {
		t.Fatalf("Start: %v", err)
	}
	defer tunnel.Stop()

	if err := tunnel.WaitForHandshake(10_000); err != nil {
		t.Fatalf("the handshake should still succeed - its packets are small: %v", err)
	}
	if _, err := tunnel.Probe("http://10.7.0.1/", 4_000); err == nil {
		t.Fatal("a full-size transfer succeeded through a path that cannot carry it")
	}
	if path.dropped.Load() == 0 {
		t.Fatal("no packet was dropped, so this test proved nothing")
	}
	t.Logf("%d oversized packets were dropped by the outer path", path.dropped.Load())
}

// TestTunnelSurvivesAConstrainedPath is the same path with the MTU the Android
// side now derives from the active network's link MTU.
func TestTunnelSurvivesAConstrainedPath(t *testing.T) {
	const outerMTU = 1280

	withConstrainedPath(t, outerMTU)
	serverKeys, clientKeys := newKeyPair(t), newKeyPair(t)
	peerPort := startPeer(t, serverKeys, clientKeys, strings.Repeat("payload ", 40_000))

	conf := fmt.Sprintf(""+
		"[Interface]\nPrivateKey = %s\nAddress = 10.7.0.2/32\nMTU = 1420\n"+
		"[Peer]\nPublicKey = %s\nAllowedIPs = 10.7.0.0/24\nEndpoint = 127.0.0.1:%d\n",
		clientKeys.privateBase64(), serverKeys.publicBase64(), peerPort)

	options := NewOptions()
	options.MTU = MTUForOuterPath(outerMTU)

	tunnel, err := Start(conf, options)
	if err != nil {
		t.Fatalf("Start: %v", err)
	}
	defer tunnel.Stop()

	if err := tunnel.WaitForHandshake(10_000); err != nil {
		t.Fatalf("WaitForHandshake: %v", err)
	}
	body, err := tunnel.Probe("http://10.7.0.1/", 10_000)
	if err != nil {
		t.Fatalf("Probe through a clamped tunnel: %v", err)
	}
	if !strings.Contains(body, "payload") {
		t.Errorf("body = %.40q, want the served payload", body)
	}
}
