package sandguardproxy

import (
	"context"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"golang.org/x/net/proxy"
)

func startSocksProxy(t *testing.T, dialer Dialer) string {
	t.Helper()
	listener, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("listen: %v", err)
	}
	server := newSocksServer(listener, dialer, 5*time.Second)
	go server.serve()
	t.Cleanup(server.close)
	return listener.Addr().String()
}

func TestSocksProxyResolvesNamesInsideTheTunnel(t *testing.T) {
	origin := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		io.WriteString(w, "socks says hello")
	}))
	defer origin.Close()

	tunnel := &fakeTunnel{target: strings.TrimPrefix(origin.URL, "http://")}
	socksAddr := startSocksProxy(t, tunnel)

	dialer, err := proxy.SOCKS5("tcp", socksAddr, nil, proxy.Direct)
	if err != nil {
		t.Fatalf("socks client: %v", err)
	}
	contextDialer, ok := dialer.(proxy.ContextDialer)
	if !ok {
		t.Fatal("socks client does not support contexts")
	}

	client := &http.Client{Transport: &http.Transport{DialContext: contextDialer.DialContext}}
	response, err := client.Get("http://intranet.example/")
	if err != nil {
		t.Fatalf("socks GET: %v", err)
	}
	defer response.Body.Close()

	body, _ := io.ReadAll(response.Body)
	if got, want := string(body), "socks says hello"; got != want {
		t.Errorf("body = %q, want %q", got, want)
	}
	if got, want := tunnel.addresses(), "intranet.example:80"; len(got) != 1 || got[0] != want {
		t.Errorf("tunnel dialed %v, want [%s]", got, want)
	}
}

func TestSocksProxyForwardsLiteralAddresses(t *testing.T) {
	origin := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		io.WriteString(w, "literal")
	}))
	defer origin.Close()

	tunnel := &fakeTunnel{target: strings.TrimPrefix(origin.URL, "http://")}
	socksAddr := startSocksProxy(t, tunnel)

	dialer, err := proxy.SOCKS5("tcp", socksAddr, nil, proxy.Direct)
	if err != nil {
		t.Fatalf("socks client: %v", err)
	}
	conn, err := dialer.Dial("tcp", "198.51.100.9:8443")
	if err != nil {
		t.Fatalf("socks dial: %v", err)
	}
	defer conn.Close()

	if got, want := tunnel.addresses(), "198.51.100.9:8443"; len(got) != 1 || got[0] != want {
		t.Errorf("tunnel dialed %v, want [%s]", got, want)
	}
}

func TestSocksProxyRejectsUnsupportedCommand(t *testing.T) {
	socksAddr := startSocksProxy(t, &fakeTunnel{target: "127.0.0.1:1"})

	conn, err := net.Dial("tcp", socksAddr)
	if err != nil {
		t.Fatalf("dial: %v", err)
	}
	defer conn.Close()

	if _, err := conn.Write([]byte{socksVersion, 1, socksNoAuth}); err != nil {
		t.Fatalf("greeting: %v", err)
	}
	greeting := make([]byte, 2)
	if _, err := io.ReadFull(conn, greeting); err != nil {
		t.Fatalf("greeting reply: %v", err)
	}

	// BIND (0x02) is not something a browser proxy needs to support.
	request := []byte{socksVersion, 0x02, 0x00, socksAddrIPv4, 127, 0, 0, 1, 0x00, 0x50}
	if _, err := conn.Write(request); err != nil {
		t.Fatalf("request: %v", err)
	}
	reply := make([]byte, 10)
	if _, err := io.ReadFull(conn, reply); err != nil {
		t.Fatalf("reply: %v", err)
	}
	if got, want := reply[1], byte(socksReplyCmdNotSup); got != want {
		t.Errorf("reply status = %d, want %d", got, want)
	}
}

func TestSocksProxyReportsDeadTunnel(t *testing.T) {
	dead := DialerFunc(func(context.Context, string, string) (net.Conn, error) {
		return nil, io.ErrUnexpectedEOF
	})
	socksAddr := startSocksProxy(t, dead)

	dialer, err := proxy.SOCKS5("tcp", socksAddr, nil, proxy.Direct)
	if err != nil {
		t.Fatalf("socks client: %v", err)
	}
	if _, err := dialer.Dial("tcp", "intranet.example:80"); err == nil {
		t.Fatal("socks dial succeeded through a dead tunnel")
	}
}
