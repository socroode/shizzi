package dev.shizzi

import org.json.JSONArray
import org.json.JSONObject

internal fun CreditBook.json(): JSONObject = config.json().apply {
    put("vouchers", JSONArray().apply {
        for (v in vouchers.values) put(JSONObject()
            .put("code", v.code).put("units", v.units.toString()).put("currency", v.currency)
            .put("decimals", v.decimals).put("createdAtMillis", v.createdAtMillis)
            .put("enabled", v.enabled).put("redeemedByAccount", v.redeemedByAccount)
            .put("redeemedAtMillis", v.redeemedAtMillis))
    })
    put("entries", JSONArray().apply {
        for (e in entries) put(JSONObject()
            .put("id", e.id).put("number", e.number).put("delta", e.delta.toString())
            .put("balance", e.balance.toString()).put("currency", e.currency)
            .put("decimals", e.decimals).put("atMillis", e.atMillis)
            .put("description", e.description).put("quote", e.quote).put("previous", e.previous))
    })
}

// Validate the entire chain before accepting a restore. A cleared balance can belong
// to a deleted account or to an earlier denomination. A nonzero balance cannot.
internal fun readCredit(raw: JSONObject): CreditBook {
    val config = CreditConfig(raw.getBoolean("enabled"), raw.getString("code"),
        raw.getString("symbol"), raw.getInt("decimals"))
    require(config.valid())
    val codes = linkedMapOf<String, CreditVoucher>()
    val vouchers = raw.getJSONArray("vouchers")
    for (i in 0 until vouchers.length()) {
        val v = vouchers.getJSONObject(i)
        val item = CreditVoucher(v.getString("code"), v.getString("units").toLong(),
            v.getString("currency"), v.getInt("decimals"), v.getLong("createdAtMillis"),
            v.getBoolean("enabled"), v.getString("redeemedByAccount"), v.getLong("redeemedAtMillis"))
        require(item.units > 0 && item.code.length == 10 && item.code.all { it in VOUCHER_ALPHABET })
        require(CreditConfig(code = item.currency, decimals = item.decimals).valid())
        require(codes.put(item.code, item) == null)
        if (item.redeemedByAccount.isEmpty()) {
            require(item.redeemedAtMillis == 0L && (!item.enabled || item.matches(config)))
        }
    }
    val history = mutableListOf<CreditEntry>()
    val ids = mutableSetOf<String>()
    val last = mutableMapOf<String, CreditEntry>()
    val entries = raw.getJSONArray("entries")
    for (i in 0 until entries.length()) {
        val v = entries.getJSONObject(i)
        val item = CreditEntry(v.getString("id"), v.getString("number"), v.getString("delta").toLong(),
            v.getString("balance").toLong(), v.getString("currency"), v.getInt("decimals"),
            v.getLong("atMillis"), v.getString("description"), v.getString("quote"), v.getString("previous"))
        val prior = last[item.number]
        require(item.number.isNotBlank() && item.number.all(Char::isDigit))
        require(ids.add(item.id) && item.previous == (prior?.id ?: "0"))
        require(item.balance >= 0 && item.delta != 0L)
        require(Math.addExact(prior?.balance ?: 0L, item.delta) == item.balance)
        if (prior != null && prior.balance > 0L)
            require(prior.currency == item.currency && prior.decimals == item.decimals)
        if (item.delta > 0) {
            require(item.id.startsWith("C-") && item.quote.isEmpty())
            val code = codes.getValue(item.id.drop(2))
            require(code.units == item.delta && code.redeemedByAccount == item.number &&
                code.redeemedAtMillis == item.atMillis && code.currency == item.currency &&
                code.decimals == item.decimals && code.enabled)
        } else {
            require(item.id.startsWith("P-") && item.quote.matches(Regex("[0-9a-f]{64}")))
        }
        last[item.number] = item
        history.add(item)
    }
    require(codes.values.all { it.redeemedByAccount.isEmpty() || "C-" + it.code in ids })
    require(last.values.all { it.balance == 0L || (it.currency == config.code && it.decimals == config.decimals) })
    return CreditBook(config, codes, history)
}

internal fun CybercafeState.validateCredit() {
    require(credit.vouchers.keys.none { it in vouchers || it in mediaVouchers })
    require(credit.entries.all { it.number in accounts || credit.balance(it.number) == 0L })
    val config = credit.config
    for (value in offers.values.map { it.tariff() } + mediaOffers.values.map { it.tariff() }) {
        require(config.units(value) != null) { "Tarif invalide." }
    }
}
