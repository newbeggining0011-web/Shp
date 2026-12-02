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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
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
import com.example.data.export.TableExportSpec
import com.example.data.local.dao.ProductWithStockRow
import com.example.data.local.dao.PurchaseWithSupplierRow
import com.example.data.local.dao.SupplierBalanceRow
import com.example.data.local.entity.ExpenseEntity
import com.example.data.repository.PurchaseLineInput
import com.example.domain.model.ExpenseCategory
import com.example.domain.model.PaymentMethod
import com.example.ui.ShopViewModel
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ExportActionRow
import com.example.ui.components.MoneyText
import com.example.ui.theme.PaymentCreditGreen
import com.example.ui.theme.UdhaarDebitRed
import com.example.ui.theme.WarningAmber

@Composable
fun PurchasesSuppliersScreen(
    viewModel: ShopViewModel,
    suppliers: List<SupplierBalanceRow>,
    purchases: List<PurchaseWithSupplierRow>,
    products: List<ProductWithStockRow>
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val tz = settings?.timezone ?: DateTimeUtils.DEFAULT_TIMEZONE
    var tab by remember { mutableIntStateOf(0) }
    var showAddSupplier by remember { mutableStateOf(false) }
    var showAddPurchase by remember { mutableStateOf(false) }
    var paySupplierTarget by remember { mutableStateOf<SupplierBalanceRow?>(null) }
    var ledgerSupplierTarget by remember { mutableStateOf<SupplierBalanceRow?>(null) }
    var purchaseToReturn by remember { mutableStateOf<PurchaseWithSupplierRow?>(null) }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = { if (tab == 0) showAddPurchase = true else showAddSupplier = true },
                modifier = Modifier.testTag("purchases_suppliers_fab")
            ) {
                Icon(Icons.Filled.Add, contentDescription = if (tab == 0) "Record Purchase" else "Add Supplier")
            }
        }
    ) { inner ->
        Column(modifier = Modifier.fillMaxSize().padding(inner)) {
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Purchases (${purchases.size})") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Suppliers (${suppliers.size})") })
            }

            if (tab == 0) {
                if (purchases.isEmpty()) {
                    EmptyStateCard(
                        icon = Icons.Filled.ShoppingBag,
                        title = "No purchases recorded",
                        subtitle = "Add a supplier first, then record stock purchases atomically.",
                        actionLabel = if (suppliers.isEmpty()) "Add Supplier First" else "Record Purchase",
                        onAction = { if (suppliers.isEmpty()) tab = 1 else showAddPurchase = true }
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(purchases, key = { it.id }) { p ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Column {
                                            Text("${p.supplierName} · #${p.invoiceNumber}", style = MaterialTheme.typography.titleMedium)
                                            Text(DateTimeUtils.formatDateTime(p.purchaseDate, tz), style = MaterialTheme.typography.bodySmall)
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            MoneyText(paise = p.totalPaise)
                                            Text(
                                                if (p.status == "COMPLETED") "Paid ${MoneyUtils.formatInr(p.amountPaidPaise)}" else p.status,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (p.status != "COMPLETED") UdhaarDebitRed else PaymentCreditGreen
                                            )
                                        }
                                    }
                                    if (p.status == "COMPLETED") {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                            TextButton(onClick = { purchaseToReturn = p }) {
                                                Icon(Icons.Filled.Undo, contentDescription = null)
                                                Spacer(Modifier.width(4.dp))
                                                Text("Return")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                if (suppliers.isEmpty()) {
                    EmptyStateCard(
                        icon = Icons.Filled.LocalShipping,
                        title = "No suppliers added",
                        subtitle = "Track wholesale suppliers, purchase bills, and payable balances offline.",
                        actionLabel = "Add Supplier",
                        onAction = { showAddSupplier = true }
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(suppliers, key = { it.id }) { sup ->
                            Card(onClick = { ledgerSupplierTarget = sup }, modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(sup.name, style = MaterialTheme.typography.titleMedium)
                                        Text(sup.phone.ifBlank { "No phone" }, style = MaterialTheme.typography.bodySmall)
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        MoneyText(
                                            paise = sup.payablePaise,
                                            color = if (sup.payablePaise > 0) UdhaarDebitRed else PaymentCreditGreen
                                        )
                                        TextButton(onClick = { paySupplierTarget = sup }) {
                                            Icon(Icons.Filled.Payments, contentDescription = null)
                                            Spacer(Modifier.width(4.dp))
                                            Text("Pay")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddSupplier) {
        AddSupplierDialog(
            onSave = { name, phone, email, addr, opening, notes ->
                viewModel.addSupplier(name, phone, email, addr, opening, notes)
                showAddSupplier = false
            },
            onDismiss = { showAddSupplier = false }
        )
    }

    if (showAddPurchase) {
        RecordPurchaseDialog(
            suppliers = suppliers,
            products = products,
            onSave = { supId, inv, lines, paid, method, notes ->
                viewModel.recordPurchase(supId, inv, lines, paid, method, notes)
                showAddPurchase = false
            },
            onDismiss = { showAddPurchase = false }
        )
    }

    if (paySupplierTarget != null) {
        var amtStr by remember { mutableStateOf("") }
        var method by remember { mutableStateOf(PaymentMethod.CASH) }
        var notes by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { paySupplierTarget = null },
            title = { Text("Pay ${paySupplierTarget!!.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Outstanding payable: ${MoneyUtils.formatInr(paySupplierTarget!!.payablePaise)}")
                    OutlinedTextField(
                        value = amtStr,
                        onValueChange = { amtStr = it },
                        label = { Text("Amount (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf(PaymentMethod.CASH, PaymentMethod.UPI, PaymentMethod.BANK_TRANSFER)) { m ->
                            FilterChip(selected = method == m, onClick = { method = m }, label = { Text(m.label) })
                        }
                    }
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                val p = MoneyUtils.parseRupeesToPaise(amtStr)
                Button(
                    onClick = {
                        if (p != null) {
                            viewModel.paySupplier(paySupplierTarget!!.id, p, method, notes)
                            paySupplierTarget = null
                        }
                    },
                    enabled = p != null && p > 0L
                ) { Text("Record Payment") }
            },
            dismissButton = { TextButton(onClick = { paySupplierTarget = null }) { Text("Cancel") } }
        )
    }

    if (ledgerSupplierTarget != null) {
        val txs by viewModel.observeSupplierLedger(ledgerSupplierTarget!!.id).collectAsStateWithLifecycle(initialValue = emptyList())
        AlertDialog(
            onDismissRequest = { ledgerSupplierTarget = null },
            title = { Text("${ledgerSupplierTarget!!.name} · Ledger") },
            text = {
                LazyColumn(modifier = Modifier.height(280.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(txs, key = { it.id }) { tx ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(tx.description, style = MaterialTheme.typography.bodySmall)
                                Text(DateTimeUtils.formatDate(tx.transactionDate, tz), style = MaterialTheme.typography.labelSmall)
                            }
                            Text(
                                if (tx.creditPaise > 0) "+${MoneyUtils.formatInr(tx.creditPaise)}" else "-${MoneyUtils.formatInr(tx.debitPaise)}",
                                color = if (tx.creditPaise > 0) UdhaarDebitRed else PaymentCreditGreen,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { ledgerSupplierTarget = null }) { Text("Close") } }
        )
    }

    if (purchaseToReturn != null) {
        var reason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { purchaseToReturn = null },
            title = { Text("Return Purchase #${purchaseToReturn!!.invoiceNumber}") },
            text = {
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Return reason *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.returnPurchase(purchaseToReturn!!.id, reason)
                        purchaseToReturn = null
                    },
                    enabled = reason.isNotBlank()
                ) { Text("Confirm Return") }
            },
            dismissButton = { TextButton(onClick = { purchaseToReturn = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun AddSupplierDialog(
    onSave: (String, String, String, String, Long, String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var openingStr by remember { mutableStateOf("0") }
    var notes by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Supplier") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Supplier Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Address") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = openingStr, onValueChange = { openingStr = it }, label = { Text("Opening Payable (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            val openP = MoneyUtils.parseRupeesToPaise(openingStr) ?: 0L
            Button(onClick = { onSave(name, phone, email, address, openP, notes) }, enabled = name.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecordPurchaseDialog(
    suppliers: List<SupplierBalanceRow>,
    products: List<ProductWithStockRow>,
    onSave: (String, String, List<PurchaseLineInput>, Long, PaymentMethod, String) -> Unit,
    onDismiss: () -> Unit
) {
    var supId by remember { mutableStateOf(suppliers.firstOrNull()?.id.orEmpty()) }
    var supExp by remember { mutableStateOf(false) }
    var invoiceNum by remember { mutableStateOf("PUR-${System.currentTimeMillis() % 100000}") }
    var prodId by remember { mutableStateOf(products.firstOrNull()?.id.orEmpty()) }
    var prodExp by remember { mutableStateOf(false) }
    var qtyStr by remember { mutableStateOf("1") }
    var costStr by remember { mutableStateOf("") }
    val lines = remember { mutableStateListOf<PurchaseLineInput>() }
    var paidStr by remember { mutableStateOf("0") }
    var method by remember { mutableStateOf(PaymentMethod.CASH) }
    var notes by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Record Purchase") },
        text = {
            LazyColumn(modifier = Modifier.height(380.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    ExposedDropdownMenuBox(expanded = supExp, onExpandedChange = { supExp = it }) {
                        OutlinedTextField(
                            value = suppliers.firstOrNull { it.id == supId }?.name ?: "Select Supplier",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Supplier") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = supExp) },
                            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = supExp, onDismissRequest = { supExp = false }) {
                            suppliers.forEach { s ->
                                DropdownMenuItem(text = { Text(s.name) }, onClick = { supId = s.id; supExp = false })
                            }
                        }
                    }
                }
                item {
                    OutlinedTextField(value = invoiceNum, onValueChange = { invoiceNum = it }, label = { Text("Supplier Invoice # *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                item {
                    ExposedDropdownMenuBox(expanded = prodExp, onExpandedChange = { prodExp = it }) {
                        val p = products.firstOrNull { it.id == prodId }
                        OutlinedTextField(
                            value = p?.name ?: "Select Product",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Product") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = prodExp) },
                            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = prodExp, onDismissRequest = { prodExp = false }) {
                            products.forEach { item ->
                                DropdownMenuItem(
                                    text = { Text(item.name) },
                                    onClick = {
                                        prodId = item.id
                                        costStr = MoneyUtils.formatPlainDecimal(item.purchasePricePaise)
                                        prodExp = false
                                    }
                                )
                            }
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(value = qtyStr, onValueChange = { qtyStr = it }, label = { Text("Qty") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = costStr, onValueChange = { costStr = it }, label = { Text("Buy Price (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedButton(
                            onClick = {
                                val p = products.firstOrNull { it.id == prodId }
                                val q = MoneyUtils.parseQuantityToMillis(qtyStr)
                                val c = MoneyUtils.parseRupeesToPaise(costStr)
                                if (p != null && q != null && c != null) {
                                    lines.add(PurchaseLineInput(p.id, p.name, q, c))
                                }
                            }
                        ) { Text("Add") }
                    }
                }
                items(lines) { l ->
                    Text("• ${l.productName} x${MoneyUtils.formatQuantity(l.quantityMillis)} @ ${MoneyUtils.formatInr(l.purchasePricePaise)}", style = MaterialTheme.typography.bodySmall)
                }
                item {
                    val total = lines.sumOf { MoneyUtils.calculateLineAmount(it.quantityMillis, it.purchasePricePaise) }
                    Text("Total Purchase: ${MoneyUtils.formatInr(total)}", fontWeight = FontWeight.Bold)
                    OutlinedTextField(value = paidStr, onValueChange = { paidStr = it }, label = { Text("Amount Paid Now (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            val paidP = MoneyUtils.parseRupeesToPaise(paidStr) ?: 0L
            Button(
                onClick = { onSave(supId, invoiceNum, lines.toList(), paidP, method, notes) },
                enabled = supId.isNotBlank() && invoiceNum.isNotBlank() && lines.isNotEmpty()
            ) { Text("Confirm Purchase") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ExpensesScreen(
    viewModel: ShopViewModel,
    expenses: List<ExpenseEntity>
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val tz = settings?.timezone ?: DateTimeUtils.DEFAULT_TIMEZONE
    var selectedCategory by remember { mutableStateOf<ExpenseCategory?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var expenseToReverse by remember { mutableStateOf<ExpenseEntity?>(null) }

    val filtered = remember(expenses, selectedCategory) {
        expenses.filter { selectedCategory == null || it.category == selectedCategory!!.name }
    }
    val totalActive = remember(filtered) {
        filtered.filter { it.status == "POSTED" }.sumOf { it.amountPaise }
    }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                modifier = Modifier.testTag("add_expense_fab")
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Add Expense")
            }
        }
    ) { inner ->
        Column(modifier = Modifier.fillMaxSize().padding(inner).padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(8.dp))
            Text("Total Expenses: ${MoneyUtils.formatInr(totalActive)}", style = MaterialTheme.typography.titleMedium, color = WarningAmber)
            Spacer(Modifier.height(6.dp))

            val buildSpec = {
                TableExportSpec(
                    title = "${settings?.shopName ?: "Shop Manager"} — Expense Report",
                    subtitleLines = listOf("Generated: ${DateTimeUtils.formatDateTime(System.currentTimeMillis(), tz)}"),
                    headers = listOf("Date", "Category", "Description", "Method", "Status", "Amount"),
                    rows = filtered.map {
                        listOf(
                            DateTimeUtils.formatDate(it.expenseDate, tz),
                            it.category,
                            it.description,
                            it.paymentMethod,
                            it.status,
                            MoneyUtils.formatPlainDecimal(it.amountPaise)
                        )
                    },
                    summaryLines = listOf("Total Active Expenses: ${MoneyUtils.formatInr(totalActive)}"),
                    numericColumnIndices = setOf(5)
                )
            }
            ExportActionRow(
                onPdf = {
                    val bytes = viewModel.container.exportManager.generatePdfBytes(buildSpec())
                    viewModel.exportAndShare("Expenses_Report.pdf", "application/pdf", bytes)
                },
                onXlsx = {
                    val bytes = viewModel.container.exportManager.generateXlsxBytes(buildSpec())
                    viewModel.exportAndShare("Expenses_Report.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", bytes)
                },
                onCsv = {
                    val bytes = viewModel.container.exportManager.generateCsvBytes(buildSpec())
                    viewModel.exportAndShare("Expenses_Report.csv", "text/csv", bytes)
                }
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                item {
                    FilterChip(selected = selectedCategory == null, onClick = { selectedCategory = null }, label = { Text("All") })
                }
                items(ExpenseCategory.entries) { cat ->
                    FilterChip(selected = selectedCategory == cat, onClick = { selectedCategory = cat }, label = { Text(cat.label) })
                }
            }

            if (filtered.isEmpty()) {
                EmptyStateCard(
                    icon = Icons.Filled.ReceiptLong,
                    title = "No expenses logged",
                    subtitle = "Record rent, electricity, salaries, transport, or packaging expenses offline.",
                    actionLabel = "Add Expense",
                    onAction = { showAddDialog = true }
                )
            } else {
                LazyColumn(contentPadding = PaddingValues(bottom = 84.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(filtered, key = { it.id }) { exp ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(exp.description, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "${exp.category} · ${exp.paymentMethod} · ${DateTimeUtils.formatDate(exp.expenseDate, tz)}" +
                                            if (exp.status == "REVERSED") " [REVERSED]" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    MoneyText(paise = exp.amountPaise, color = if (exp.status == "REVERSED") MaterialTheme.colorScheme.onSurfaceVariant else UdhaarDebitRed)
                                    if (exp.status == "POSTED") {
                                        TextButton(onClick = { expenseToReverse = exp }) { Text("Reverse") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var category by remember { mutableStateOf(ExpenseCategory.OTHER) }
        var amountStr by remember { mutableStateOf("") }
        var method by remember { mutableStateOf(PaymentMethod.CASH) }
        var desc by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Add Expense") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ExpenseCategory.entries) { c ->
                            FilterChip(selected = category == c, onClick = { category = c }, label = { Text(c.label) })
                        }
                    }
                    OutlinedTextField(
                        value = amountStr,
                        onValueChange = { amountStr = it },
                        label = { Text("Amount (₹) *") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = desc,
                        onValueChange = { desc = it },
                        label = { Text("Description *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf(PaymentMethod.CASH, PaymentMethod.UPI, PaymentMethod.BANK_TRANSFER)) { m ->
                            FilterChip(selected = method == m, onClick = { method = m }, label = { Text(m.label) })
                        }
                    }
                }
            },
            confirmButton = {
                val amt = MoneyUtils.parseRupeesToPaise(amountStr)
                Button(
                    onClick = {
                        if (amt != null) {
                            viewModel.addExpense(category, amt, method, desc)
                            showAddDialog = false
                        }
                    },
                    enabled = amt != null && amt > 0L && desc.isNotBlank()
                ) { Text("Save Expense") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("Cancel") } }
        )
    }

    if (expenseToReverse != null) {
        var reason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { expenseToReverse = null },
            title = { Text("Reverse Expense") },
            text = {
                OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Reversal reason *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.reverseExpense(expenseToReverse!!.id, reason)
                        expenseToReverse = null
                    },
                    enabled = reason.isNotBlank()
                ) { Text("Confirm") }
            },
            dismissButton = { TextButton(onClick = { expenseToReverse = null }) { Text("Cancel") } }
        )
    }
}
