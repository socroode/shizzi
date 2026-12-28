package dev.shizzi

import org.json.JSONArray
import org.json.JSONObject

data class LiveClientTraffic(
    val ip: String,
    val upBytes: Long,
    val downBytes: Long,
    val lastSeenUnixMillis: Long,
    val downloadBps: Long,
    val uploadBps: Long,
    val quotaBytes: Long,
    val blocked: Boolean,
)

data class AttributionDiagnostics(
    val pacingWaits: Long = 0L,
    val pacingMaxWaitMillis: Long = 0L,
    val pacingCancelled: Long = 0L,
    val lastFlowEndReason: String = "",
    val lastFlowEndProtocol: String = "",
    val lastFlowEndDirection: String = "",
    val lastFlowEndMillis: Long = 0L,
    val bpfDiscardedAbsentOwners: Int = 0,
    val callbackPresenceKnown: Boolean = false,
    val callbackStationCount: Int = 0,
    val callbackLeaseCount: Int = 0,
    val callbackMappingComplete: Boolean = false,
    val lastUnresolvedReason: String = "",
    val lastSessionEndReason: String = "",
    val lastSessionEndMessage: String = "",
    val lastSessionEndMillis: Long = 0L,
    val lastSessionEndAccount: String = "",
    val resolvedFlows: Long = 0L,
    val fallbackResolvedFlows: Long = 0L,
    val unresolvedFlows: Long = 0L,
    val unresolvedTcpFlows: Long = 0L,
    val unresolvedUdpFlows: Long = 0L,
    val refusedIpv6Flows: Long = 0L,
    val refusedUnauthorizedFlows: Long = 0L,
    val looseCandidateFlows: Long = 0L,
    val mappedClients: Int = 0,
    val wifiAssociatedClients: Int = 0,
    val wifiCountKnown: Boolean = false,
    val recentBpfFailures: Int = 0,
    val clientListKnown: Boolean = false,
    val slowestResolveMillis: Long = 0L,
    val dumpCount: Long = 0L,
    val lastDumpMillis: Long = 0L,
    val slowestDumpMillis: Long = 0L,
    val unattributedDnsBytes: Long = 0L,
    val lastError: String = "",
    val lastMiss: String = "",
    val androidTimezone: String = "",
    val androidTimezoneKnown: Boolean = false,
    val androidTimezoneSource: String = "",
    val timezoneError: String = "",
    val bpfObservedFailures: Int = 0,
    val bpfRejectedTimestamps: Int = 0,
    val bpfClockSkipped: Int = 0,
    val dumpFailures: Long = 0L,
    val lastDumpError: String = "",
    val lastDumpErrorMillis: Long = 0L,
    val lastUnresolvedFlow: String = "",
    val lastUnresolvedMillis: Long = 0L,
)

/** One logged-in device (session) as seen by the datapath. */
data class LivePortalAuthorization(
    val ip: String,
    val accountNumber: String,
    val startedAtMillis: Long,
    val sessionDataUsedBytes: Long,
    val mac: String = "",
    val upBytes: Long = 0L,
    val downBytes: Long = 0L,
    val authorized: Boolean = false,
    val presence: String = "unknown",
    val downloadBps: Long = 0L,
    val uploadBps: Long = 0L,
)

data class PortalClaimResult(
    val ip: String,
    val code: String,
    val success: Boolean,
    val message: String,
    val id: String = "",
    val sessionId: String = "",
)

data class LivePortalRechargeClaim(
    val ip: String,
    val accountNumber: String,
    val code: String,
    val claimedAtMillis: Long,
    val id: String = "",
    val sessionId: String = "",
    val purchaseRevision: String = "",
)

data class LiveAdminCommand(
    val id: String,
    val ip: String,
    val action: String,
    val paramsJson: String,
    val createdAtMillis: Long,
)

data class AdminCommandResult(
    val id: String,
    val success: Boolean,
    val message: String,
    val payloadJson: String = "",
)

data class LiveMediaDiagnostic(
    val atMillis: Long = 0L,
    val clientIp: String = "",
    val path: String = "",
    val accountAuthenticated: Boolean = false,
    val accountNumber: String = "",
    val proxyTarget: String = "",
    val backend: String = "",
    val backendConnected: Boolean = false,
    val bytesCopied: Long = 0L,
    val result: String = "",
    val error: String = "",
)

data class AssociatedWifiClient(val ip: String, val mac: String)

data class LiveTrafficSnapshot(
    val epoch: Long = 0L,
    val associatedClients: List<AssociatedWifiClient> = emptyList(),
    val accountUsage: List<LiveAccountUsage> = emptyList(),
    val clients: List<LiveClientTraffic> = emptyList(),
    val attribution: AttributionDiagnostics = AttributionDiagnostics(),
    val portalAuthorizations: List<LivePortalAuthorization> = emptyList(),
    val portalRechargeClaims: List<LivePortalRechargeClaim> = emptyList(),
    val adminCommands: List<LiveAdminCommand> = emptyList(),
    val mediaDiagnostics: List<LiveMediaDiagnostic> = emptyList(),
)

fun parseLiveTrafficSnapshot(raw: String?): LiveTrafficSnapshot {
    val root = runCatching { JSONObject(raw.orEmpty()) }.getOrNull()
        ?: return LiveTrafficSnapshot()

    val clients = root.optJSONArray("clients")?.let { array ->
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val ip = item.optString("ip")
                if (ip.isBlank()) continue
                add(
                    LiveClientTraffic(
                        ip = ip,
                        upBytes = item.optLong("upBytes"),
                        downBytes = item.optLong("downBytes"),
                        lastSeenUnixMillis = item.optLong("lastSeenUnixMillis"),
                        downloadBps = item.optLong("downloadBps"),
                        uploadBps = item.optLong("uploadBps"),
                        quotaBytes = item.optLong("quotaBytes"),
                        blocked = item.optBoolean("blocked"),
                    ),
                )
            }
        }
    }.orEmpty()

    val authorizations = root.optJSONArray("portalAuthorizations")?.let { array ->
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val ip = item.optString("ip")
                val account = item.optString("accountNumber")
                if (ip.isBlank() || account.isBlank()) continue
                add(
                    LivePortalAuthorization(
                        ip = ip,
                        accountNumber = account,
                        startedAtMillis = item.optLong("startedAtMillis"),
                        sessionDataUsedBytes = item.optLong("sessionDataUsedBytes"),
                        mac = item.optString("mac"),
                        upBytes = item.optLong("upBytes"),
                        downBytes = item.optLong("downBytes"),
                        authorized = item.optBoolean("authorized"),
                        presence = item.optString("presence", "unknown"),
                        downloadBps = item.optLong("downloadBps"),
                        uploadBps = item.optLong("uploadBps"),
                    ),
                )
            }
        }
    }.orEmpty()

    val claims = root.optJSONArray("portalRechargeClaims")?.let { array ->
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val account = item.optString("accountNumber")
                val code = item.optString("code")
                if (account.isBlank() || code.isBlank()) continue
                add(
                    LivePortalRechargeClaim(
                        ip = item.optString("ip"),
                        accountNumber = account,
                        code = code,
                        claimedAtMillis = item.optLong("claimedAtMillis"),
                        purchaseRevision = item.optString("purchaseRevision"),
                        id = item.optString("id"),
                        sessionId = item.optString("sessionId"),
                    ),
                )
            }
        }
    }.orEmpty()

    val adminCommands = root.optJSONArray("adminCommands")?.let { array ->
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("id")
                val action = item.optString("action")
                if (id.isBlank() || action.isBlank()) continue
                add(
                    LiveAdminCommand(
                        id = id,
                        ip = item.optString("ip"),
                        action = action,
                        paramsJson = item.optJSONObject("params")?.toString() ?: "{}",
                        createdAtMillis = item.optLong("createdAtMillis"),
                    ),
                )
            }
        }
    }.orEmpty()

    val mediaDiagnostics = root.optJSONArray("mediaDiagnostics")?.let { array ->
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                add(
                    LiveMediaDiagnostic(
                        atMillis = item.optLong("atMillis"),
                        clientIp = item.optString("clientIp"),
                        path = item.optString("path"),
                        accountAuthenticated = item.optBoolean("accountAuthenticated"),
                        accountNumber = item.optString("accountNumber"),
                        proxyTarget = item.optString("proxyTarget"),
                        backend = item.optString("backend"),
                        backendConnected = item.optBoolean("backendConnected"),
                        bytesCopied = item.optLong("bytesCopied"),
                        result = item.optString("result"),
                        error = item.optString("error"),
                    ),
                )
            }
        }
    }.orEmpty()

    val usage = root.optJSONArray("accountUsage")?.let { array ->
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val account = item.optString("accountNumber")
                if (account.isBlank()) continue
                add(
                    LiveAccountUsage(
                        accountNumber = account,
                        upBytes = item.optLong("upBytes"),
                        downBytes = item.optLong("downBytes"),
                        dataBytes = item.optLong("dataBytes"),
                    ),
                )
            }
        }
    }.orEmpty()

    val continuity = root.optJSONObject("continuity")
    val recentFlows = continuity?.optJSONArray("recent")
    val lastFlow = recentFlows?.let { history ->
        (history.length() - 1 downTo 0).asSequence()
            .mapNotNull { history.optJSONObject(it) }
            .firstOrNull { it.optString("reason") != "peer-direction-ended" }
    }
    val attribution = root.optJSONObject("attribution")
    val associated = root.optJSONArray("associatedClients")?.let { array ->
        (0 until array.length()).mapNotNull { index -> array.optJSONObject(index)?.let { AssociatedWifiClient(it.optString("ip"), it.optString("mac")) } }
    }.orEmpty()
    return LiveTrafficSnapshot(
        associatedClients = associated,
        epoch = root.optLong("epoch"),
        accountUsage = usage,
        clients = clients,
        attribution = AttributionDiagnostics(
            pacingWaits = continuity?.optLong("pacingWaits") ?: 0L,
            pacingMaxWaitMillis = continuity?.optLong("pacingMaxWaitMillis") ?: 0L,
            pacingCancelled = continuity?.optLong("pacingCancelled") ?: 0L,
            lastFlowEndReason = lastFlow?.optString("reason").orEmpty(),
            lastFlowEndProtocol = lastFlow?.optString("protocol").orEmpty(),
            lastFlowEndDirection = lastFlow?.optString("direction").orEmpty(),
            lastFlowEndMillis = lastFlow?.optLong("atMillis") ?: 0L,
            bpfDiscardedAbsentOwners = attribution?.optInt("bpfDiscardedAbsentOwners") ?: 0,
            callbackPresenceKnown = attribution?.optBoolean("callbackPresenceKnown") ?: false,
            callbackStationCount = attribution?.optInt("callbackStationCount") ?: 0,
            callbackLeaseCount = attribution?.optInt("callbackLeaseCount") ?: 0,
            callbackMappingComplete = attribution?.optBoolean("callbackMappingComplete") ?: false,
            lastUnresolvedReason = attribution?.optString("lastUnresolvedReason").orEmpty(),
            lastSessionEndReason = root.optJSONObject("lastSessionEnd")?.optString("reason").orEmpty(),
            lastSessionEndMessage = root.optJSONObject("lastSessionEnd")?.optString("message").orEmpty(),
            lastSessionEndMillis = root.optJSONObject("lastSessionEnd")?.optLong("atMillis") ?: 0L,
            lastSessionEndAccount = root.optJSONObject("lastSessionEnd")?.optString("accountNumber").orEmpty(),
            resolvedFlows = attribution?.optLong("resolvedFlows") ?: 0L,
            fallbackResolvedFlows = attribution?.optLong("fallbackResolvedFlows") ?: 0L,
            unresolvedFlows = attribution?.optLong("unresolvedFlows") ?: 0L,
            unresolvedTcpFlows = attribution?.optLong("unresolvedTcpFlows") ?: 0L,
            unresolvedUdpFlows = attribution?.optLong("unresolvedUdpFlows") ?: 0L,
            refusedIpv6Flows = root.optLong("refusedIpv6Flows"),
            refusedUnauthorizedFlows = root.optLong("refusedUnauthorizedFlows"),
            looseCandidateFlows = attribution?.optLong("looseCandidateFlows") ?: 0L,
            mappedClients = attribution?.optInt("mappedClients") ?: 0,
            wifiAssociatedClients = attribution?.optInt("wifiAssociatedClients") ?: 0,
            wifiCountKnown = attribution?.optBoolean("wifiCountKnown") ?: false,
            recentBpfFailures = attribution?.optInt("recentBpfFailures") ?: 0,
            clientListKnown = attribution?.optBoolean("clientListKnown") ?: false,
            slowestResolveMillis = attribution?.optLong("slowestResolveMillis") ?: 0L,
            dumpCount = attribution?.optLong("dumpCount") ?: 0L,
            lastDumpMillis = attribution?.optLong("lastDumpMillis") ?: 0L,
            slowestDumpMillis = attribution?.optLong("slowestDumpMillis") ?: 0L,
            unattributedDnsBytes = root.optLong("unattributedDnsBytes"),
            lastError = attribution?.optString("lastError").orEmpty(),
            lastMiss = attribution?.optString("lastMiss").orEmpty(),
            androidTimezone = attribution?.optString("androidTimezone").orEmpty(),
            androidTimezoneKnown = attribution?.optBoolean("androidTimezoneKnown") ?: false,
            androidTimezoneSource = attribution?.optString("androidTimezoneSource").orEmpty(),
            timezoneError = attribution?.optString("timezoneError").orEmpty(),
            bpfObservedFailures = attribution?.optInt("bpfObservedFailures") ?: 0,
            bpfRejectedTimestamps = attribution?.optInt("bpfRejectedTimestamps") ?: 0,
            bpfClockSkipped = attribution?.optInt("bpfClockSkipped") ?: 0,
            dumpFailures = attribution?.optLong("dumpFailures") ?: 0L,
            lastDumpError = attribution?.optString("lastDumpError").orEmpty(),
            lastDumpErrorMillis = attribution?.optLong("lastDumpErrorMillis") ?: 0L,
            lastUnresolvedFlow = attribution?.optString("lastUnresolvedFlow").orEmpty(),
            lastUnresolvedMillis = attribution?.optLong("lastUnresolvedMillis") ?: 0L,
        ),
        portalAuthorizations = authorizations,
        portalRechargeClaims = claims,
        adminCommands = adminCommands,
        mediaDiagnostics = mediaDiagnostics,
    )
}

fun CybercafeState.toPortalConfigJson(
    epoch: Long = 0L,
    markers: Map<String, AccountMarker> = emptyMap(),
    claimResults: List<PortalClaimResult> = emptyList(),
    adminResults: List<AdminCommandResult> = emptyList(),
    clientApp: ClientAppDistributionInfo? = null,
    mediaEnabled: Boolean = false,
    mediaFolders: List<MediaFolderConfig> = emptyList(),
    mediaSummary: MediaIndexSummary? = null,
    routerBattery: RouterBatteryState = RouterBatteryState(),
    upstreamAvailable: Boolean = true,
    tlsIdentity: JSONObject? = null,
    freeMedia: Boolean = false,
): String =
    JSONObject().apply {
        put("cameras", JSONArray().apply { cameras.values.forEach { camera ->
            put(JSONObject().put("accountNumber", camera.accountNumber).put("mac", camera.mac).put("enrollmentId", camera.enrollmentId))
        } })
        put("upstreamAvailable", upstreamAvailable)
        put("freeMedia", mediaEnabled && freeMedia)
        put("requireSecureAdmin", true)
        if (tlsIdentity != null) put("tls", tlsIdentity)
        put("clientApp", JSONObject().apply {
            put("available", clientApp?.available == true)
            put("version", clientApp?.version.orEmpty())
            put("fileName", clientApp?.fileName.orEmpty())
            put("sizeBytes", clientApp?.sizeBytes ?: 0L)
            put("sha256", clientApp?.sha256.orEmpty())
        })
        put("admin", JSONObject().apply {
            put("enabled", remoteAdmin.enabled)
            put("username", remoteAdmin.username)
            put("passwordSalt", remoteAdmin.passwordSalt)
            put("passwordHash", remoteAdmin.passwordHash)
            put("passwordKdfIterations", remoteAdmin.passwordKdfIterations)
            put("downloadBps", remoteAdmin.downloadBps.coerceAtLeast(1_000_000L))
            put("uploadBps", remoteAdmin.uploadBps.coerceAtLeast(1_000_000L))
        })
        // Only active, priced offers leave the store for the customer view. The
        // voucher inventory, administrative history and PINs are never rendered there.
        put("creditCatalog", credit.config.json().put("sales",
            JSONArray(creditSales(mediaEnabled).map { it.json() })))
        put("adminState", JSONObject().apply {
            put("credit", credit.config.json().apply {
                put("vouchers", JSONArray(credit.vouchers.values.toList().asReversed().map { v ->
                    JSONObject().put("code", v.code).put("label", v.label())
                        .put("enabled", v.enabled).put("redeemedByAccount", v.redeemedByAccount)
                        .put("createdAtMillis", v.createdAtMillis)
                }))
                put("entries", JSONArray(credit.entries.asReversed().map { e ->
                    JSONObject().put("number", e.number).put("label", e.label()).put("atMillis", e.atMillis)
                }))
            })
            put("schemaVersion", schemaVersion)
            put("dataExtensionCoupons", true)
            put("routerName", portal.title)
            put("tlsFingerprint", tlsIdentity?.optString("fingerprint").orEmpty())
            put("remoteAdmin", JSONObject().apply {
                put("username", remoteAdmin.username)
                put("downloadBps", remoteAdmin.downloadBps.coerceAtLeast(1_000_000L))
                put("uploadBps", remoteAdmin.uploadBps.coerceAtLeast(1_000_000L))
            })
            put("portal", JSONObject().apply {
                put("title", this@toPortalConfigJson.portal.title)
                put("message", this@toPortalConfigJson.portal.message)
                put("html", this@toPortalConfigJson.portal.html)
            })
            put("battery", JSONObject().apply {
                put("available", routerBattery.available)
                put("percent", routerBattery.percent)
                put("charging", routerBattery.charging)
            })
            put("accounts", JSONArray().apply {
                accounts.values.sortedBy(PrepaidAccount::number).forEach { account ->
                    put(JSONObject().apply {
                        put("number", account.number)
                        put("creditBalance", credit.config.format(credit.balance(account.number)))
                        put("cameraMac", cameras[account.number]?.mac.orEmpty())
                        put("name", account.name)
                        put("enabled", account.enabled)
                        put("dataBalanceBytes", account.dataBalanceBytes)
                        put("dataValidUntilMillis", account.dataValidUntilMillis)
                        put("dataDownloadBps", account.dataDownloadBps)
                        put("dataUploadBps", account.dataUploadBps)
                        put("unlimitedUntilMillis", account.unlimitedUntilMillis)
                        put("unlimitedDownloadBps", account.unlimitedDownloadBps)
                        put("unlimitedUploadBps", account.unlimitedUploadBps)
                        put("unlimitedPlanName", account.unlimitedPlanName)
                        put("mediaUntilMillis", account.mediaUntilMillis)
                        put("totalUpBytes", account.totalUpBytes)
                        put("totalDownBytes", account.totalDownBytes)
                    })
                }
            })
            put("offers", JSONArray().apply {
                offers.values.sortedBy(Offer::name).forEach { offer ->
                    put(JSONObject().apply {
                        put("id", offer.id)
                        put("name", offer.name)
                        put("kind", offer.kind.name)
                        put("downloadBps", offer.downloadBps)
                        put("uploadBps", offer.uploadBps)
                        put("quotaBytes", offer.quotaBytes)
                        put("durationDays", offer.durationDays)
                        put("priceXpf", offer.priceXpf)
                        put("price", credit.config.normalized(offer.tariff()) ?: offer.tariff())
                    })
                }
            })
            put("vouchers", JSONArray().apply {
                vouchers.values.sortedByDescending(Voucher::createdAtMillis).forEach { voucher ->
                    put(JSONObject().apply {
                        put("code", voucher.code)
                        put("offerId", voucher.offerId)
                        put("createdAtMillis", voucher.createdAtMillis)
                        put("enabled", voucher.enabled)
                        put("redeemedByAccount", voucher.redeemedByAccount)
                        put("redeemedAtMillis", voucher.redeemedAtMillis)
                        put("snapshotVersion", voucher.snapshotVersion)
                        put("snapshotName", voucher.snapshotName)
                        put("snapshotKind", voucher.snapshotKind.name)
                        put("snapshotDownloadBps", voucher.snapshotDownloadBps)
                        put("snapshotUploadBps", voucher.snapshotUploadBps)
                        put("snapshotQuotaBytes", voucher.snapshotQuotaBytes)
                        put("snapshotDurationDays", voucher.snapshotDurationDays)
                        put("snapshotPriceXpf", voucher.snapshotPriceXpf)
                        put("snapshotTariff", voucher.snapshotTariff)
                    })
                }
            })
            put("mediaOffers", JSONArray().apply {
                mediaOffers.values.sortedBy(MediaOffer::name).forEach { offer ->
                    put(JSONObject().apply {
                        put("id", offer.id)
                        put("name", offer.name)
                        put("durationMinutes", offer.durationMinutes)
                        put("priceXpf", offer.priceXpf)
                        put("price", credit.config.normalized(offer.tariff()) ?: offer.tariff())
                    })
                }
            })
            put("mediaVouchers", JSONArray().apply {
                mediaVouchers.values.sortedByDescending(MediaVoucher::createdAtMillis).forEach { voucher ->
                    put(JSONObject().apply {
                        put("code", voucher.code)
                        put("offerId", voucher.offerId)
                        put("createdAtMillis", voucher.createdAtMillis)
                        put("enabled", voucher.enabled)
                        put("redeemedByAccount", voucher.redeemedByAccount)
                        put("redeemedAtMillis", voucher.redeemedAtMillis)
                        put("snapshotVersion", voucher.snapshotVersion)
                        put("snapshotName", voucher.snapshotName)
                        put("snapshotDurationMinutes", voucher.snapshotDurationMinutes)
                        put("snapshotPriceXpf", voucher.snapshotPriceXpf)
                        put("snapshotTariff", voucher.snapshotTariff)
                    })
                }
            })
            put("media", JSONObject().apply {
                put("enabled", mediaEnabled)
                put("unlimitedFolders", true)
                // Older Admin APKs require a positive integer to show the Add button.
                // Storage itself has no configured folder-count limit.
                put("maxFolders", Int.MAX_VALUE)
                put("summary", JSONObject().apply {
                    put("films", mediaSummary?.films ?: 0)
                    put("series", mediaSummary?.series ?: 0)
                    put("music", mediaSummary?.music ?: 0)
                    put("total", mediaSummary?.total ?: 0)
                    put("updatedAt", mediaSummary?.updatedAt ?: 0L)
                })
                put("folders", JSONArray().apply {
                    mediaFolders.forEach { folder ->
                        put(JSONObject().apply {
                            put("id", folder.id)
                            put("name", folder.name)
                            put("kind", folder.kind.key)
                            put("treeUri", folder.treeUri ?: JSONObject.NULL)
                            put("enabled", folder.enabled)
                            put("writable", folder.writable)
                            put("allowedAccounts", JSONArray(folder.allowedAccounts.toList()))
                        })
                    }
                })
            })
        })
        put("title", portal.title)
        put("message", portal.message)
        put("html", portal.html)
        put(
            "accounts",
            JSONArray().apply {
                accounts.values.sortedBy(PrepaidAccount::number).forEach { account ->
                    val marker = markers[account.number]
                    put(
                        JSONObject().apply {
                            put("number", account.number)
                            put("name", account.name)
                            put("pinSalt", account.pinSalt)
                            put("pinHash", account.pinHash)
                            put("pinKdfIterations", account.pinKdfIterations)
                            put("enabled", account.enabled)
                            put("dataBalanceBytes", account.dataBalanceBytes)
                            put("dataValidUntilMillis", account.dataValidUntilMillis)
                            put("dataDownloadBps", account.dataDownloadBps)
                            put("dataUploadBps", account.dataUploadBps)
                            put("unlimitedUntilMillis", account.unlimitedUntilMillis)
                            put("unlimitedDownloadBps", account.unlimitedDownloadBps)
                            put("unlimitedUploadBps", account.unlimitedUploadBps)
                            put("unlimitedPlanName", account.unlimitedPlanName)
                            put("mediaUntilMillis", account.mediaUntilMillis)
                            put("totalUpBytes", account.totalUpBytes)
                            put("totalDownBytes", account.totalDownBytes)
                            if (credit.config.enabled) {
                                put("creditUnits", credit.balance(account.number).toString())
                                put("creditRevision", credit.clientRevision(account.number))
                            }
                            put("markerEpoch", epoch)
                            put("consumedMarkerBytes", marker?.consumedMarkerBytes ?: 0L)
                            put("usageMarkerBytes", marker?.usageMarkerBytes ?: 0L)
                        },
                    )
                }
            },
        )
        put(
            "claimResults",
            JSONArray().apply {
                claimResults.forEach { result ->
                    put(
                        JSONObject().apply {
                            put("id", result.id)
                            put("sessionId", result.sessionId)
                            put("ip", result.ip)
                            put("code", result.code)
                            put("success", result.success)
                            put("message", result.message)
                        },
                    )
                }
            },
        )
        put(
            "adminResults",
            JSONArray().apply {
                adminResults.forEach { result ->
                    put(JSONObject().apply {
                        put("id", result.id)
                        put("success", result.success)
                        put("message", result.message)
                        if (result.payloadJson.isNotBlank()) {
                            put("payload", runCatching { JSONObject(result.payloadJson) }.getOrElse {
                                runCatching { JSONArray(result.payloadJson) }.getOrElse { result.payloadJson }
                            })
                        }
                    })
                }
            },
        )
    }.toString()

/**
 * Pushes the durable Android account snapshot into the shell/gVisor datapath.
 * Once at least one account exists, the captive portal is enabled and physical
 * client attribution becomes fail-closed before account/rate/quota decisions.
 *
 * Every device's rights are derived inside the datapath from its own portal
 * session and that session's account: nothing here is keyed by IP, so no
 * account is ever tied to an address and no device inherits another's access.
 *
 * Must be called from the same loop that applies usage deltas (see
 * [UsageLedger]) so balance and markers describe the same instant.
 */
suspend fun TetherClient.applyCybercafePolicies(
    state: CybercafeState,
    epoch: Long,
    markers: Map<String, AccountMarker>,
    claimResults: List<PortalClaimResult>,
    adminResults: List<AdminCommandResult> = emptyList(),
    clientApp: ClientAppDistributionInfo? = null,
    mediaEnabled: Boolean = false,
    mediaFolders: List<MediaFolderConfig> = emptyList(),
    mediaSummary: MediaIndexSummary? = null,
    routerBattery: RouterBatteryState = RouterBatteryState(),
    upstreamAvailable: Boolean = true,
    tlsIdentity: JSONObject? = null,
    freeMedia: Boolean = false,
) {
    val portalRequired = true

    // One shared Internet budget per router, across every account and flow.
    // Account-specific offer limits are applied in addition to this ceiling.
    setGlobalTrafficPolicy(40_000_000L, 4_000_000L, 0L)
    setDefaultClientTrafficPolicy(0L, 0L, 0L, false)
    // Fail closed on identity before the portal switches on, never after.
    if (portalRequired) setRequireClientAttribution(true)
    setPortalConfig(
        portalRequired,
        state.toPortalConfigJson(
            epoch,
            markers,
            claimResults,
            adminResults,
            clientApp,
            mediaEnabled,
            mediaFolders,
            mediaSummary,
            routerBattery,
            upstreamAvailable,
            tlsIdentity,
            freeMedia,
        ),
    )
    if (!portalRequired) setRequireClientAttribution(false)
}
