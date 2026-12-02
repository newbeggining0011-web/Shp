package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.util.DateTimeUtils
import com.example.data.backup.BackupPreviewInfo
import com.example.ui.ShopViewModel
import com.example.ui.theme.PaymentCreditGreen
import com.example.ui.theme.WarningAmber

@Composable
fun BackupRestoreScreen(viewModel: ShopViewModel) {
    val context = LocalContext.current
    val backups by viewModel.backupHistory.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val tz = settings?.timezone ?: DateTimeUtils.DEFAULT_TIMEZONE

    var showPassphrasePrompt by remember { mutableStateOf<String?>(null) } // "LOCAL" | "SAF_EXPORT" | "RESTORE"
    var pendingSafExportUri by remember { mutableStateOf<Uri?>(null) }
    var pendingRestoreUri by remember { mutableStateOf<Uri?>(null) }
    var restorePreview by remember { mutableStateOf<Pair<BackupPreviewInfo, ByteArray>?>(null) }
    var restorePassphraseCache by remember { mutableStateOf("") }

    val safExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            pendingSafExportUri = uri
            showPassphrasePrompt = "SAF_EXPORT"
        }
    }

    val safRestoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingRestoreUri = uri
            showPassphrasePrompt = "RESTORE"
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f))) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Warning, contentDescription = null, tint = WarningAmber)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "Local backups on the same phone do not protect against phone theft or hardware damage. Periodically export an encrypted .shopbak file to a USB drive or another phone.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("AES-256-GCM Encrypted Backups", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Automatic daily local backup is active via WorkManager (verified via SQLite integrity checks). Works 100% offline.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(
                        onClick = { showPassphrasePrompt = "LOCAL" },
                        modifier = Modifier.fillMaxWidth().testTag("backup_now_btn")
                    ) {
                        Icon(Icons.Filled.Backup, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Backup Now (App-Private Verified)")
                    }
                    OutlinedButton(
                        onClick = {
                            safExportLauncher.launch("shop_backup_${DateTimeUtils.formatTimestampForFile()}.shopbak")
                        },
                        modifier = Modifier.fillMaxWidth().testTag("export_usb_backup_btn")
                    ) {
                        Icon(Icons.Filled.SdStorage, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Export Encrypted Backup to USB / Phone")
                    }
                    OutlinedButton(
                        onClick = { safRestoreLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth().testTag("restore_backup_btn")
                    ) {
                        Icon(Icons.Filled.Restore, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Restore from Encrypted Backup")
                    }
                }
            }
        }

        item {
            Text("Backup History (${backups.size})", style = MaterialTheme.typography.titleMedium)
        }

        items(backups, key = { it.id }) { b ->
            Card(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(b.backupType, style = MaterialTheme.typography.titleSmall)
                        Text(DateTimeUtils.formatDateTime(b.createdAt, tz), style = MaterialTheme.typography.bodySmall)
                        Text("${b.backupSize / 1024} KB · Schema v${b.backupVersion}", style = MaterialTheme.typography.labelSmall)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.VerifiedUser, contentDescription = null, tint = PaymentCreditGreen)
                        Spacer(Modifier.width(4.dp))
                        Text(b.integrityStatus, style = MaterialTheme.typography.labelSmall, color = PaymentCreditGreen)
                    }
                }
            }
        }
    }

    if (showPassphrasePrompt != null) {
        var pass by remember { mutableStateOf("") }
        val mode = showPassphrasePrompt!!
        AlertDialog(
            onDismissRequest = { showPassphrasePrompt = null },
            title = {
                Text(
                    when (mode) {
                        "RESTORE" -> "Enter Backup Recovery Secret"
                        else -> "Confirm Backup Secret"
                    }
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Encrypted with AES-256-GCM + PBKDF2. Losing the recovery secret makes backups unrecoverable.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = pass,
                        onValueChange = { pass = it },
                        label = { Text("Backup Recovery Secret") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        when (mode) {
                            "LOCAL" -> viewModel.createManualBackup(pass, null)
                            "SAF_EXPORT" -> viewModel.createManualBackup(pass, pendingSafExportUri)
                            "RESTORE" -> pendingRestoreUri?.let { uri ->
                                restorePassphraseCache = pass
                                viewModel.inspectBackupUri(uri, pass, context) { preview, bytes ->
                                    restorePreview = preview to bytes
                                }
                            }
                        }
                        showPassphrasePrompt = null
                    },
                    enabled = pass.length >= 6
                ) { Text("Proceed") }
            },
            dismissButton = { TextButton(onClick = { showPassphrasePrompt = null }) { Text("Cancel") } }
        )
    }

    if (restorePreview != null) {
        val (preview, bytes) = restorePreview!!
        AlertDialog(
            onDismissRequest = { restorePreview = null },
            title = { Text("Confirm Safe Restore") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Backup Verified!", color = PaymentCreditGreen, style = MaterialTheme.typography.titleSmall)
                    Text("Shop: ${preview.shopName}")
                    Text("Created: ${DateTimeUtils.formatDateTime(preview.createdAtUtc, tz)}")
                    Text("Customers: ${preview.customerCount} · Schema v${preview.schemaVersion}")
                    Text(
                        "A safety snapshot of your current live database will be created automatically before restoring.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.confirmRestoreBackup(bytes, restorePassphraseCache)
                        restorePreview = null
                    }
                ) { Text("Restore Now") }
            },
            dismissButton = { TextButton(onClick = { restorePreview = null }) { Text("Cancel") } }
        )
    }
}
