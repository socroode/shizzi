package datapath

import (
	"bufio"
	"crypto/tls"
	"io"
	"net"
	"net/http"
	"strings"
	"testing"
	"time"
)

func TestAdminWebTransportAndHeaders(t *testing.T) {
	cases := []struct {
		name, method, host, path string
		secure bool
		status int
	}{
		{"http redirect", "GET", "192.0.2.1", "/admin", false, 302},
		{"https page", "GET", "192.0.2.1", "/admin", true, 200},
		{"https trailing slash", "GET", "192.0.2.1:443", "/admin/", true, 200},
		{"head", "HEAD", "192.0.2.1", "/admin", true, 200},
		{"post rejected", "POST", "192.0.2.1", "/admin", true, 405},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			req, err := http.NewRequest(tc.method, "http://"+tc.host+tc.path, nil)
			if err != nil { t.Fatal(err) }
			if tc.secure { req.TLS = &tls.ConnectionState{} }
			server, client := net.Pipe()
			defer client.Close()
			_ = client.SetDeadline(time.Now().Add(3*time.Second))
			handled := make(chan bool, 1)
			go func() {
				defer server.Close()
				handled <- serveAdminWeb(server, req)
			}()
			resp, err := http.ReadResponse(bufio.NewReader(client), req)
			if err != nil { t.Fatal(err) }
			defer resp.Body.Close()
			body, err := io.ReadAll(resp.Body)
			if err != nil { t.Fatal(err) }
			if !<-handled { t.Fatal("admin route not handled") }
			if resp.StatusCode != tc.status { t.Fatalf("status = %d, want %d", resp.StatusCode, tc.status) }
			if resp.Header.Get("Cache-Control") != "no-store" { t.Fatal("cache policy missing") }
			if tc.status == 302 && resp.Header.Get("Location") != "https://192.0.2.1/admin" { t.Fatal("wrong redirect") }
			if tc.status == 200 {
				policy := resp.Header.Get("Content-Security-Policy")
				if !strings.Contains(policy, "default-src 'none'") || !strings.Contains(policy, "form-action 'none'") || !strings.Contains(policy, "frame-ancestors 'none'") { t.Fatal("unsafe CSP") }
				if resp.Header.Get("X-Frame-Options") != "DENY" { t.Fatal("framing policy missing") }
				if tc.method == "GET" {
					if !strings.Contains(string(body), "Shizzi Admin Web") || strings.Contains(string(body), "__SHIZZI_NONCE__") { t.Fatal("page or nonce missing") }
					if !strings.Contains(string(body), "X-Shizzi-Admin-Token") { t.Fatal("existing token protocol missing") }
				}
			}
			if (tc.status != 200 || tc.method == "HEAD") && len(body) != 0 { t.Fatal("unexpected response body") }
		})
	}
}

func TestAdminWebDoesNotClaimExistingRoutes(t *testing.T) {
	external, err := http.NewRequest("GET", "http://example.invalid/admin", nil)
	if err != nil { t.Fatal(err) }
	if serveAdminWeb(nil, external) { t.Fatal("claimed external host") }
	for _, path := range []string{"/", "/media", "/chat", "/api/v1/admin/state", "/shizzi-admin.apk"} {
		req, err := http.NewRequest("GET", "http://192.0.2.1"+path, nil)
		if err != nil { t.Fatal(err) }
		if serveAdminWeb(nil, req) { t.Fatalf("claimed existing route %s", path) }
	}
}

func TestAdminWebOfflineAndRevocation(t *testing.T) {
	m := newTrafficManager()
	m.adminConfig.Enabled = true
	m.requireSecureAdmin = true
	m.upstreamAvailable = false
	m.adminCommands = []AdminCommand{{Action: "account.pin", Params: []byte(`{"pin":"private-value"}`)}}
	m.portalRechargeClaims = []PortalRechargeClaim{{SessionID: "private-id"}}
	done := make(chan struct{})
	m.adminSessions["web"] = &adminSession{Token: "web", IP: phoneA, LastSeenMillis: time.Now().UnixMilli(), done: done}
	check := func(method, path, origin string, status int) {
		t.Helper()
		req, err := http.NewRequest(method, "https://"+portalIP+"/api/v1/admin/"+path, nil)
		if err != nil { t.Fatal(err) }
		req.TLS = &tls.ConnectionState{}
		req.Header.Set("Origin", origin)
		req.Header.Set("X-Shizzi-Admin-Token", "web")
		server, client := net.Pipe()
		defer client.Close()
		_ = client.SetDeadline(time.Now().Add(3*time.Second))
		go func() {
			defer server.Close()
			m.serveAdminAPI(server, req, phoneA)
		}()
		resp, err := http.ReadResponse(bufio.NewReader(client), req)
		if err != nil { t.Fatal(err) }
		defer resp.Body.Close()
		body, err := io.ReadAll(resp.Body)
		if err != nil { t.Fatal(err) }
		if strings.Contains(string(body), "private-") || strings.Contains(string(body), "adminCommands") ||
			strings.Contains(string(body), "portalRechargeClaims") {
			t.Fatal("internal data exposed in Admin status")
		}
		if resp.StatusCode != status { t.Fatalf("%s got %d want %d", path, resp.StatusCode, status) }
	}
	check("GET", "state", "https://example.invalid", 403)
	check("GET", "state", "https://"+portalIP, 200)
	check("POST", "logout", "https://"+portalIP, 200)
	select {
	case <-done:
	default:
		t.Fatal("logout did not revoke the channel")
	}
	check("GET", "state", "https://"+portalIP, 401)
}
