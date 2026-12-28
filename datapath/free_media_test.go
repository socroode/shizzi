package datapath

import (
	"encoding/json"
	"io"
	"net"
	"net/http"
	"reflect"
	"strings"
	"testing"
	"time"
)

func TestFreeMediaGuestIsolation(t *testing.T) {
	m := newPortalManager(t)
	a := accountForTest("1001", "1234", 5000000)
	set := func(free bool) {
		raw, err := json.Marshal(portalConfig{FreeMedia: free, Accounts: []PortalAccount{a}})
		if err != nil {
			t.Fatal(err)
		}
		m.setPortalConfig(true, string(raw))
	}
	get := func(path string) string {
		t.Helper()
		resp := candidateHTTP(t, m, phoneA, "GET "+path+" HTTP/1.1\r\nHost: 192.0.2.1\r\nRange: bytes=1-3\r\nX-Shizzi-Media-Account: 9999\r\nX-Shizzi-Media-Guest: 1\r\nConnection: close\r\n\r\n")
		defer resp.Body.Close()
		body, err := io.ReadAll(resp.Body)
		if err != nil {
			t.Fatal(err)
		}
		return string(body)
	}
	ln, err := net.Listen("tcp", mediaBridgeAddress)
	if err != nil {
		t.Fatal(err)
	}
	srv := &http.Server{Handler: http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Header.Get("Range") != "bytes=1-3" || r.URL.RequestURI() != "/stream?id=1" {
			http.Error(w, "unexpected request", 400)
			return
		}
		io.WriteString(w, r.Header.Get("X-Shizzi-Media-Guest")+":"+r.Header.Get("X-Shizzi-Media-Account"))
	})}
	defer srv.Close()
	go srv.Serve(ln)
	pushConfig(t, m, a)
	const stream = "/media/stream?id=1"
	if strings.Contains(get("/"), "Accès gratuit") || get(stream) == "1:" {
		t.Fatal("guest access must default to off")
	}
	set(true)
	page := get("/")
	if !strings.Contains(page, "Accès gratuit") || !strings.Contains(page, "shizzi-login") {
		t.Fatal("guest link or login missing")
	}
	scope, ok := m.captureFlowScope(phoneA, true, "")
	if !ok || !scope.guestMedia || get(stream) != "1:" {
		t.Fatal("guest was not isolated")
	}
	if _, ok := m.captureFlowScope(phoneA, false, ""); ok || !m.portalRequiredFor(phoneA) || m.mediaAccountAuthenticated(phoneA) {
		t.Fatal("guest granted Internet or login")
	}
	set(false)
	m.mu.Lock()
	valid := scope.validLocked(m, phoneA, true)
	m.mu.Unlock()
	if valid || get(stream) == "1:" {
		t.Fatal("access survived switch off")
	}
	set(true)
	if ok, msg := m.submitPortalAccountLogin(phoneA, "1001", "1234"); !ok {
		t.Fatal(msg)
	}
	before := statsOf(t, m)
	if get(stream) != "1:" {
		t.Fatal("account with no pass must see only public files")
	}
	after := statsOf(t, m)
	if before.TotalUpBytes != after.TotalUpBytes || before.TotalDownBytes != after.TotalDownBytes || !reflect.DeepEqual(before.AccountUsage, after.AccountUsage) {
		t.Fatal("guest stream affected data counters")
	}
	a.MediaUntilMillis = time.Now().Add(time.Hour).UnixMilli()
	set(true)
	if get(stream) != ":1001" {
		t.Fatal("pass holder lost account identity")
	}
}

func TestCreditGuestMediaDoesNotExposeWallet(t *testing.T) {
	m := newPortalManager(t)
	a := accountForTest("1001", "1234", 0)
	a.CreditUnits = 1250
	a.CreditRevision = "private-revision"
	cfg := portalConfig{
		Accounts: []PortalAccount{a}, FreeMedia: true,
		HTML:          `<main class="shizzi-zone">{{CONTENT}}</main>`,
		CreditCatalog: creditCatalog{Enabled: true, Code: "EUR", Symbol: "€", Decimals: 2},
	}
	raw, err := json.Marshal(cfg)
	if err != nil {
		t.Fatal(err)
	}
	m.setPortalConfig(true, string(raw))
	_, page := creditHTTP(t, m, phoneA, "/", "")
	if !strings.Contains(page, `href="/media/"`) || !strings.Contains(page, `id="shizzi-login"`) {
		t.Fatal("missing guest link or login in existing template")
	}
	for _, private := range []string{`id="shizzi-credit"`, `action="/purchase"`, "12,50 €", a.CreditRevision} {
		if strings.Contains(page, private) {
			t.Fatal("guest exposed private data", private)
		}
	}
	if ok, msg := m.submitPortalAccountLogin(phoneA, "1001", "1234"); !ok {
		t.Fatal(msg)
	}
	_, status := creditHTTP(t, m, phoneA, "/status.json", "")
	if !strings.Contains(status, "12,50 €") {
		t.Fatal("account credit balance unavailable")
	}
}
