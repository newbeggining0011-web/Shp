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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.util.DateFilterPreset
import com.example.core.util.DateTimeUtils
import com.example.core.util.MoneyUtils
import com.example.data.export.TableExportSpec
import com.example.domain.model.AgeingRow
import com.example.ui.ShopViewModel
import com.example.ui.components.ExportActionRow
import com.example.ui.components.MetricCard
import com.example.ui.theme.PaymentCreditGreen
import com.example.ui.theme.UdhaarDebitRed

@Composable
fun ReportsScreen(viewModel: ShopViewModel) {
    val sales by viewModel.sales.collectAsStateWithLifecycle()
    val products by viewModel.products.collectAsStateWithLifecycle()
    val customers by viewModel.customers.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val tz = settings?.timezone ?: DateTimeUtils.DEFAULT_TIMEZONE

    var tab by remember { mutableIntStateOf(0) }
    var preset by remember { mutableStateOf(DateFilterPreset.CURRENT_MONTH) }
    var ageingRows by remember { mutableStateOf<List<AgeingRow>>(emptyList()) }

    LaunchedEffect(tab, customers) {
        if (tab == 1) {
            ageingRows = viewModel.buildAgeingReport()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Sales") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Ageing") })
            Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Stock") })
            Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text("Profit") })
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
        ) {
            items(
                listOf(
                    DateFilterPreset.TODAY,
                    DateFilterPreset.LAST_7_DAYS,
                    DateFilterPreset.LAST_30_DAYS,
                    DateFilterPreset.CURRENT_MONTH,
                    DateFilterPreset.PREVIOUS_MONTH,
                    DateFilterPreset.ALL_TIME
                )
            ) { p ->
                FilterChip(selected = preset == p, onClick = { preset = p }, label = { Text(p.label) })
            }
        }

        val range = DateTimeUtils.rangeForPreset(preset, tzId = tz)
        val filteredSales = remember(sales, range) {
            sales.filter { it.status == "COMPLETED" && it.saleDate in range.startUtcMillis..range.endUtcMillis }
        }

        when (tab) {
            0 -> {
                val total = filteredSales.sumOf { it.totalPaise }
                val cash = filteredSales.sumOf { it.amountReceivedPaise }
                val credit = filteredSales.sumOf { it.creditAmountPaise }
                val spec = TableExportSpec(
                    title = "${settings?.shopName ?: "Shop Manager"} — Sales Report (${preset.label})",
                    subtitleLines = listOf("Generated: ${DateTimeUtils.formatDateTime(System.currentTimeMillis(), tz)}"),
                    headers = listOf("Date", "Invoice", "Customer", "Method", "Total", "Paid", "Credit"),
                    rows = filteredSales.map {
                        listOf(
                            DateTimeUtils.formatDate(it.saleDate, tz),
                            it.invoiceNumber,
                            it.customerName ?: "Walk-in",
                            it.paymentMethod,
                            MoneyUtils.formatPlainDecimal(it.totalPaise),
                            MoneyUtils.formatPlainDecimal(it.amountReceivedPaise),
                            MoneyUtils.formatPlainDecimal(it.creditAmountPaise)
                        )
                    },
                    summaryLines = listOf("Total Sales: ${MoneyUtils.formatInr(total)} | Paid: ${MoneyUtils.formatInr(cash)} | Credit: ${MoneyUtils.formatInr(credit)}"),
                    numericColumnIndices = setOf(4, 5, 6)
                )
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            MetricCard("Total Sales", MoneyUtils.formatInr(total), "${filteredSales.size} invoices", modifier = Modifier.weight(1f))
                            MetricCard("Cash / Direct", MoneyUtils.formatInr(cash), "Credit: ${MoneyUtils.formatInr(credit)}", PaymentCreditGreen, modifier = Modifier.weight(1f))
                        }
                    }
                    item {
                        ExportActionRow(
                            onPdf = { viewModel.exportAndShare("Sales_Report.pdf", "application/pdf", viewModel.container.exportManager.generatePdfBytes(spec)) },
                            onXlsx = { viewModel.exportAndShare("Sales_Report.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", viewModel.container.exportManager.generateXlsxBytes(spec)) },
                            onCsv = { viewModel.exportAndShare("Sales_Report.csv", "text/csv", viewModel.container.exportManager.generateCsvBytes(spec)) }
                        )
                    }
                    items(filteredSales, key = { it.id }) { s ->
                        Card(Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column {
                                    Text(s.invoiceNumber, fontWeight = FontWeight.SemiBold)
                                    Text("${s.customerName ?: "Walk-in"} · ${s.paymentMethod}", style = MaterialTheme.typography.bodySmall)
                                }
                                Column {
                                    Text(MoneyUtils.formatInr(s.totalPaise), fontWeight = FontWeight.Bold)
                                    if (s.creditAmountPaise > 0) Text("Udhaar: ${MoneyUtils.formatInr(s.creditAmountPaise)}", style = MaterialTheme.typography.labelSmall, color = UdhaarDebitRed)
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                val spec = TableExportSpec(
                    title = "${settings?.shopName ?: "Shop Manager"} — Udhaar Ageing Report",
                    subtitleLines = listOf("Buckets: 0-7, 8-30, 31-60, 61-90, >90 days"),
                    headers = listOf("Customer", "Total Due", "0-7d", "8-30d", "31-60d", "61-90d", ">90d"),
                    rows = ageingRows.map {
                        listOf(
                            it.customerName,
                            MoneyUtils.formatPlainDecimal(it.totalOutstandingPaise),
                            MoneyUtils.formatPlainDecimal(it.bucket0To7Paise),
                            MoneyUtils.formatPlainDecimal(it.bucket8To30Paise),
                            MoneyUtils.formatPlainDecimal(it.bucket31To60Paise),
                            MoneyUtils.formatPlainDecimal(it.bucket61To90Paise),
                            MoneyUtils.formatPlainDecimal(it.bucketOver90Paise)
                        )
                    },
                    numericColumnIndices = setOf(1, 2, 3, 4, 5, 6)
                )
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        ExportActionRow(
                            onPdf = { viewModel.exportAndShare("Udhaar_Ageing.pdf", "application/pdf", viewModel.container.exportManager.generatePdfBytes(spec)) },
                            onXlsx = { viewModel.exportAndShare("Udhaar_Ageing.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", viewModel.container.exportManager.generateXlsxBytes(spec)) },
                            onCsv = { viewModel.exportAndShare("Udhaar_Ageing.csv", "text/csv", viewModel.container.exportManager.generateCsvBytes(spec)) }
                        )
                    }
                    items(ageingRows, key = { it.customerId }) { row ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(row.customerName, style = MaterialTheme.typography.titleSmall)
                                    Text(MoneyUtils.formatInr(row.totalOutstandingPaise), color = UdhaarDebitRed, fontWeight = FontWeight.Bold)
                                }
                                Text(
                                    "0-7d: ${MoneyUtils.formatInr(row.bucket0To7Paise)} · 8-30d: ${MoneyUtils.formatInr(row.bucket8To30Paise)} · 31-60d: ${MoneyUtils.formatInr(row.bucket31To60Paise)} · 61-90d: ${MoneyUtils.formatInr(row.bucket61To90Paise)} · >90d: ${MoneyUtils.formatInr(row.bucketOver90Paise)}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }
            }

            2 -> {
                val activeProds = products.filter { it.status == "ACTIVE" }
                val totalCostValuation = activeProds.sumOf { MoneyUtils.calculateLineAmount(it.availableStockMillis.coerceAtLeast(0L), it.purchasePricePaise) }
                val totalSellValuation = activeProds.sumOf { MoneyUtils.calculateLineAmount(it.availableStockMillis.coerceAtLeast(0L), it.sellingPricePaise) }
                val spec = TableExportSpec(
                    title = "${settings?.shopName ?: "Shop Manager"} — Inventory Valuation",
                    subtitleLines = listOf("Cost Valuation: ${MoneyUtils.formatInr(totalCostValuation)} | Retail Value: ${MoneyUtils.formatInr(totalSellValuation)}"),
                    headers = listOf("Product", "Unit", "Stock", "Buy Cost", "Sell Price", "Cost Value"),
                    rows = activeProds.map {
                        val valPaise = MoneyUtils.calculateLineAmount(it.availableStockMillis.coerceAtLeast(0L), it.purchasePricePaise)
                        listOf(
                            it.name,
                            it.unit,
                            MoneyUtils.formatQuantity(it.availableStockMillis),
                            MoneyUtils.formatPlainDecimal(it.purchasePricePaise),
                            MoneyUtils.formatPlainDecimal(it.sellingPricePaise),
                            MoneyUtils.formatPlainDecimal(valPaise)
                        )
                    },
                    numericColumnIndices = setOf(3, 4, 5)
                )
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            MetricCard("Stock Cost Value", MoneyUtils.formatInr(totalCostValuation), "${activeProds.size} active items", modifier = Modifier.weight(1f))
                            MetricCard("Retail Stock Value", MoneyUtils.formatInr(totalSellValuation), "Potential revenue", PaymentCreditGreen, modifier = Modifier.weight(1f))
                        }
                    }
                    item {
                        ExportActionRow(
                            onPdf = { viewModel.exportAndShare("Inventory_Report.pdf", "application/pdf", viewModel.container.exportManager.generatePdfBytes(spec)) },
                            onXlsx = { viewModel.exportAndShare("Inventory_Report.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", viewModel.container.exportManager.generateXlsxBytes(spec)) },
                            onCsv = { viewModel.exportAndShare("Inventory_Report.csv", "text/csv", viewModel.container.exportManager.generateCsvBytes(spec)) }
                        )
                    }
                    items(activeProds, key = { it.id }) { p ->
                        Card(Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(p.name, style = MaterialTheme.typography.titleSmall)
                                Text("${MoneyUtils.formatQuantity(p.availableStockMillis)} ${p.unit} · ${MoneyUtils.formatInr(MoneyUtils.calculateLineAmount(p.availableStockMillis.coerceAtLeast(0L), p.purchasePricePaise))}")
                            }
                        }
                    }
                }
            }

            else -> {
                val profit = remember(preset, sales, settings) { viewModel.computeProfitReportForRange(preset) }
                Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Profit & Loss Statement (${preset.label})", style = MaterialTheme.typography.titleMedium)
                            Text("Calculated using weighted-average COGS and posted operating expenses (cash received is not treated as profit).", style = MaterialTheme.typography.bodySmall)
                            HorizontalDivider()
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Net Sales Revenue")
                                Text(MoneyUtils.formatInr(profit.revenuePaise), fontWeight = FontWeight.SemiBold)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Cost of Goods Sold (COGS)")
                                Text("-${MoneyUtils.formatInr(profit.costOfGoodsSoldPaise)}")
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Gross Profit", fontWeight = FontWeight.Bold)
                                Text(MoneyUtils.formatInr(profit.grossProfitPaise), fontWeight = FontWeight.Bold, color = PaymentCreditGreen)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Operating Expenses")
                                Text("-${MoneyUtils.formatInr(profit.operatingExpensesPaise)}", color = UdhaarDebitRed)
                            }
                            HorizontalDivider()
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Est. Net Operating Profit", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    MoneyUtils.formatInr(profit.netOperatingProfitPaise),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (profit.netOperatingProfitPaise >= 0) PaymentCreditGreen else UdhaarDebitRed
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
