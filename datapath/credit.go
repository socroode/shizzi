package datapath

import (
	"crypto/sha256"
	"fmt"
	"html"
	"strconv"
	"strings"
	"time"
)

// The browser never chooses a price, currency, account or quota. The quote
// identifies an immutable set of terms which Android rechecks at commit time.
type creditCatalog struct {
	Enabled  bool         `json:"enabled"`
	Code     string       `json:"code"`
	Symbol   string       `json:"symbol"`
	Decimals int          `json:"decimals"`
	Sales    []creditSale `json:"sales"`
}

type creditSale struct {
	Name    string `json:"name"`
	Kind    string `json:"kind"`
	Units   int64  `json:"units,string"`
	Quote   string `json:"quote"`
	Days    int    `json:"days"`
	Minutes int64  `json:"minutes"`
	Data    int64  `json:"data"`
	Down    int64  `json:"down"`
	Up      int64  `json:"up"`
}

func (c creditCatalog) money(units int64) string {
	if c.Decimals < 0 || c.Decimals > 6 || units < 0 {
		return "—"
	}
	digits := strconv.FormatInt(units, 10)
	if c.Decimals > 0 {
		if len(digits) <= c.Decimals {
			digits = strings.Repeat("0", 1+c.Decimals-len(digits)) + digits
		}
		cut := len(digits) - c.Decimals
		digits = digits[:cut] + "," + digits[cut:]
	}
	return digits + " " + c.Symbol
}

func (s creditSale) details(bilingual bool) string {
	var fr, zh string
	switch s.Kind {
	case "MEDIA":
		if s.Minutes%1440 == 0 {
			fr = fmt.Sprintf("Pass Media · %d j", s.Minutes/1440)
			zh = fmt.Sprintf("媒体通行证 · %d 天", s.Minutes/1440)
		} else {
			fr = fmt.Sprintf("Pass Media · %d min", s.Minutes)
			zh = fmt.Sprintf("媒体通行证 · %d 分钟", s.Minutes)
		}
	case "DATA_EXTENSION":
		fr = fmt.Sprintf("Prolongation Data · +%d j", s.Days)
		zh = fmt.Sprintf("流量有效期延长 %d 天", s.Days)
	default:
		label, cn := "Illimité", "不限流量"
		if s.Kind == "DATA" {
			label = formatPortalBytes(s.Data)
			cn = strings.NewReplacer("Go", "GB", "Mo", "MB", "Ko", "kB").Replace(label)
		}
		rates := " · ↓ " + formatPortalRate(s.Down) + " · ↑ " + formatPortalRate(s.Up)
		fr = fmt.Sprintf("%s · %d j%s", label, s.Days, rates)
		zh = fmt.Sprintf("%s · %d 天", cn, s.Days)
	}
	return creditText(fr, zh, bilingual)
}

func creditText(fr, zh string, bilingual bool) string {
	text := html.EscapeString(fr)
	if bilingual {
		text += `<small lang="zh-Hans" class="zh">` + html.EscapeString(zh) + "</small>"
	}
	return text
}

func (c creditCatalog) render(p portalStatusPayload, bilingual bool) (string, string) {
	if !c.Enabled {
		return "", ""
	}
	tr := func(fr, zh string) string { return creditText(fr, zh, bilingual) }
	esc := html.EscapeString
	balance := ""
	if p.Authenticated {
		balance = `<section class="plan" data-i18n-ignore><span>` + tr("Crédit disponible", "可用余额") +
			` · ` + esc(c.Code) + `</span><strong id="shizzi-credit" data-revision="` + esc(p.CreditRevision) +
			`">` + esc(p.CreditBalance) + `</strong><small>` +
			tr("Utilisez le champ de recharge pour votre code de crédit, Internet ou Media.", "在充值栏输入余额、上网或媒体充值码。") + `</small></section>`
	}
	if len(c.Sales) == 0 {
		return balance, ""
	}
	var b strings.Builder
	b.WriteString(`<section class="sz-shop" data-i18n-ignore><style>
.sz-shop{margin:1.2rem 0;color:#eaf5ff;text-align:left;font:normal 15px/1.45 system-ui,sans-serif;overflow-wrap:anywhere}
.sz-shop h3{font-size:1.1rem;margin:0 0 10px}.sz-shop article{padding:15px;margin:10px 0;border:1px solid #315472;border-radius:16px;background:#091e36}
.sz-shop .sz-row{display:flex;align-items:baseline;justify-content:space-between;gap:8px;flex-wrap:wrap}
.sz-shop b{color:#79efcd;font-size:1.05rem}.sz-shop p{color:#caddeb;margin:6px 0;font-size:.9rem}
.sz-shop summary,.sz-shop button{padding:12px;border-radius:12px;cursor:pointer;text-align:center;font-weight:bold}
.sz-shop summary{list-style:none;background:#173c55;color:#91edff;margin-top:12px}
.sz-shop details[open] summary{background:transparent;border:1px solid #47748d}
.sz-shop button{width:100%;margin-top:6px;border:0;color:#03182a;background:#74f1d4;font-size:1rem}
.sz-shop small[lang],.plan small[lang]{display:block;font-size:.85em}.sz-shop .sz-low{color:#ffcb78}
</style><h3>` + tr("Offres disponibles", "可选套餐") + " · " + esc(c.Code) + "</h3>")
	for _, s := range c.Sales {
		if s.Units <= 0 || s.Quote == "" {
			continue
		}
		b.WriteString(`<article><div class="sz-row"><strong>` + esc(s.Name) + "</strong><b>" +
			esc(c.money(s.Units)) + "</b></div><p>" + s.details(bilingual) + "</p>")
		switch {
		case !p.Authenticated:
			b.WriteString("<p>" + tr("Connectez-vous pour acheter.", "请登录后购买。") + "</p>")
		case p.ClaimPending:
			b.WriteString("<p>" + tr("Validation en cours…", "正在确认…") + "</p>")
		case p.creditUnits < s.Units:
			b.WriteString(`<p class="sz-low">` + tr("Crédit insuffisant", "余额不足") + " · " +
				tr("Il manque ", "还差 ") + esc(c.money(s.Units-p.creditUnits)) + "</p>")
		default:
			b.WriteString(`<details><summary>` + tr("Acheter avec mon crédit", "使用余额购买") + `</summary>
<p>` + tr("Solde après achat", "购买后余额") + " · " + esc(c.money(p.creditUnits-s.Units)) + `</p>
<form method="post" action="/purchase"><input type="hidden" name="quote" value="` + esc(s.Quote) +
				`"><input type="hidden" name="revision" value="` + esc(p.CreditRevision) +
				`"><button type="submit">` + tr("Confirmer l’achat", "确认购买") + " · " +
				esc(c.money(s.Units)) + "</button></form></details>")
		}
		b.WriteString("</article>")
	}
	b.WriteString("</section>")
	return balance, b.String()
}

func (m *TrafficManager) submitPurchase(ip, session, quote, revision string) (bool, string) {
	m.mu.Lock()
	defer m.mu.Unlock()
	m.checkIdentityLocked(ip)
	auth := m.portalAuthorized[ip]
	if session == "" || auth == nil || auth.Camera || auth.ID != session {
		return false, "Session expirée. Rechargez la page."
	}
	account := m.portalAccounts[auth.AccountNumber]
	c := m.creditCatalog
	if !c.Enabled || !account.Enabled || revision == "" || revision != account.CreditRevision {
		return false, "Solde ou accès modifié. Vérifiez votre compte."
	}
	for _, sale := range c.Sales {
		if quote == "" || sale.Quote != quote {
			continue
		}
		if sale.Units <= 0 || account.CreditUnits < sale.Units {
			return false, "Crédit insuffisant."
		}
		for _, claim := range m.portalRechargeClaims {
			if claim.AccountNumber == auth.AccountNumber {
				return true, "Une opération est en cours. Vérifiez le résultat."
			}
		}
		if len(m.portalRechargeClaims) >= 128 {
			return false, "Trop de demandes. Réessayez."
		}
		// Same session, same balance revision, same terms => same receipt.
		id := fmt.Sprintf("%x", sha256.Sum256([]byte(session+"|"+revision+"|"+quote)))
		delete(m.portalClaimResults, ip)
		m.portalRechargeClaims = append(m.portalRechargeClaims, PortalRechargeClaim{
			ID: id, SessionID: session, IP: ip, AccountNumber: auth.AccountNumber,
			Code: quote, PurchaseRevision: revision, ClaimedAtMillis: time.Now().UnixMilli(),
		})
		return true, "Achat en cours de validation…"
	}
	return false, "Offre modifiée. Vérifiez le catalogue."
}
