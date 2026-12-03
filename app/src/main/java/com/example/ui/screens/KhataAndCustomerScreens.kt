package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.util.DateTimeUtils
import com.example.core.util.MoneyUtils
import com.example.core.util.SearchMatcher
import com.example.data.export.TableExportSpec
import com.example.data.local.dao.CustomerBalanceRow
import com.example.data.local.dao.CustomerShareWithCustomerRow
import com.example.data.local.entity.CustomerEntity
import com.example.data.local.entity.CustomerTransactionEntity
import com.example.domain.AccountingEngine
import com.example.domain.model.PaymentMethod
import com.example.ui.ShopViewModel
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ExportActionRow
import com.example.ui.components.MoneyText
import com.example.ui.theme.PaymentCreditGreen
import com.example.ui.theme.UdhaarDebitRed
import com.example.ui.theme.WarningAmber

@Composable
fun KhataScreen(
    viewModel: ShopViewModel,
    customers: List<CustomerBalanceRow>,
    onOpenCustomerDetail: (String) -> Unit,
    onAddUdhaar: (customerId: String, amountPaise: Long, desc: String, notes: String) -> Unit,
    onReceivePayment: (customerId: String, amountPaise: Long, method: PaymentMethod, ref: String, notes: String) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var onlyOutstanding by remember { mutableStateOf(true) }
    var showUdhaarDialog by remember { mutableStateOf(false) }
    var showPayDialog by remember { mutableStateOf(false) }
    var showImportBookDialog by remember { mutableStateOf(false) }
    var preselectedCustomerId by remember { mutableStateOf<String?>(null) }

    val activeCustomers = remember(customers) { customers.filter { it.status == "ACTIVE" } }
    val totalReceivable = remember(customers) { customers.sumOf { it.balancePaise.coerceAtLeast(0L) } }

    val searchResult = remember(customers, search, onlyOutstanding) {
        val base = customers.filter { c -> !onlyOutstanding || c.balancePaise != 0L }
        SearchMatcher.search(base, search) { c -> listOf(c.name, c.phone) }
    }
    val filtered = searchResult.items

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(10.dp))
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Total Customer Udhaar Receivable", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(4.dp))
                MoneyText(paise = totalReceivable, large = true, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { preselectedCustomerId = activeCustomers.firstOrNull()?.id; showUdhaarDialog = true },
                        enabled = activeCustomers.isNotEmpty(),
                        modifier = Modifier.weight(1f).testTag("khata_add_udhaar_btn")
                    ) {
                        Icon(Icons.Filled.AccountBalanceWallet, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Add Udhaar")
                    }
                    OutlinedButton(
                        onClick = { preselectedCustomerId = activeCustomers.firstOrNull()?.id; showPayDialog = true },
                        enabled = activeCustomers.isNotEmpty(),
                        modifier = Modifier.weight(1f).testTag("khata_receive_pay_btn")
                    ) {
                        Icon(Icons.Filled.Payments, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Receive Pay")
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = { Text("Search customer name or mobile") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("khata_search_input")
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = onlyOutstanding,
                onClick = { onlyOutstanding = true },
                label = { Text("Outstanding") }
            )
            FilterChip(
                selected = !onlyOutstanding,
                onClick = { onlyOutstanding = false },
                label = { Text("All Ledgers") }
            )
        }

        if (searchResult.isFuzzyMatchUsed && filtered.isNotEmpty() && search.isNotBlank()) {
            Text(
                "Showing closest matches for \"${search.trim()}\"",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }

        if (filtered.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Filled.AccountBalanceWallet,
                title = "No matching Khata ledgers",
                subtitle = "Add a customer first, then record Udhaar credit or payments offline."
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.id }) { cust ->
                    Card(
                        onClick = { onOpenCustomerDetail(cust.id) },
                        modifier = Modifier.fillMaxWidth().testTag("khata_customer_${cust.id}")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(cust.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    cust.phone + if (cust.status != "ACTIVE") " · ${cust.status}" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                MoneyText(
                                    paise = cust.balancePaise,
                                    color = when {
                                        cust.balancePaise > 0L -> UdhaarDebitRed
                                        cust.balancePaise < 0L -> PaymentCreditGreen
                                        else -> MaterialTheme.colorScheme.onSurface
                                    }
                                )
                                Text(
                                    when {
                                        cust.balancePaise > 0L -> "To Receive"
                                        cust.balancePaise < 0L -> "Advance"
                                        else -> "Settled"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showUdhaarDialog) {
        AddUdhaarDialog(
            customers = activeCustomers,
            initialCustomerId = preselectedCustomerId,
            onOpenImportBook = { selectedCid ->
                preselectedCustomerId = selectedCid
                showUdhaarDialog = false
                showImportBookDialog = true
            },
            onConfirm = { cid, amount, desc, notes ->
                onAddUdhaar(cid, amount, desc, notes)
                showUdhaarDialog = false
            },
            onDismiss = { showUdhaarDialog = false }
        )
    }

    if (showImportBookDialog) {
        ImportKhatabookDialog(
            viewModel = viewModel,
            customers = activeCustomers,
            initialCustomerId = preselectedCustomerId,
            onDismiss = { showImportBookDialog = false }
        )
    }

    if (showPayDialog) {
        ReceivePaymentDialog(
            customers = activeCustomers,
            initialCustomerId = preselectedCustomerId,
            onConfirm = { cid, amount, method, ref, notes ->
                onReceivePayment(cid, amount, method, ref, notes)
                showPayDialog = false
            },
            onDismiss = { showPayDialog = false }
        )
    }
}

@Composable
fun CustomersScreen(
    viewModel: ShopViewModel,
    customers: List<CustomerBalanceRow>,
    onOpenCustomerDetail: (String) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var showInactive by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showMergeDialog by remember { mutableStateOf(false) }

    val searchResult = remember(customers, search, showInactive) {
        val base = customers.filter { c -> if (showInactive) true else c.status == "ACTIVE" }
        SearchMatcher.search(base, search) { c -> listOf(c.name, c.phone, c.email.orEmpty()) }
    }
    val filtered = searchResult.items

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                modifier = Modifier.testTag("add_customer_fab")
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Add Customer")
            }
        }
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search customers by name or mobile") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("customers_search_input")
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Show inactive", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.width(8.dp))
                    Switch(checked = showInactive, onCheckedChange = { showInactive = it })
                }
                if (customers.size >= 2) {
                    TextButton(onClick = { showMergeDialog = true }) {
                        Icon(Icons.Filled.MergeType, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Merge")
                    }
                }
            }

            if (searchResult.isFuzzyMatchUsed && filtered.isNotEmpty() && search.isNotBlank()) {
                Text(
                    "Showing closest matches for \"${search.trim()}\"",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            }

            if (filtered.isEmpty()) {
                EmptyStateCard(
                    icon = Icons.Filled.Person,
                    title = "No customers yet",
                    subtitle = "Create customer profiles with opening balances to track Udhaar and statements offline.",
                    actionLabel = "Add Customer",
                    onAction = { showAddDialog = true }
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 84.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filtered, key = { it.id }) { c ->
                        Card(
                            onClick = { onOpenCustomerDetail(c.id) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(c.name, style = MaterialTheme.typography.titleMedium)
                                    Text(c.phone, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (!c.email.isNullOrBlank()) {
                                        Text(c.email, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    MoneyText(
                                        paise = c.balancePaise,
                                        color = if (c.balancePaise > 0) UdhaarDebitRed else PaymentCreditGreen
                                    )
                                    Text(c.status, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        CustomerEditorDialog(
            title = "New Customer",
            viewModel = viewModel,
            existing = null,
            onSave = { name, phone, email, address, notes, openingPaise ->
                viewModel.addCustomer(name, phone, email, address, notes, openingPaise)
                showAddDialog = false
            },
            onDismiss = { showAddDialog = false }
        )
    }

    if (showMergeDialog) {
        MergeCustomerDialog(
            customers = customers.filter { it.status == "ACTIVE" },
            onMerge = { source, target ->
                viewModel.mergeCustomers(source, target)
                showMergeDialog = false
            },
            onDismiss = { showMergeDialog = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomerDetailScreen(
    customerId: String,
    viewModel: ShopViewModel,
    shares: List<CustomerShareWithCustomerRow>,
    onBack: () -> Unit
) {
    val customerRow by viewModel.observeCustomer(customerId).collectAsStateWithLifecycle(initialValue = null)
    val rawLedger by viewModel.observeCustomerLedger(customerId).collectAsStateWithLifecycle(initialValue = emptyList())
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val tz = settings?.timezone ?: DateTimeUtils.DEFAULT_TIMEZONE

    var txFilter by remember { mutableStateOf("ALL") }
    var showEditDialog by remember { mutableStateOf(false) }
    var showUdhaarDialog by remember { mutableStateOf(false) }
    var showImportBookDialog by remember { mutableStateOf(false) }
    var showPayDialog by remember { mutableStateOf(false) }
    var showShareDialog by remember { mutableStateOf(false) }
    var txToReverse by remember { mutableStateOf<CustomerTransactionEntity?>(null) }

    val customer = customerRow
    val share = shares.firstOrNull { it.customerId == customerId }

    val ledgerWithBalances = remember(customer, rawLedger) {
        if (customer == null) emptyList()
        else AccountingEngine.computeRunningBalances(customer.openingBalancePaise, rawLedger)
    }

    val filteredRows = remember(ledgerWithBalances, txFilter) {
        val list = when (txFilter) {
            "SALES" -> ledgerWithBalances.filter { it.transaction.transactionType in setOf("CREDIT_SALE", "MANUAL_UDHAAR") }
            "PAYMENTS" -> ledgerWithBalances.filter { it.transaction.transactionType.contains("PAYMENT") && it.transaction.transactionType != "PAYMENT_REVERSAL" }
            "REVERSALS" -> ledgerWithBalances.filter { it.transaction.status == "REVERSED" || it.transaction.transactionType.contains("REVERSAL") || it.transaction.transactionType.contains("CORRECTION") }
            else -> ledgerWithBalances
        }
        list.reversed() // newest first in UI while running balance stays chronological
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(customer?.name ?: "Customer Ledger") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (customer != null) {
                        IconButton(onClick = { showEditDialog = true }) {
                            Icon(Icons.Filled.Edit, contentDescription = "Edit Customer")
                        }
                    }
                }
            )
        }
    ) { inner ->
        if (customer == null) {
            Column(modifier = Modifier.padding(inner).padding(16.dp)) {
                Text("Loading customer profile...")
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(inner),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(customer.phone, style = MaterialTheme.typography.bodyMedium)
                                if (!customer.email.isNullOrBlank()) {
                                    Text(customer.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("Outstanding Balance", style = MaterialTheme.typography.labelSmall)
                                MoneyText(
                                    paise = customer.balancePaise,
                                    large = true,
                                    color = if (customer.balancePaise > 0) UdhaarDebitRed else PaymentCreditGreen
                                )
                            }
                        }
                        HorizontalDivider()
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Opening: ${MoneyUtils.formatInr(customer.openingBalancePaise)}", style = MaterialTheme.typography.labelSmall)
                            Text("Debits: ${MoneyUtils.formatInr(customer.totalDebitsPaise)}", style = MaterialTheme.typography.labelSmall)
                            Text("Credits: ${MoneyUtils.formatInr(customer.totalCreditsPaise)}", style = MaterialTheme.typography.labelSmall)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { showUdhaarDialog = true },
                                enabled = customer.status == "ACTIVE",
                                modifier = Modifier.weight(1f)
                            ) { Text("Add Udhaar") }
                            OutlinedButton(
                                onClick = { showPayDialog = true },
                                enabled = customer.status == "ACTIVE",
                                modifier = Modifier.weight(1f)
                            ) { Text("Receive Pay") }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AssistChip(
                                onClick = { showShareDialog = true },
                                label = {
                                    Text(
                                        when (share?.sharingStatus) {
                                            "ENABLED" -> "Sheets Viewer: ${share.googleAccountEmail}"
                                            "REVOKED" -> "Sheet Access Revoked"
                                            else -> "Share Google Sheet (Read-Only)"
                                        }
                                    )
                                },
                                leadingIcon = { Icon(Icons.Filled.CloudQueue, contentDescription = null) }
                            )
                            TextButton(
                                onClick = { viewModel.toggleCustomerStatus(customer.id, customer.status != "ACTIVE") }
                            ) {
                                Text(if (customer.status == "ACTIVE") "Deactivate" else "Activate")
                            }
                        }
                    }
                }
            }

            // Offline Statement Exports (PDF / XLSX / CSV / Print)
            item {
                val buildSpec = {
                    TableExportSpec(
                        title = "${settings?.shopName ?: "Shop Manager"} — Customer Statement",
                        subtitleLines = listOf(
                            "Customer: ${customer.name} (${customer.phone})",
                            "Generated: ${DateTimeUtils.formatDateTime(System.currentTimeMillis(), tz)} · Currency: INR (₹)",
                            "Opening Balance: ${MoneyUtils.formatInr(customer.openingBalancePaise)}"
                        ),
                        headers = listOf("Date", "Time", "Type", "Description", "Debit", "Credit", "Balance"),
                        rows = ledgerWithBalances.map { entry ->
                            val t = entry.transaction
                            listOf(
                                DateTimeUtils.formatDate(t.transactionDate, tz),
                                DateTimeUtils.formatTime(t.transactionDate, tz),
                                t.transactionType,
                                t.description,
                                MoneyUtils.formatPlainDecimal(t.debitPaise),
                                MoneyUtils.formatPlainDecimal(t.creditPaise),
                                MoneyUtils.formatPlainDecimal(entry.runningBalancePaise)
                            )
                        },
                        summaryLines = listOf(
                            "Total Debit: ${MoneyUtils.formatInr(customer.totalDebitsPaise)} | Total Credit: ${MoneyUtils.formatInr(customer.totalCreditsPaise)}",
                            "Closing Outstanding Balance: ${MoneyUtils.formatInr(customer.balancePaise)}"
                        ),
                        numericColumnIndices = setOf(4, 5, 6),
                        shopBannerLabel = settings?.shopName ?: "Shop Manager"
                    )
                }
                val excelLastUpdated = remember(customer.id, rawLedger.size) {
                    viewModel.getCustomerExcelLastUpdated(customer.id)
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.shareCustomerExcelToWhatsApp(customer.id) },
                        modifier = Modifier.fillMaxWidth().testTag("whatsapp_excel_share_btn")
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = "Send WhatsApp Excel")
                        Spacer(Modifier.width(8.dp))
                        Text("Send Updated Read-Only Excel to WhatsApp")
                    }
                    Text(
                        text = if (excelLastUpdated != null) {
                            "Auto-synced Excel (${customer.phone}) · Updated ${DateTimeUtils.formatDateTime(excelLastUpdated, tz)} · Locked for customer"
                        } else {
                            "Auto-generates an attractive, read-only Excel statement for ${customer.phone}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    ExportActionRow(
                        onPdf = {
                            val bytes = viewModel.container.exportManager.generatePdfBytes(buildSpec())
                            viewModel.exportAndShare("${customer.name}_Statement.pdf", "application/pdf", bytes)
                        },
                        onXlsx = {
                            val bytes = viewModel.container.exportManager.generateXlsxBytes(buildSpec())
                            viewModel.exportAndShare("${customer.name}_Statement.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", bytes)
                        },
                        onCsv = {
                            val bytes = viewModel.container.exportManager.generateCsvBytes(buildSpec())
                            viewModel.exportAndShare("${customer.name}_Statement.csv", "text/csv", bytes)
                        },
                        onPrint = {
                            viewModel.printTablePdf("${customer.name}_Statement", buildSpec())
                        }
                    )
                }
            }

            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("ALL" to "All", "SALES" to "Udhaar / Sales", "PAYMENTS" to "Payments", "REVERSALS" to "Reversals")) { (key, label) ->
                        FilterChip(selected = txFilter == key, onClick = { txFilter = key }, label = { Text(label) })
                    }
                }
            }

            if (filteredRows.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Filled.AccountBalanceWallet,
                        title = "No ledger entries",
                        subtitle = "Transactions recorded for ${customer.name} will appear here with running balances."
                    )
                }
            } else {
                items(filteredRows, key = { it.transaction.id }) { row ->
                    val tx = row.transaction
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = if (tx.status == "REVERSED")
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                            else MaterialTheme.colorScheme.surface
                        )
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(tx.description, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "${DateTimeUtils.formatDateTime(tx.transactionDate, tz)} · ${tx.transactionType}" +
                                            if (tx.status == "REVERSED") " [REVERSED]" else "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    if (tx.debitPaise > 0L) {
                                        Text(
                                            "+${MoneyUtils.formatInr(tx.debitPaise)} Dr",
                                            color = UdhaarDebitRed,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    if (tx.creditPaise > 0L) {
                                        Text(
                                            "-${MoneyUtils.formatInr(tx.creditPaise)} Cr",
                                            color = PaymentCreditGreen,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(
                                        "Bal: ${MoneyUtils.formatInr(row.runningBalancePaise)}",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                            if (tx.status != "REVERSED" && !tx.transactionType.contains("REVERSAL")) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(onClick = { txToReverse = tx }) {
                                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null)
                                        Spacer(Modifier.width(4.dp))
                                        Text("Reverse / Correct")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditDialog && customer != null) {
        CustomerEditorDialog(
            title = "Edit Customer",
            viewModel = viewModel,
            existing = customer,
            onSave = { name, phone, email, address, notes, _ ->
                viewModel.updateCustomer(customer.id, name, phone, email, address, notes)
                showEditDialog = false
            },
            onDismiss = { showEditDialog = false }
        )
    }

    if (showUdhaarDialog && customer != null) {
        AddUdhaarDialog(
            customers = listOf(customer),
            initialCustomerId = customer.id,
            onOpenImportBook = {
                showUdhaarDialog = false
                showImportBookDialog = true
            },
            onConfirm = { cid, amount, desc, notes ->
                viewModel.addUdhaar(cid, amount, desc, notes)
                showUdhaarDialog = false
            },
            onDismiss = { showUdhaarDialog = false }
        )
    }

    if (showImportBookDialog && customer != null) {
        ImportKhatabookDialog(
            viewModel = viewModel,
            customers = listOf(customer),
            initialCustomerId = customer.id,
            onDismiss = { showImportBookDialog = false }
        )
    }

    if (showPayDialog && customer != null) {
        ReceivePaymentDialog(
            customers = listOf(customer),
            initialCustomerId = customer.id,
            onConfirm = { cid, amount, method, ref, notes ->
                viewModel.receivePayment(cid, amount, method, ref, notes)
                showPayDialog = false
            },
            onDismiss = { showPayDialog = false }
        )
    }

    if (txToReverse != null) {
        val reverseTarget = txToReverse!!
        ReverseOrCorrectTxDialog(
            tx = reverseTarget,
            onConfirm = { reason, newDebit, newCredit, newDesc ->
                viewModel.reverseCustomerTx(reverseTarget.id, reason, newDebit, newCredit, newDesc)
                txToReverse = null
            },
            onDismiss = { txToReverse = null }
        )
    }

    if (showShareDialog && customer != null) {
        var emailInput by remember { mutableStateOf(share?.googleAccountEmail ?: customer.email.orEmpty()) }
        val existingSheetUrl = share?.spreadsheetUrl.orEmpty()
        val existingError = share?.lastError.orEmpty()
        AlertDialog(
            onDismissRequest = { showShareDialog = false },
            title = { Text("Customer Google Sheet Sharing") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Creates a live private spreadsheet for ${customer.name} with read-only Viewer access, auto-updated whenever their ledger changes.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = emailInput,
                        onValueChange = { emailInput = it },
                        label = { Text("Customer Google Account Email") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (existingSheetUrl.isNotBlank()) {
                        Text(
                            "Sheet URL: $existingSheetUrl",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        OutlinedButton(
                            onClick = {
                                viewModel.shareCustomerSheetLinkToWhatsApp(customer.id, existingSheetUrl)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Send Live Sheet Link to WhatsApp")
                        }
                    }
                    if (existingError.isNotBlank()) {
                        Text(
                            "Last sync note: $existingError",
                            style = MaterialTheme.typography.labelSmall,
                            color = UdhaarDebitRed
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.enableCustomerSharing(customer.id, emailInput)
                        showShareDialog = false
                    },
                    enabled = emailInput.isNotBlank()
                ) {
                    Text(if (share?.sharingStatus == "ENABLED") "Update & Sync" else "Enable Viewer Sheet")
                }
            },
            dismissButton = {
                Row {
                    if (share?.sharingStatus == "ENABLED") {
                        TextButton(
                            onClick = {
                                viewModel.revokeCustomerSharing(customer.id)
                                showShareDialog = false
                            }
                        ) { Text("Revoke", color = UdhaarDebitRed) }
                    }
                    TextButton(onClick = { showShareDialog = false }) { Text("Close") }
                }
            }
        )
    }
}

@Composable
private fun CustomerEditorDialog(
    title: String,
    viewModel: ShopViewModel,
    existing: CustomerBalanceRow?,
    onSave: (name: String, phone: String, email: String?, address: String?, notes: String?, openingPaise: Long) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var phone by remember { mutableStateOf(existing?.phone.orEmpty()) }
    var email by remember { mutableStateOf(existing?.email.orEmpty()) }
    var address by remember { mutableStateOf(existing?.address.orEmpty()) }
    var notes by remember { mutableStateOf(existing?.notes.orEmpty()) }
    var openingStr by remember { mutableStateOf(if (existing != null) MoneyUtils.formatPlainDecimal(existing.openingBalancePaise) else "0") }
    var duplicateMatches by remember { mutableStateOf<List<CustomerEntity>>(emptyList()) }

    LaunchedEffect(phone) {
        duplicateMatches = if (existing == null && phone.filter(Char::isDigit).length >= 7) {
            viewModel.findDuplicatePhone(phone)
        } else emptyList()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Customer Name *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("cust_name_input")
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Mobile Number *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("cust_phone_input")
                )
                if (duplicateMatches.isNotEmpty()) {
                    Text(
                        "Warning: Existing customer(s) share this phone: ${duplicateMatches.joinToString { it.name }}. Creating will keep accounts separate unless explicitly merged.",
                        style = MaterialTheme.typography.labelSmall,
                        color = WarningAmber
                    )
                }
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Google / Email (optional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("Address (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (existing == null) {
                    OutlinedTextField(
                        value = openingStr,
                        onValueChange = { openingStr = it },
                        label = { Text("Opening Balance (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("cust_opening_input")
                    )
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val openingPaise = MoneyUtils.parseRupeesToPaise(openingStr, allowNegative = true) ?: 0L
                    onSave(name, phone, email.ifBlank { null }, address.ifBlank { null }, notes.ifBlank { null }, openingPaise)
                },
                enabled = name.isNotBlank() && phone.isNotBlank(),
                modifier = Modifier.testTag("save_customer_button")
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddUdhaarDialog(
    customers: List<CustomerBalanceRow>,
    initialCustomerId: String?,
    onOpenImportBook: (selectedCustomerId: String) -> Unit,
    onConfirm: (customerId: String, amountPaise: Long, desc: String, notes: String) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedId by remember { mutableStateOf(initialCustomerId ?: customers.firstOrNull()?.id.orEmpty()) }
    var expanded by remember { mutableStateOf(false) }
    var custSearch by remember { mutableStateOf("") }
    var amountStr by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    val selectedCustomer = customers.firstOrNull { it.id == selectedId }
    val filteredCustomers = remember(customers, custSearch) {
        SearchMatcher.search(customers, custSearch) { c -> listOf(c.name, c.phone) }.items
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Udhaar (Credit)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                    OutlinedTextField(
                        value = selectedCustomer?.name ?: "Select Customer",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Customer") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        if (customers.size > 3) {
                            OutlinedTextField(
                                value = custSearch,
                                onValueChange = { custSearch = it },
                                placeholder = { Text("Search name or phone…") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        filteredCustomers.take(25).forEach { c ->
                            DropdownMenuItem(
                                text = { Text("${c.name} (${MoneyUtils.formatInr(c.balancePaise)})") },
                                onClick = { selectedId = c.id; expanded = false; custSearch = "" }
                            )
                        }
                    }
                }
                OutlinedButton(
                    onClick = { onOpenImportBook(selectedId) },
                    modifier = Modifier.fillMaxWidth().testTag("open_khatabook_import_btn")
                ) {
                    Icon(Icons.Filled.UploadFile, contentDescription = "Import Physical Khatabook")
                    Spacer(Modifier.width(8.dp))
                    Text("Import from Physical Book (Photo/PDF/Excel)")
                }
                OutlinedTextField(
                    value = amountStr,
                    onValueChange = { amountStr = it },
                    label = { Text("Amount (₹) *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("udhaar_amount_input")
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text("Description *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("udhaar_desc_input")
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            val paise = MoneyUtils.parseRupeesToPaise(amountStr)
            Button(
                onClick = { if (paise != null) onConfirm(selectedId, paise, desc, notes) },
                enabled = selectedId.isNotBlank() && paise != null && paise > 0L && desc.isNotBlank(),
                modifier = Modifier.testTag("confirm_udhaar_button")
            ) { Text("Save Udhaar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReceivePaymentDialog(
    customers: List<CustomerBalanceRow>,
    initialCustomerId: String?,
    onConfirm: (customerId: String, amountPaise: Long, method: PaymentMethod, ref: String, notes: String) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedId by remember { mutableStateOf(initialCustomerId ?: customers.firstOrNull()?.id.orEmpty()) }
    var expanded by remember { mutableStateOf(false) }
    var custSearch by remember { mutableStateOf("") }
    var amountStr by remember { mutableStateOf("") }
    var method by remember { mutableStateOf(PaymentMethod.CASH) }
    var ref by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    val selectedCustomer = customers.firstOrNull { it.id == selectedId }
    val filteredCustomers = remember(customers, custSearch) {
        SearchMatcher.search(customers, custSearch) { c -> listOf(c.name, c.phone) }.items
    }
    val payPaise = MoneyUtils.parseRupeesToPaise(amountStr) ?: 0L
    val remaining = (selectedCustomer?.balancePaise ?: 0L) - payPaise

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Receive Payment") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                    OutlinedTextField(
                        value = selectedCustomer?.let { "${it.name} (Due ${MoneyUtils.formatInr(it.balancePaise)})" } ?: "Select Customer",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Customer") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        if (customers.size > 3) {
                            OutlinedTextField(
                                value = custSearch,
                                onValueChange = { custSearch = it },
                                placeholder = { Text("Search name or phone…") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        filteredCustomers.take(25).forEach { c ->
                            DropdownMenuItem(
                                text = { Text("${c.name} (${MoneyUtils.formatInr(c.balancePaise)})") },
                                onClick = { selectedId = c.id; expanded = false; custSearch = "" }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = amountStr,
                    onValueChange = { amountStr = it },
                    label = { Text("Payment Amount (₹) *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("payment_amount_input")
                )
                if (selectedCustomer != null && payPaise > 0L) {
                    Text(
                        "Remaining balance after payment: ${MoneyUtils.formatInr(remaining)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (remaining < 0L) PaymentCreditGreen else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf(PaymentMethod.CASH, PaymentMethod.UPI, PaymentMethod.BANK_TRANSFER, PaymentMethod.OTHER)) { m ->
                        FilterChip(selected = method == m, onClick = { method = m }, label = { Text(m.label) })
                    }
                }
                OutlinedTextField(
                    value = ref,
                    onValueChange = { ref = it },
                    label = { Text("UPI / Bank Ref # (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(selectedId, payPaise, method, ref, notes) },
                enabled = selectedId.isNotBlank() && payPaise > 0L,
                modifier = Modifier.testTag("confirm_payment_button")
            ) { Text("Record Payment") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun ReverseOrCorrectTxDialog(
    tx: CustomerTransactionEntity,
    onConfirm: (reason: String, newDebit: Long?, newCredit: Long?, newDesc: String?) -> Unit,
    onDismiss: () -> Unit
) {
    var reason by remember { mutableStateOf("") }
    var alsoPostCorrected by remember { mutableStateOf(false) }
    var correctedAmountStr by remember { mutableStateOf("") }
    var correctedDesc by remember { mutableStateOf(tx.description) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Reverse / Correct Transaction") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Original record is preserved in ledger & audit log. A compensating reversal entry will be posted.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Reason for reversal / correction *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = alsoPostCorrected, onCheckedChange = { alsoPostCorrected = it })
                    Spacer(Modifier.width(8.dp))
                    Text("Also post corrected entry", style = MaterialTheme.typography.bodySmall)
                }
                if (alsoPostCorrected) {
                    OutlinedTextField(
                        value = correctedAmountStr,
                        onValueChange = { correctedAmountStr = it },
                        label = { Text("Corrected Amount (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = correctedDesc,
                        onValueChange = { correctedDesc = it },
                        label = { Text("Corrected Description") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            val corrPaise = MoneyUtils.parseRupeesToPaise(correctedAmountStr)
            Button(
                onClick = {
                    val isDebit = tx.debitPaise > 0L
                    onConfirm(
                        reason,
                        if (alsoPostCorrected && isDebit) corrPaise else null,
                        if (alsoPostCorrected && !isDebit) corrPaise else null,
                        if (alsoPostCorrected) correctedDesc else null
                    )
                },
                enabled = reason.isNotBlank() && (!alsoPostCorrected || (corrPaise != null && corrPaise > 0L))
            ) { Text("Post Reversal") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MergeCustomerDialog(
    customers: List<CustomerBalanceRow>,
    onMerge: (sourceId: String, targetId: String) -> Unit,
    onDismiss: () -> Unit
) {
    var sourceId by remember { mutableStateOf(customers.firstOrNull()?.id.orEmpty()) }
    var targetId by remember { mutableStateOf(customers.getOrNull(1)?.id.orEmpty()) }
    var expandSrc by remember { mutableStateOf(false) }
    var expandDst by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Merge Duplicate Customers") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Moves all transactions from Source into Target while creating an audit record. Requires explicit owner confirmation.",
                    style = MaterialTheme.typography.bodySmall
                )
                ExposedDropdownMenuBox(expanded = expandSrc, onExpandedChange = { expandSrc = it }) {
                    OutlinedTextField(
                        value = customers.firstOrNull { it.id == sourceId }?.let { "${it.name} (${it.phone})" } ?: "Source",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Source (will be merged)") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expandSrc) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = expandSrc, onDismissRequest = { expandSrc = false }) {
                        customers.forEach { c ->
                            DropdownMenuItem(text = { Text("${c.name} (${c.phone})") }, onClick = { sourceId = c.id; expandSrc = false })
                        }
                    }
                }
                ExposedDropdownMenuBox(expanded = expandDst, onExpandedChange = { expandDst = it }) {
                    OutlinedTextField(
                        value = customers.firstOrNull { it.id == targetId }?.let { "${it.name} (${it.phone})" } ?: "Target",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Target (kept active)") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expandDst) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = expandDst, onDismissRequest = { expandDst = false }) {
                        customers.forEach { c ->
                            DropdownMenuItem(text = { Text("${c.name} (${c.phone})") }, onClick = { targetId = c.id; expandDst = false })
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onMerge(sourceId, targetId) },
                enabled = sourceId.isNotBlank() && targetId.isNotBlank() && sourceId != targetId
            ) { Text("Confirm Merge") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
