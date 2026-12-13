package datapath

import (
	"io"
	"net"
	"net/http"
	"reflect"
	"strings"
	"testing"
	"time"
)

// Exercise actual portal routing, with Android-only services replaced by loopback fixtures.
func TestOfflineServicesKeepBalancesAndCounters(t *testing.T) {
	for _, address := range []string{mediaBridgeAddress, chatBridgeAddress, clientAppBridgeAddress} {
		listener, err := net.Listen("tcp", address)
		if err != nil {
			t.Fatal(err)
		}
		srv := &http.Server{Handler: http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			io.WriteString(w, strings.Repeat("local", 8192))
		})}
		t.Cleanup(func() { srv.Close() })
		go srv.Serve(listener)
	}
	for _, balance := range []int64{0, 5000000} {
		m := newPortalManager(t)
		a := accountForTest("1001", "pass", balance)
		a.MediaUntilMillis = time.Now().Add(time.Hour).UnixMilli()
		pushConfig(t, m, a)
		m.mu.Lock()
		m.upstreamAvailable = false
		m.portalClientApp.Available = true
		m.mu.Unlock()
		if ok, msg := m.submitPortalAccountLogin(phoneA, "1001", "pass"); !ok {
			t.Fatal(msg)
		}
		before := statsOf(t, m)
		for _, path := range []string{"/", "/speedtest/", "/speedtest/download?mb=10", "/chat/", "/media/", "/shizzi-admin.apk", "/shizzi-plus.apk"} {
			resp := candidateHTTP(t, m, phoneA, "GET "+path+" HTTP/1.1\r\nHost: 192.0.2.1\r\nConnection: close\r\n\r\n")
			body, err := io.ReadAll(resp.Body)
			if err != nil || resp.StatusCode != 200 || len(body) == 0 {
				t.Fatalf("%s: %d (%v)", path, resp.StatusCode, err)
			}
			if (path == "/media/" || path == "/chat/" || strings.HasSuffix(path, ".apk")) && len(body) != 40960 {
				t.Fatalf("%s: missing loopback payload (%d bytes)", path, len(body))
			}
		}
		after := statsOf(t, m)
		if before.TotalUpBytes != after.TotalUpBytes || before.TotalDownBytes != after.TotalDownBytes ||
			!reflect.DeepEqual(before.AccountUsage, after.AccountUsage) || len(after.PortalAuthorizations) != 1 ||
			after.PortalAuthorizations[0].SessionDataUsedBytes != 0 {
			t.Fatal("offline service debited DATA")
		}
	}
}
