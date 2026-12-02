package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.security.EmployeePermissions
import com.example.core.util.DateTimeUtils
import com.example.data.export.ImportedSpreadsheetPreview
import com.example.domain.model.AuditVerificationResult
import com.example.domain.model.OverpaymentPolicy
import com.example.ui.ShopViewModel
import com.example.ui.theme.PaymentCreditGreen
import com.example.ui.theme.UdhaarDebitRed

@Composable
fun SettingsScreen(viewModel: ShopViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val biometricEnabled by viewModel.biometricEnabled.collectAsStateWithLifecycle()
    val obscureRecents by viewModel.obscureRecents.collectAsStateWithLifecycle()
    val auditLogs by viewModel.auditLogs.collectAsStateWithLifecycle()
    val users by viewModel.activeUsers.collectAsStateWithLifecycle()
    val securityStatus by viewModel.deviceSecurityStatus.collectAsStateWithLifecycle()

    val tz = settings?.timezone ?: DateTimeUtils.DEFAULT_TIMEZONE
    var tab by remember { mutableIntStateOf(0) }
    var auditResult by remember { mutableStateOf<AuditVerificationResult?>(null) }
    var importPreview by remember { mutableStateOf<ImportedSpreadsheetPreview?>(null) }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importProductsPreview(uri) { preview -> importPreview = preview }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Shop") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Security") })
            Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Audit Log") })
            Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text("Team") })
        }

        when (tab) {
            0 -> {
                var shopName by remember(settings) { mutableStateOf(settings?.shopName.orEmpty()) }
                var address by remember(settings) { mutableStateOf(settings?.shopAddress.orEmpty()) }
                var phone by remember(settings) { mutableStateOf(settings?.shopPhone.orEmpty()) }
                var email by remember(settings) { mutableStateOf(settings?.shopEmail.orEmpty()) }
                var prefix by remember(settings) { mutableStateOf(settings?.invoicePrefix ?: "INV") }
                var timezone by remember(settings) { mutableStateOf(settings?.timezone ?: DateTimeUtils.DEFAULT_TIMEZONE) }

                val taxCfg = remember(settings) { viewModel.container.authRepo.parseTaxConfig(settings) }
                val policyCfg = remember(settings) { viewModel.container.authRepo.parseShopPolicyConfig(settings) }
                val backupCfg = remember(settings) { viewModel.container.authRepo.parseBackupConfig(settings) }

                var taxEnabled by remember(taxCfg) { mutableStateOf(taxCfg.enabled) }
                var taxRateStr by remember(taxCfg) { mutableStateOf((taxCfg.defaultRateBps / 100.0).toString()) }
                var taxLabel by remember(taxCfg) { mutableStateOf(taxCfg.label) }
                var allowNegative by remember(policyCfg) { mutableStateOf(policyCfg.allowNegativeStock) }
                var overpay by remember(policyCfg) { mutableStateOf(policyCfg.overpaymentPolicy) }
                var themeMode by remember(policyCfg) { mutableStateOf(policyCfg.themeMode) }

                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item { Text("Shop Profile", style = MaterialTheme.typography.titleMedium) }
                    item { OutlinedTextField(value = shopName, onValueChange = { shopName = it }, label = { Text("Shop Name") }, modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone") }, modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email") }, modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Address") }, modifier = Modifier.fillMaxWidth()) }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = prefix, onValueChange = { prefix = it }, label = { Text("Invoice Prefix") }, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = timezone, onValueChange = { timezone = it }, label = { Text("Timezone") }, modifier = Modifier.weight(1f))
                        }
                    }
                    item {
                        Button(
                            onClick = { viewModel.updateShopProfile(shopName, address, phone, email, prefix, timezone) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Save Shop Profile") }
                    }
                    item { HorizontalDivider() }
                    item { Text("Tax, Stock & Theme Policies", style = MaterialTheme.typography.titleMedium) }
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Enable Configurable Tax")
                            Switch(checked = taxEnabled, onCheckedChange = { taxEnabled = it })
                        }
                    }
                    if (taxEnabled) {
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(value = taxLabel, onValueChange = { taxLabel = it }, label = { Text("Tax Label") }, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = taxRateStr, onValueChange = { taxRateStr = it }, label = { Text("Rate %") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                            }
                        }
                    }
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Allow Negative Stock Default")
                            Switch(checked = allowNegative, onCheckedChange = { allowNegative = it })
                        }
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = overpay == OverpaymentPolicy.CREDIT_ADVANCE,
                                onClick = { overpay = OverpaymentPolicy.CREDIT_ADVANCE },
                                label = { Text("Allow Advance Credit") }
                            )
                            FilterChip(
                                selected = overpay == OverpaymentPolicy.BLOCK_OVERPAYMENT,
                                onClick = { overpay = OverpaymentPolicy.BLOCK_OVERPAYMENT },
                                label = { Text("Block Overpay") }
                            )
                        }
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("SYSTEM" to "System", "LIGHT" to "Light", "DARK" to "Dark").forEach { (k, label) ->
                                FilterChip(selected = themeMode == k, onClick = { themeMode = k }, label = { Text(label) })
                            }
                        }
                    }
                    item {
                        Button(
                            onClick = {
                                val bps = ((taxRateStr.toDoubleOrNull() ?: 0.0) * 100).toInt()
                                viewModel.updatePolicies(
                                    taxCfg.copy(enabled = taxEnabled, defaultRateBps = bps, label = taxLabel),
                                    policyCfg.copy(allowNegativeStock = allowNegative, overpaymentPolicy = overpay, themeMode = themeMode),
                                    backupCfg
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Save Policies & Theme") }
                    }
                    item { HorizontalDivider() }
                    item {
                        OutlinedButton(
                            onClick = { importLauncher.launch(arrayOf("text/*", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Import Products from CSV / XLSX") }
                    }
                }
            }

            1 -> {
                var curPin by remember { mutableStateOf("") }
                var newPin by remember { mutableStateOf("") }
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Device Security & Privacy", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    if (securityStatus.isPotentiallyCompromised) "Warning: ${securityStatus.reasons.joinToString()}" else "SQLCipher AES-256 + Android Keystore active.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Biometric Unlock")
                                    Switch(checked = biometricEnabled, onCheckedChange = { viewModel.setBiometricEnabled(it) })
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Hide Screen in App Switcher")
                                    Switch(checked = obscureRecents, onCheckedChange = { viewModel.setObscureRecents(it) })
                                }
                            }
                        }
                    }
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Change Owner PIN", style = MaterialTheme.typography.titleMedium)
                                OutlinedTextField(value = curPin, onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) curPin = it }, label = { Text("Current PIN") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(value = newPin, onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) newPin = it }, label = { Text("New PIN (4–8 digits)") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth())
                                Button(
                                    onClick = { viewModel.changePin(curPin, newPin); curPin = ""; newPin = "" },
                                    enabled = curPin.length >= 4 && newPin.length in 4..8,
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("Update PIN") }
                            }
                        }
                    }
                }
            }

            2 -> {
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Button(
                            onClick = { viewModel.verifyAuditChain { auditResult = it } },
                            modifier = Modifier.fillMaxWidth().testTag("verify_audit_chain_btn")
                        ) { Text("Verify Hash Chain & HMAC Integrity") }
                    }
                    if (auditResult != null) {
                        item {
                            val r = auditResult!!
                            Card(Modifier.fillMaxWidth()) {
                                Text(
                                    if (r.isValid) "Audit Chain Valid (${r.totalChecked} tamper-evident records verified)"
                                    else "CRITICAL WARNING: ${r.failureReason}",
                                    color = if (r.isValid) PaymentCreditGreen else UdhaarDebitRed,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }
                    items(auditLogs, key = { it.id }) { log ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("#${log.sequenceNumber} · ${log.eventType}", style = MaterialTheme.typography.titleSmall)
                                    Text(DateTimeUtils.formatDateTime(log.createdAt, tz), style = MaterialTheme.typography.labelSmall)
                                }
                                Text(log.eventData, style = MaterialTheme.typography.bodySmall)
                                Text("Hash: ${log.currentHash.take(24)}…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            else -> {
                var showAddEmp by remember { mutableStateOf(false) }
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Button(onClick = { showAddEmp = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("Add Future-Ready Employee Account")
                        }
                    }
                    items(users, key = { it.id }) { u ->
                        Card(Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column {
                                    Text(u.name, style = MaterialTheme.typography.titleMedium)
                                    Text(u.role, style = MaterialTheme.typography.bodySmall)
                                }
                                Text(u.status, style = MaterialTheme.typography.labelSmall, color = PaymentCreditGreen)
                            }
                        }
                    }
                }
                if (showAddEmp) {
                    var empName by remember { mutableStateOf("") }
                    var empPin by remember { mutableStateOf("") }
                    AlertDialog(
                        onDismissRequest = { showAddEmp = false },
                        title = { Text("Add Employee") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(value = empName, onValueChange = { empName = it }, label = { Text("Employee Name *") }, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(value = empPin, onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) empPin = it }, label = { Text("Employee PIN *") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth())
                                Text("Employees can record sales/payments but cannot delete transactions, restore backups, or change security settings.", style = MaterialTheme.typography.labelSmall)
                            }
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    viewModel.createEmployee(empName, empPin, EmployeePermissions())
                                    showAddEmp = false
                                },
                                enabled = empName.isNotBlank() && empPin.length in 4..8
                            ) { Text("Create") }
                        },
                        dismissButton = { TextButton(onClick = { showAddEmp = false }) { Text("Cancel") } }
                    )
                }
            }
        }
    }

    if (importPreview != null) {
        val p = importPreview!!
        AlertDialog(
            onDismissRequest = { importPreview = null },
            title = { Text("Preview Product Import (${p.rows.size} rows)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Expected columns: Name, SKU, Barcode, Unit, BuyPrice, SellPrice, OpeningStock", style = MaterialTheme.typography.labelSmall)
                    if (p.warnings.isNotEmpty()) {
                        Text("Sanitized warnings: ${p.warnings.joinToString()}", color = UdhaarDebitRed, style = MaterialTheme.typography.labelSmall)
                    }
                    p.rows.take(5).forEach { r ->
                        Text("• ${r.joinToString(" | ")}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.commitImportedProducts(p)
                    importPreview = null
                }) { Text("Confirm Import") }
            },
            dismissButton = { TextButton(onClick = { importPreview = null }) { Text("Cancel") } }
        )
    }
}
