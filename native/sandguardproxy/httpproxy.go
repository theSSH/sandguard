package sandguardproxy

import (
	"context"
	"io"
	"net"
	"net/http"
	"strings"
	"time"
)

// httpProxyHandler serves the loopback HTTP proxy that Android's WebView
// ProxyController points at. Chromium sends CONNECT for https:// and an
// absolute-form request line for http://, so both shapes are handled.
type httpProxyHandler struct {
	dialer    Dialer
	timeout   time.Duration
	transport *http.Transport
}

func newHTTPProxyHandler(dialer Dialer, timeout time.Duration) *httpProxyHandler {
	return &httpProxyHandler{
		dialer:  dialer,
		timeout: timeout,
		transport: &http.Transport{
			DialContext:           dialer.DialContext,
			ForceAttemptHTTP2:     false,
			MaxIdleConns:          32,
			IdleConnTimeout:       30 * time.Second,
			TLSHandshakeTimeout:   timeout,
			ResponseHeaderTimeout: timeout,
			Proxy:                 nil,
		},
	}
}

func (h *httpProxyHandler) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	if r.Method == http.MethodConnect {
		h.serveConnect(w, r)
		return
	}
	h.serveForward(w, r)
}

func (h *httpProxyHandler) serveConnect(w http.ResponseWriter, r *http.Request) {
	target := r.URL.Host
	if target == "" {
		target = r.Host
	}
	if _, _, err := net.SplitHostPort(target); err != nil {
		target = net.JoinHostPort(target, "443")
	}

	ctx, cancel := context.WithTimeout(r.Context(), h.timeout)
	defer cancel()
	upstream, err := h.dialer.DialContext(ctx, "tcp", target)
	if err != nil {
		logf("http proxy: CONNECT %s: %v", target, err)
		http.Error(w, "tunnel dial failed", http.StatusBadGateway)
		return
	}
	defer upstream.Close()

	hijacker, ok := w.(http.Hijacker)
	if !ok {
		http.Error(w, "proxy cannot hijack the connection", http.StatusInternalServerError)
		return
	}
	client, buffered, err := hijacker.Hijack()
	if err != nil {
		logf("http proxy: hijack: %v", err)
		return
	}
	defer client.Close()

	if _, err := client.Write([]byte("HTTP/1.1 200 Connection Established\r\n\r\n")); err != nil {
		return
	}
	// Anything the client pipelined behind CONNECT is already buffered.
	if buffered.Reader.Buffered() > 0 {
		if _, err := io.CopyN(upstream, buffered, int64(buffered.Reader.Buffered())); err != nil {
			return
		}
	}
	_ = client.SetDeadline(time.Time{})
	pipe(client, upstream)
}

func (h *httpProxyHandler) serveForward(w http.ResponseWriter, r *http.Request) {
	if !r.URL.IsAbs() {
		http.Error(w, "sandguard is a proxy; use an absolute request URI", http.StatusBadRequest)
		return
	}

	outbound := r.Clone(r.Context())
	outbound.RequestURI = ""
	stripHopByHopHeaders(outbound.Header)

	response, err := h.transport.RoundTrip(outbound)
	if err != nil {
		logf("http proxy: %s %s: %v", r.Method, r.URL, err)
		http.Error(w, "tunnel request failed", http.StatusBadGateway)
		return
	}
	defer response.Body.Close()

	stripHopByHopHeaders(response.Header)
	for name, values := range response.Header {
		for _, value := range values {
			w.Header().Add(name, value)
		}
	}
	w.WriteHeader(response.StatusCode)
	_, _ = io.Copy(w, response.Body)
}

// hopByHopHeaders must not be forwarded by an intermediary (RFC 9110 7.6.1).
var hopByHopHeaders = []string{
	"Connection",
	"Keep-Alive",
	"Proxy-Authenticate",
	"Proxy-Authorization",
	"Proxy-Connection",
	"Te",
	"Trailer",
	"Transfer-Encoding",
	"Upgrade",
}

func stripHopByHopHeaders(header http.Header) {
	for _, value := range header.Values("Connection") {
		for _, name := range strings.Split(value, ",") {
			if name = strings.TrimSpace(name); name != "" {
				header.Del(name)
			}
		}
	}
	for _, name := range hopByHopHeaders {
		header.Del(name)
	}
}
