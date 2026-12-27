package dev.shizzi

import java.math.BigDecimal
import java.security.MessageDigest
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/** One denomination for the whole installation. No floating point conversion. */
data class CreditConfig(
    val enabled: Boolean = false,
    val code: String = "XPF",
    val symbol: String = "F",
    val decimals: Int = 2,
) {
    companion object {
        val presets = linkedMapOf("XPF" to "F", "XOF" to "F CFA", "EUR" to "€", "USD" to "US$", "CNY" to "¥")
        fun canonical(raw: String): String = when (val key = raw.trim().uppercase(Locale.ROOT)) {
            "FXPF" -> "XPF"
            "FXOF" -> "XOF"
            else -> key
        }
    }

    fun valid() = code.matches(Regex("[A-Z][A-Z0-9]{2,7}")) && canonical(code) == code &&
        decimals in 0..6 && symbol.trim() == symbol &&
        symbol.matches(Regex("""[\p{L}\p{Sc}0-9 ._-]{1,12}""")) && symbol.isNotBlank()

    fun units(raw: String): Long? {
        val text = raw.trim().replace(',', '.')
        if (!text.matches(Regex("""[0-9]{1,19}(\.[0-9]{1,6})?"""))) return null
        return runCatching { BigDecimal(text).movePointRight(decimals).longValueExact() }.getOrNull()
    }

    fun normalized(raw: String): String? = units(raw)?.let { decimal(it) }
    fun legacyXpf(raw: String): Int = if (code != "XPF") 0 else
        runCatching { BigDecimal(raw.replace(',', '.')).intValueExact() }.getOrDefault(0)
    fun snapshot(raw: String): String = normalized(raw)?.let { it.replace('.', ',') + " " + code }.orEmpty()
    fun decimal(units: Long): String = BigDecimal.valueOf(units, decimals).toPlainString()
    fun format(units: Long): String = decimal(units).replace('.', ',') + " " + symbol
    fun key() = "$code:$decimals"
    fun sameUnit(other: CreditConfig) = code == other.code && decimals == other.decimals
    fun json(): JSONObject = JSONObject().put("enabled", enabled).put("code", code)
        .put("symbol", symbol).put("decimals", decimals)
}

// A blank price field in a legacy record means its original integer XPF price.
fun Offer.tariff() = price.ifEmpty { priceXpf.toString() }
fun MediaOffer.tariff() = price.ifEmpty { priceXpf.toString() }

data class CreditVoucher(
    val code: String,
    val units: Long,
    val currency: String,
    val decimals: Int,
    val createdAtMillis: Long,
    val enabled: Boolean = true,
    val redeemedByAccount: String = "",
    val redeemedAtMillis: Long = 0L,
) {
    fun matches(config: CreditConfig) = currency == config.code && decimals == config.decimals
    fun label() = BigDecimal.valueOf(units, decimals).toPlainString().replace('.', ',') + " " + currency
}

/** Positive entries come from a unique voucher. Negative entries include the exact accepted offer. */
data class CreditEntry(
    val id: String,
    val number: String,
    val delta: Long,
    val balance: Long,
    val currency: String,
    val decimals: Int,
    val atMillis: Long,
    val description: String,
    val quote: String = "",
    val previous: String = "",
) {
    private fun display(amount: Long) = BigDecimal.valueOf(amount, decimals).toPlainString()
        .replace('.', ',') + " " + currency
    fun label() = description + " · " + (if (delta > 0) "+" else "") + display(delta) + " · solde " + display(balance)
}

data class CreditBook(
    val config: CreditConfig = CreditConfig(),
    val vouchers: Map<String, CreditVoucher> = emptyMap(),
    val entries: List<CreditEntry> = emptyList(),
) {
    // The ledger is the single source of truth. Rebuild the index once after a mutation.
    private val last by lazy { entries.associateBy { it.number } }
    fun balance(number: String) = last[number]?.balance ?: 0L
    fun revision(number: String) = last[number]?.id ?: "0"
    fun clientRevision(number: String): String = token(revision(number))
    fun token(id: String): String = if (id == "0") id else MessageDigest.getInstance("SHA-256")
        .digest(id.toByteArray()).joinToString("") { "%02x".format(Locale.ROOT, it) }
    fun hasOutstanding() = last.values.any { it.balance != 0L } ||
        vouchers.values.any { it.redeemedByAccount.isEmpty() && it.enabled }
}

internal data class CreditSale(
    val kind: String, val id: String, val name: String, val units: Long, val quote: String,
    val data: Long, val days: Int, val down: Long, val up: Long, val minutes: Long,
) {
    fun json() = JSONObject().put("kind", kind).put("name", name).put("units", units.toString())
        .put("quote", quote).put("data", data).put("days", days).put("down", down)
        .put("up", up).put("minutes", minutes)
}

internal fun CybercafeState.creditSales(mediaEnabled: Boolean): List<CreditSale> {
    val config = credit.config
    if (!config.enabled) return emptyList()
    val sales = mutableListOf<CreditSale>()
    fun add(kind: String, id: String, name: String, tariff: String, data: Long = 0, days: Int = 0,
            down: Long = 0, up: Long = 0, minutes: Long = 0) {
        val units = config.units(tariff)?.takeIf { it > 0L } ?: return
        // Recomputed at checkout, so even an edit that keeps the price requires new consent.
        val terms = JSONArray(listOf(config.code, config.decimals, config.symbol, kind, id,
            name, units, data, days, down, up, minutes)).toString()
        val quote = MessageDigest.getInstance("SHA-256").digest(terms.toByteArray())
            .joinToString("") { "%02x".format(Locale.ROOT, it) }
        sales.add(CreditSale(kind, id, name, units, quote, data, days, down, up, minutes))
    }
    for (o in offers.values.sortedBy { it.name }) {
        if (o.durationDays <= 0 || (o.kind == VoucherKind.DATA && o.quotaBytes <= 0L)) continue
        add(o.kind.name, o.id, o.name, o.tariff(), o.quotaBytes, o.durationDays, o.downloadBps, o.uploadBps)
    }
    if (mediaEnabled) for (m in mediaOffers.values.sortedBy { it.name }) {
        if (m.durationMinutes in 1L..5_256_000L) add("MEDIA", m.id, m.name, m.tariff(), minutes = m.durationMinutes)
    }
    return sales
}

internal fun CybercafeState.reject(message: String) = RuleOutcome(this, false, message)

internal fun CybercafeState.redeemCredit(number: String, code: String, now: Long): RuleOutcome {
    val voucher = credit.vouchers[code] ?: return reject("Voucher invalide.")
    val config = credit.config
    if (accounts[number]?.enabled != true) return reject("Compte absent ou suspendu.")
    if (!config.enabled) return reject("Crédit prépayé désactivé.")
    if (voucher.redeemedByAccount.isNotEmpty()) return reject("Voucher déjà utilisé.")
    if (!voucher.enabled || !voucher.matches(config)) return reject("Coupon de crédit indisponible.")
    val balance = try {
        Math.addExact(credit.balance(number), voucher.units)
    } catch (_: ArithmeticException) {
        return reject("Plafond du solde dépassé.")
    }
    val entry = CreditEntry("C-$code", number, voucher.units, balance, config.code, config.decimals,
        now, "Recharge", previous = credit.revision(number))
    val updated = credit.copy(
        vouchers = credit.vouchers + (code to voucher.copy(redeemedByAccount = number, redeemedAtMillis = now)),
        entries = credit.entries + entry,
    )
    return RuleOutcome(copy(credit = updated), true, "Crédit ajouté · " + config.format(voucher.units))
}

internal fun CybercafeState.buyWithCredit(
    request: String, number: String, quote: String, revision: String, now: Long, mediaEnabled: Boolean,
): RuleOutcome {
    if (request.isBlank() || revision.isBlank() || quote.isBlank()) return reject("Demande incomplète.")
    val entryId = "P-$request"
    val prior = credit.entries.lastOrNull { it.id == entryId }
    if (prior != null) {
        if (prior.number != number || prior.quote != quote || credit.token(prior.previous) != revision)
            return reject("Demande d’achat incohérente.")
        return RuleOutcome(this, true, prior.label())
    }
    val account = accounts[number] ?: return reject("Compte introuvable.")
    if (!account.enabled) return reject("Compte suspendu.")
    if (revision != credit.clientRevision(number)) return reject("Solde modifié. Actualisez avant de confirmer.")
    val sale = creditSales(mediaEnabled).singleOrNull { it.quote == quote }
        ?: return reject("Offre modifiée ou indisponible. Actualisez le catalogue.")
    val balance = credit.balance(number)
    if (balance < sale.units) return reject("Crédit insuffisant.")
    val result = if (sale.kind == "MEDIA") {
        CybercafeRules.activateMedia(this, account, mediaOffers.getValue(sale.id), now)
    } else {
        CybercafeRules.activateInternet(this, account, offers.getValue(sale.id), now)
    }
    if (!result.success) return result
    val config = credit.config
    val entry = CreditEntry(entryId, number, -sale.units, balance - sale.units, config.code,
        config.decimals, now, "Achat · " + sale.name, quote, credit.revision(number))
    return RuleOutcome(result.state.copy(credit = credit.copy(entries = credit.entries + entry)), true, entry.label())
}
