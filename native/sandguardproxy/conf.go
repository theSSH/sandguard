// Package sandguardproxy runs a userspace WireGuard tunnel (wireguard-go + netstack)
// and exposes it to the host application as loopback HTTP and SOCKS5 proxies.
//
// Nothing here touches the Android VPN slot, so a system-wide VPN such as
// Cloudflare WARP keeps running untouched while selected traffic is routed
// through the WireGuard peer.
package sandguardproxy

import (
	"encoding/base64"
	"encoding/hex"
	"fmt"
	"net/netip"
	"sort"
	"strconv"
	"strings"
)

// Peer is a single [Peer] section of a wg-quick configuration.
type Peer struct {
	PublicKey           string
	PresharedKey        string
	Endpoint            string
	AllowedIPs          []netip.Prefix
	PersistentKeepalive int
}

// Config is the subset of wg-quick configuration that a userspace, proxy-only
// tunnel can act on. Routing directives (Table, PostUp, ...) are meaningless
// here because no system route is ever installed, so they are ignored.
type Config struct {
	PrivateKey string
	Addresses  []netip.Prefix
	DNS        []netip.Addr
	MTU        int
	Peers      []Peer
}

// defaultMTU is deliberately below wg-quick's 1420. A userspace tunnel on a
// phone frequently runs inside another VPN, and 1280 - the IPv6 minimum every
// path must carry - fits inside those tunnels. A profile that sets its own MTU
// still wins.
const defaultMTU = 1280

// ParseConfig reads a wg-quick style configuration file.
func ParseConfig(text string) (*Config, error) {
	// MTU stays zero when the profile does not set one, so the caller can tell
	// "unspecified" from "deliberately 1420".
	cfg := &Config{}
	section := ""
	var peer *Peer

	for i, raw := range strings.Split(text, "\n") {
		line := strings.TrimSpace(stripComment(raw))
		if line == "" {
			continue
		}
		lineNo := i + 1

		if strings.HasPrefix(line, "[") && strings.HasSuffix(line, "]") {
			section = strings.ToLower(strings.TrimSpace(line[1 : len(line)-1]))
			switch section {
			case "interface":
			case "peer":
				cfg.Peers = append(cfg.Peers, Peer{})
				peer = &cfg.Peers[len(cfg.Peers)-1]
			default:
				return nil, fmt.Errorf("line %d: unknown section %q", lineNo, section)
			}
			continue
		}

		key, value, ok := strings.Cut(line, "=")
		if !ok {
			return nil, fmt.Errorf("line %d: expected key = value, got %q", lineNo, line)
		}
		key = strings.ToLower(strings.TrimSpace(key))
		value = strings.TrimSpace(value)

		switch section {
		case "interface":
			if err := applyInterfaceKey(cfg, key, value); err != nil {
				return nil, fmt.Errorf("line %d: %w", lineNo, err)
			}
		case "peer":
			if err := applyPeerKey(peer, key, value); err != nil {
				return nil, fmt.Errorf("line %d: %w", lineNo, err)
			}
		default:
			return nil, fmt.Errorf("line %d: %q outside of a section", lineNo, key)
		}
	}

	if err := cfg.validate(); err != nil {
		return nil, err
	}
	return cfg, nil
}

func applyInterfaceKey(cfg *Config, key, value string) error {
	switch key {
	case "privatekey":
		if _, err := decodeKey(value); err != nil {
			return fmt.Errorf("PrivateKey: %w", err)
		}
		cfg.PrivateKey = value
	case "address":
		prefixes, err := parsePrefixList(value)
		if err != nil {
			return fmt.Errorf("Address: %w", err)
		}
		cfg.Addresses = append(cfg.Addresses, prefixes...)
	case "dns":
		for _, item := range splitList(value) {
			addr, err := netip.ParseAddr(item)
			if err != nil {
				// wg-quick also accepts search domains here; a proxy-only
				// tunnel has no resolv.conf to write them to.
				continue
			}
			cfg.DNS = append(cfg.DNS, addr)
		}
	case "mtu":
		mtu, err := strconv.Atoi(value)
		if err != nil || mtu < 576 || mtu > 65535 {
			return fmt.Errorf("MTU: invalid value %q", value)
		}
		cfg.MTU = mtu
	case "listenport", "fwmark", "table", "preup", "postup", "predown", "postdown", "saveconfig":
		// Not applicable to a userspace, route-less tunnel.
	default:
		return fmt.Errorf("unknown [Interface] key %q", key)
	}
	return nil
}

func applyPeerKey(peer *Peer, key, value string) error {
	if peer == nil {
		return fmt.Errorf("%q outside of a [Peer] section", key)
	}
	switch key {
	case "publickey":
		if _, err := decodeKey(value); err != nil {
			return fmt.Errorf("PublicKey: %w", err)
		}
		peer.PublicKey = value
	case "presharedkey":
		if _, err := decodeKey(value); err != nil {
			return fmt.Errorf("PresharedKey: %w", err)
		}
		peer.PresharedKey = value
	case "allowedips":
		prefixes, err := parsePrefixList(value)
		if err != nil {
			return fmt.Errorf("AllowedIPs: %w", err)
		}
		peer.AllowedIPs = append(peer.AllowedIPs, prefixes...)
	case "endpoint":
		host, port, err := splitHostPort(value)
		if err != nil {
			return fmt.Errorf("Endpoint: %w", err)
		}
		peer.Endpoint = host + ":" + port
	case "persistentkeepalive":
		if strings.EqualFold(value, "off") {
			peer.PersistentKeepalive = 0
			return nil
		}
		seconds, err := strconv.Atoi(value)
		if err != nil || seconds < 0 || seconds > 65535 {
			return fmt.Errorf("PersistentKeepalive: invalid value %q", value)
		}
		peer.PersistentKeepalive = seconds
	default:
		return fmt.Errorf("unknown [Peer] key %q", key)
	}
	return nil
}

func (c *Config) validate() error {
	if c.PrivateKey == "" {
		return fmt.Errorf("[Interface] PrivateKey is missing")
	}
	if len(c.Addresses) == 0 {
		return fmt.Errorf("[Interface] Address is missing")
	}
	if len(c.Peers) == 0 {
		return fmt.Errorf("no [Peer] section found")
	}
	for i := range c.Peers {
		if c.Peers[i].PublicKey == "" {
			return fmt.Errorf("[Peer] %d: PublicKey is missing", i+1)
		}
		if c.Peers[i].Endpoint == "" {
			return fmt.Errorf("[Peer] %d: Endpoint is missing (a proxy tunnel cannot wait to be dialed)", i+1)
		}
		if len(c.Peers[i].AllowedIPs) == 0 {
			return fmt.Errorf("[Peer] %d: AllowedIPs is missing", i+1)
		}
	}
	return nil
}

// LocalAddrs returns the tunnel-local addresses, stripped of their prefix
// length: netstack assigns addresses, it does not route prefixes.
func (c *Config) LocalAddrs() []netip.Addr {
	addrs := make([]netip.Addr, 0, len(c.Addresses))
	for _, prefix := range c.Addresses {
		addrs = append(addrs, prefix.Addr())
	}
	return addrs
}

// Endpoints lists every peer endpoint in the configuration, in peer order.
func (c *Config) Endpoints() []string {
	endpoints := make([]string, 0, len(c.Peers))
	for _, peer := range c.Peers {
		endpoints = append(endpoints, peer.Endpoint)
	}
	return endpoints
}

// UAPI renders the configuration in the wireguard-go IPC format. resolved maps
// each peer endpoint to an "ip:port" pair, because wireguard-go's socket bind
// parses literal addresses only and never resolves names itself.
func (c *Config) UAPI(resolved map[string]string) (string, error) {
	var b strings.Builder

	privateKey, err := decodeKey(c.PrivateKey)
	if err != nil {
		return "", err
	}
	fmt.Fprintf(&b, "private_key=%s\n", hex.EncodeToString(privateKey))
	b.WriteString("listen_port=0\n")
	b.WriteString("replace_peers=true\n")

	for i, peer := range c.Peers {
		publicKey, err := decodeKey(peer.PublicKey)
		if err != nil {
			return "", err
		}
		fmt.Fprintf(&b, "public_key=%s\n", hex.EncodeToString(publicKey))
		b.WriteString("replace_allowed_ips=true\n")

		if peer.PresharedKey != "" {
			presharedKey, err := decodeKey(peer.PresharedKey)
			if err != nil {
				return "", err
			}
			fmt.Fprintf(&b, "preshared_key=%s\n", hex.EncodeToString(presharedKey))
		}

		endpoint := peer.Endpoint
		if resolved != nil {
			if addr, ok := resolved[peer.Endpoint]; ok {
				endpoint = addr
			}
		}
		if _, err := netip.ParseAddrPort(endpoint); err != nil {
			return "", fmt.Errorf("[Peer] %d: endpoint %q was not resolved to an address", i+1, endpoint)
		}
		fmt.Fprintf(&b, "endpoint=%s\n", endpoint)

		// The profile decides, including when it says zero: overriding what a
		// peer's own configuration asks for hides problems rather than fixing
		// them, and the one thing this app overrides is an MTU the user set.
		if peer.PersistentKeepalive > 0 {
			fmt.Fprintf(&b, "persistent_keepalive_interval=%d\n", peer.PersistentKeepalive)
		}
		for _, prefix := range peer.AllowedIPs {
			fmt.Fprintf(&b, "allowed_ip=%s\n", prefix.String())
		}
	}
	return b.String(), nil
}

// Summary is a one-line, secret-free description used by the app's profile list.
func (c *Config) Summary() string {
	addrs := make([]string, 0, len(c.Addresses))
	for _, prefix := range c.Addresses {
		addrs = append(addrs, prefix.String())
	}
	endpoints := c.Endpoints()
	sort.Strings(endpoints)
	return fmt.Sprintf("%s via %s", strings.Join(addrs, ", "), strings.Join(endpoints, ", "))
}

func stripComment(line string) string {
	if i := strings.IndexAny(line, "#;"); i >= 0 {
		return line[:i]
	}
	return line
}

func splitList(value string) []string {
	fields := strings.FieldsFunc(value, func(r rune) bool { return r == ',' || r == ' ' || r == '\t' })
	out := make([]string, 0, len(fields))
	for _, field := range fields {
		if field = strings.TrimSpace(field); field != "" {
			out = append(out, field)
		}
	}
	return out
}

func parsePrefixList(value string) ([]netip.Prefix, error) {
	items := splitList(value)
	prefixes := make([]netip.Prefix, 0, len(items))
	for _, item := range items {
		prefix, err := netip.ParsePrefix(item)
		if err != nil {
			// A bare address is a /32 (or /128), which wg-quick accepts too.
			addr, addrErr := netip.ParseAddr(item)
			if addrErr != nil {
				return nil, fmt.Errorf("invalid address %q", item)
			}
			prefix = netip.PrefixFrom(addr, addr.BitLen())
		}
		prefixes = append(prefixes, prefix)
	}
	if len(prefixes) == 0 {
		return nil, fmt.Errorf("empty address list")
	}
	return prefixes, nil
}

func splitHostPort(value string) (host, port string, err error) {
	i := strings.LastIndex(value, ":")
	if i < 0 {
		return "", "", fmt.Errorf("missing port in %q", value)
	}
	host, port = value[:i], value[i+1:]
	host = strings.TrimSuffix(strings.TrimPrefix(host, "["), "]")
	if host == "" {
		return "", "", fmt.Errorf("missing host in %q", value)
	}
	portNo, err := strconv.Atoi(port)
	if err != nil || portNo < 1 || portNo > 65535 {
		return "", "", fmt.Errorf("invalid port in %q", value)
	}
	if strings.Contains(host, ":") {
		host = "[" + host + "]"
	}
	return host, port, nil
}

func decodeKey(value string) ([]byte, error) {
	key, err := base64.StdEncoding.DecodeString(value)
	if err != nil {
		return nil, fmt.Errorf("not valid base64")
	}
	if len(key) != 32 {
		return nil, fmt.Errorf("expected a 32 byte key, got %d bytes", len(key))
	}
	return key, nil
}
