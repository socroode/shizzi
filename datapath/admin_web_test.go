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
