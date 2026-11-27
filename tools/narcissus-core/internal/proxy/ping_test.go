package proxy

import (
	"context"
	"errors"
	"fmt"
	"net"
	"net/http"
	"net/url"
	"strings"
	"sync/atomic"
	"testing"
	"time"

	"github.com/armanlife/arman-vpn-client/core/internal/serverlist"
)

func pingTestCountries() []serverlist.Country {
	country := func(code, name, host string, locked bool) serverlist.Country {
		return serverlist.Country{Code: code, Name: name, Locked: locked, Cities: []serverlist.City{{Name: name, Servers: []serverlist.Server{{Hostname: host, Port: 2499}}}}}
	}
	return []serverlist.Country{
		country("US", "United States", "us.example", false),
		country("DE", "Germany", "de.example", false),
		country("JP", "Japan", "jp.example", true),
		country("FR", "France", "fr.example", false),
	}
}

func TestPingLocationsSortsByLatencyAndReportsFailures(t *testing.T) {
	latency := map[string]time.Duration{"us.example:2499": 180 * time.Millisecond, "de.example:2499": 40 * time.Millisecond, "jp.example:2499": 20 * time.Millisecond}
	meter := func(_ context.Context, target Candidate) (time.Duration, error) {
		if d, ok := latency[target.Addr]; ok {
			return d, nil
		}
		return 0, &proxyConnectHTTPError{statusCode: http.StatusForbidden}
	}
	results := PingLocations(context.Background(), PingTargets(pingTestCountries()), meter)
	var order []string
	for _, r := range results {
		order = append(order, r.Code)
	}
	if got := strings.Join(order, ","); got != "JP,DE,US,FR" {
		t.Fatalf("order = %s", got)
	}
	if results[0].PingMS != 20 || results[3].Error != "not allowed for this account" {
		t.Fatalf("unexpected results %+v", results)
	}

	// JP is marked locked in the server list and is still the fastest.
	best, ok := FastestLocation(results)
	if !ok || best.Code != "JP" {
		t.Fatalf("fastest = %+v, %v", best, ok)
	}
}

func TestFastestLocationSkipsFailedLocations(t *testing.T) {
	results := []LocationPing{
		{Code: "JP", Error: "not allowed for this account"},
		{Code: "GB", Error: "timeout"},
		{Code: "DE", PingMS: 90},
	}
	if best, ok := FastestLocation(results); !ok || best.Code != "DE" {
		t.Fatalf("fastest = %+v, %v", best, ok)
	}
	if _, ok := FastestLocation(results[:2]); ok {
		t.Fatal("expected no pick when every location failed")
	}
}

func TestPingErrorText(t *testing.T) {
	for _, tc := range []struct {
		err  error
		want string
	}{
		{&proxyConnectHTTPError{statusCode: 407}, "proxy pass rejected"},
		{&proxyConnectHTTPError{statusCode: 502}, "refused (HTTP 502)"},
		{&net.DNSError{Err: "no such host"}, "DNS lookup failed"},
		{context.DeadlineExceeded, "timeout"},
		{errors.New("boom"), "unreachable"},
	} {
		if got := pingErrorText(tc.err); got != tc.want {
			t.Errorf("pingErrorText(%v) = %q, want %q", tc.err, got, tc.want)
		}
	}
}

// fakePingSession answers CONNECT after a delay, or refuses it.
type fakePingSession struct {
	delay   time.Duration
	refuse  bool
	opens   atomic.Int32
	closed  atomic.Bool
	targets []string
}

func (s *fakePingSession) OpenTunnel(authority string) (net.Conn, error) {
	s.opens.Add(1)
	s.targets = append(s.targets, authority)
	if s.refuse {
		return nil, &proxyConnectHTTPError{statusCode: http.StatusForbidden}
	}
	time.Sleep(s.delay)
	a, b := net.Pipe()
	_ = b.Close()
	return a, nil
}

func (s *fakePingSession) Close() error { s.closed.Store(true); return nil }

func TestTunnelMeterTimesConnectThroughEachLocation(t *testing.T) {
	sessions := map[string]*fakePingSession{
		"us.example": {delay: 30 * time.Millisecond},
		"jp.example": {refuse: true},
	}
	var tokens []string
	old := pingSessionDialer
	pingSessionDialer = func(u *url.URL, token string, _ time.Duration) (proxySession, error) {
		tokens = append(tokens, token)
		s, ok := sessions[u.Hostname()]
		if !ok {
			return nil, errors.New("dial failed")
		}
		return s, nil
	}
	defer func() { pingSessionDialer = old }()

	meter := TunnelMeter("pass-token")
	d, err := meter(context.Background(), Candidate{Addr: "us.example:2499"})
	if err != nil || d < 30*time.Millisecond {
		t.Fatalf("us: %v, %v", d, err)
	}
	us := sessions["us.example"]
	if us.opens.Load() != pingAttempts || !us.closed.Load() || us.targets[0] != PingTarget {
		t.Fatalf("us session: opens=%d closed=%v targets=%v", us.opens.Load(), us.closed.Load(), us.targets)
	}
	if _, err := meter(context.Background(), Candidate{Addr: "jp.example:2499"}); pingErrorText(err) != "not allowed for this account" {
		t.Fatalf("jp: %v", err)
	}
	if sessions["jp.example"].opens.Load() != 1 {
		t.Fatal("a refused CONNECT must not be retried")
	}
	if _, err := meter(context.Background(), Candidate{Addr: "fr.example:2499"}); err == nil {
		t.Fatal("expected a dial error")
	}
	for _, tok := range tokens {
		if tok != "pass-token" {
			t.Fatalf("session got token %q", tok)
		}
	}
}

func TestPingSubsetIsMergedIntoEarlierResults(t *testing.T) {
	targets := PingTargets(pingTestCountries())
	subset := FilterTargets(targets, []string{"de", " JP "})
	if len(subset) != 2 || subset[0].CountryCode != "DE" || subset[1].CountryCode != "JP" {
		t.Fatalf("subset = %+v", subset)
	}
	if len(FilterTargets(targets, nil)) != len(targets) {
		t.Fatal("no codes means every location")
	}
	old := []LocationPing{{Code: "US", PingMS: 90}, {Code: "DE", PingMS: 300}, {Code: "FR", Error: "timeout"}}
	merged := MergePings(old, []LocationPing{{Code: "DE", PingMS: 40}, {Code: "JP", Error: "not allowed for this account"}})
	var got []string
	for _, p := range merged {
		got = append(got, fmt.Sprintf("%s:%d", p.Code, p.PingMS))
	}
	if strings.Join(got, ",") != "DE:40,US:90,JP:0,FR:0" {
		t.Fatalf("merged = %v", got)
	}
}

func TestConnectionTestMeterVerifiesEndToEndHTTPSAndFailsFakeTunnel(t *testing.T) {
	sessions := map[string]*fakePingSession{
		// OpenTunnel succeeds immediately by returning a closed pipe: TLS+HTTP must fail!
		"fake.example": {delay: 5 * time.Millisecond},
	}
	oldDialer := pingSessionDialer
	oldRunner := connectionTestRunner
	pingSessionDialer = func(u *url.URL, token string, _ time.Duration) (proxySession, error) {
		s, ok := sessions[u.Hostname()]
		if !ok {
			return nil, errors.New("dial failed")
		}
		return s, nil
	}
	t.Cleanup(func() {
		pingSessionDialer = oldDialer
		connectionTestRunner = oldRunner
	})

	meter := ConnectionTestMeter("pass-token", "h2")
	if _, err := meter(context.Background(), Candidate{Addr: "fake.example:2499"}); err == nil {
		t.Fatal("expected fake OpenTunnel (closed TLS/HTTP) to fail ConnectionTestMeter")
	}

	// Now verify a session whose HTTPS 204 test succeeds returns settled end-to-end delay.
	connectionTestRunner = func(opener tunnelOpener, target string, _ time.Duration) ConnectionTestResult {
		if target != ConnectionTestURL {
			t.Fatalf("target = %q, want %q", target, ConnectionTestURL)
		}
		conn, err := opener.OpenTunnel(PingTarget)
		if err != nil {
			return ConnectionTestResult{Error: err.Error(), ErrorCode: FailureCode(err)}
		}
		_ = conn.Close()
		return ConnectionTestResult{OK: true, TunnelMS: 45, TLSMS: 60, ResponseMS: 55, FirstByteMS: 160, TotalMS: 165}
	}
	latency, err := meter(context.Background(), Candidate{Addr: "fake.example:2499"})
	if err != nil || latency != 160*time.Millisecond {
		t.Fatalf("expected 160ms on verified HTTPS test, got latency=%v err=%v", latency, err)
	}
}

func TestGroupConnectionTestMeterFallsBackAcrossCountryCandidatesAndTransport(t *testing.T) {
	countries := []serverlist.Country{
		{
			Code: "DE",
			Name: "Germany",
			Cities: []serverlist.City{
				{Name: "Munich", Servers: []serverlist.Server{{Hostname: "de-bad.example", Port: 2499}}},
				{Name: "Frankfurt", Servers: []serverlist.Server{{Hostname: "de-good.example", Port: 2499}}},
			},
		},
		{
			Code: "JP",
			Name: "Japan",
			Cities: []serverlist.City{
				{Name: "Tokyo", Servers: []serverlist.Server{{Hostname: "jp-bad.example", Port: 2499}}},
			},
		},
	}

	var transportsTried []string
	oldTransportDialer := pingTransportDialer
	oldRunner := connectionTestRunner
	pingTransportDialer = func(u *url.URL, token, transport string, timeout time.Duration) (proxySession, error) {
		transportsTried = append(transportsTried, transport+"@"+u.Hostname())
		if u.Hostname() == "de-good.example" {
			return &fakePingSession{delay: 10 * time.Millisecond}, nil
		}
		return nil, errors.New("dial tcp: refused")
	}
	connectionTestRunner = func(opener tunnelOpener, _ string, _ time.Duration) ConnectionTestResult {
		conn, err := opener.OpenTunnel(PingTarget)
		if err != nil {
			return ConnectionTestResult{Error: err.Error()}
		}
		_ = conn.Close()
		return ConnectionTestResult{OK: true, FirstByteMS: 118}
	}
	t.Cleanup(func() {
		pingTransportDialer = oldTransportDialer
		connectionTestRunner = oldRunner
	})

	targets := PingTargets(countries)
	results := PingLocations(context.Background(), targets, GroupConnectionTestMeter(countries, "tok", "h3"))
	if len(results) != 2 {
		t.Fatalf("results len = %d, want 2", len(results))
	}
	if results[0].Code != "DE" || !results[0].OK() || results[0].PingMS != 118 {
		t.Fatalf("expected DE to recover via 2nd city candidate with 118ms, got %+v", results[0])
	}
	if results[1].Code != "JP" || results[1].OK() {
		t.Fatalf("expected JP to fail honestly without borrowing DE server, got %+v", results[1])
	}
	if len(transportsTried) == 0 || !strings.HasPrefix(transportsTried[0], "h3@") {
		t.Fatalf("expected h3 transport to be forwarded to dialer, tried=%v", transportsTried)
	}
}
