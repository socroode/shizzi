package dev.shizzi

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.shizzi.ui.theme.ShizziTheme
import kotlin.concurrent.thread

class MediaActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ShizziTheme {
                MediaScreen(onBack = ::finish)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MediaScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val mediaDiagnostics by SessionService.mediaDiagnostics.collectAsState()
    val cybercafeState by App.instance.cybercafeStore.state.collectAsState()
    val accountOptions = remember(cybercafeState.accounts) {
        mediaAccountOptions(cybercafeState)
    }
    var revision by remember { mutableIntStateOf(0) }
    var pendingFolderId by remember { mutableStateOf<String?>(null) }
    var enabled by remember(revision) { mutableStateOf(MediaPrefs.isEnabled(context)) }
    var freeAccess by remember(revision) { mutableStateOf(MediaPrefs.freeAccess(context)) }
    val folders = remember(revision) { MediaFolderStore.load(context) }
    var scanning by remember { mutableStateOf(false) }
    var scanMessage by remember { mutableStateOf<String?>(null) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    fun startScan(kind: MediaKind? = null) {
        if (scanning) return
        scanning = true
        scanMessage = if (kind == null) {
            "Scan de la médiathèque en cours…"
        } else {
            "Scan ${kind.label} en cours…"
        }

        thread(name = "shizzi-media-index") {
            val result = runCatching {
                MediaIndex.rebuild(context.applicationContext, kind) { progress ->
                    mainHandler.post {
                        scanMessage =
                            "Scan ${progress.kind.label} : ${progress.filesFound} fichier(s), " +
                                "${progress.directoriesVisited} dossier(s)"
                    }
                }
            }
            mainHandler.post {
                scanning = false
                result.onSuccess { summary ->
                    scanMessage =
                        "Index Media : ${summary.total} fichier(s) " +
                            "(${summary.films} films, ${summary.series} séries, ${summary.music} musique)"
                    revision++
                    if (enabled) MediaServerService.restart(context)
                }.onFailure { failure ->
                    scanMessage = "Échec du scan Media : ${failure.message ?: failure.javaClass.simpleName}"
                }
            }
        }
    }

    val treeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        val folderId = pendingFolderId
        pendingFolderId = null
        if (uri != null && folderId != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            MediaFolderStore.byId(context, folderId)?.let { folder ->
                MediaFolderStore.upsert(context, folder.copy(treeUri = uri.toString()))
            }
            revision++
            startScan(null)
        }
    }

    val urls = remember(revision, enabled) {
        if (enabled) listOf("http://192.0.2.1/media/") else emptyList()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Shizzi Media") },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text("Retour") }
                },
            )
        },
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                "Portail multimédia local",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "Les fichiers restent sur ce téléphone. La lecture par les appareils du hotspot reste locale et ne passe pas par Internet.",
                style = MaterialTheme.typography.bodyMedium,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Serveur Media", fontWeight = FontWeight.SemiBold)
                    Text(
                        if (enabled) "Actif sur le Wi-Fi Shizzi" else "Arrêté",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = { checked ->
                        enabled = checked
                        MediaPrefs.setEnabled(context, checked)
                        if (checked) MediaServerService.start(context) else MediaServerService.stop(context)
                        revision++
                    },
                )
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Accès gratuit sans compte", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Seuls les dossiers marqués Public sont accessibles sans pass sur le Wi-Fi. Internet reste soumis au forfait.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    checked = freeAccess,
                    onCheckedChange = { checked ->
                        MediaPrefs.setFreeAccess(context, checked)
                        freeAccess = checked
                    },
                )
            }
            if (freeAccess) {
                val count = folders.count { it.visibleTo(null) }
                Text(
                    when {
                        !enabled -> "Active aussi le serveur Media pour ouvrir l’accès."
                        count == 0 -> "Aucun dossier public. Choisis Modifier l’accès puis Public sur un dossier actif."
                        else -> "Dossiers publics actifs · $count"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            HorizontalDivider()

            Text(
                "Dossiers Media personnalisés (${folders.size}) · sans limite",
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "Choisis les dossiers publics ou réserve-les aux comptes avec un pass Media.",
                style = MaterialTheme.typography.bodySmall,
            )

            folders.forEach { folder ->
                CustomFolderRow(
                    folder = folder,
                    accountOptions = accountOptions,
                    onSave = { updated ->
                        MediaFolderStore.upsert(context, updated)
                        revision++
                        startScan(null)
                    },
                    onAccessChange = { allowedAccounts, publicAccess ->
                        MediaFolderStore.upsert(
                            context,
                            folder.copy(allowedAccounts = allowedAccounts, publicAccess = publicAccess),
                        )
                        revision++
                        if (enabled) MediaServerService.restart(context)
                    },
                    onChoose = {
                        pendingFolderId = folder.id
                        treeLauncher.launch(folder.uri())
                    },
                    onClear = {
                        MediaFolderStore.upsert(context, folder.copy(treeUri = null))
                        MediaIndex.removeFolder(context.applicationContext, folder.id)
                        scanMessage = "${folder.name} retiré de l’index Media."
                        revision++
                        if (enabled) MediaServerService.restart(context)
                    },
                    onDelete = {
                        MediaFolderStore.remove(context, folder.id)
                        MediaIndex.removeFolder(context.applicationContext, folder.id)
                        scanMessage = "${folder.name} supprimé de Shizzi Media."
                        revision++
                        if (enabled) MediaServerService.restart(context)
                    },
                )
                HorizontalDivider()
            }

            Button(
                onClick = {
                    val created = MediaFolderStore.create("Dossier ${folders.size + 1}")
                    MediaFolderStore.upsert(context, created)
                    revision++
                },
            ) {
                Text("Ajouter un dossier")
            }

            Button(
                enabled = !scanning && folders.any { it.uri() != null },
                onClick = { startScan(null) },
            ) {
                Text(if (scanning) "Scan en cours…" else "Scanner la médiathèque")
            }

            val summary = remember(revision) { MediaIndex.summary(context.applicationContext) }
            Text(
                scanMessage ?: "Index : ${summary.total} fichier(s) — " +
                    "${summary.films} films, ${summary.series} séries, ${summary.music} musique",
                style = MaterialTheme.typography.bodySmall,
            )

            HorizontalDivider()

            Text("Adresse Media sécurisée", fontWeight = FontWeight.SemiBold)
            if (!enabled) {
                Text("Active Shizzi Media pour afficher l’adresse locale.")
            } else if (urls.isEmpty()) {
                Text("Aucune adresse locale détectée. Active d’abord le hotspot Shizzi.")
            } else {
                urls.forEach { Text(if (freeAccess) "$it · Accès public" else "$it · Compte et pass requis", style = MaterialTheme.typography.bodyMedium) }
                Button(
                    onClick = {
                        val intent = Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("http://${MediaNetwork.LOOPBACK_HOST}:${MediaNetwork.PORT}/"),
                        )
                        context.startActivity(intent)
                    },
                ) {
                    Text("Ouvrir le portail sur ce téléphone")
                }
            }

            HorizontalDivider()

            MediaDiagnosticsPanel(
                events = mediaDiagnostics,
                onCopy = { text ->
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    clipboard.setPrimaryClip(ClipData.newPlainText("Diagnostic Media Shizzi", text))
                },
            )

            Spacer(Modifier.height(8.dp))
            Text(
                "Media indexé : scanne la médiathèque après avoir choisi ou modifié un dossier. La lecture reste locale avec avance/retour.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun CustomFolderRow(
    folder: MediaFolderConfig,
    accountOptions: List<MediaAccountOption>,
    onSave: (MediaFolderConfig) -> Unit,
    onAccessChange: (Set<String>, Boolean) -> Unit,
    onChoose: () -> Unit,
    onClear: () -> Unit,
    onDelete: () -> Unit,
) {
    var name by remember(folder.id, folder.name) { mutableStateOf(folder.name) }
    var kind by remember(folder.id, folder.kind) { mutableStateOf(folder.kind) }
    var enabled by remember(folder.id, folder.enabled) { mutableStateOf(folder.enabled) }
    var showAccessDialog by remember(folder.id) { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Nom du dossier") },
            singleLine = true,
        )

        val accessLabel = when {
            folder.publicAccess && folder.allowedAccounts.isEmpty() -> "Public si la gratuité est active"
            folder.allowedAccounts.isEmpty() -> "Tous les comptes avec pass"
            folder.allowedAccounts.size == 1 -> "1 compte"
            else -> "${folder.allowedAccounts.size} comptes"
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Accès", fontWeight = FontWeight.SemiBold)
                Text(accessLabel, style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = { showAccessDialog = true }) {
                Text("Modifier l’accès")
            }
        }

        if (accountOptions.isEmpty()) {
            Text(
                "Tu peux partager un dossier public sans créer de compte.",
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Text(
            folder.uri()?.lastPathSegment?.substringAfterLast(':') ?: "Aucun dossier Android choisi",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Actif")
            Switch(
                checked = enabled,
                onCheckedChange = { enabled = it },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(
                onClick = {
                    kind = when (kind) {
                        MediaKind.FILMS -> MediaKind.SERIES
                        MediaKind.SERIES -> MediaKind.MUSIC
                        MediaKind.MUSIC -> MediaKind.FILMS
                    }
                },
            ) {
                Text("Type : ${kind.label}")
            }
            Button(onClick = onChoose) {
                Text(if (folder.uri() == null) "Choisir" else "Changer")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    onSave(
                        folder.copy(
                            name = name.trim().ifBlank { "Dossier Media" },
                            kind = kind,
                            enabled = enabled,
                        ),
                    )
                },
            ) {
                Text("Enregistrer")
            }
            if (folder.uri() != null) {
                TextButton(onClick = onClear) { Text("Retirer source") }
            }
            TextButton(onClick = onDelete) { Text("Supprimer") }
        }
    }

    if (showAccessDialog) {
        MediaAccessDialog(
            folderName = folder.name,
            accounts = accountOptions,
            initiallyAllowed = folder.allowedAccounts,
            initiallyPublic = folder.publicAccess,
            onDismiss = { showAccessDialog = false },
            onApply = { allowed, publicAccess ->
                onAccessChange(allowed, publicAccess)
                showAccessDialog = false
            },
        )
    }
}

@Composable
private fun MediaAccessDialog(
    folderName: String,
    accounts: List<MediaAccountOption>,
    initiallyAllowed: Set<String>,
    initiallyPublic: Boolean,
    onDismiss: () -> Unit,
    onApply: (Set<String>, Boolean) -> Unit,
) {
    var publicAccess by remember(folderName, initiallyPublic) { mutableStateOf(initiallyPublic) }
    var allAccounts by remember(folderName, initiallyAllowed) {
        mutableStateOf(initiallyAllowed.isEmpty())
    }
    var selected by remember(folderName, initiallyAllowed, accounts) {
        mutableStateOf(
            initiallyAllowed
                .map(::normalizeMediaAccount)
                .filter { it.isNotBlank() }
                .toSet(),
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Accès · $folderName") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = publicAccess,
                        onCheckedChange = { checked ->
                            publicAccess = checked
                            if (checked) allAccounts = true
                        },
                    )
                    Column {
                        Text("Public", fontWeight = FontWeight.SemiBold)
                        Text("Sans compte quand la gratuité est active. Sinon, tous les comptes avec pass.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = allAccounts && !publicAccess,
                        onCheckedChange = { checked ->
                            publicAccess = false
                            allAccounts = checked
                            if (checked) selected = emptySet()
                        },
                    )
                    Column {
                        Text("Tous les comptes", fontWeight = FontWeight.SemiBold)
                        Text(
                            "Les comptes actuels et futurs peuvent voir ce dossier.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                HorizontalDivider()

                if (accounts.isEmpty()) {
                    Text(
                        "Aucun compte disponible. Crée d’abord un compte dans Accounts.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    accounts.forEach { account ->
                        val checked = account.number in selected
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                enabled = !allAccounts,
                                onCheckedChange = { value ->
                                    if (!allAccounts) {
                                        selected = if (value) {
                                            selected + account.number
                                        } else {
                                            selected - account.number
                                        }
                                    }
                                },
                            )
                            Column(Modifier.weight(1f)) {
                                Text(account.label)
                                if (!account.enabled) {
                                    Text(
                                        "Compte suspendu",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = allAccounts || selected.isNotEmpty(),
                onClick = {
                    onApply(if (allAccounts) emptySet() else selected, publicAccess)
                },
            ) {
                Text("Appliquer")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Annuler")
            }
        },
    )
}

@Composable
private fun MediaDiagnosticsPanel(
    events: List<LiveMediaDiagnostic>,
    onCopy: (String) -> Unit,
) {
    Text("Diagnostic Media", fontWeight = FontWeight.SemiBold)

    if (events.isEmpty()) {
        Text(
            "Aucun accès Media enregistré pour cette session. " +
                "Depuis un appareil client connecté à un compte Shizzi, ouvre Media : " +
                "le diagnostic apparaîtra ici automatiquement.",
            style = MaterialTheme.typography.bodySmall,
        )
        return
    }

    val latest = events.last()
    Text(
        mediaDiagnosticInterpretation(latest),
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
    )
    Text(
        formatMediaDiagnostic(latest),
        style = MaterialTheme.typography.bodySmall,
    )

    val recent = events.takeLast(10)
    Button(onClick = { onCopy(recent.joinToString("\n\n") { formatMediaDiagnostic(it) }) }) {
        Text("Copier le diagnostic")
    }

    if (recent.size > 1) {
        Text(
            "Historique récent : ${recent.size} accès Media. " +
                "L'écran se met à jour automatiquement pendant que Shizzi est actif.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

private fun mediaDiagnosticInterpretation(event: LiveMediaDiagnostic): String = when (event.result) {
    "guest_proxied" -> "Accès gratuit · requête transmise au serveur Media."
    "proxied" ->
        "✓ Shizzi reconnaît le compte et transmet bien Media au serveur local."
    "account_required" ->
        "Compte non reconnu pour cet appareil : le blocage se produit avant le serveur Media."
    "backend_unavailable" ->
        "Le serveur Media local ne répond pas sur ${event.backend.ifBlank { "127.0.0.1:8088" }}."
    "proxy_copy_error" ->
        "Le serveur Media a été joint, mais le transfert vers l'appareil client s'est interrompu."
    else ->
        "Événement Media détecté : ${event.result.ifBlank { "résultat inconnu" }}."
}

private fun formatMediaDiagnostic(event: LiveMediaDiagnostic): String = buildString {
    append("Client : ").append(event.clientIp.ifBlank { "—" })
    append("\nCompte : ").append(event.accountNumber.ifBlank { "—" })
    append("\nAuthentifié : ").append(if (event.accountAuthenticated) "OUI" else "NON")
    append("\nChemin : ").append(event.path.ifBlank { "—" })
    append("\nProxy : ").append(event.proxyTarget.ifBlank { "—" })
    append("\nBackend : ").append(event.backend.ifBlank { "—" })
    append("\nBackend connecté : ").append(if (event.backendConnected) "OUI" else "NON")
    append("\nRésultat : ").append(event.result.ifBlank { "—" })
    if (event.bytesCopied > 0L) append("\nOctets transférés : ").append(event.bytesCopied)
    if (event.error.isNotBlank()) append("\nErreur : ").append(event.error)
}
