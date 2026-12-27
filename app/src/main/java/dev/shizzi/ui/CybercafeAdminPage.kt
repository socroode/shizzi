package dev.shizzi.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.shizzi.encodeCybercafeState
import dev.shizzi.history.RechargeHistory
import org.json.JSONObject
import dev.shizzi.flowEndReasonLabel
import dev.shizzi.App
import dev.shizzi.CybercafeState
import dev.shizzi.Offer
import dev.shizzi.MediaOffer
import dev.shizzi.MediaVoucher
import dev.shizzi.PrepaidAccount
import dev.shizzi.SessionService
import dev.shizzi.Voucher
import dev.shizzi.VoucherKind
import dev.shizzi.ui.theme.ScreenPadding
import dev.shizzi.ui.theme.ShizziTheme
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import dev.shizzi.CreditConfig
import dev.shizzi.tariff
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class AdminTab {
    ACCOUNTS,
    VOUCHERS,
    CREDIT,
    DEVICES,
    PORTAL,
    REMOTE_ADMIN,
}

@Composable
fun CybercafeAdminPage(onBack: () -> Unit) {
    val store = App.instance.cybercafeStore
    val state by store.state.collectAsState()
    var tab by remember { mutableStateOf(AdminTab.ACCOUNTS) }
    var message by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding(),
    ) {
        ScreenHeader(title = "Shizzi Hotspot", onBack = onBack)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = ScreenPadding),
            horizontalArrangement = Arrangement.spacedBy(ShizziTheme.spacing.xs),
        ) {
            TextButton(onClick = { tab = AdminTab.ACCOUNTS }) { Text("Accounts") }
            TextButton(onClick = { tab = AdminTab.VOUCHERS }) { Text("Vouchers") }
            TextButton(onClick = { tab = AdminTab.CREDIT }) { Text("Crédit") }
            TextButton(onClick = { tab = AdminTab.DEVICES }) { Text("Devices") }
            TextButton(onClick = { tab = AdminTab.PORTAL }) { Text("Portal") }
            TextButton(onClick = { tab = AdminTab.REMOTE_ADMIN }) { Text("Admin") }
        }

        if (message.isNotBlank()) {
            Text(
                text = message,
                style = ShizziTheme.typography.body,
                color = ShizziTheme.colors.onSurfaceMuted,
                modifier = Modifier.padding(horizontal = ScreenPadding),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ScreenPadding),
        ) {
            when (tab) {
                AdminTab.ACCOUNTS -> AccountEditor(
                    state = state,
                    onMessage = { message = it },
                )
                AdminTab.VOUCHERS -> VoucherEditor(
                    state = state,
                    onMessage = { message = it },
                )
                AdminTab.CREDIT -> CreditEditor(state) { message = it }
                AdminTab.DEVICES -> ConnectedDevices(
                    state = state,
                    onMessage = { message = it },
                )
                AdminTab.PORTAL -> PortalEditor(
                    state = state,
                    onMessage = { message = it },
                )
                AdminTab.REMOTE_ADMIN -> RemoteAdminEditor(
                    state = state,
                    onMessage = { message = it },
                )
            }
            Spacer(Modifier.height(ShizziTheme.spacing.xxxl))
        }
    }
}


@Composable
private fun RemoteAdminEditor(
    state: CybercafeState,
    onMessage: (String) -> Unit,
) {
    val store = App.instance.cybercafeStore
    val current = state.remoteAdmin
    var enabled by remember(current.enabled) { mutableStateOf(current.enabled) }
    var username by remember(current.username) { mutableStateOf(current.username) }
    var password by remember { mutableStateOf("") }

    BackupControls(onMessage)
    Text("Admin Web · https://192.0.2.1/admin")
    Text("Vérifiez l’empreinte SHA-256 du certificat avant de saisir vos identifiants.")
    SectionTitle("Shizzi Admin à distance")
    val fingerprint = remember { runCatching { App.instance.portalTlsStore.fingerprint().chunked(8).joinToString(" ") }.getOrDefault("Identité indisponible") }
    Text("Code de sécurité du routeur : $fingerprint", color = ShizziTheme.colors.onSurfaceMuted)
    Text(
        "Permet d'administrer ce routeur depuis n'importe quel téléphone connecté au Wi-Fi. " +
            "Le démarrage et l'arrêt de Shizzi restent uniquement disponibles sur le téléphone routeur.",
        color = ShizziTheme.colors.onSurfaceMuted,
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text("Activer l'accès Admin", modifier = Modifier.weight(1f))
        Switch(checked = enabled, onCheckedChange = { enabled = it })
    }
    OutlinedTextField(
        value = username,
        onValueChange = { username = it.take(64) },
        label = { Text("Identifiant admin") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = password,
        onValueChange = { password = it },
        label = {
            Text(
                if (current.passwordHash.isBlank()) {
                    "Mot de passe admin (8 caractères minimum)"
                } else {
                    "Nouveau mot de passe (laisser vide pour conserver)"
                },
            )
        },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Text(
        "Le compte Admin est portable : il n'est lié ni à une IP, ni à une MAC, ni à un téléphone. " +
            "Une session Admin obtient un accès Internet dédié à 1 Mbps ↓ / 1 Mbps ↑.",
        color = ShizziTheme.colors.onSurfaceMuted,
        modifier = Modifier.padding(vertical = ShizziTheme.spacing.sm),
    )
    Button(
        onClick = {
            val result = store.setRemoteAdmin(enabled, username, password)
            onMessage(result.message)
            if (result.success) password = ""
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text("Enregistrer l'accès Admin")
    }
}

@Composable
private fun PortalEditor(
    state: CybercafeState,
    onMessage: (String) -> Unit,
) {
    val store = App.instance.cybercafeStore
    val portal = state.portal
    var title by remember(portal.title) { mutableStateOf(portal.title) }
    var portalMessage by remember(portal.message) { mutableStateOf(portal.message) }
    var customHtml by remember(portal.html) { mutableStateOf(portal.html) }

    SectionTitle("Portail captif")
    Text(
        text = "Personnalisation visuelle uniquement : le TUN, les comptes, les quotas et les débits ne changent pas.",
        color = ShizziTheme.colors.onSurfaceMuted,
    )
    OutlinedTextField(
        value = title,
        onValueChange = { title = it.take(80) },
        label = { Text("Titre / nom du Wi-Fi") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = portalMessage,
        onValueChange = { portalMessage = it.take(240) },
        label = { Text("Message d'accueil") },
        modifier = Modifier.fillMaxWidth(),
        minLines = 2,
        maxLines = 4,
    )
    Text(
        text = "HTML/CSS personnalisé (facultatif). Placeholders : {{TITLE}}, {{MESSAGE}}, {{CONTENT}}, {{OFFRES}}. Ce dernier emplacement affiche le catalogue actif. " +
            "{{ACCOUNT_PANEL}} reste accepté pour les anciens modèles. Si aucun emplacement fonctionnel " +
            "n'est fourni, Shizzi ajoute automatiquement la connexion/recharge avant </body>.",
        color = ShizziTheme.colors.onSurfaceMuted,
        modifier = Modifier.padding(vertical = ShizziTheme.spacing.sm),
    )
    OutlinedTextField(
        value = customHtml,
        onValueChange = { customHtml = it.take(100_000) },
        label = { Text("HTML / CSS personnalisé") },
        modifier = Modifier.fillMaxWidth(),
        minLines = 12,
        maxLines = 24,
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = ShizziTheme.spacing.md),
        horizontalArrangement = Arrangement.spacedBy(ShizziTheme.spacing.sm),
    ) {
        Button(
            onClick = {
                onMessage(store.setPortalCustomization(title, portalMessage, customHtml).message)
            },
            modifier = Modifier.weight(1f),
        ) {
            Text("Enregistrer")
        }
        TextButton(
            onClick = {
                val defaults = dev.shizzi.PortalCustomization()
                title = defaults.title
                portalMessage = defaults.message
                customHtml = ""
                onMessage(store.setPortalCustomization(title, portalMessage, customHtml).message)
            },
        ) {
            Text("Réinitialiser")
        }
    }
}

@Composable
private fun AccountEditor(
    state: CybercafeState,
    onMessage: (String) -> Unit,
) {
    val store = App.instance.cybercafeStore
    var number by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var editingPinFor by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var historyAccount by remember { mutableStateOf<String?>(null) }

    historyAccount?.let { selected ->
        AccountRechargeHistoryDialog(selected, state) { historyAccount = null }
    }

    SectionTitle("Account Editor")
    OutlinedTextField(
        value = number,
        onValueChange = { number = it.filter(Char::isDigit) },
        label = { Text("Numéro de compte") },
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        label = { Text("Nom") },
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = pin,
        onValueChange = { pin = it },
        label = { Text("Mot de passe / PIN") },
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = {
            val result = store.createAccount(number, pin, name, System.currentTimeMillis())
            onMessage(result.message)
            if (result.success) {
                number = ""
                name = ""
                pin = ""
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text("Créer le compte")
    }

    HorizontalDivider(modifier = Modifier.padding(vertical = ShizziTheme.spacing.lg))

    if (state.accounts.isEmpty()) {
        Text("Aucun compte utilisateur.")
    }

    val sessions by SessionService.liveSessions.collectAsState()

    state.accounts.values.sortedBy(PrepaidAccount::number).forEach { account ->
        AccountRow(account)
        if (state.credit.config.enabled || state.credit.balance(account.number) > 0)
            Text("Crédit · " + state.credit.config.format(state.credit.balance(account.number)))
        TextButton(onClick = { historyAccount = account.number }) {
            Text("Historique des recharges")
        }
        val accountSessions = sessions.filter { it.accountNumber == account.number }
        val onlineCount = accountSessions.count { it.presence == "online" }
        Text(
            if (accountSessions.isEmpty()) "Aucune session enregistrée"
            else "$onlineCount appareil(s) confirmé(s) sur le Wi-Fi · ${accountSessions.size} session(s) enregistrée(s)",
            color = ShizziTheme.colors.onSurfaceMuted,
        )
        accountSessions.forEach { session ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    session.ip + (if (session.mac.isNotBlank()) " · " + session.mac else "") +
                        " · " + formatBytes(session.sessionUpBytes + session.sessionDownBytes),
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    SessionService.disconnectSession(session.ip)
                    onMessage("Session ${session.ip} fermée. Le compte est conservé.")
                }) {
                    Text("Déconnecter")
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(ShizziTheme.spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (account.enabled) "Actif" else "Suspendu",
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = account.enabled,
                onCheckedChange = {
                    onMessage(store.setAccountEnabled(account.number, it).message)
                },
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(ShizziTheme.spacing.xs)) {
            TextButton(onClick = {
                editingPinFor = if (editingPinFor == account.number) "" else account.number
                newPin = ""
            }) {
                Text("Changer code")
            }
            TextButton(onClick = {
                SessionService.disconnectAccount(account.number)
                onMessage("Toutes les sessions de ce compte sont fermées.")
            }) {
                Text("Déconnecter tout")
            }
            TextButton(onClick = {
                onMessage(store.deleteAccount(account.number).message)
            }) {
                Text("Supprimer")
            }
        }

        if (editingPinFor == account.number) {
            OutlinedTextField(
                value = newPin,
                onValueChange = { newPin = it },
                label = { Text("Nouveau code") },
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    val result = store.resetPin(account.number, newPin)
                    onMessage(result.message)
                    if (result.success) {
                        editingPinFor = ""
                        newPin = ""
                    }
                },
            ) {
                Text("Enregistrer le code")
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = ShizziTheme.spacing.md))
    }
}

@Composable
private fun AccountRechargeHistoryDialog(number: String, state: CybercafeState, onDismiss: () -> Unit) {
    val history = remember(number, state) {
        RechargeHistory.read(number, JSONObject(encodeCybercafeState(state)))
    }
    var requestedPage by remember(number) { mutableIntStateOf(0) }
    val page = requestedPage.coerceIn(0, history.pageCount - 1)
    val scroll = rememberScrollState()
    LaunchedEffect(page) { scroll.scrollTo(0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Historique des recharges · N° $number") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(history.summary)
                Column(
                    Modifier.heightIn(max = 340.dp).verticalScroll(scroll),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    history.page(page).forEach { entry ->
                        Text(entry.format(::formatDate))
                        HorizontalDivider()
                    }
                }
                if (history.pageCount > 1) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(enabled = page > 0, onClick = { requestedPage = page - 1 }) {
                            Text("Précédent")
                        }
                        Text("${page + 1}/${history.pageCount}")
                        TextButton(enabled = page + 1 < history.pageCount, onClick = { requestedPage = page + 1 }) {
                            Text("Suivant")
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
    )
}

@Composable
private fun AccountRow(account: PrepaidAccount) {
    val now = System.currentTimeMillis()
    Text(
        text = account.name.ifBlank { "Compte " + account.number },
        style = ShizziTheme.typography.heading,
        color = ShizziTheme.colors.onSurface,
    )
    Text(
        text = "N° " + account.number,
        color = ShizziTheme.colors.onSurfaceMuted,
    )

    val plan = when {
        account.hasUnlimited(now) -> account.unlimitedPlanName.ifBlank { "Illimité" }
        account.hasData(now) -> "Data"
        else -> "Aucun forfait actif"
    }
    Text("Forfait : " + plan)
    Text("Data restante : " + formatBytes(account.dataBalanceBytes))
    Text(
        "Débit : " +
            formatMbps(account.currentDownloadBps(now)) +
            " ↓ / " +
            formatMbps(account.currentUploadBps(now)) +
            " ↑",
    )
    Text("Consommation : " + formatBytes(account.totalUpBytes + account.totalDownBytes))
    if (account.hasUnlimited(now)) {
        Text("Illimité jusqu'au " + formatDate(account.unlimitedUntilMillis))
    }
    if (account.dataBalanceBytes > 0L && account.dataValidUntilMillis > 0L) {
        val label = if (now >= account.dataValidUntilMillis) "Data expirée le " else "Data valable jusqu'au "
        Text(label + formatDate(account.dataValidUntilMillis))
    }
    Text(
        if (account.hasMedia(now)) {
            "Media : actif jusqu'au " + formatDate(account.mediaUntilMillis)
        } else {
            "Media : aucun pass actif"
        },
    )
}

@Composable
private fun CreditEditor(state: CybercafeState, onMessage: (String) -> Unit) {
    val store = App.instance.cybercafeStore
    val book = state.credit
    val active = book.config
    var enabled by remember(active) { mutableStateOf(active.enabled) }
    var code by remember(active) { mutableStateOf(active.code) }
    var custom by remember(active) { mutableStateOf(active.code !in CreditConfig.presets) }
    var symbol by remember(active) { mutableStateOf(active.symbol) }
    var decimals by remember(active) { mutableStateOf(active.decimals.toString()) }
    var menu by remember { mutableStateOf(false) }
    var confirm by remember(active) { mutableStateOf(false) }
    var amount by remember(active) { mutableStateOf("") }
    var count by remember { mutableStateOf("1") }
    var inventoryLimit by remember { mutableIntStateOf(30) }
    var historyLimit by remember { mutableIntStateOf(30) }
    var filter by remember { mutableStateOf("") }
    val draft = CreditConfig(enabled, CreditConfig.canonical(code), symbol, decimals.toIntOrNull() ?: -1)
    fun save(reset: Boolean) {
        confirm = false
        onMessage(store.setCreditConfig(draft, reset, active.key()).message)
    }

    SectionTitle("Crédit prépayé")
    Text("Une seule devise pour toutes les offres, les coupons et les comptes de ce routeur.")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Activer les achats par crédit", Modifier.weight(1f))
        Switch(checked = enabled, onCheckedChange = { enabled = it })
    }
    Box {
        TextButton(onClick = { menu = true }) {
            Text("Devise · " + if (custom) "Personnalisée ▾" else "$code  ▾")
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            CreditConfig.presets.forEach { (key, sign) ->
                DropdownMenuItem(text = { Text("$key · $sign") }, onClick = {
                    menu = false
                    custom = false
                    code = key
                    symbol = sign
                    decimals = "2"
                })
            }
            DropdownMenuItem(text = { Text("Autre devise") }, onClick = {
                custom = true
                menu = false
                code = ""
                symbol = ""
            })
        }
    }
    if (custom) OutlinedTextField(value = code, onValueChange = { code = it },
        label = { Text("Code de 3 à 8 caractères") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = symbol, onValueChange = { symbol = it },
            label = { Text("Symbole") }, singleLine = true, modifier = Modifier.weight(1f))
        OutlinedTextField(value = decimals, onValueChange = { decimals = it },
            label = { Text("Décimales (0–6)") }, singleLine = true, modifier = Modifier.weight(1f))
    }
    Button(onClick = { if (!active.sameUnit(draft) && draft.valid()) confirm = true else save(false) },
        modifier = Modifier.fillMaxWidth()) { Text("Enregistrer les paramètres") }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Changer la devise ou les décimales ?") },
        text = { Text("Les prix des offres Internet et Media seront remis à zéro. Les anciens codes dédiés resteront valables. Aucune conversion de crédit.") },
        confirmButton = { TextButton(onClick = { save(true) }) { Text("Confirmer") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Annuler") } },
    )
    if (active.enabled && active == draft) {
        SectionTitle("Créer des coupons · " + active.code)
        Text("Dans Vouchers, indiquez un prix positif pour vendre une offre. À zéro, elle reste disponible par code dédié.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = amount, onValueChange = { amount = it },
                label = { Text("Montant · " + active.symbol) }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(value = count, onValueChange = { count = it },
                label = { Text("Nombre (1–100)") }, singleLine = true, modifier = Modifier.weight(1f))
        }
        Button(onClick = {
            val result = store.generateCreditVouchers(amount, count.toIntOrNull() ?: 0,
                System.currentTimeMillis(), active.key())
            onMessage(result.message)
            if (result.success) {
                amount = ""
                inventoryLimit = maxOf(30, count.toIntOrNull() ?: 1)
            }
        }, modifier = Modifier.fillMaxWidth()) { Text("Générer les codes") }
    } else if (active != draft) {
        Text("Enregistrez vos réglages avant de générer des coupons.")
    }
    val inventory = book.vouchers.values.toList().asReversed()
    if (inventory.isNotEmpty()) SectionTitle("Coupons de crédit · " + inventory.size)
    inventory.take(inventoryLimit).forEach { v ->
        HorizontalDivider()
        SelectionContainer { Text(v.code + " · " + v.label()) }
        if (v.redeemedByAccount.isNotEmpty()) Text("Utilisé par " + v.redeemedByAccount)
        else TextButton(onClick = { onMessage(store.setCreditVoucherEnabled(v.code, !v.enabled).message) }) {
            Text(if (v.enabled) "Disponible · désactiver" else "Désactivé · réactiver")
        }
    }
    if (inventory.size > inventoryLimit)
        TextButton(onClick = { inventoryLimit += 30 }) { Text("Plus de coupons") }
    if (book.entries.isNotEmpty()) {
        SectionTitle("Mouvements de crédit")
        OutlinedTextField(value = filter, onValueChange = { filter = it.trim() },
            label = { Text("Filtrer par numéro de compte") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        val history = book.entries.asReversed().filter { filter.isEmpty() || it.number == filter }
        history.take(historyLimit).forEach {
            HorizontalDivider()
            Text(formatDate(it.atMillis) + " · N° " + it.number)
            Text(it.label())
        }
        if (history.size > historyLimit)
            TextButton(onClick = { historyLimit += 30 }) { Text("Plus d’opérations") }
    }
}


@Composable
private fun VoucherEditor(
    state: CybercafeState,
    onMessage: (String) -> Unit,
) {
    val store = App.instance.cybercafeStore
    var editingOfferId by remember { mutableStateOf("") }
    var offerName by remember { mutableStateOf("") }
    var down by remember { mutableStateOf("2") }
    var up by remember { mutableStateOf("1") }
    var quota by remember { mutableStateOf("12") }
    var days by remember { mutableStateOf("30") }
    var price by remember(state.credit.config.key()) { mutableStateOf("") }
    var kind by remember { mutableStateOf(VoucherKind.DATA) }
    var choosingKind by remember { mutableStateOf(false) }
    var voucherCount by remember { mutableStateOf("1") }
    var lastGenerated by remember { mutableStateOf("") }

    fun loadOffer(offer: Offer, asCopy: Boolean) {
        editingOfferId = if (asCopy) "" else offer.id
        offerName = if (asCopy) offer.name + " copie" else offer.name
        down = (offer.downloadBps / 1_000_000L).toString()
        up = (offer.uploadBps / 1_000_000L).toString()
        quota = (offer.quotaBytes / 1_000_000_000L).toString()
        days = offer.durationDays.toString()
        price = offer.tariff()
        kind = offer.kind
    }

    fun resetOfferForm() {
        editingOfferId = ""
        offerName = ""
        down = "2"
        up = "1"
        quota = "12"
        days = "30"
        price = ""
        kind = VoucherKind.DATA
    }

    SectionTitle("Vouchers Internet")
    Text(
        if (editingOfferId.isBlank()) "Créer une offre personnalisée" else "Modifier l'offre",
        style = ShizziTheme.typography.heading,
    )
    Box {
        TextButton(onClick = { choosingKind = true }) { Text("Type d’offre · ${kind.label} ▾") }
        DropdownMenu(expanded = choosingKind, onDismissRequest = { choosingKind = false }) {
            for (option in VoucherKind.entries) {
                DropdownMenuItem(text = { Text(option.label) }, onClick = {
                    kind = option
                    choosingKind = false
                })
            }
        }
    }
    val extension = kind == VoucherKind.DATA_EXTENSION
    if (extension) {
        Text("Ajoute des jours de validité aux Go restants.", color = ShizziTheme.colors.onSurfaceMuted)
    }

    OutlinedTextField(
        value = offerName,
        onValueChange = { offerName = it },
        label = { Text("Nom du voucher / de l'offre") },
        modifier = Modifier.fillMaxWidth(),
    )

    if (!extension) {
        Row(horizontalArrangement = Arrangement.spacedBy(ShizziTheme.spacing.xs)) {
            OutlinedTextField(
                value = down,
                onValueChange = { down = it.filter(Char::isDigit) },
                label = { Text("Débit ↓ Mbps") },
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = up,
                onValueChange = { up = it.filter(Char::isDigit) },
                label = { Text("Débit ↑ Mbps") },
                modifier = Modifier.weight(1f),
            )
        }
    }

    if (kind == VoucherKind.DATA) {
        OutlinedTextField(
            value = quota,
            onValueChange = { quota = it.filter(Char::isDigit) },
            label = { Text("Volume Data (Go)") },
            modifier = Modifier.fillMaxWidth(),
        )
    }

    OutlinedTextField(
        value = days,
        onValueChange = { days = it.filter(Char::isDigit) },
        label = { Text(if (extension) "Jours de validité à ajouter" else "Validité (jours)") },
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = price,
        onValueChange = { price = it },
        singleLine = true,
        label = { Text("Prix · " + state.credit.config.code + " (0 = code seul)") },
        modifier = Modifier.fillMaxWidth(),
    )

    Button(
        onClick = {
            val name = offerName.trim()
            val id = editingOfferId.ifBlank {
                "custom-" + System.currentTimeMillis().toString()
            }
            val result = store.upsertOffer(
                Offer(
                    id = id,
                    name = name,
                    kind = kind,
                    downloadBps = if (extension) 0L else (down.toLongOrNull() ?: 0L) * 1_000_000L,
                    uploadBps = if (extension) 0L else (up.toLongOrNull() ?: 0L) * 1_000_000L,
                    quotaBytes = if (kind != VoucherKind.DATA) {
                        0L
                    } else {
                        (quota.toLongOrNull() ?: 0L) * 1_000_000_000L
                    },
                    durationDays = days.toIntOrNull() ?: 0,
                    priceXpf = 0,
                    price = price.trim().ifEmpty { "0" },
                ),
                state.credit.config.key(),
            )
            onMessage(result.message)
            if (result.success) resetOfferForm()
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(if (editingOfferId.isBlank()) "Créer l'offre" else "Enregistrer les modifications")
    }

    if (editingOfferId.isNotBlank()) {
        TextButton(onClick = { resetOfferForm() }) {
            Text("Annuler la modification")
        }
    }

    HorizontalDivider(modifier = Modifier.padding(vertical = ShizziTheme.spacing.lg))
    Text("Offres personnalisées", style = ShizziTheme.typography.heading)

    OutlinedTextField(
        value = voucherCount,
        onValueChange = { voucherCount = it.filter(Char::isDigit) },
        label = { Text("Nombre de vouchers à générer (1 à 100)") },
        modifier = Modifier.fillMaxWidth(),
    )

    state.offers.values.sortedBy(Offer::name).forEach { offer ->
        Text(offer.name, style = ShizziTheme.typography.heading)
        Text(
            if (offer.kind == VoucherKind.DATA_EXTENSION) {
                "Prolongation Data · +${offer.durationDays} j · ${state.credit.config.snapshot(offer.tariff())}"
            } else {
                val volume = if (offer.kind == VoucherKind.UNLIMITED) "Illimité" else formatBytes(offer.quotaBytes)
                val rate = "${formatMbps(offer.downloadBps)} ↓ / ${formatMbps(offer.uploadBps)} ↑"
                val priceLabel = if ((state.credit.config.units(offer.tariff()) ?: 0L) > 0L) " · ${state.credit.config.snapshot(offer.tariff())}" else ""
                "$rate · $volume\n${offer.durationDays} jours$priceLabel"
            },
        )

        Row(horizontalArrangement = Arrangement.spacedBy(ShizziTheme.spacing.xs)) {
            TextButton(onClick = { loadOffer(offer, false) }) {
                Text("Modifier")
            }
            TextButton(onClick = { loadOffer(offer, true) }) {
                Text("Dupliquer")
            }
            TextButton(onClick = {
                onMessage(store.deleteOffer(offer.id).message)
                if (editingOfferId == offer.id) resetOfferForm()
            }) {
                Text("Supprimer")
            }
        }

        Button(
            onClick = {
                val count = (voucherCount.toIntOrNull() ?: 1).coerceIn(1, 100)
                val generated = store.generateVouchers(
                    offer.id,
                    count,
                    System.currentTimeMillis(),
                )
                lastGenerated = generated.joinToString("\n") { it.code }
                onMessage(
                    if (generated.isEmpty()) {
                        "Échec de génération."
                    } else {
                        generated.size.toString() + " voucher(s) généré(s)."
                    },
                )
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Générer les vouchers")
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = ShizziTheme.spacing.md))
    }

    if (lastGenerated.isNotBlank()) {
        Text("Derniers codes", style = ShizziTheme.typography.heading)
        Text(lastGenerated)
    }

    SectionTitle("Inventaire Internet")
    if (state.vouchers.isEmpty()) {
        Text("Aucun voucher généré.")
    }

    state.vouchers.values
        .sortedByDescending(Voucher::createdAtMillis)
        .take(50)
        .forEach { voucher ->
            val currentOffer = state.offers[voucher.offerId]
            val voucherName = if (voucher.snapshotVersion >= 1) {
                voucher.snapshotName
            } else {
                currentOffer?.name ?: voucher.offerId
            }
            val voucherKind = if (voucher.snapshotVersion >= 1) {
                voucher.snapshotKind
            } else {
                currentOffer?.kind ?: VoucherKind.DATA
            }
            val voucherDown = if (voucher.snapshotVersion >= 1) {
                voucher.snapshotDownloadBps
            } else {
                currentOffer?.downloadBps ?: 0L
            }
            val voucherUp = if (voucher.snapshotVersion >= 1) {
                voucher.snapshotUploadBps
            } else {
                currentOffer?.uploadBps ?: 0L
            }
            val voucherQuota = if (voucher.snapshotVersion >= 1) {
                voucher.snapshotQuotaBytes
            } else {
                currentOffer?.quotaBytes ?: 0L
            }
            val voucherDays = if (voucher.snapshotVersion >= 1) {
                voucher.snapshotDurationDays
            } else {
                currentOffer?.durationDays ?: 0
            }

            Text(voucher.code, style = ShizziTheme.typography.heading)
            Text(voucherName)
            if (voucherKind == VoucherKind.DATA_EXTENSION) {
                Text("Prolongation Data · +$voucherDays j")
            } else {
                Text(
                    formatMbps(voucherDown) + " ↓ / " +
                        formatMbps(voucherUp) + " ↑ · " +
                        if (voucherKind == VoucherKind.UNLIMITED) "Illimité" else formatBytes(voucherQuota),
                )
                Text("Validité : " + voucherDays + " jours")
            }
            Text(
                if (voucher.redeemedByAccount.isBlank()) {
                    if (voucher.enabled) "Disponible" else "Désactivé"
                } else {
                    "Utilisé par " + voucher.redeemedByAccount
                },
            )
            if (voucher.redeemedByAccount.isBlank()) {
                TextButton(
                    onClick = {
                        onMessage(
                            store.setVoucherEnabled(voucher.code, !voucher.enabled).message,
                        )
                    },
                ) {
                    Text(if (voucher.enabled) "Désactiver" else "Réactiver")
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = ShizziTheme.spacing.sm))
        }
    MediaVoucherEditor(state = state, onMessage = onMessage)
}

@Composable
private fun MediaVoucherEditor(
    state: CybercafeState,
    onMessage: (String) -> Unit,
) {
    val store = App.instance.cybercafeStore
    var editingOfferId by remember { mutableStateOf("") }
    var offerName by remember { mutableStateOf("") }
    var durationValue by remember { mutableStateOf("30") }
    var durationInHours by remember { mutableStateOf(false) }
    var price by remember(state.credit.config.key()) { mutableStateOf("") }
    var voucherCount by remember { mutableStateOf("1") }
    var lastGenerated by remember { mutableStateOf("") }

    fun loadOffer(offer: MediaOffer) {
        editingOfferId = offer.id
        offerName = offer.name
        if (offer.durationMinutes % (24L * 60L) == 0L) {
            durationInHours = false
            durationValue = (offer.durationMinutes / (24L * 60L)).toString()
        } else {
            durationInHours = true
            durationValue = (offer.durationMinutes / 60L).coerceAtLeast(1L).toString()
        }
        price = offer.tariff()
    }

    fun resetForm() {
        editingOfferId = ""
        offerName = ""
        durationValue = "30"
        durationInHours = false
        price = ""
    }

    SectionTitle("Vouchers Media")
    Text(
        "Le voucher Media est indépendant du voucher Internet : il ajoute uniquement du temps d'accès à Shizzi Media.",
        color = ShizziTheme.colors.onSurfaceMuted,
    )
    OutlinedTextField(
        value = offerName,
        onValueChange = { offerName = it },
        label = { Text("Nom du pass Media") },
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = durationValue,
        onValueChange = { durationValue = it.filter(Char::isDigit) },
        label = { Text(if (durationInHours) "Durée (heures)" else "Durée (jours)") },
        modifier = Modifier.fillMaxWidth(),
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text("Saisir la durée en heures", modifier = Modifier.weight(1f))
        Switch(
            checked = durationInHours,
            onCheckedChange = { durationInHours = it },
        )
    }
    OutlinedTextField(
        value = price,
        onValueChange = { price = it },
        singleLine = true,
        label = { Text("Prix · " + state.credit.config.code + " (0 = code seul)") },
        modifier = Modifier.fillMaxWidth(),
    )

    Button(
        onClick = {
            val amount = durationValue.toLongOrNull() ?: 0L
            val durationMinutes = if (durationInHours) {
                amount * 60L
            } else {
                amount * 24L * 60L
            }
            val id = editingOfferId.ifBlank {
                "media-" + System.currentTimeMillis().toString()
            }
            val result = store.upsertMediaOffer(
                MediaOffer(
                    id = id,
                    name = offerName.trim(),
                    durationMinutes = durationMinutes,
                    priceXpf = 0,
                    price = price.trim().ifEmpty { "0" },
                ),
                state.credit.config.key(),
            )
            onMessage(result.message)
            if (result.success) resetForm()
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(if (editingOfferId.isBlank()) "Créer le pass Media" else "Enregistrer le pass Media")
    }

    if (editingOfferId.isNotBlank()) {
        TextButton(onClick = { resetForm() }) {
            Text("Annuler la modification")
        }
    }

    OutlinedTextField(
        value = voucherCount,
        onValueChange = { voucherCount = it.filter(Char::isDigit) },
        label = { Text("Nombre de vouchers Media à générer (1 à 100)") },
        modifier = Modifier.fillMaxWidth(),
    )

    state.mediaOffers.values.sortedBy(MediaOffer::name).forEach { offer ->
        Text(offer.name, style = ShizziTheme.typography.heading)
        Text(
            "Durée : " + formatMediaDuration(offer.durationMinutes) +
                if ((state.credit.config.units(offer.tariff()) ?: 0L) > 0L) " · " + state.credit.config.snapshot(offer.tariff()) else "",
        )
        Row(horizontalArrangement = Arrangement.spacedBy(ShizziTheme.spacing.xs)) {
            TextButton(onClick = { loadOffer(offer) }) {
                Text("Modifier")
            }
            TextButton(onClick = {
                onMessage(store.deleteMediaOffer(offer.id).message)
                if (editingOfferId == offer.id) resetForm()
            }) {
                Text("Supprimer")
            }
        }
        Button(
            onClick = {
                val count = (voucherCount.toIntOrNull() ?: 1).coerceIn(1, 100)
                val generated = store.generateMediaVouchers(
                    offer.id,
                    count,
                    System.currentTimeMillis(),
                )
                lastGenerated = generated.joinToString("\n") { it.code }
                onMessage(
                    if (generated.isEmpty()) {
                        "Échec de génération Media."
                    } else {
                        generated.size.toString() + " voucher(s) Media généré(s)."
                    },
                )
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Générer les vouchers Media")
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = ShizziTheme.spacing.md))
    }

    if (lastGenerated.isNotBlank()) {
        Text("Derniers codes Media", style = ShizziTheme.typography.heading)
        Text(lastGenerated)
    }

    SectionTitle("Inventaire Media")
    if (state.mediaVouchers.isEmpty()) {
        Text("Aucun voucher Media généré.")
    }
    state.mediaVouchers.values
        .sortedByDescending(MediaVoucher::createdAtMillis)
        .take(50)
        .forEach { voucher ->
            val offer = state.mediaOffers[voucher.offerId]
            val name = if (voucher.snapshotVersion >= 1) {
                voucher.snapshotName
            } else {
                offer?.name ?: voucher.offerId
            }
            val durationMinutes = if (voucher.snapshotVersion >= 1) {
                voucher.snapshotDurationMinutes
            } else {
                offer?.durationMinutes ?: 0L
            }
            Text(voucher.code, style = ShizziTheme.typography.heading)
            Text(name)
            Text("Durée : " + formatMediaDuration(durationMinutes))
            Text(
                if (voucher.redeemedByAccount.isBlank()) {
                    if (voucher.enabled) "Disponible" else "Désactivé"
                } else {
                    "Utilisé par " + voucher.redeemedByAccount
                },
            )
            if (voucher.redeemedByAccount.isBlank()) {
                TextButton(
                    onClick = {
                        onMessage(
                            store.setMediaVoucherEnabled(voucher.code, !voucher.enabled).message,
                        )
                    },
                ) {
                    Text(if (voucher.enabled) "Désactiver" else "Réactiver")
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = ShizziTheme.spacing.sm))
        }
}

/**
 * Live view: Appareil → IP/MAC → compte → offre → débit → consommation.
 * One row per device (session); two devices on the same account are two
 * rows pointing to the same account, which makes a mis-attribution visible.
 */
@Composable
private fun ConnectedDevices(
    state: CybercafeState,
    onMessage: (String) -> Unit,
) {
    val sessions by SessionService.liveSessions.collectAsState()
    val diagnostics by SessionService.attributionDiagnostics.collectAsState()
    SectionTitle("Appareils et sessions")

    if (sessions.isEmpty()) {
        Text("Aucune session enregistrée. Un appareil apparaît après authentification sur le portail.")
    }

    sessions.sortedWith(compareBy({ it.accountNumber }, { it.ip })).forEach { session ->
        val account = state.accounts[session.accountNumber]
        Text(
            "Appareil " + session.ip,
            style = ShizziTheme.typography.heading,
        )
        Text("MAC : " + session.mac.ifBlank { "—" })
        Text(
            "Présence Wi-Fi : " + when (session.presence) {
                "online" -> "confirmée"
                "missing" -> "absence détectée (délai de sécurité 20 s)"
                else -> "non vérifiable (session conservée)"
            },
        )
        Text(
            "Compte : " + (account?.name?.takeIf { it.isNotBlank() } ?: "Compte") +
                " (N° " + session.accountNumber + ")",
        )
        Text("Offre : " + session.plan + if (session.authorized) "" else " — Internet bloqué")
        Text(
            "Débit : " + formatMbps(session.measuredDownloadBps) + " ↓ / " +
                formatMbps(session.measuredUploadBps) + " ↑  (limite " +
                formatMbps(session.limitDownloadBps) + " / " +
                formatMbps(session.limitUploadBps) + ")",
        )
        Text(
            "Consommation session : " +
                formatBytes(session.sessionUpBytes + session.sessionDownBytes),
        )
        Text("Session ouverte depuis : " + formatDate(session.startedAtMillis))
        TextButton(onClick = {
            SessionService.disconnectSession(session.ip)
            onMessage("Session ${session.ip} fermée. Le compte est conservé.")
        }) {
            Text("Déconnecter cet appareil")
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = ShizziTheme.spacing.md))
    }

    SectionTitle("Identification des appareils")
    if (diagnostics.callbackPresenceKnown) {
        Text("Association Android confirmée : " + diagnostics.callbackStationCount +
            " appareil(s), " + diagnostics.callbackLeaseCount + " adresse(s) IPv4" +
            (if (diagnostics.callbackMappingComplete) "" else " · baux incomplets"))
    }
    if (diagnostics.bpfDiscardedAbsentOwners > 0) {
        Text("Traces d'anciens appareils écartées : " + diagnostics.bpfDiscardedAbsentOwners)
    }
    if (diagnostics.lastUnresolvedReason.isNotBlank()) Text("Motif du dernier flux non identifié : " + diagnostics.lastUnresolvedReason)
    if (diagnostics.lastSessionEndReason.isNotBlank()) {
        Text("Dernière fin de session : " + diagnostics.lastSessionEndMessage.ifBlank { "Session fermée" } +
            " · compte " + diagnostics.lastSessionEndAccount + " · " + formatDate(diagnostics.lastSessionEndMillis))
    }
    Text("Attentes de débit : " + diagnostics.pacingWaits +
        " · maximum " + diagnostics.pacingMaxWaitMillis + " ms" +
        " · attentes annulées " + diagnostics.pacingCancelled)
    if (diagnostics.lastFlowEndReason.isNotBlank()) {
        Text("Dernière fin de transfert : " + diagnostics.lastFlowEndProtocol.uppercase() +
            " · " + flowEndReasonLabel(diagnostics.lastFlowEndReason) +
            " · " + formatDate(diagnostics.lastFlowEndMillis))
    }
    Text(
        "Fuseau des journaux Android : " +
            (if (diagnostics.androidTimezoneKnown) diagnostics.androidTimezone +
                (if (diagnostics.androidTimezoneSource == "android-offset") " (décalage fourni par Android)" else "")
            else "information indisponible"),
    )
    if (diagnostics.timezoneError.isNotBlank()) Text("Fuseau : " + diagnostics.timezoneError)
    Text(
        "Appareils réellement associés au Wi-Fi : " +
            if (diagnostics.wifiCountKnown) diagnostics.wifiAssociatedClients.toString()
            else "information indisponible",
    )
    Text("Adresses IP conservées par Android Tethering : " + diagnostics.mappedClients)
    if (diagnostics.recentBpfFailures > 0) {
        Text(
            "Échecs récents d’insertion de règles eBPF Android : " +
                diagnostics.recentBpfFailures +
                " (récupération par tuple exact tentée, si non ambiguë)",
        )
    }
    if (diagnostics.bpfObservedFailures > 0) {
        Text(
            "Erreurs eBPF du dernier relevé : " + diagnostics.bpfObservedFailures +
                " · horodatages ignorés : " + diagnostics.bpfRejectedTimestamps +
                " · fuseau indisponible : " + diagnostics.bpfClockSkipped,
        )
    }
    Text(
        "Flux identifiés : " + diagnostics.resolvedFlows +
            " (dont repli client unique : " + diagnostics.fallbackResolvedFlows + ")",
    )
    Text(
        "Flux refusés (non identifiés) : " + diagnostics.unresolvedFlows +
            " (TCP " + diagnostics.unresolvedTcpFlows +
            " / UDP " + diagnostics.unresolvedUdpFlows + ")",
    )
    Text(
        "Flux refusés (appareil identifié sans session ou sans forfait) : " +
            diagnostics.refusedUnauthorizedFlows,
    )
    Text("Flux IPv6 client refusés (mode IPv4) : " + diagnostics.refusedIpv6Flows)
    if (diagnostics.looseCandidateFlows > 0L) {
        Text(
            "Refus avec port traduit connu : " + diagnostics.looseCandidateFlows +
                " — aucune correspondance exacte de protocole et destination.",
        )
    }
    Text(
        "dumpsys : " + diagnostics.dumpCount + " appels, dernier " +
            diagnostics.lastDumpMillis + " ms, max " +
            diagnostics.slowestDumpMillis + " ms · attente max " +
            diagnostics.slowestResolveMillis + " ms",
    )
    Text("DNS transporté (non facturé) : " + formatBytes(diagnostics.unattributedDnsBytes))
    if (diagnostics.lastError.isNotBlank()) Text("Erreur : " + diagnostics.lastError)
    if (diagnostics.lastMiss.isNotBlank()) Text("Dernier refus : " + diagnostics.lastMiss)
    if (diagnostics.lastUnresolvedFlow.isNotBlank()) {
        Text("Dernier flux non identifié : " + diagnostics.lastUnresolvedFlow +
            " · " + formatDate(diagnostics.lastUnresolvedMillis))
    }
    if (diagnostics.lastDumpError.isNotBlank()) {
        Text("Dernier échec dumpsys : " + diagnostics.lastDumpError +
            " · " + formatDate(diagnostics.lastDumpErrorMillis) +
            " · total : " + diagnostics.dumpFailures)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Spacer(Modifier.height(ShizziTheme.spacing.lg))
    Text(
        text = text,
        style = ShizziTheme.typography.heading,
        color = ShizziTheme.colors.onSurface,
        modifier = Modifier.padding(vertical = ShizziTheme.spacing.sm),
    )
}

private fun formatBytes(bytes: Long): String {
    val value = bytes.coerceAtLeast(0L)
    return when {
        value >= 1_000_000_000L -> String.format(Locale.FRANCE, "%.2f Go", value / 1_000_000_000.0)
        value >= 1_000_000L -> String.format(Locale.FRANCE, "%.1f Mo", value / 1_000_000.0)
        else -> value.toString() + " o"
    }
}

private fun formatMbps(bitsPerSecond: Long): String =
    String.format(Locale.FRANCE, "%.1f Mbps", bitsPerSecond.coerceAtLeast(0L) / 1_000_000.0)

private fun formatMediaDuration(minutes: Long): String {
    val value = minutes.coerceAtLeast(0L)
    return when {
        value % (24L * 60L) == 0L -> (value / (24L * 60L)).toString() + " jour(s)"
        value % 60L == 0L -> (value / 60L).toString() + " heure(s)"
        else -> value.toString() + " minute(s)"
    }
}

private fun formatDate(epochMillis: Long): String {
    if (epochMillis <= 0L) return "—"
    val formatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
    return Instant.ofEpochMilli(epochMillis)
        .atZone(ZoneId.systemDefault())
        .format(formatter)
}
