package datapath

import (
	"bufio"
	"encoding/json"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/url"
	"strings"
	"testing"
	"time"
)

func creditHTTP(t *testing.T, m *TrafficManager, ip, path, body string) (int, string) {
	t.Helper()
	server, client := net.Pipe()
	defer client.Close()
	_ = client.SetDeadline(time.Now().Add(3 * time.Second))
	go m.servePortal(server, ip)
	method := "GET"
	if body != "" {
		method = "POST"
	}
	_, err := fmt.Fprintf(client, "%s %s HTTP/1.1\r\nHost: 192.0.2.1\r\nOrigin: http://192.0.2.1\r\nContent-Type: application/x-www-form-urlencoded\r\nContent-Length: %d\r\n\r\n%s", method, path, len(body), body)
	if err != nil {
		t.Fatal(err)
	}
	resp, err := http.ReadResponse(bufio.NewReader(client), nil)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	payload, err := io.ReadAll(resp.Body)
	if err != nil {
		t.Fatal(err)
	}
	return resp.StatusCode, string(payload)
}

func TestCreditPortalAndPurchase(t *testing.T) {
	var cfg portalConfig
	if err := json.Unmarshal([]byte(portalConfigForTest(t)), &cfg); err != nil {
		t.Fatal(err)
	}
	cfg.HTML = `<main lang="zh-Hans">{{OFFRES}}<div>{{CONTENT}}</div></main>`
	cfg.Accounts[0].DataBalanceBytes = 0
	cfg.Accounts[0].CreditUnits = 1250
	cfg.Accounts[0].CreditRevision = "rev42"
	cfg.CreditCatalog = creditCatalog{Enabled: true, Code: "EUR", Symbol: "€", Decimals: 2,
		Sales: []creditSale{{Kind: "DATA", Name: "Plan <test>", Units: 725, Quote: "terms", Days: 4, Data: 1000000000},
			{Kind: "MEDIA", Name: "Choix", Units: 1500, Quote: "expensive", Minutes: 43200}}}
	cfg.AdminState = json.RawMessage(`{"credit":{"vouchers":[{"code":"NEVERDISPLAY"}]}}`)
	raw, err := json.Marshal(cfg)
	if err != nil {
		t.Fatal(err)
	}
	m := newTrafficManager()
	m.setPortalConfig(true, string(raw))
	ip := "192.168.7.66"
	_, public := creditHTTP(t, m, ip, "/", "")
	// The shared refresh script looks up the balance element even on the
	// login page. Test actual markup and private values rather than selectors.
	for _, private := range []string{`id="shizzi-credit"`, `action="/purchase"`, "NEVERDISPLAY", "12,50 €", "rev42", `name="quote"`} {
		if strings.Contains(public, private) {
			t.Fatal("signed-out page contains", private)
		}
	}
	if !strings.Contains(public, `id="shizzi-login"`) || !strings.Contains(public, "Plan &lt;test&gt;") {
		t.Fatal("missing public login or catalog")
	}
	if ok, msg := m.submitPortalAccountLogin(ip, "1001", "1234"); !ok {
		t.Fatal(msg)
	}
	session := m.portalAuthorized[ip].ID
	_, status := creditHTTP(t, m, ip, "/status.json", "")
	if !strings.Contains(status, "12,50 €") || strings.Contains(status, "NEVERDISPLAY") {
		t.Fatal("invalid wallet status")
	}
	// Existing .10 templates don't have a catalog slot. They must still get
	// the same actionable list once, without any edits to the stored HTML.
	m.portalHTML = `<main class="shizzi-zone">{{CONTENT}}</main>`
	_, legacy := creditHTTP(t, m, ip, "/", "")
	if strings.Count(legacy, `action="/purchase"`) != 1 || strings.Count(legacy, `action="/recharge"`) != 1 {
		t.Fatal("missing legacy portal integration")
	}
	m.portalHTML = cfg.HTML
	_, page := creditHTTP(t, m, ip, "/", "")
	for _, want := range []string{"Crédit disponible", "12,50 €", "7,25 €", "5,25 €", "2,50 €", "使用余额购买", "Plan &lt;test&gt;", `name="csrf" value="` + session, "Pass Media · 30 j"} {
		if !strings.Contains(page, want) {
			t.Fatal("missing", want)
		}
	}
	if strings.Count(page, `action="/purchase"`) != 1 || strings.Contains(page, "NEVERDISPLAY") || strings.Contains(page, "{{OFFRES}}") {
		t.Fatal("unexpected offers")
	}
	send := func(csrf, quote, rev string) int {
		status, _ := creditHTTP(t, m, ip, "/purchase", url.Values{"csrf": {csrf}, "quote": {quote},
			"revision": {rev}, "account": {"9999"}, "price": {"0"}}.Encode())
		return status
	}
	if send("wrong", "terms", "rev42") != 403 {
		t.Fatal("bad CSRF")
	}
	send(session, "terms", "stale")
	send(session, "wrong", "rev42")
	send(session, "expensive", "rev42")
	if len(m.portalRechargeClaims) != 0 {
		t.Fatal("invalid operation queued")
	}
	if send(session, "terms", "rev42") != 303 || send(session, "terms", "rev42") != 303 || len(m.portalRechargeClaims) != 1 {
		t.Fatal("duplicate or missing purchase")
	}
	claim := m.portalRechargeClaims[0]
	if claim.PurchaseRevision != "rev42" || claim.Code != "terms" || claim.AccountNumber != "1001" || claim.SessionID != session {
		t.Fatal("bad purchase context")
	}
	m.submitPortalLogout(ip)
	if len(m.portalRechargeClaims) != 0 || send(session, "terms", "rev42") != 403 {
		t.Fatal("old session")
	}
}

func TestCreditPrecisionAndLegacyTemplate(t *testing.T) {
	c := creditCatalog{Decimals: 3, Symbol: "KD", Code: "KWD", Enabled: true,
		Sales: []creditSale{{Name: "Test", Units: 1, Quote: "id", Kind: "DATA_EXTENSION", Days: 3}}}
	if c.money(1) != "0,001 KD" || c.money(9007199254740993) != "9007199254740,993 KD" {
		t.Fatal("lost precision")
	}
	c.Decimals = 0
	if c.money(123) != "123 KD" {
		t.Fatal("integer currency")
	}
	for _, action := range []string{"credit.configure", "credit.generate", "credit.enable"} {
		if !adminActionAllowed(action) {
			t.Fatal("missing admin action", action)
		}
	}
	if adminActionAllowed("credit.debit") || adminActionAllowed("credit.balance") {
		t.Fatal("unexpected admin action")
	}
	c.Enabled = false
	if a, b := c.render(portalStatusPayload{Authenticated: true}, false); a+b != "" {
		t.Fatal("credit visible while disabled")
	}
}
