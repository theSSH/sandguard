package sandguardproxy

import (
	"context"
	"encoding/binary"
	"fmt"
	"io"
	"net"
	"strconv"
	"sync"
	"time"
)

const (
	socksVersion = 0x05
	socksNoAuth  = 0x00
	socksConnect = 0x01

	socksAddrIPv4   = 0x01
	socksAddrDomain = 0x03
	socksAddrIPv6   = 0x04

	socksReplySuccess     = 0x00
	socksReplyGeneralFail = 0x01
	socksReplyNotAllowed  = 0x02
	socksReplyCmdNotSup   = 0x07
)

// socksServer is a minimal SOCKS5 CONNECT proxy. Names are resolved on the
// tunnel side (socks5h semantics), so DNS never leaks to the system network.
type socksServer struct {
	listener net.Listener
	dialer   Dialer
	timeout  time.Duration

	wg     sync.WaitGroup
	closed chan struct{}
}

func newSocksServer(listener net.Listener, dialer Dialer, timeout time.Duration) *socksServer {
	return &socksServer{listener: listener, dialer: dialer, timeout: timeout, closed: make(chan struct{})}
}

func (s *socksServer) serve() {
	for {
		conn, err := s.listener.Accept()
		if err != nil {
			select {
			case <-s.closed:
				return
			default:
			}
			if isTemporary(err) {
				continue
			}
			return
		}
		s.wg.Add(1)
		go func() {
			defer s.wg.Done()
			defer conn.Close()
			if err := s.handle(conn); err != nil {
				logf("socks5: %v", err)
			}
		}()
	}
}

func (s *socksServer) close() {
	select {
	case <-s.closed:
	default:
		close(s.closed)
	}
	s.listener.Close()
	s.wg.Wait()
}

func (s *socksServer) handle(client net.Conn) error {
	if err := client.SetDeadline(time.Now().Add(s.timeout)); err != nil {
		return err
	}

	header := make([]byte, 2)
	if _, err := io.ReadFull(client, header); err != nil {
		return fmt.Errorf("greeting: %w", err)
	}
	if header[0] != socksVersion {
		return fmt.Errorf("unsupported SOCKS version %d", header[0])
	}
	methods := make([]byte, header[1])
	if _, err := io.ReadFull(client, methods); err != nil {
		return fmt.Errorf("greeting methods: %w", err)
	}
	if !containsByte(methods, socksNoAuth) {
		_, _ = client.Write([]byte{socksVersion, 0xFF})
		return fmt.Errorf("client offered no supported auth method")
	}
	if _, err := client.Write([]byte{socksVersion, socksNoAuth}); err != nil {
		return err
	}

	request := make([]byte, 4)
	if _, err := io.ReadFull(client, request); err != nil {
		return fmt.Errorf("request: %w", err)
	}
	if request[0] != socksVersion {
		return fmt.Errorf("unsupported SOCKS version %d", request[0])
	}
	if request[1] != socksConnect {
		writeSocksReply(client, socksReplyCmdNotSup)
		return fmt.Errorf("unsupported command %d (only CONNECT is proxied)", request[1])
	}

	host, err := readSocksAddr(client, request[3])
	if err != nil {
		writeSocksReply(client, socksReplyGeneralFail)
		return err
	}
	portBytes := make([]byte, 2)
	if _, err := io.ReadFull(client, portBytes); err != nil {
		writeSocksReply(client, socksReplyGeneralFail)
		return fmt.Errorf("request port: %w", err)
	}
	target := net.JoinHostPort(host, strconv.Itoa(int(binary.BigEndian.Uint16(portBytes))))

	ctx, cancel := context.WithTimeout(context.Background(), s.timeout)
	defer cancel()
	upstream, err := s.dialer.DialContext(ctx, "tcp", target)
	if err != nil {
		writeSocksReply(client, socksReplyNotAllowed)
		return fmt.Errorf("dial %s through tunnel: %w", target, err)
	}
	defer upstream.Close()

	if err := writeSocksReply(client, socksReplySuccess); err != nil {
		return err
	}

	// The handshake is done; the tunnel decides how long the stream lives.
	_ = client.SetDeadline(time.Time{})
	pipe(client, upstream)
	return nil
}

func readSocksAddr(r io.Reader, addrType byte) (string, error) {
	switch addrType {
	case socksAddrIPv4, socksAddrIPv6:
		size := net.IPv4len
		if addrType == socksAddrIPv6 {
			size = net.IPv6len
		}
		raw := make([]byte, size)
		if _, err := io.ReadFull(r, raw); err != nil {
			return "", fmt.Errorf("request address: %w", err)
		}
		return net.IP(raw).String(), nil
	case socksAddrDomain:
		size := make([]byte, 1)
		if _, err := io.ReadFull(r, size); err != nil {
			return "", fmt.Errorf("request address length: %w", err)
		}
		raw := make([]byte, size[0])
		if _, err := io.ReadFull(r, raw); err != nil {
			return "", fmt.Errorf("request address: %w", err)
		}
		return string(raw), nil
	default:
		return "", fmt.Errorf("unsupported address type %d", addrType)
	}
}

func writeSocksReply(w io.Writer, status byte) error {
	// The bound address is reported as 0.0.0.0:0; clients that only CONNECT
	// never look at it, and it keeps the tunnel address out of the reply.
	_, err := w.Write([]byte{socksVersion, status, 0x00, socksAddrIPv4, 0, 0, 0, 0, 0, 0})
	return err
}

func containsByte(haystack []byte, needle byte) bool {
	for _, b := range haystack {
		if b == needle {
			return true
		}
	}
	return false
}
