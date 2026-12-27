package dev.shizzi

import android.content.ContextWrapper
import java.util.concurrent.Executors
import java.util.concurrent.Callable
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CreditTest {
    private val now = 1_800_000_000_000L
    private val day = 86_400_000L
    private val eur = CreditConfig(true, "EUR", "€", 2)
    private val data = Offer("my-data", "Mon offre privée", VoucherKind.DATA,
        2_000_000, 1_000_000, 8_000_000_000, 10, 0, "7.25")

    private fun fixture(p: MemoryPreferences = MemoryPreferences()): CybercafeStore {
        val store = CybercafeStore(p)
        assertTrue(store.createAccount("42", "1234", "Test", now).success)
        assertTrue(store.setCreditConfig(eur, true).success)
        assertTrue(store.upsertOffer(data).success)
        return store
    }

    private fun load(store: CybercafeStore, amount: String = "12,50"): String {
        val r = store.generateCreditVouchers(amount, 1, now, eur.key())
        assertTrue(r.message, r.success)
        val code = r.state.credit.vouchers.keys.last()
        assertTrue(store.redeemVoucherClaim("load-$code", "42", code, now).success)
        return code
    }

    private fun buy(store: CybercafeStore, kind: String = "DATA", id: String = "purchase", at: Long = now): RuleOutcome {
        val state = store.state.value
        val sale = state.creditSales(true).single { it.kind == kind }
        return store.purchaseClaim(id, "42", sale.quote, state.credit.clientRevision("42"), at, true)
    }

    @Test fun exactDecimalsAndCustomUnit() {
        assertEquals(listOf("XPF", "XOF", "EUR", "USD", "CNY"), CreditConfig.presets.keys.toList())
        for ((code, symbol) in CreditConfig.presets) {
            val c = CreditConfig(true, code, symbol, 2)
            assertTrue(c.valid())
            assertEquals(1230L, c.units("12,30"))
            assertEquals(c.units("12.30"), c.units("12,30"))
            assertEquals(30L, c.units("0.10")!! + c.units("0.20")!!)
        }
        for (bad in listOf("1.001", "1e3", "NaN", "-1", "+2", "12,2.0", "9999999999999999999"))
            assertNull(bad, eur.units(bad))
        val custom = CreditConfig(true, "KWD", "KD", 3)
        assertTrue(custom.valid())
        assertEquals(1L, custom.units("0.001"))
        assertEquals("1,001 KD", custom.format(1001))
        assertFalse(custom.copy(symbol = "<script>").valid())
        assertNull(custom.copy(decimals = 0).units("0.10"))
    }

    @Test fun oneCurrencyNoConversionOrLostBalance() {
        val s = fixture()
        assertTrue(s.state.value.offers.getValue("eco-12").priceXpf == 0)
        assertEquals(1, s.state.value.creditSales(true).size)
        assertFalse(s.generateCreditVouchers("1", 1, now, "USD:2").success)
        for (bad in listOf("0", "0.001", "-3", ""))
            assertFalse(s.generateCreditVouchers(bad, 1, now, eur.key()).success)
        assertTrue(s.generateCreditVouchers("1", 2, now, eur.key()).success)
        val codes = s.state.value.credit.vouchers.keys.toList()
        assertEquals(2, codes.size)
        assertFalse(s.setCreditConfig(CreditConfig(), true).success)
        assertTrue(s.setCreditVoucherEnabled(codes[0], false).success)
        assertFalse(s.redeemVoucherForAccount("42", codes[0], now).success)
        assertTrue(s.redeemVoucherForAccount("42", codes[1], now).success)
        assertFalse(s.setCreditVoucherEnabled(codes[1], true).success)
        assertFalse(s.setCreditConfig(eur.copy(decimals = 1), true).success)
        assertFalse(s.deleteAccount("42").success)
        assertTrue(s.setCreditConfig(eur.copy(enabled = false)).success)
        assertEquals(100L, s.state.value.credit.balance("42"))
        assertTrue(s.state.value.creditSales(true).isEmpty())
    }

    @Test fun debitAndRightsSurviveRestartAndRetry() {
        val prefs = MemoryPreferences()
        val store = fixture(prefs)
        val code = load(store)
        assertFalse(store.redeemVoucherForAccount("42", code, now).success)
        val before = store.state.value
        val quote = before.creditSales(true).single().quote
        val rev = before.credit.clientRevision("42")
        val result = buy(store)
        assertTrue(result.message, result.success)
        assertEquals(525L, result.state.credit.balance("42"))
        assertEquals(data.quotaBytes, result.state.accounts.getValue("42").dataBalanceBytes)
        val reopened = CybercafeStore(prefs)
        val retry = reopened.purchaseClaim("purchase", "42", quote, rev, now + 1, true)
        assertEquals(result.message, retry.message)
        assertTrue(retry.success)
        assertFalse(reopened.purchaseClaim("purchase", "43", quote, rev, now, true).success)
        assertFalse(reopened.purchaseClaim("new", "42", quote, rev, now, true).success)
        assertEquals(result.state, reopened.state.value)
        assertEquals(2, reopened.state.value.credit.entries.size)
        assertFalse(buy(reopened, id = "insufficient").success)
        assertEquals(result.state, reopened.state.value)
    }

    @Test fun simultaneousConfirmationsAndDuplicateRecharges() {
        val s = fixture()
        val pool = Executors.newFixedThreadPool(4)
        try {
            val generated = s.generateCreditVouchers("50", 1, now, eur.key())
            val code = generated.state.credit.vouchers.keys.single()
            val loads = pool.invokeAll((1..8).map { i -> Callable {
                s.redeemVoucherClaim("r$i", "42", code, now).success
            } })
            assertEquals(1, loads.count { it.get() })
            val before = s.state.value
            val rev = before.credit.clientRevision("42")
            val quote = before.creditSales(true).single().quote
            val buys = pool.invokeAll((1..8).map { i -> Callable {
                s.purchaseClaim("p$i", "42", quote, rev, now, true).success
            } })
            assertEquals(1, buys.count { it.get() })
            assertEquals(4275L, s.state.value.credit.balance("42"))
            assertEquals(data.quotaBytes, s.state.value.accounts.getValue("42").dataBalanceBytes)
        } finally { pool.shutdownNow() }
    }

    @Test fun noDebitForStaleTermsDisabledAccountOrInvalidExtension() {
        val s = fixture()
        load(s)
        val rev = s.state.value.credit.clientRevision("42")
        val old = s.state.value.creditSales(true).single().quote
        assertTrue(s.upsertOffer(data.copy(durationDays = 2)).success)
        assertFalse(s.purchaseClaim("old", "42", old, rev, now, true).success)
        val updated = s.state.value.creditSales(true).single().quote
        assertTrue(s.upsertOffer(data.copy(price = "9.00")).success)
        assertFalse(s.purchaseClaim("old2", "42", updated, rev, now, true).success)
        assertTrue(s.upsertOffer(data.copy(id = "ext", kind = VoucherKind.DATA_EXTENSION)).success)
        assertFalse(buy(s, "DATA_EXTENSION").success)
        s.setAccountEnabled("42", false)
        assertFalse(buy(s).success)
        assertEquals(1250L, s.state.value.credit.balance("42"))
        assertEquals(0L, s.state.value.accounts.getValue("42").dataBalanceBytes)
    }

    @Test fun unlimitedExtensionAndMediaAreIndependent() {
        val s = fixture()
        load(s, "50")
        assertTrue(s.upsertOffer(data.copy(id = "ext", kind = VoucherKind.DATA_EXTENSION)).success)
        assertTrue(s.upsertOffer(data.copy(id = "unl", kind = VoucherKind.UNLIMITED)).success)
        assertTrue(s.upsertMediaOffer(MediaOffer("custom", "Pass", 43200, 0, "2.50")).success)
        assertTrue(buy(s).success)
        assertTrue(buy(s, "DATA_EXTENSION", "p2").success)
        assertTrue(buy(s, "UNLIMITED", "p3").success)
        assertTrue(s.state.value.creditSales(false).none { it.kind == "MEDIA" })
        val quote = s.state.value.creditSales(true).single { it.kind == "MEDIA" }.quote
        assertFalse(s.purchaseClaim("media-off", "42", quote, s.state.value.credit.clientRevision("42"), now, false).success)
        assertTrue(buy(s, "MEDIA", "p4").success)
        assertTrue(buy(s, "MEDIA", "p5", now + day).success)
        with(s.state.value.accounts.getValue("42")) {
            assertEquals(data.quotaBytes, dataBalanceBytes)
            assertEquals(now + 20 * day, dataValidUntilMillis)
            assertEquals(now + 10 * day, unlimitedUntilMillis)
            assertEquals(now + 60 * day, mediaUntilMillis)
        }
        assertEquals(2325L, s.state.value.credit.balance("42"))
    }

    @Test fun failedStorageDoesNotPublishCreditOrRights() {
        val prefs = MemoryPreferences()
        val s = fixture(prefs)
        val coupon = s.generateCreditVouchers("25", 1, now, eur.key()).state.credit.vouchers.keys.single()
        val before = s.state.value
        prefs.failWrites = true
        assertThrows(IllegalStateException::class.java) { s.redeemVoucherClaim("r", "42", coupon, now) }
        assertEquals(before, s.state.value)
        prefs.failWrites = false
        assertTrue(s.redeemVoucherClaim("r", "42", coupon, now).success)
        val loaded = s.state.value
        prefs.failWrites = true
        assertThrows(IllegalStateException::class.java) { buy(s) }
        assertEquals(loaded, s.state.value)
        assertEquals(loaded, CybercafeStore(prefs).state.value)
    }

    @Test fun schema5AndEncryptedBackupRetainCodesAndLedger() {
        val initial = CybercafeStore(MemoryPreferences())
        initial.createAccount("42", "1234", "Test", now)
        initial.setPortalCustomization("Portail", "欢迎", "<main>{{CONTENT}}</main>")
        val oldCode = initial.generateVouchers("eco-12", 1, now).single().code
        val raw = JSONObject(encodeCybercafeState(initial.state.value))
        raw.remove("credit")
        raw.put("schemaVersion", 5)
        raw.getJSONArray("vouchers").getJSONObject(0).remove("snapshotTariff")
        val migrated = BackupFormat.validateState(raw)
        assertFalse(migrated.credit.config.enabled)
        assertEquals("1000", migrated.offers.getValue("eco-12").tariff())
        assertEquals("<main>{{CONTENT}}</main>", migrated.portal.html)
        val s = CybercafeStore(MemoryPreferences())
        s.restorePortable(migrated)
        assertTrue(s.setCreditConfig(CreditConfig(enabled = true)).success)
        assertTrue(s.redeemVoucherForAccount("42", oldCode, now).success)
        assertTrue(s.generateCreditVouchers("2000", 2, now, "XPF:2").success)
        assertTrue(s.redeemVoucherForAccount("42", s.state.value.credit.vouchers.keys.first(), now).success)
        val sale = s.state.value.creditSales(true).single { it.id == "eco-12" }
        assertTrue(s.purchaseClaim("first", "42", sale.quote, s.state.value.credit.clientRevision("42"), now, true).success)
        val pass = "test-backup-123".toCharArray()
        val saved = JSONObject(encodeCybercafeState(s.state.value))
        val opened = BackupFormat.open(BackupFormat.seal(saved, pass).inputStream(), pass)
        val restored = BackupFormat.validateState(opened)
        assertEquals(s.state.value, restored)
        assertEquals(100000L, restored.credit.balance("42"))
        assertEquals(24_000_000_000L, restored.accounts.getValue("42").dataBalanceBytes)
        opened.getJSONObject("credit").getJSONArray("entries").getJSONObject(1).put("balance", "999000")
        assertThrows(IllegalArgumentException::class.java) { BackupFormat.validateState(opened) }
    }

    @Test fun remoteAdministrationAndPortalExchangeExactStrings() {
        val s = CybercafeStore(MemoryPreferences())
        s.createAccount("42", "1234", "Test", now)
        fun send(action: String, body: String) = processRemoteAdminCommand(
            LiveAdminCommand(action, "192.168.1.2", action, body, now), s, now, ContextWrapper(null))
        val config = eur.json().put("resetPrices", true).put("unit", "XPF:2")
        assertTrue(send("credit.configure", config.toString()).success)
        assertTrue(send("credit.generate", """{"amount":"12,50","count":1,"unit":"EUR:2"}""").success)
        assertTrue(send("media.offer.upsert", """{"id":"p","name":"Pass","durationMinutes":30,"price":"5,15","unit":"EUR:2"}""").success)
        val code = s.state.value.credit.vouchers.keys.single()
        assertTrue(send("account.coupon.redeem", """{"number":"42","code":"$code"}""").success)
        val root = JSONObject(s.state.value.toPortalConfigJson(mediaEnabled = true))
        assertEquals("1250", root.getJSONArray("accounts").getJSONObject(0).getString("creditUnits"))
        val catalog = root.getJSONObject("creditCatalog")
        assertFalse(catalog.toString().contains(code))
        val sale = catalog.getJSONArray("sales").getJSONObject(0)
        assertEquals("515", sale.getString("units"))
        val rev = s.state.value.credit.clientRevision("42")
        val claim = parseLiveTrafficSnapshot("""{"epoch":1,"portalRechargeClaims":[{
            "id":"id","code":"${sale.getString("quote")}","purchaseRevision":"$rev","accountNumber":"42"}]}""")
            .portalRechargeClaims.single()
        assertTrue(s.purchaseClaim(claim.id, claim.accountNumber, claim.code, claim.purchaseRevision, now, true).success)
        assertEquals(735L, s.state.value.credit.balance("42"))
    }
}
