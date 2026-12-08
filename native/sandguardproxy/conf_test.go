package sandguardproxy

import (
	"strings"
	"testing"
)

const sampleConf = `
# WaveBridge exit node
[Interface]
PrivateKey = QMuT5Ov+xUmwGdEJHqK0T1PIfsdTn6RgMdlBOcQrs2Q=
Address = 10.7.0.2/32, fd00:7::2/128
DNS = 1.1.1.1, 1.0.0.1
MTU = 1380

[Peer]
PublicKey = xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg=
PresharedKey = 6O0nS3lqTPTFdEeShmXJmZ5C5xUdlmZ+Xbcvr45yh2c=
AllowedIPs = 0.0.0.0/0, ::/0
Endpoint = vpn.example.com:51820
PersistentKeepalive = 25
`

func TestParseConfig(t *testing.T) {
	cfg, err := ParseConfig(sampleConf)
	if err != nil {
		t.Fatalf("ParseConfig: %v", err)
	}
	if got, want := len(cfg.Addresses), 2; got != want {
		t.Errorf("addresses = %d, want %d", got, want)
	}
	if got, want := cfg.Addresses[0].String(), "10.7.0.2/32"; got != want {
		t.Errorf("first address = %q, want %q", got, want)
	}
	if got, want := len(cfg.DNS), 2; got != want {
		t.Errorf("dns servers = %d, want %d", got, want)
	}
	if got, want := cfg.MTU, 1380; got != want {
		t.Errorf("mtu = %d, want %d", got, want)
	}
	if got, want := len(cfg.Peers), 1; got != want {
		t.Fatalf("peers = %d, want %d", got, want)
	}
	peer := cfg.Peers[0]
	if got, want := peer.Endpoint, "vpn.example.com:51820"; got != want {
		t.Errorf("endpoint = %q, want %q", got, want)
	}
	if got, want := peer.PersistentKeepalive, 25; got != want {
		t.Errorf("keepalive = %d, want %d", got, want)
	}
	if got, want := len(peer.AllowedIPs), 2; got != want {
		t.Errorf("allowed ips = %d, want %d", got, want)
	}
}

func TestParseConfigLeavesMTUUnsetWhenAbsent(t *testing.T) {
	cfg, err := ParseConfig(strings.ReplaceAll(sampleConf, "MTU = 1380", ""))
	if err != nil {
		t.Fatalf("ParseConfig: %v", err)
	}
	if cfg.MTU != 0 {
		t.Errorf("mtu = %d, want 0 so the caller can pick a default", cfg.MTU)
	}
}

func TestParseConfigAcceptsBareAddress(t *testing.T) {
	cfg, err := ParseConfig(strings.ReplaceAll(sampleConf, "Address = 10.7.0.2/32, fd00:7::2/128", "Address = 10.7.0.2"))
	if err != nil {
		t.Fatalf("ParseConfig: %v", err)
	}
	if got, want := cfg.Addresses[0].String(), "10.7.0.2/32"; got != want {
		t.Errorf("address = %q, want %q", got, want)
	}
}

func TestParseConfigIgnoresRoutingDirectives(t *testing.T) {
	conf := strings.Replace(sampleConf, "[Peer]", "Table = off\nPostUp = ip rule add\n\n[Peer]", 1)
	if _, err := ParseConfig(conf); err != nil {
		t.Fatalf("ParseConfig: %v", err)
	}
}

func TestParseConfigRejects(t *testing.T) {
	cases := map[string]string{
		"missing private key": strings.ReplaceAll(sampleConf, "PrivateKey = QMuT5Ov+xUmwGdEJHqK0T1PIfsdTn6RgMdlBOcQrs2Q=", ""),
		"missing address":     strings.ReplaceAll(sampleConf, "Address = 10.7.0.2/32, fd00:7::2/128", ""),
		"missing peer":        "[Interface]\nPrivateKey = QMuT5Ov+xUmwGdEJHqK0T1PIfsdTn6RgMdlBOcQrs2Q=\nAddress = 10.7.0.2/32\n",
		"missing endpoint":    strings.ReplaceAll(sampleConf, "Endpoint = vpn.example.com:51820", ""),
		"short key":           strings.ReplaceAll(sampleConf, "PrivateKey = QMuT5Ov+xUmwGdEJHqK0T1PIfsdTn6RgMdlBOcQrs2Q=", "PrivateKey = c2hvcnQ="),
		"unknown key":         strings.ReplaceAll(sampleConf, "MTU = 1380", "Nonsense = 1"),
		"bad port":            strings.ReplaceAll(sampleConf, "Endpoint = vpn.example.com:51820", "Endpoint = vpn.example.com:99999"),
		"stray key":           "PrivateKey = QMuT5Ov+xUmwGdEJHqK0T1PIfsdTn6RgMdlBOcQrs2Q=\n" + sampleConf,
	}
	for name, conf := range cases {
		t.Run(name, func(t *testing.T) {
			if err := ValidateConfig(conf); err == nil {
				t.Fatalf("ValidateConfig accepted a config with a %s", name)
			}
		})
	}
}

func TestUAPI(t *testing.T) {
	cfg, err := ParseConfig(sampleConf)
	if err != nil {
		t.Fatalf("ParseConfig: %v", err)
	}
	uapi, err := cfg.UAPI(map[string]string{"vpn.example.com:51820": "203.0.113.7:51820"})
	if err != nil {
		t.Fatalf("UAPI: %v", err)
	}

	for _, want := range []string{
		"private_key=40cb93e4ebfec549b019d1091ea2b44f53c87ec7539fa46031d94139c42bb364\n",
		"public_key=c53201039adba14be71f886da1d8dbe9eebded08cb111b75340078999aa9f038\n",
		"preshared_key=e8ed274b796a4cf4c57447928665c9999e42e7151d96667e5db72faf8e728767\n",
		"endpoint=203.0.113.7:51820\n",
		"persistent_keepalive_interval=25\n",
		"allowed_ip=0.0.0.0/0\n",
		"allowed_ip=::/0\n",
		"replace_peers=true\n",
	} {
		if !strings.Contains(uapi, want) {
			t.Errorf("uapi is missing %q\n--- got ---\n%s", want, uapi)
		}
	}
	if strings.Contains(uapi, "vpn.example.com") {
		t.Error("uapi kept an unresolved endpoint hostname; wireguard-go cannot parse it")
	}
}

func TestUAPIFollowsTheProfilesKeepalive(t *testing.T) {
	// Absent means absent: wg-quick's own default is no keepalive, and a peer
	// that asks for none must not be given one behind the user's back.
	cfg, err := ParseConfig(strings.ReplaceAll(sampleConf, "PersistentKeepalive = 25", ""))
	if err != nil {
		t.Fatalf("ParseConfig: %v", err)
	}
	uapi, err := cfg.UAPI(map[string]string{"vpn.example.com:51820": "203.0.113.7:51820"})
	if err != nil {
		t.Fatalf("UAPI: %v", err)
	}
	if strings.Contains(uapi, "persistent_keepalive_interval") {
		t.Errorf("a keepalive was invented for a profile that asked for none:\n%s", uapi)
	}

	cfg, err = ParseConfig(strings.ReplaceAll(sampleConf, "PersistentKeepalive = 25", "PersistentKeepalive = 10"))
	if err != nil {
		t.Fatalf("ParseConfig: %v", err)
	}
	uapi, err = cfg.UAPI(map[string]string{"vpn.example.com:51820": "203.0.113.7:51820"})
	if err != nil {
		t.Fatalf("UAPI: %v", err)
	}
	if !strings.Contains(uapi, "persistent_keepalive_interval=10\n") {
		t.Errorf("the profile's own keepalive was not used:\n%s", uapi)
	}
}

func TestUAPIRequiresResolvedEndpoint(t *testing.T) {
	cfg, err := ParseConfig(sampleConf)
	if err != nil {
		t.Fatalf("ParseConfig: %v", err)
	}
	if _, err := cfg.UAPI(nil); err == nil {
		t.Fatal("UAPI accepted an unresolved hostname endpoint")
	}
}

func TestConfigSummaryHidesSecrets(t *testing.T) {
	summary, err := ConfigSummary(sampleConf)
	if err != nil {
		t.Fatalf("ConfigSummary: %v", err)
	}
	if strings.Contains(summary, "QMuT5Ov") {
		t.Errorf("summary leaked the private key: %q", summary)
	}
	if !strings.Contains(summary, "vpn.example.com:51820") {
		t.Errorf("summary = %q, want the endpoint in it", summary)
	}
}
