package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.util.DateTimeUtils
import com.example.core.util.MoneyUtils
import com.example.core.util.SearchMatcher
import com.example.ui.ShopViewModel
import com.example.ui.components.EmptyStateCard
import com.example.ui.theme.PaymentCreditGreen
import com.example.ui.theme.UdhaarDebitRed

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomerSharingScreen(viewModel: ShopViewModel) {
    val banner by viewModel.bannerState.collectAsStateWithLifecycle()
    val customers by viewModel.customers.collectAsStateWithLifecycle()
    val shares by viewModel.customerShares.collectAsStateWithLifecycle()
    val outbox by viewModel.syncOutbox.collectAsStateWithLifecycle()
    val history by viewModel.syncHistory.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val tz = settings?.timezone ?: DateTimeUtils.DEFAULT_TIMEZONE
    val clipboard = LocalClipboardManager.current

    var tab by remember { mutableIntStateOf(0) }
    var search by remember { mutableStateOf("") }
    var showNewShareDialog by remember { mutableStateOf(false) }

    val activeCustomers = remember(customers) { customers.filter { it.status == "ACTIVE" } }
    val filteredCustomers = remember(activeCustomers, search) {
        SearchMatcher.search(activeCustomers, search) { c -> listOf(c.name, c.phone) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Google Account Connection Card
        Card(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Customer Statements & Auto-Sync", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Each customer's read-only Excel (.xlsx) statement updates automatically whenever you record Udhaar or payments, ready to send directly to their WhatsApp.",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        banner.googleAccountEmail ?: "Google Sheets: Optional (Not connected)",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (banner.googleAccountEmail != null) PaymentCreditGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (banner.googleAccountEmail == null) {
                        OutlinedButton(
                            onClick = { viewModel.connectGoogleAccount() },
                            modifier = Modifier.testTag("connect_google_btn")
                        ) {
                            Text("Connect Google")
                        }
                    } else {
                        OutlinedButton(onClick = { viewModel.disconnectGoogleAccount() }) {
                            Icon(Icons.Filled.LinkOff, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Disconnect")
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            viewModel.rebuildAllCustomerProtectedExcels()
                            if (banner.googleAccountEmail != null) viewModel.syncNow()
                        },
                        modifier = Modifier.weight(1f).testTag("sync_now_btn")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Refresh All")
                    }
                    Button(
                        onClick = { showNewShareDialog = true },
                        enabled = activeCustomers.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.CloudQueue, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Link Sheet")
                    }
                }
            }
        }

        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("WhatsApp (${activeCustomers.size})") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Sheets (${shares.size})") })
            Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Queue (${outbox.size})") })
            Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text("History (${history.size})") })
        }

        when (tab) {
            0 -> {
                Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("Search customer name or WhatsApp number") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("sharing_customer_search")
                    )
                    if (filteredCustomers.isFuzzyMatchUsed && filteredCustomers.items.isNotEmpty() && search.isNotBlank()) {
                        Text(
                            "Showing closest matches for \"${search.trim()}\"",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    Spacer(Modifier.height(8.dp))

                    if (filteredCustomers.items.isEmpty()) {
                        EmptyStateCard(
                            icon = Icons.Filled.TableChart,
                            title = "No active customers",
                            subtitle = "Add a customer to generate and send read-only Excel statements via WhatsApp."
                        )
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(filteredCustomers.items, key = { it.id }) { c ->
                                val syncedAt = remember(c.id, c.updatedAt, c.balancePaise) {
                                    viewModel.getCustomerExcelLastUpdated(c.id)
                                }
                                Card(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(c.name, style = MaterialTheme.typography.titleMedium)
                                                Text(
                                                    "WhatsApp: ${c.phone}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Text(
                                                MoneyUtils.formatInr(c.balancePaise),
                                                fontWeight = FontWeight.Bold,
                                                color = if (c.balancePaise > 0) UdhaarDebitRed else PaymentCreditGreen
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                                Icon(
                                                    Icons.Filled.Lock,
                                                    contentDescription = "Read-only",
                                                    modifier = Modifier.size(14.dp),
                                                    tint = PaymentCreditGreen
                                                )
                                                Spacer(Modifier.width(4.dp))
                                                Text(
                                                    text = if (syncedAt != null) {
                                                        "Read-only Excel · ${DateTimeUtils.formatDateTime(syncedAt, tz)}"
                                                    } else {
                                                        "Read-only Excel · Auto-generates on send"
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Button(
                                                onClick = { viewModel.shareCustomerExcelToWhatsApp(c.id) },
                                                modifier = Modifier.testTag("wa_share_${c.id}")
                                            ) {
                                                Icon(Icons.Filled.Share, contentDescription = "Send WhatsApp", modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("WhatsApp")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                if (shares.isEmpty()) {
                    EmptyStateCard(
                        icon = Icons.Filled.CloudQueue,
                        title = "No live Google Sheets linked",
                        subtitle = "Optionally link a customer's Google email for a live Viewer-only sheet link, or use the WhatsApp tab for offline Excel sharing."
                    )
                } else {
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(shares, key = { it.id }) { s ->
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(s.customerName, style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            s.sharingStatus,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (s.sharingStatus == "ENABLED") PaymentCreditGreen else UdhaarDebitRed
                                        )
                                    }
                                    Text("Viewer: ${s.googleAccountEmail} (${s.permissionStatus})", style = MaterialTheme.typography.bodySmall)
                                    if (s.lastSuccessfulSyncAt != null) {
                                        Text("Last synced: ${DateTimeUtils.formatDateTime(s.lastSuccessfulSyncAt, tz)}", style = MaterialTheme.typography.labelSmall)
                                    }
                                    if (!s.lastError.isNullOrBlank()) {
                                        Text("Error: ${s.lastError}", style = MaterialTheme.typography.labelSmall, color = UdhaarDebitRed)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        TextButton(onClick = { viewModel.shareCustomerSheetLinkToWhatsApp(s.customerId, s.spreadsheetUrl) }) {
                                            Text("WhatsApp Link")
                                        }
                                        TextButton(onClick = { viewModel.shareCustomerExcelToWhatsApp(s.customerId) }) {
                                            Text("WhatsApp Excel")
                                        }
                                        TextButton(onClick = { clipboard.setText(AnnotatedString(s.spreadsheetUrl)) }) {
                                            Text("Copy")
                                        }
                                        if (s.sharingStatus == "ENABLED") {
                                            TextButton(onClick = { viewModel.revokeCustomerSharing(s.customerId) }) {
                                                Text("Revoke", color = UdhaarDebitRed)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            2 -> {
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(outbox, key = { it.id }) { item ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(item.eventType, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        item.syncStatus,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = when (item.syncStatus) {
                                            "COMPLETED" -> PaymentCreditGreen
                                            "FAILED_PERMANENT", "FAILED_TRANSIENT" -> UdhaarDebitRed
                                            else -> MaterialTheme.colorScheme.primary
                                        }
                                    )
                                }
                                Text("Retries: ${item.retryCount} · ${DateTimeUtils.formatDateTime(item.updatedAt, tz)}", style = MaterialTheme.typography.labelSmall)
                                if (!item.lastError.isNullOrBlank()) {
                                    Text(item.lastError, style = MaterialTheme.typography.labelSmall, color = UdhaarDebitRed)
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(history, key = { it.id }) { h ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(h.operation, style = MaterialTheme.typography.titleSmall)
                                    Text(h.status, style = MaterialTheme.typography.labelSmall)
                                }
                                Text(DateTimeUtils.formatDateTime(h.completedAt, tz), style = MaterialTheme.typography.labelSmall)
                                if (!h.errorMessage.isNullOrBlank()) {
                                    Text(h.errorMessage, style = MaterialTheme.typography.labelSmall, color = UdhaarDebitRed)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewShareDialog) {
        val active = activeCustomers
        var custId by remember { mutableStateOf(active.firstOrNull()?.id.orEmpty()) }
        var exp by remember { mutableStateOf(false) }
        var custSearch by remember { mutableStateOf("") }
        var email by remember { mutableStateOf(active.firstOrNull()?.email.orEmpty()) }
        val filteredDialogCusts = remember(active, custSearch) {
            SearchMatcher.search(active, custSearch) { c -> listOf(c.name, c.phone) }.items
        }

        AlertDialog(
            onDismissRequest = { showNewShareDialog = false },
            title = { Text("Enable Live Read-Only Google Sheet") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExposedDropdownMenuBox(expanded = exp, onExpandedChange = { exp = it }) {
                        OutlinedTextField(
                            value = active.firstOrNull { it.id == custId }?.name ?: "Select Customer",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Customer") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = exp) },
                            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = exp, onDismissRequest = { exp = false }) {
                            OutlinedTextField(
                                value = custSearch,
                                onValueChange = { custSearch = it },
                                placeholder = { Text("Search name or phone…") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                            filteredDialogCusts.take(25).forEach { c ->
                                DropdownMenuItem(
                                    text = { Text("${c.name} (${c.phone})") },
                                    onClick = {
                                        custId = c.id
                                        if (!c.email.isNullOrBlank()) email = c.email
                                        exp = false
                                        custSearch = ""
                                    }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text("Customer Google Email *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Grants read-only 'reader' permission to this customer only. When updated in-app, their sheet auto-updates; you can also send the static protected .xlsx directly on WhatsApp.",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.enableCustomerSharing(custId, email)
                        showNewShareDialog = false
                    },
                    enabled = custId.isNotBlank() && email.isNotBlank()
                ) { Text("Create & Share") }
            },
            dismissButton = { TextButton(onClick = { showNewShareDialog = false }) { Text("Cancel") } }
        )
    }
}
