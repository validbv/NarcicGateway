package service

import (
	"context"
	"errors"
	"net/http"
	"strings"
	"testing"

	"github.com/armanlife/arman-vpn-client/core/internal/proxy"
)

// Without a running proxy a measurement needs an account for its pass.
func TestLocationPingNeedsAnAccount(t *testing.T) {
	d := newTestDaemon(t)
	rec := newDashboardClient(t, d).do(http.MethodPost, "/api/locations/ping", map[string]any{})
	if rec.Code != http.StatusConflict || !strings.Contains(rec.Body.String(), "no enabled accounts") {
		t.Fatalf("got %d %s", rec.Code, rec.Body.String())
	}
}

func TestSetLocationEndpoint(t *testing.T) {
	d := newTestDaemon(t)
	client := newDashboardClient(t, d)
	if rec := client.do(http.MethodPost, "/api/location", map[string]string{"country": "fastest"}); rec.Code != http.StatusOK {
		t.Fatalf("got %d %s", rec.Code, rec.Body.String())
	}
	if got := d.config().Proxy.Country; got != proxy.FastestCountry {
		t.Fatalf("country = %q", got)
	}

	// A refused location's failure goes with it: the recommended location
	// starts afresh.
	d.mu.Lock()
	d.connectFailure = proxy.FailureLocationRefused
	d.mu.Unlock()
	if rec := client.do(http.MethodPost, "/api/location", map[string]string{"country": ""}); rec.Code != http.StatusOK {
		t.Fatalf("got %d %s", rec.Code, rec.Body.String())
	}
	d.mu.Lock()
	failure := d.connectFailure
	d.mu.Unlock()
	if got := d.config().Proxy.Country; got != "" || failure != "" {
		t.Fatalf("country = %q, connect_failure = %q", got, failure)
	}
}

func TestPingAllReportsErrorWhenServerListUnavailable(t *testing.T) {
	oldLocations := pingLocations
	t.Cleanup(func() { pingLocations = oldLocations })
	d, f := runLazyDaemon(t)
	prevHandle := f.controlPlane.handle
	f.controlPlane.handle = func(r *http.Request) (*http.Response, error) {
		if r.Method == http.MethodGet && strings.Contains(r.URL.Path, "vpn-serverlist") {
			return nil, errors.New("offline server list")
		}
		return prevHandle(r)
	}
	d.mu.Lock()
	d.countries = nil
	d.mu.Unlock()

	_, _, err := d.PingAll(t.Context(), nil, true)
	if err == nil || !strings.Contains(err.Error(), "no VPN server locations") {
		t.Fatalf("expected clear error when server list is empty, got %v", err)
	}
}

func TestPingAllFallsBackToOffPassWhenActiveCountryWakeFails(t *testing.T) {
	oldLocations := pingLocations
	t.Cleanup(func() { pingLocations = oldLocations })
	d, _ := runLazyDaemon(t)
	d.mu.Lock()
	d.cfg.Proxy.Country = "JP"
	d.mu.Unlock()

	pingLocations = func(_ context.Context, targets []proxy.Candidate, token string) []proxy.LocationPing {
		if token == "" {
			t.Fatal("expected non-empty offPass token after wake fallback")
		}
		var out []proxy.LocationPing
		for _, cand := range targets {
			out = append(out, proxy.LocationPing{Code: cand.CountryCode, Name: cand.CountryName, PingMS: 77})
		}
		return out
	}

	results, _, err := d.PingAll(t.Context(), nil, true)
	if err != nil {
		t.Fatalf("expected PingAll to recover via offPass when selected country wake fails, got %v", err)
	}
	if len(results) != 1 || results[0].Code != "NL" || results[0].PingMS != 77 {
		t.Fatalf("unexpected ping results after wake fallback: %+v", results)
	}
}
