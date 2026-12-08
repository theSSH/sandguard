package sandguardproxy

import (
	"bufio"
	"context"
	"crypto/tls"
	"crypto/x509"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"net/url"
	"strings"
	"sync"
	"testing"
	"time"
)

// fakeTunnel stands in for the netstack dialer: every dial is answered by a
// loopback service, and the requested address is recorded so tests can assert
// that names are resolved on the tunnel side rather than by the client.
type fakeTunnel struct {
	target string

	mu        sync.Mutex
	requested []string
}

func (f *fakeTunnel) DialContext(ctx context.Context, network, address string) (net.Conn, error) {
	f.mu.Lock()
	f.requested = append(f.requested, address)
	f.mu.Unlock()
	var dialer net.Dialer
	return dialer.DialContext(ctx, network, f.target)
}

func (f *fakeTunnel) addresses() []string {
	f.mu.Lock()
	defer f.mu.Unlock()
	return append([]string(nil), f.requested...)
}

func startHTTPProxy(t *testing.T, dialer Dialer) string {
	t.Helper()
	listener, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("listen: %v", err)
	}
	server := &http.Server{Handler: newHTTPProxyHandler(dialer, 5*time.Second)}
	go server.Serve(listener)
	t.Cleanup(func() {
		ctx, cancel := context.WithTimeout(context.Background(), time.Second)
		defer cancel()
		_ = server.Shutdown(ctx)
	})
	return "http://" + listener.Addr().String()
}

func TestHTTPProxyForwardsPlainRequests(t *testing.T) {
	origin := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("X-Origin-Host", r.Host)
		io.WriteString(w, "hello from the tunnel")
	}))
	defer origin.Close()

	tunnel := &fakeTunnel{target: strings.TrimPrefix(origin.URL, "http://")}
	proxyURL, err := url.Parse(startHTTPProxy(t, tunnel))
	if err != nil {
		t.Fatalf("parse proxy url: %v", err)
	}

	client := &http.Client{Transport: &http.Transport{Proxy: http.ProxyURL(proxyURL)}}
	response, err := client.Get("http://intranet.example/status")
	if err != nil {
		t.Fatalf("proxied GET: %v", err)
	}
	defer response.Body.Close()

	body, _ := io.ReadAll(response.Body)
	if got, want := string(body), "hello from the tunnel"; got != want {
		t.Errorf("body = %q, want %q", got, want)
	}
	if got, want := response.Header.Get("X-Origin-Host"), "intranet.example"; got != want {
		t.Errorf("origin saw Host %q, want %q", got, want)
	}
	if got, want := tunnel.addresses(), "intranet.example:80"; len(got) != 1 || got[0] != want {
		t.Errorf("tunnel dialed %v, want [%s] (the name must resolve inside the tunnel)", got, want)
	}
}

func TestHTTPProxyTunnelsConnect(t *testing.T) {
	origin := httptest.NewTLSServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		io.WriteString(w, "secure payload")
	}))
	defer origin.Close()

	tunnel := &fakeTunnel{target: strings.TrimPrefix(origin.URL, "https://")}
	proxyURL, err := url.Parse(startHTTPProxy(t, tunnel))
	if err != nil {
		t.Fatalf("parse proxy url: %v", err)
	}

	pool := x509.NewCertPool()
	pool.AddCert(origin.Certificate())
	client := &http.Client{Transport: &http.Transport{
		Proxy:           http.ProxyURL(proxyURL),
		TLSClientConfig: &tls.Config{RootCAs: pool, ServerName: "example.com"},
	}}

	response, err := client.Get("https://example.com/secret")
	if err != nil {
		t.Fatalf("proxied CONNECT: %v", err)
	}
	defer response.Body.Close()

	body, _ := io.ReadAll(response.Body)
	if got, want := string(body), "secure payload"; got != want {
		t.Errorf("body = %q, want %q", got, want)
	}
	if got, want := tunnel.addresses(), "example.com:443"; len(got) != 1 || got[0] != want {
		t.Errorf("tunnel dialed %v, want [%s]", got, want)
	}
}

// iOS asks for CONNECT even for plain http.
//
// Android's WebView proxies http:// by forwarding the absolute-form request and
// only tunnels https://. Apple's ProxyConfiguration(httpCONNECTProxy:) is what
// its name says: every scheme goes through CONNECT, port 80 included. Same code
// path here, but nothing was holding it, and it is the first thing a port to
// iOS leans on.
func TestHTTPProxyTunnelsConnectToPlainPort(t *testing.T) {
	origin := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("X-Origin-Host", r.Host)
		io.WriteString(w, "plain payload")
	}))
	defer origin.Close()

	tunnel := &fakeTunnel{target: strings.TrimPrefix(origin.URL, "http://")}
	proxy := strings.TrimPrefix(startHTTPProxy(t, tunnel), "http://")

	conn, err := net.DialTimeout("tcp", proxy, 5*time.Second)
	if err != nil {
		t.Fatalf("dial proxy: %v", err)
	}
	defer conn.Close()
	_ = conn.SetDeadline(time.Now().Add(10 * time.Second))

	request := "CONNECT intranet.example:80 HTTP/1.1\r\nHost: intranet.example:80\r\n\r\n"
	if _, err := io.WriteString(conn, request); err != nil {
		t.Fatalf("write CONNECT: %v", err)
	}

	reader := bufio.NewReader(conn)
	established, err := http.ReadResponse(reader, &http.Request{Method: http.MethodConnect})
	if err != nil {
		t.Fatalf("read CONNECT response: %v", err)
	}
	if established.StatusCode != http.StatusOK {
		t.Fatalf("CONNECT to port 80 answered %s, want 200", established.Status)
	}

	// The tunnel is open: speak ordinary HTTP down it, the way the engine does.
	inner, err := http.NewRequest(http.MethodGet, "http://intranet.example/status", nil)
	if err != nil {
		t.Fatalf("build inner request: %v", err)
	}
	if err := inner.Write(conn); err != nil {
		t.Fatalf("write inner request: %v", err)
	}
	response, err := http.ReadResponse(reader, inner)
	if err != nil {
		t.Fatalf("read inner response: %v", err)
	}
	defer response.Body.Close()

	body, _ := io.ReadAll(response.Body)
	if got, want := string(body), "plain payload"; got != want {
		t.Errorf("body = %q, want %q", got, want)
	}
	if got, want := response.Header.Get("X-Origin-Host"), "intranet.example"; got != want {
		t.Errorf("origin saw Host %q, want %q", got, want)
	}
	if got, want := tunnel.addresses(), "intranet.example:80"; len(got) != 1 || got[0] != want {
		t.Errorf("tunnel dialed %v, want [%s] (the name must resolve inside the tunnel)", got, want)
	}
}

func TestHTTPProxyRejectsDirectRequests(t *testing.T) {
	proxyURL := startHTTPProxy(t, &fakeTunnel{target: "127.0.0.1:1"})

	response, err := http.Get(proxyURL + "/not-a-proxy-request")
	if err != nil {
		t.Fatalf("GET: %v", err)
	}
	defer response.Body.Close()
	if got, want := response.StatusCode, http.StatusBadRequest; got != want {
		t.Errorf("status = %d, want %d", got, want)
	}
}

func TestHTTPProxyReportsDeadTunnel(t *testing.T) {
	dead := DialerFunc(func(context.Context, string, string) (net.Conn, error) {
		return nil, io.ErrUnexpectedEOF
	})
	proxyURL, err := url.Parse(startHTTPProxy(t, dead))
	if err != nil {
		t.Fatalf("parse proxy url: %v", err)
	}

	client := &http.Client{Transport: &http.Transport{Proxy: http.ProxyURL(proxyURL)}}
	response, err := client.Get("http://intranet.example/")
	if err != nil {
		t.Fatalf("proxied GET: %v", err)
	}
	defer response.Body.Close()
	if got, want := response.StatusCode, http.StatusBadGateway; got != want {
		t.Errorf("status = %d, want %d", got, want)
	}
}

func TestStripHopByHopHeaders(t *testing.T) {
	header := http.Header{}
	header.Set("Connection", "keep-alive, X-Internal")
	header.Set("X-Internal", "secret")
	header.Set("Proxy-Connection", "keep-alive")
	header.Set("X-Keep", "kept")

	stripHopByHopHeaders(header)

	for _, name := range []string{"Connection", "X-Internal", "Proxy-Connection"} {
		if header.Get(name) != "" {
			t.Errorf("%s survived the proxy hop", name)
		}
	}
	if got, want := header.Get("X-Keep"), "kept"; got != want {
		t.Errorf("X-Keep = %q, want %q", got, want)
	}
}
