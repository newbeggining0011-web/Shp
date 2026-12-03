package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.core.util.MoneyUtils
import com.example.core.util.SearchMatcher
import com.example.data.export.ImportedKhatabookEntryType
import com.example.data.export.ParsedKhatabookEntry
import com.example.data.local.dao.CustomerBalanceRow
import com.example.domain.model.PaymentMethod
import com.example.ui.ShopViewModel
import com.example.ui.theme.PaymentCreditGreen
import com.example.ui.theme.UdhaarDebitRed
import com.example.ui.theme.WarningAmber
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportKhatabookDialog(
    viewModel: ShopViewModel,
    customers: List<CustomerBalanceRow>,
    initialCustomerId: String?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var selectedCustomerId by remember { mutableStateOf(initialCustomerId ?: customers.firstOrNull()?.id.orEmpty()) }
    var customerSearch by remember { mutableStateOf("") }
    var customerDropdown by remember { mutableStateOf(false) }

    val filteredCustomers = remember(customers, customerSearch) {
        SearchMatcher.search(customers, customerSearch) { c -> listOf(c.name, c.phone) }.items
    }
    val selectedCustomer = customers.firstOrNull { it.id == selectedCustomerId }

    var isParsing by remember { mutableStateOf(false) }
    var sourceLabel by remember { mutableStateOf("") }
    var rawText by remember { mutableStateOf("") }
    var showRawTextEditor by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var paymentMethod by remember { mutableStateOf(PaymentMethod.CASH) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    val parsedEntries = remember { mutableStateListOf<ParsedKhatabookEntry>() }

    fun applyParseResult(label: String, text: String, entries: List<ParsedKhatabookEntry>, warnings: List<String>) {
        sourceLabel = label
        rawText = text
        parsedEntries.clear()
        parsedEntries.addAll(entries)
        statusMessage = warnings.firstOrNull() ?: if (entries.isEmpty()) {
            "No automatic entries matched. Use '+ Add Row' or edit Raw Text below."
        } else {
            "Extracted ${entries.size} entry row(s) from $label"
        }
        isParsing = false
    }

    fun startParseUri(uri: Uri, forcedKind: String?) {
        isParsing = true
        statusMessage = null
        viewModel.parseKhatabookUri(
            uri = uri,
            forcedKind = forcedKind,
            onResult = { res ->
                applyParseResult(res.sourceLabel, res.rawExtractedText, res.entries, res.warnings)
            },
            onError = { err ->
                isParsing = false
                statusMessage = err
            }
        )
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) startParseUri(uri, "IMAGE")
    }

    val pdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) startParseUri(uri, "PDF")
    }

    val excelLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) startParseUri(uri, "EXCEL")
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { saved ->
        val uri = pendingCameraUri
        if (saved && uri != null) {
            startParseUri(uri, "IMAGE")
        }
    }

    fun launchCameraCapture() {
        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val photoFile = File(exportsDir, "khatabook_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
        pendingCameraUri = uri
        cameraLauncher.launch(uri)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCameraCapture()
        } else {
            statusMessage = "Camera permission denied. You can still pick a gallery photo, PDF, or Excel file."
        }
    }

    val selectedRows = parsedEntries.filter { it.selected && it.amountPaise > 0L }
    val totalUdhaarPaise = selectedRows.filter { it.type == ImportedKhatabookEntryType.UDHAAR }.sumOf { it.amountPaise }
    val totalPayPaise = selectedRows.filter { it.type == ImportedKhatabookEntryType.PAYMENT }.sumOf { it.amountPaise }
    val hasSelectedPayments = selectedRows.any { it.type == ImportedKhatabookEntryType.PAYMENT }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import Physical Khatabook") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (customers.size > 1) {
                    ExposedDropdownMenuBox(expanded = customerDropdown, onExpandedChange = { customerDropdown = it }) {
                        OutlinedTextField(
                            value = selectedCustomer?.let { "${it.name} (${MoneyUtils.formatInr(it.balancePaise)})" } ?: "Select Customer",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Customer Account *") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = customerDropdown) },
                            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = customerDropdown, onDismissRequest = { customerDropdown = false }) {
                            OutlinedTextField(
                                value = customerSearch,
                                onValueChange = { customerSearch = it },
                                placeholder = { Text("Search name or phone (typo-tolerant)") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                            filteredCustomers.take(25).forEach { c ->
                                DropdownMenuItem(
                                    text = { Text("${c.name} · ${c.phone}") },
                                    onClick = {
                                        selectedCustomerId = c.id
                                        customerDropdown = false
                                        customerSearch = ""
                                    }
                                )
                            }
                        }
                    }
                } else if (selectedCustomer != null) {
                    Text(
                        "Importing for: ${selectedCustomer.name} (${selectedCustomer.phone})",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Text(
                    "Choose photo, PDF, Excel/CSV, or paste lines from your physical book:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Source Picker Chips/Buttons
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        OutlinedButton(
                            onClick = {
                                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                                    PackageManager.PERMISSION_GRANTED
                                if (granted) launchCameraCapture()
                                else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            },
                            modifier = Modifier.testTag("khata_import_camera_btn")
                        ) {
                            Icon(Icons.Filled.CameraAlt, contentDescription = "Camera", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Photo")
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = {
                                galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            modifier = Modifier.testTag("khata_import_gallery_btn")
                        ) {
                            Icon(Icons.Filled.Image, contentDescription = "Gallery", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Gallery")
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = { pdfLauncher.launch(arrayOf("application/pdf")) },
                            modifier = Modifier.testTag("khata_import_pdf_btn")
                        ) {
                            Icon(Icons.Filled.PictureAsPdf, contentDescription = "PDF", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("PDF")
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = {
                                excelLauncher.launch(
                                    arrayOf(
                                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                        "text/csv",
                                        "text/comma-separated-values",
                                        "application/vnd.ms-excel",
                                        "*/*"
                                    )
                                )
                            },
                            modifier = Modifier.testTag("khata_import_excel_btn")
                        ) {
                            Icon(Icons.Filled.TableChart, contentDescription = "Excel or CSV", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Excel/CSV")
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = { showRawTextEditor = !showRawTextEditor },
                            modifier = Modifier.testTag("khata_import_text_btn")
                        ) {
                            Icon(Icons.Filled.EditNote, contentDescription = "Paste Text", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Text")
                        }
                    }
                }

                if (isParsing) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Scanning & extracting khatabook rows…", style = MaterialTheme.typography.bodySmall)
                    }
                }

                val statusMsg = statusMessage
                if (!statusMsg.isNullOrBlank()) {
                    Text(
                        statusMsg,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (parsedEntries.isEmpty()) WarningAmber else PaymentCreditGreen
                    )
                }

                if (showRawTextEditor) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = rawText,
                            onValueChange = { rawText = it },
                            label = { Text("Paste or edit lines (e.g. 12/05 Sugar & Oil 450)") },
                            minLines = 3,
                            maxLines = 5,
                            modifier = Modifier.fillMaxWidth().testTag("khata_import_raw_text")
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    val res = viewModel.reparseKhatabookText(rawText, sourceLabel.ifBlank { "Text Entry" })
                                    applyParseResult(res.sourceLabel, res.rawExtractedText, res.entries, res.warnings)
                                },
                                enabled = rawText.isNotBlank()
                            ) {
                                Icon(Icons.Filled.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Extract Rows")
                            }
                            TextButton(onClick = { showRawTextEditor = false }) { Text("Hide") }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Preview Rows (${selectedRows.size}/${parsedEntries.size})",
                        style = MaterialTheme.typography.titleSmall
                    )
                    TextButton(
                        onClick = {
                            val now = System.currentTimeMillis()
                            val dateFmt = SimpleDateFormat("dd MMM yyyy", Locale.US)
                            parsedEntries.add(
                                ParsedKhatabookEntry(
                                    id = UUID.randomUUID().toString(),
                                    selected = true,
                                    dateMillis = now,
                                    dateDisplay = dateFmt.format(now),
                                    description = "Khatabook Entry #${parsedEntries.size + 1}",
                                    type = ImportedKhatabookEntryType.UDHAAR,
                                    amountPaise = 0L
                                )
                            )
                        }
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "Add row", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(2.dp))
                        Text("Add Row")
                    }
                }

                if (parsedEntries.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 240.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemsIndexed(parsedEntries, key = { _, item -> item.id }) { idx, item ->
                            var amountText by remember(item.id) {
                                mutableStateOf(
                                    if (item.amountPaise > 0L) MoneyUtils.formatPlainDecimal(item.amountPaise) else ""
                                )
                            }
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                )
                            ) {
                                Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = item.selected,
                                            onCheckedChange = { checked ->
                                                parsedEntries[idx] = item.copy(selected = checked)
                                            }
                                        )
                                        Text(
                                            item.dateDisplay,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.weight(1f)
                                        )
                                        FilterChip(
                                            selected = item.type == ImportedKhatabookEntryType.UDHAAR,
                                            onClick = {
                                                val nextType = if (item.type == ImportedKhatabookEntryType.UDHAAR) {
                                                    ImportedKhatabookEntryType.PAYMENT
                                                } else ImportedKhatabookEntryType.UDHAAR
                                                parsedEntries[idx] = item.copy(type = nextType)
                                            },
                                            label = {
                                                Text(
                                                    if (item.type == ImportedKhatabookEntryType.UDHAAR) "Udhaar (+)" else "Pay (-)",
                                                    color = if (item.type == ImportedKhatabookEntryType.UDHAAR) UdhaarDebitRed else PaymentCreditGreen,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        )
                                        IconButton(
                                            onClick = { parsedEntries.removeAt(idx) },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(Icons.Filled.DeleteOutline, contentDescription = "Remove row", modifier = Modifier.size(18.dp))
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedTextField(
                                            value = item.description,
                                            onValueChange = { parsedEntries[idx] = item.copy(description = it) },
                                            label = { Text("Description") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1.4f)
                                        )
                                        OutlinedTextField(
                                            value = amountText,
                                            onValueChange = { raw ->
                                                amountText = raw
                                                val p = MoneyUtils.parseRupeesToPaise(raw) ?: 0L
                                                parsedEntries[idx] = item.copy(amountPaise = p)
                                            },
                                            label = { Text("₹ Amt") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            singleLine = true,
                                            modifier = Modifier.weight(0.9f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (hasSelectedPayments) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Pay Mode:", style = MaterialTheme.typography.labelSmall)
                        listOf(PaymentMethod.CASH, PaymentMethod.UPI, PaymentMethod.BANK_TRANSFER).forEach { m ->
                            FilterChip(
                                selected = paymentMethod == m,
                                onClick = { paymentMethod = m },
                                label = { Text(m.label) }
                            )
                        }
                    }
                }

                if (selectedRows.isNotEmpty()) {
                    HorizontalDivider()
                    Text(
                        "Total +Udhaar: ${MoneyUtils.formatInr(totalUdhaarPaise)} · -Pay: ${MoneyUtils.formatInr(totalPayPaise)}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    viewModel.commitKhatabookEntries(selectedCustomerId, parsedEntries.toList(), paymentMethod)
                    onDismiss()
                },
                enabled = selectedCustomerId.isNotBlank() && selectedRows.isNotEmpty() && !isParsing,
                modifier = Modifier.testTag("confirm_khatabook_import_btn")
            ) {
                Text("Import (${selectedRows.size})")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
