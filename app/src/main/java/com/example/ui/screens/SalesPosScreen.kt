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
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.example.data.local.dao.ProductWithStockRow
import com.example.data.local.dao.SaleWithCustomerRow
import com.example.data.local.entity.SaleItemEntity
import com.example.domain.AccountingEngine
import com.example.domain.model.CartLineInput
import com.example.domain.model.PaymentMethod
import com.example.ui.ShopViewModel
import com.example.ui.components.BarcodeScannerDialog
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ExportActionRow
import com.example.ui.components.MoneyText
import com.example.ui.theme.PaymentCreditGreen
import com.example.ui.theme.UdhaarDebitRed
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SalesPosScreen(
    viewModel: ShopViewModel,
    products: List<ProductWithStockRow>,
    customers: List<CustomerBalanceRow>,
    sales: List<SaleWithCustomerRow>
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val taxConfig = remember(settings) { viewModel.container.authRepo.parseTaxConfig(settings) }
    val policyConfig = remember(settings) { viewModel.container.authRepo.parseShopPolicyConfig(settings) }
    val tz = settings?.timezone ?: DateTimeUtils.DEFAULT_TIMEZONE
    val scope = rememberCoroutineScope()

    var tabIndex by remember { mutableIntStateOf(0) }
    var search by remember { mutableStateOf("") }
    var showScanner by remember { mutableStateOf(false) }

    val cartLines = remember { mutableStateListOf<CartLineInput>() }
    var selectedCustomerId by remember { mutableStateOf<String?>(null) }
    var customerDropdown by remember { mutableStateOf(false) }
    var discountStr by remember { mutableStateOf("0") }
    var paymentMethod by remember { mutableStateOf(policyConfig.defaultPaymentMethod) }
    var amountReceivedStr by remember { mutableStateOf("") }
    var autoFillFullPayment by remember { mutableStateOf(true) }
    var overrideNegativeStock by remember { mutableStateOf(false) }
    var notes by remember { mutableStateOf("") }

    var selectedSaleForInvoice by remember { mutableStateOf<SaleWithCustomerRow?>(null) }
    var saleToReverse by remember { mutableStateOf<SaleWithCustomerRow?>(null) }

    var customerSearch by remember { mutableStateOf("") }
    val activeProductSearch = remember(products, search) {
        val activeOnly = products.filter { it.status == "ACTIVE" }
        SearchMatcher.search(activeOnly, search) { p -> listOf(p.name, p.barcode, p.sku, p.brand) }
    }
    val activeProducts = activeProductSearch.items
    val activeCustomers = remember(customers) { customers.filter { it.status == "ACTIVE" } }
    val filteredPosCustomers = remember(activeCustomers, customerSearch) {
        SearchMatcher.search(activeCustomers, customerSearch) { c -> listOf(c.name, c.phone) }.items
    }

    fun addProductToCart(p: ProductWithStockRow) {
        val idx = cartLines.indexOfFirst { it.productId == p.id }
        if (idx >= 0) {
            val cur = cartLines[idx]
            cartLines[idx] = cur.copy(quantityMillis = cur.quantityMillis + 1000L)
        } else {
            cartLines.add(
                CartLineInput(
                    productId = p.id,
                    productName = p.name,
                    unit = p.unit,
                    quantityMillis = 1000L,
                    unitPricePaise = p.sellingPricePaise,
                    purchaseCostSnapshotPaise = p.purchasePricePaise
                )
            )
        }
    }

    val discountPaise = MoneyUtils.parseRupeesToPaise(discountStr) ?: 0L
    val cartTotals = remember(cartLines.toList(), discountPaise, taxConfig, paymentMethod, amountReceivedStr, autoFillFullPayment) {
        if (cartLines.isEmpty()) null
        else {
            val subtotal = cartLines.sumOf { MoneyUtils.calculateLineAmount(it.quantityMillis, it.unitPricePaise) - it.lineDiscountPaise }
            val disc = discountPaise.coerceAtMost(subtotal)
            val discounted = subtotal - disc
            val tax = if (taxConfig.enabled && taxConfig.defaultRateBps > 0) MoneyUtils.calculatePercentBps(discounted, taxConfig.defaultRateBps) else 0L
            val payable = discounted + tax
            val received = when {
                paymentMethod == PaymentMethod.CREDIT -> 0L
                autoFillFullPayment -> payable
                else -> (MoneyUtils.parseRupeesToPaise(amountReceivedStr) ?: 0L).coerceAtMost(payable)
            }
            runCatching {
                AccountingEngine.computeSaleTotals(cartLines.toList(), disc, taxConfig.defaultRateBps, taxConfig.enabled, received)
            }.getOrNull()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tabIndex) {
            Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("New Sale (POS)") })
            Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text("Invoices (${sales.size})") })
        }

        if (tabIndex == 0) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            placeholder = { Text("Search product, SKU, barcode") },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("pos_product_search")
                        )
                        OutlinedButton(
                            onClick = { showScanner = true },
                            modifier = Modifier.height(56.dp).testTag("pos_scan_barcode_btn")
                        ) {
                            Icon(Icons.Filled.QrCodeScanner, contentDescription = "Scan Barcode")
                        }
                    }
                }

                // Product picker strip
                if (activeProducts.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.Filled.PointOfSale,
                            title = "No matching products",
                            subtitle = "Add products in Inventory to start billing."
                        )
                    }
                } else {
                    if (activeProductSearch.isFuzzyMatchUsed && search.isNotBlank()) {
                        item {
                            Text(
                                "Closest product matches for \"${search.trim()}\"",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(activeProducts.take(30), key = { it.id }) { prod ->
                                Card(
                                    onClick = { addProductToCart(prod) },
                                    modifier = Modifier.width(156.dp).testTag("pos_product_${prod.id}"),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                                    )
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(prod.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                                        Text(
                                            MoneyUtils.formatInr(prod.sellingPricePaise) + " / ${prod.unit}",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            "Stock: ${MoneyUtils.formatQuantity(prod.availableStockMillis)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (prod.availableStockMillis <= 0L) UdhaarDebitRed else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Cart Items
                if (cartLines.isNotEmpty()) {
                    item {
                        Text("Cart (${cartLines.size} items)", style = MaterialTheme.typography.titleMedium)
                    }
                    items(cartLines, key = { it.productId }) { line ->
                        val lineAmt = MoneyUtils.calculateLineAmount(line.quantityMillis, line.unitPricePaise)
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(line.productName, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "${MoneyUtils.formatInr(line.unitPricePaise)} x ${MoneyUtils.formatQuantity(line.quantityMillis)} ${line.unit}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = {
                                            val idx = cartLines.indexOfFirst { it.productId == line.productId }
                                            if (idx >= 0) {
                                                if (line.quantityMillis <= 1000L) cartLines.removeAt(idx)
                                                else cartLines[idx] = line.copy(quantityMillis = line.quantityMillis - 1000L)
                                            }
                                        }
                                    ) { Icon(Icons.Filled.Remove, contentDescription = "Decrease qty") }
                                    Text(MoneyUtils.formatInr(lineAmt), fontWeight = FontWeight.Bold)
                                    IconButton(
                                        onClick = {
                                            val idx = cartLines.indexOfFirst { it.productId == line.productId }
                                            if (idx >= 0) cartLines[idx] = line.copy(quantityMillis = line.quantityMillis + 1000L)
                                        }
                                    ) { Icon(Icons.Filled.Add, contentDescription = "Increase qty") }
                                    IconButton(onClick = { cartLines.removeAll { it.productId == line.productId } }) {
                                        Icon(Icons.Filled.DeleteOutline, contentDescription = "Remove item")
                                    }
                                }
                            }
                        }
                    }

                    // Checkout Box
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                ExposedDropdownMenuBox(expanded = customerDropdown, onExpandedChange = { customerDropdown = it }) {
                                    val custLabel = activeCustomers.firstOrNull { it.id == selectedCustomerId }?.name
                                        ?: "Walk-in Customer (Cash/Direct)"
                                    OutlinedTextField(
                                        value = custLabel,
                                        onValueChange = {},
                                        readOnly = true,
                                        label = { Text("Customer (required for Credit/Udhaar)") },
                                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = customerDropdown) },
                                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                                    )
                                    ExposedDropdownMenu(expanded = customerDropdown, onDismissRequest = { customerDropdown = false }) {
                                        OutlinedTextField(
                                            value = customerSearch,
                                            onValueChange = { customerSearch = it },
                                            placeholder = { Text("Search customer name or phone…") },
                                            singleLine = true,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Walk-in Customer (No Udhaar)") },
                                            onClick = { selectedCustomerId = null; customerDropdown = false; customerSearch = "" }
                                        )
                                        filteredPosCustomers.take(25).forEach { c ->
                                            DropdownMenuItem(
                                                text = { Text("${c.name} (${c.phone})") },
                                                onClick = { selectedCustomerId = c.id; customerDropdown = false; customerSearch = "" }
                                            )
                                        }
                                    }
                                }

                                OutlinedTextField(
                                    value = discountStr,
                                    onValueChange = { discountStr = it },
                                    label = { Text("Discount (₹)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Text("Payment Mode", style = MaterialTheme.typography.labelMedium)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(PaymentMethod.entries) { m ->
                                        FilterChip(
                                            selected = paymentMethod == m,
                                            onClick = {
                                                paymentMethod = m
                                                autoFillFullPayment = m != PaymentMethod.CREDIT
                                            },
                                            label = { Text(m.label) }
                                        )
                                    }
                                }

                                if (paymentMethod != PaymentMethod.CREDIT) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Switch(checked = autoFillFullPayment, onCheckedChange = { autoFillFullPayment = it })
                                        Spacer(Modifier.width(8.dp))
                                        Text("Full payment received (uncheck for partial + Udhaar)", style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (!autoFillFullPayment) {
                                        OutlinedTextField(
                                            value = amountReceivedStr,
                                            onValueChange = { amountReceivedStr = it },
                                            label = { Text("Cash / UPI Received Now (₹)") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Switch(checked = overrideNegativeStock, onCheckedChange = { overrideNegativeStock = it })
                                    Spacer(Modifier.width(8.dp))
                                    Text("Allow negative stock override (audited)", style = MaterialTheme.typography.bodySmall)
                                }

                                OutlinedTextField(
                                    value = notes,
                                    onValueChange = { notes = it },
                                    label = { Text("Sale Notes (optional)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )

                                if (cartTotals != null) {
                                    HorizontalDivider()
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Subtotal")
                                        Text(MoneyUtils.formatInr(cartTotals.subtotalPaise))
                                    }
                                    if (cartTotals.discountPaise > 0L) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("Discount")
                                            Text("-${MoneyUtils.formatInr(cartTotals.discountPaise)}")
                                        }
                                    }
                                    if (cartTotals.taxPaise > 0L) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("${taxConfig.label} (${taxConfig.defaultRateBps / 100.0}%)")
                                            Text(MoneyUtils.formatInr(cartTotals.taxPaise))
                                        }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Total Payable", fontWeight = FontWeight.Bold)
                                        MoneyText(paise = cartTotals.totalPayablePaise, large = true, color = MaterialTheme.colorScheme.primary)
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Received: ${MoneyUtils.formatInr(cartTotals.amountReceivedPaise)}", color = PaymentCreditGreen)
                                        Text("Udhaar Credit: ${MoneyUtils.formatInr(cartTotals.creditAmountPaise)}", color = UdhaarDebitRed)
                                    }

                                    Button(
                                        onClick = {
                                            viewModel.recordSale(
                                                customerId = selectedCustomerId,
                                                lines = cartLines.toList(),
                                                discountPaise = discountPaise,
                                                paymentMethod = paymentMethod,
                                                amountReceivedPaise = cartTotals.amountReceivedPaise,
                                                overrideNegativeStock = overrideNegativeStock,
                                                notes = notes
                                            ) {
                                                cartLines.clear()
                                                discountStr = "0"
                                                amountReceivedStr = ""
                                                notes = ""
                                                tabIndex = 1
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth().height(52.dp).testTag("confirm_sale_button")
                                    ) {
                                        Text("Complete Sale & Generate Invoice")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Invoices / Sales History Tab
            if (sales.isEmpty()) {
                EmptyStateCard(
                    icon = Icons.Filled.Receipt,
                    title = "No sales recorded yet",
                    subtitle = "Create a sale in the POS tab to generate invoices offline."
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(sales, key = { it.id }) { sale ->
                        Card(
                            onClick = { selectedSaleForInvoice = sale },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column {
                                        Text(sale.invoiceNumber, style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            (sale.customerName ?: "Walk-in") + " · " + DateTimeUtils.formatDateTime(sale.saleDate, tz),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        MoneyText(paise = sale.totalPaise, color = MaterialTheme.colorScheme.primary)
                                        Text(
                                            if (sale.status == "COMPLETED") {
                                                if (sale.creditAmountPaise > 0) "Udhaar ${MoneyUtils.formatInr(sale.creditAmountPaise)}" else sale.paymentMethod
                                            } else sale.status,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (sale.status != "COMPLETED") UdhaarDebitRed else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (sale.status == "COMPLETED") {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        TextButton(onClick = { saleToReverse = sale }) {
                                            Icon(Icons.Filled.Undo, contentDescription = null)
                                            Spacer(Modifier.width(4.dp))
                                            Text("Return / Reverse")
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

    if (showScanner) {
        BarcodeScannerDialog(
            onBarcodeDetected = { code ->
                showScanner = false
                scope.launch {
                    val found = products.firstOrNull {
                        it.barcode.equals(code, ignoreCase = true) || it.sku.equals(code, ignoreCase = true)
                    }
                    if (found != null) {
                        addProductToCart(found)
                    } else {
                        search = code
                    }
                }
            },
            onDismiss = { showScanner = false }
        )
    }

    if (selectedSaleForInvoice != null) {
        val sale = selectedSaleForInvoice!!
        var itemsList by remember(sale.id) { mutableStateOf<List<SaleItemEntity>>(emptyList()) }
        LaunchedEffect(sale.id) {
            itemsList = viewModel.getSaleItemsOnce(sale.id)
        }
        val buildInvoiceSpec = {
            TableExportSpec(
                title = "${settings?.shopName ?: "Shop Manager"} — Invoice ${sale.invoiceNumber}",
                subtitleLines = listOf(
                    "Phone: ${settings?.shopPhone.orEmpty()} | Address: ${settings?.shopAddress.orEmpty()}",
                    "Date: ${DateTimeUtils.formatDateTime(sale.saleDate, tz)} | Status: ${sale.status}",
                    "Customer: ${sale.customerName ?: "Walk-in Customer"}"
                ),
                headers = listOf("Product", "Qty", "Unit Price", "Discount", "Total"),
                rows = itemsList.map {
                    listOf(
                        it.productNameSnapshot,
                        "${MoneyUtils.formatQuantity(it.quantityMillis)} ${it.unitSnapshot}",
                        MoneyUtils.formatPlainDecimal(it.unitPricePaise),
                        MoneyUtils.formatPlainDecimal(it.discountPaise),
                        MoneyUtils.formatPlainDecimal(it.lineTotalPaise)
                    )
                },
                summaryLines = listOf(
                    "Subtotal: ${MoneyUtils.formatInr(sale.subtotalPaise)} | Discount: ${MoneyUtils.formatInr(sale.discountPaise)} | Tax: ${MoneyUtils.formatInr(sale.taxPaise)}",
                    "Invoice Total: ${MoneyUtils.formatInr(sale.totalPaise)} | Paid (${sale.paymentMethod}): ${MoneyUtils.formatInr(sale.amountReceivedPaise)} | Udhaar Due: ${MoneyUtils.formatInr(sale.creditAmountPaise)}"
                ),
                numericColumnIndices = setOf(2, 3, 4)
            )
        }

        AlertDialog(
            onDismissRequest = { selectedSaleForInvoice = null },
            title = { Text("Invoice ${sale.invoiceNumber}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Customer: ${sale.customerName ?: "Walk-in"}")
                    Text("Date: ${DateTimeUtils.formatDateTime(sale.saleDate, tz)}", style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                    itemsList.forEach { it ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${it.productNameSnapshot} x${MoneyUtils.formatQuantity(it.quantityMillis)}", style = MaterialTheme.typography.bodySmall)
                            Text(MoneyUtils.formatInr(it.lineTotalPaise), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    HorizontalDivider()
                    Text("Total: ${MoneyUtils.formatInr(sale.totalPaise)}", fontWeight = FontWeight.Bold)
                    Text("Received: ${MoneyUtils.formatInr(sale.amountReceivedPaise)} · Udhaar: ${MoneyUtils.formatInr(sale.creditAmountPaise)}", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(6.dp))
                    ExportActionRow(
                        onPdf = {
                            val bytes = viewModel.container.exportManager.generatePdfBytes(buildInvoiceSpec())
                            viewModel.exportAndShare("${sale.invoiceNumber}.pdf", "application/pdf", bytes)
                        },
                        onXlsx = {
                            val bytes = viewModel.container.exportManager.generateXlsxBytes(buildInvoiceSpec())
                            viewModel.exportAndShare("${sale.invoiceNumber}.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", bytes)
                        },
                        onCsv = {
                            val bytes = viewModel.container.exportManager.generateCsvBytes(buildInvoiceSpec())
                            viewModel.exportAndShare("${sale.invoiceNumber}.csv", "text/csv", bytes)
                        },
                        onPrint = { viewModel.printTablePdf(sale.invoiceNumber, buildInvoiceSpec()) }
                    )
                }
            },
            confirmButton = { TextButton(onClick = { selectedSaleForInvoice = null }) { Text("Close") } }
        )
    }

    if (saleToReverse != null) {
        var reason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { saleToReverse = null },
            title = { Text("Return / Reverse ${saleToReverse!!.invoiceNumber}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Restores sold quantities back to inventory and reverses any customer Udhaar receivable.", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        label = { Text("Reason *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.reverseSale(saleToReverse!!.id, reason)
                        saleToReverse = null
                    },
                    enabled = reason.isNotBlank()
                ) { Text("Confirm Reversal") }
            },
            dismissButton = { TextButton(onClick = { saleToReverse = null }) { Text("Cancel") } }
        )
    }
}
