package dev.shizzi.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.text.input.PasswordVisualTransformation
import dev.shizzi.App
import dev.shizzi.PortableBackup
import dev.shizzi.SessionService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun BackupControls(onMessage: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf(false) }
    val app = App.instance
    val certificate = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pkix-cert")) { uri ->
        if (uri != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val pem = app.portalTlsStore.identity().getString("certificatePem")
                    val der = java.security.cert.CertificateFactory.getInstance("X.509")
                        .generateCertificate(pem.byteInputStream()).encoded
                    checkNotNull(app.contentResolver.openOutputStream(uri, "wt")).use { it.write(der) }
                }
                onMessage("Certificat public exporté. Comparez son empreinte avec celle du routeur.")
            } catch (_: Exception) {
                onMessage("Impossible d’exporter le certificat.")
            }
        }
    }
    Button(onClick = { certificate.launch("Shizzi-local.cer") }) { Text("Exporter le certificat public HTTPS") }
    fun transfer(uri: Uri, importing: Boolean) {
        if (busy || password.length < 12) return
        busy = true
        val secret = password.toCharArray()
        password = ""
        confirmation = ""
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val backup = PortableBackup(app)
                    if (importing) {
                        checkNotNull(app.contentResolver.openInputStream(uri)).use { backup.restore(it, secret) }
                    } else {
                        val bytes = backup.export(secret)
                        checkNotNull(app.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
                        checkNotNull(app.contentResolver.openInputStream(uri)).use { input ->
                            val buffer = ByteArray(8192)
                            var offset = 0
                            while (offset < bytes.size) {
                                val n = input.read(buffer)
                                check(n > 0 && offset + n <= bytes.size)
                                for (i in 0 until n) check(buffer[i] == bytes[offset + i])
                                offset += n
                            }
                            check(input.read() == -1)
                        }
                    }
                }
                onMessage(if (importing) "Base restaurée. Vérifiez les autorisations média et relancez l’indexation." else "Export chiffré vérifié.")
            } catch (_: Exception) {
                onMessage("Transfert impossible. Vérifiez l’arrêt du partage, le fichier, l’espace libre et le mot de passe.")
            } finally {
                secret.fill(0.toChar())
                busy = false
            }
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        if (it != null) transfer(it, false)
    }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { pending = it }
    Text("Sauvegarde chiffrée · Arrêtez le partage avant le transfert. Utilisez un stockage local. Les fichiers média restent sur le routeur.")
    OutlinedTextField(value = password, onValueChange = { password = it }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(), label = { Text("Mot de passe du fichier (12 caractères min.)") })
    OutlinedTextField(value = confirmation, onValueChange = { confirmation = it }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(), label = { Text("Confirmation pour l’export") })
    val canTransfer = !busy && password.length >= 12
    Button(enabled = canTransfer && password == confirmation, onClick = {
        if (SessionService.isRunning) onMessage("Arrêtez le partage avant l’export.")
        else save.launch("Shizzi-0.4.3.5.10.10.01.shizzi")
    }) { Text("Exporter la base") }
    Button(enabled = canTransfer, onClick = {
        if (SessionService.isRunning) onMessage("Arrêtez le partage avant l’import.")
        else load.launch(arrayOf("*/*"))
    }) { Text("Importer la base") }
    if (busy) LinearProgressIndicator()
    pending?.let { uri ->
        AlertDialog(onDismissRequest = { pending = null },
            title = { Text("Remplacer toutes les données ?") },
            text = { Text("Importez uniquement une sauvegarde de confiance. Les comptes, soldes, codes, messages, accès Admin, dossiers et le HTML du portail seront remplacés. Sauvegardez d’abord la base actuelle.") },
            confirmButton = { TextButton(onClick = { pending = null; transfer(uri, true) }) { Text("Remplacer") } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Annuler") } })
    }
}
