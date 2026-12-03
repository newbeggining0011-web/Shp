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
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.example.data.local.dao.ProductWithStockRow
import com.example.data.local.entity.CategoryEntity
import com.example.domain.model.StockMovementType
import com.example.ui.ShopViewModel
import com.example.ui.components.BarcodeScannerDialog
import com.example.ui.components.EmptyStateCard
import com.example.ui.theme.PaymentCreditGreen
import com.example.ui.theme.UdhaarDebitRed
import com.example.ui.theme.WarningAmber

@Composable
fun InventoryScreen(
    viewModel: ShopViewModel,
    products: List<ProductWithStockRow>,
    categories: List<CategoryEntity>
) {
    var search by remember { mutableStateOf("") }
    var filterMode by remember { mutableStateOf("ALL") } // ALL | LOW | OUT
    var selectedCategoryId by remember { mutableStateOf<String?>(null) }
    var showAddProduct by remember { mutableStateOf(false) }
    var editingProduct by remember { mutableStateOf<ProductWithStockRow?>(null) }
    var adjustingProduct by remember { mutableStateOf<ProductWithStockRow?>(null) }
    var historyProduct by remember { mutableStateOf<ProductWithStockRow?>(null) }
    var showScanner by remember { mutableStateOf(false) }

    val searchResult = remember(products, search, filterMode, selectedCategoryId) {
        val base = products.filter { p ->
            val matchCat = selectedCategoryId == null || p.categoryId == selectedCategoryId
            val matchStock = when (filterMode) {
                "LOW" -> p.availableStockMillis > 0L && p.availableStockMillis <= p.minimumStockMillis
                "OUT" -> p.availableStockMillis <= 0L
                else -> true
            }
            matchCat && matchStock
        }
        SearchMatcher.search(base, search) { p -> listOf(p.name, p.sku, p.barcode, p.brand) }
    }
    val filtered = searchResult.items

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddProduct = true },
                modifier = Modifier.testTag("add_product_fab")
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Add Product")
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Search name, SKU, barcode") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("inventory_search_input")
                )
                OutlinedButton(
                    onClick = { showScanner = true },
                    modifier = Modifier.height(56.dp)
                ) {
                    Icon(Icons.Filled.QrCodeScanner, contentDescription = "Scan barcode")
                }
            }

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(vertical = 6.dp)
            ) {
                item {
                    FilterChip(selected = filterMode == "ALL", onClick = { filterMode = "ALL" }, label = { Text("All (${products.size})") })
                }
                item {
                    FilterChip(selected = filterMode == "LOW", onClick = { filterMode = "LOW" }, label = { Text("Low Stock") })
                }
                item {
                    FilterChip(selected = filterMode == "OUT", onClick = { filterMode = "OUT" }, label = { Text("Out of Stock") })
                }
                items(categories, key = { it.id }) { cat ->
                    FilterChip(
                        selected = selectedCategoryId == cat.id,
                        onClick = { selectedCategoryId = if (selectedCategoryId == cat.id) null else cat.id },
                        label = { Text(cat.name) }
                    )
                }
            }

            if (searchResult.isFuzzyMatchUsed && filtered.isNotEmpty() && search.isNotBlank()) {
                Text(
                    "Showing closest matches for \"${search.trim()}\"",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }

            if (filtered.isEmpty()) {
                EmptyStateCard(
                    icon = Icons.Filled.Inventory2,
                    title = "No products in inventory",
                    subtitle = "Add your shop items with purchase & selling prices, units, and stock alert thresholds.",
                    actionLabel = "Add Product",
                    onAction = { showAddProduct = true }
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 84.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filtered, key = { it.id }) { prod ->
                        val stockColor = when {
                            prod.availableStockMillis <= 0L -> UdhaarDebitRed
                            prod.availableStockMillis <= prod.minimumStockMillis -> WarningAmber
                            else -> PaymentCreditGreen
                        }
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(prod.name, style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            "${prod.categoryName} · ${prod.unit}" +
                                                if (prod.barcode.isNotBlank()) " · #${prod.barcode}" else "",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            "Buy: ${MoneyUtils.formatInr(prod.purchasePricePaise)} · Sell: ${MoneyUtils.formatInr(prod.sellingPricePaise)}",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            "${MoneyUtils.formatQuantity(prod.availableStockMillis)} ${prod.unit}",
                                            fontWeight = FontWeight.Bold,
                                            color = stockColor
                                        )
                                        Text(
                                            "Min: ${MoneyUtils.formatQuantity(prod.minimumStockMillis)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(onClick = { historyProduct = prod }) {
                                        Icon(Icons.Filled.History, contentDescription = null)
                                        Spacer(Modifier.width(4.dp))
                                        Text("History")
                                    }
                                    TextButton(onClick = { adjustingProduct = prod }) {
                                        Icon(Icons.Filled.Tune, contentDescription = null)
                                        Spacer(Modifier.width(4.dp))
                                        Text("Adjust")
                                    }
                                    IconButton(onClick = { editingProduct = prod }) {
                                        Icon(Icons.Filled.Edit, contentDescription = "Edit Product")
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
                search = code
                showScanner = false
            },
            onDismiss = { showScanner = false }
        )
    }

    if (showAddProduct || editingProduct != null) {
        ProductEditorDialog(
            existing = editingProduct,
            categories = categories,
            onSave = { name, sku, barcode, catId, brand, unit, buyPaise, sellPaise, openStock, minStock, desc, status ->
                if (editingProduct == null) {
                    viewModel.addProduct(name, sku, barcode, catId, brand, unit, buyPaise, sellPaise, openStock, minStock, desc)
                } else {
                    viewModel.updateProduct(editingProduct!!.id, name, sku, barcode, catId, brand, unit, buyPaise, sellPaise, minStock, desc, status)
                }
                showAddProduct = false
                editingProduct = null
            },
            onDismiss = {
                showAddProduct = false
                editingProduct = null
            }
        )
    }

    if (adjustingProduct != null) {
        StockAdjustmentDialog(
            product = adjustingProduct!!,
            onConfirm = { type, deltaMillis, reason ->
                viewModel.adjustStock(adjustingProduct!!.id, type, deltaMillis, reason)
                adjustingProduct = null
            },
            onDismiss = { adjustingProduct = null }
        )
    }

    if (historyProduct != null) {
        val movements by viewModel.observeProductMovements(historyProduct!!.id).collectAsStateWithLifecycle(initialValue = emptyList())
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        val tz = settings?.timezone ?: DateTimeUtils.DEFAULT_TIMEZONE
        AlertDialog(
            onDismissRequest = { historyProduct = null },
            title = { Text("Stock History · ${historyProduct!!.name}") },
            text = {
                if (movements.isEmpty()) {
                    Text("No stock movements recorded yet.")
                } else {
                    LazyColumn(modifier = Modifier.height(280.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(movements, key = { it.id }) { mv ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(mv.reason, style = MaterialTheme.typography.bodySmall)
                                    Text(DateTimeUtils.formatDateTime(mv.createdAt, tz), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(
                                    (if (mv.quantityMillis > 0) "+" else "") + MoneyUtils.formatQuantity(mv.quantityMillis),
                                    color = if (mv.quantityMillis >= 0) PaymentCreditGreen else UdhaarDebitRed,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { historyProduct = null }) { Text("Close") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProductEditorDialog(
    existing: ProductWithStockRow?,
    categories: List<CategoryEntity>,
    onSave: (
        name: String, sku: String, barcode: String, categoryId: String,
        brand: String, unit: String, buyPaise: Long, sellPaise: Long,
        openStockMillis: Long, minStockMillis: Long, desc: String, status: String
    ) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var sku by remember { mutableStateOf(existing?.sku.orEmpty()) }
    var barcode by remember { mutableStateOf(existing?.barcode.orEmpty()) }
    var brand by remember { mutableStateOf(existing?.brand.orEmpty()) }
    var selectedCatId by remember { mutableStateOf(existing?.categoryId ?: categories.firstOrNull()?.id.orEmpty()) }
    var catExpanded by remember { mutableStateOf(false) }
    var unit by remember { mutableStateOf(existing?.unit ?: "Piece") }
    var unitExpanded by remember { mutableStateOf(false) }
    var buyStr by remember { mutableStateOf(if (existing != null) MoneyUtils.formatPlainDecimal(existing.purchasePricePaise) else "0") }
    var sellStr by remember { mutableStateOf(if (existing != null) MoneyUtils.formatPlainDecimal(existing.sellingPricePaise) else "0") }
    var openStr by remember { mutableStateOf("0") }
    var minStr by remember { mutableStateOf(if (existing != null) MoneyUtils.formatQuantity(existing.minimumStockMillis) else "5") }
    var desc by remember { mutableStateOf(existing?.description.orEmpty()) }
    var status by remember { mutableStateOf(existing?.status ?: "ACTIVE") }

    val standardUnits = listOf("Piece", "Packet", "Box", "Kilogram", "Gram", "Litre", "Millilitre", "Metre", "Dozen")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add Product" else "Edit Product") },
        text = {
            LazyColumn(
                modifier = Modifier.height(380.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Product Name *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("prod_name_input")
                    )
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = sku, onValueChange = { sku = it }, label = { Text("SKU") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = barcode, onValueChange = { barcode = it }, label = { Text("Barcode") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                }
                item {
                    ExposedDropdownMenuBox(expanded = catExpanded, onExpandedChange = { catExpanded = it }) {
                        OutlinedTextField(
                            value = categories.firstOrNull { it.id == selectedCatId }?.name ?: "General",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Category") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = catExpanded) },
                            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = catExpanded, onDismissRequest = { catExpanded = false }) {
                            categories.forEach { c ->
                                DropdownMenuItem(text = { Text(c.name) }, onClick = { selectedCatId = c.id; catExpanded = false })
                            }
                        }
                    }
                }
                item {
                    ExposedDropdownMenuBox(expanded = unitExpanded, onExpandedChange = { unitExpanded = it }) {
                        OutlinedTextField(
                            value = unit,
                            onValueChange = { unit = it },
                            label = { Text("Unit") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = unitExpanded) },
                            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryEditable).fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = unitExpanded, onDismissRequest = { unitExpanded = false }) {
                            standardUnits.forEach { u ->
                                DropdownMenuItem(text = { Text(u) }, onClick = { unit = u; unitExpanded = false })
                            }
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = buyStr,
                            onValueChange = { buyStr = it },
                            label = { Text("Purchase Price (₹)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("prod_buy_input")
                        )
                        OutlinedTextField(
                            value = sellStr,
                            onValueChange = { sellStr = it },
                            label = { Text("Selling Price (₹)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("prod_sell_input")
                        )
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (existing == null) {
                            OutlinedTextField(
                                value = openStr,
                                onValueChange = { openStr = it },
                                label = { Text("Opening Stock") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("prod_open_stock_input")
                            )
                        }
                        OutlinedTextField(
                            value = minStr,
                            onValueChange = { minStr = it },
                            label = { Text("Min Alert Stock") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                item {
                    OutlinedTextField(value = brand, onValueChange = { brand = it }, label = { Text("Brand (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                item {
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            val buyP = MoneyUtils.parseRupeesToPaise(buyStr)
            val sellP = MoneyUtils.parseRupeesToPaise(sellStr)
            val openM = MoneyUtils.parseQuantityToMillis(openStr, allowZero = true)
            val minM = MoneyUtils.parseQuantityToMillis(minStr, allowZero = true)
            Button(
                onClick = {
                    if (buyP != null && sellP != null && openM != null && minM != null) {
                        onSave(name, sku, barcode, selectedCatId, brand, unit, buyP, sellP, openM, minM, desc, status)
                    }
                },
                enabled = name.isNotBlank() && selectedCatId.isNotBlank() && buyP != null && sellP != null && openM != null && minM != null,
                modifier = Modifier.testTag("save_product_button")
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun StockAdjustmentDialog(
    product: ProductWithStockRow,
    onConfirm: (StockMovementType, Long, String) -> Unit,
    onDismiss: () -> Unit
) {
    var type by remember { mutableStateOf(StockMovementType.MANUAL_ADJUSTMENT) }
    var qtyStr by remember { mutableStateOf("") }
    var isDeduct by remember { mutableStateOf(false) }
    var reason by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Adjust Stock · ${product.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Current stock: ${MoneyUtils.formatQuantity(product.availableStockMillis)} ${product.unit}", style = MaterialTheme.typography.bodySmall)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(
                        listOf(
                            StockMovementType.MANUAL_ADJUSTMENT,
                            StockMovementType.DAMAGED_GOODS,
                            StockMovementType.EXPIRED_GOODS,
                            StockMovementType.CORRECTION
                        )
                    ) { t ->
                        FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t.label) })
                    }
                }
                if (type == StockMovementType.MANUAL_ADJUSTMENT || type == StockMovementType.CORRECTION) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !isDeduct, onClick = { isDeduct = false }, label = { Text("+ Add") })
                        FilterChip(selected = isDeduct, onClick = { isDeduct = true }, label = { Text("- Deduct") })
                    }
                }
                OutlinedTextField(
                    value = qtyStr,
                    onValueChange = { qtyStr = it },
                    label = { Text("Quantity (${product.unit}) *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Mandatory Reason *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            val qtyM = MoneyUtils.parseQuantityToMillis(qtyStr)
            Button(
                onClick = {
                    if (qtyM != null) {
                        val signed = if (isDeduct) -qtyM else qtyM
                        onConfirm(type, signed, reason)
                    }
                },
                enabled = qtyM != null && reason.isNotBlank()
            ) { Text("Record Adjustment") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
