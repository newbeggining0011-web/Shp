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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AddBusiness
import androidx.compose.material.icons.filled.AddShoppingCart
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.security.DeviceSecurityStatus
import com.example.core.util.DateFilterPreset
import com.example.core.util.DateRange
import com.example.core.util.MoneyUtils
import com.example.domain.model.DashboardMetrics
import com.example.ui.components.MetricCard
import com.example.ui.components.QuickActionTile
import com.example.ui.theme.PaymentCreditGreen
import com.example.ui.theme.UdhaarDebitRed
import com.example.ui.theme.WarningAmber

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    metrics: DashboardMetrics,
    selectedPreset: DateFilterPreset,
    securityStatus: DeviceSecurityStatus,
    onSelectPreset: (DateFilterPreset, DateRange?) -> Unit,
    onNavigateTo: (String) -> Unit
) {
    var showCustomRangePicker by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (securityStatus.isPotentiallyCompromised) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("Security Notice", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                            Text(
                                securityStatus.reasons.joinToString("; ") + ". Export encrypted backups externally regularly.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }
        }

        // Date Filter Row
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(DateFilterPreset.entries) { preset ->
                    FilterChip(
                        selected = selectedPreset == preset,
                        onClick = {
                            if (preset == DateFilterPreset.CUSTOM) {
                                showCustomRangePicker = true
                            } else {
                                onSelectPreset(preset, null)
                            }
                        },
                        label = { Text(preset.label) },
                        modifier = Modifier.testTag("dashboard_filter_${preset.name}")
                    )
                }
            }
        }

        // Hero Outstanding & Sales Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricCard(
                    title = "${selectedPreset.label} Sales",
                    valueText = MoneyUtils.formatInr(metrics.totalSalesPaise),
                    subtitle = "Cash ${MoneyUtils.formatInr(metrics.cashAndDirectSalesPaise)} · Credit ${MoneyUtils.formatInr(metrics.creditSalesPaise)}",
                    accentColor = MaterialTheme.colorScheme.primary,
                    icon = Icons.Filled.PointOfSale,
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigateTo("sales") }
                )
                MetricCard(
                    title = "Total Udhaar Due",
                    valueText = MoneyUtils.formatInr(metrics.totalCustomerUdhaarPaise),
                    subtitle = "${metrics.activeCustomerCount} active customers",
                    accentColor = UdhaarDebitRed,
                    icon = Icons.Filled.AccountBalanceWallet,
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigateTo("khata") }
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricCard(
                    title = "Payments Received",
                    valueText = MoneyUtils.formatInr(metrics.paymentsReceivedPaise),
                    subtitle = "${selectedPreset.label} collections",
                    accentColor = PaymentCreditGreen,
                    icon = Icons.Filled.Payments,
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigateTo("khata") }
                )
                MetricCard(
                    title = "Est. Gross Profit",
                    valueText = MoneyUtils.formatInr(metrics.estimatedGrossProfitPaise),
                    subtitle = "Net: ${MoneyUtils.formatInr(metrics.netOperatingResultPaise)}",
                    accentColor = if (metrics.netOperatingResultPaise >= 0) PaymentCreditGreen else UdhaarDebitRed,
                    icon = Icons.Filled.TrendingUp,
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigateTo("reports") }
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricCard(
                    title = "Purchases & Supplier Due",
                    valueText = MoneyUtils.formatInr(metrics.totalPurchasesPaise),
                    subtitle = "Payable: ${MoneyUtils.formatInr(metrics.supplierOutstandingPaise)}",
                    accentColor = MaterialTheme.colorScheme.tertiary,
                    icon = Icons.Filled.ShoppingBag,
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigateTo("purchases") }
                )
                MetricCard(
                    title = "Expenses (${selectedPreset.label})",
                    valueText = MoneyUtils.formatInr(metrics.expensesPaise),
                    subtitle = "Operating costs",
                    accentColor = WarningAmber,
                    icon = Icons.Filled.ReceiptLong,
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigateTo("expenses") }
                )
            }
        }

        // Inventory & Stock Alerts
        item {
            Card(
                onClick = { onNavigateTo("inventory") },
                colors = CardDefaults.cardColors(
                    containerColor = if (metrics.lowStockCount > 0 || metrics.outOfStockCount > 0)
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Inventory2,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("Inventory Health (${metrics.totalProductCount} products)", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${metrics.lowStockCount} low-stock · ${metrics.outOfStockCount} out-of-stock",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (metrics.outOfStockCount > 0) UdhaarDebitRed else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Text("View", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        // Quick Actions Grid (8 SRS Quick Actions)
        item {
            Text("Quick Actions", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    QuickActionTile(
                        label = "New Sale",
                        icon = Icons.Filled.PointOfSale,
                        testTag = "qa_new_sale",
                        onClick = { onNavigateTo("sales") },
                        modifier = Modifier.weight(1f)
                    )
                    QuickActionTile(
                        label = "Add Udhaar",
                        icon = Icons.Filled.AccountBalanceWallet,
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        testTag = "qa_add_udhaar",
                        onClick = { onNavigateTo("khata") },
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    QuickActionTile(
                        label = "Receive Pay",
                        icon = Icons.Filled.Payments,
                        testTag = "qa_receive_payment",
                        onClick = { onNavigateTo("khata") },
                        modifier = Modifier.weight(1f)
                    )
                    QuickActionTile(
                        label = "Add Customer",
                        icon = Icons.Filled.PersonAdd,
                        testTag = "qa_add_customer",
                        onClick = { onNavigateTo("customers") },
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    QuickActionTile(
                        label = "Add Product",
                        icon = Icons.Filled.AddBusiness,
                        testTag = "qa_add_product",
                        onClick = { onNavigateTo("inventory") },
                        modifier = Modifier.weight(1f)
                    )
                    QuickActionTile(
                        label = "Purchase",
                        icon = Icons.Filled.AddShoppingCart,
                        testTag = "qa_record_purchase",
                        onClick = { onNavigateTo("purchases") },
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    QuickActionTile(
                        label = "Add Expense",
                        icon = Icons.Filled.ReceiptLong,
                        testTag = "qa_add_expense",
                        onClick = { onNavigateTo("expenses") },
                        modifier = Modifier.weight(1f)
                    )
                    QuickActionTile(
                        label = "Outstanding",
                        icon = Icons.Filled.Assessment,
                        testTag = "qa_outstanding",
                        onClick = { onNavigateTo("reports") },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    if (showCustomRangePicker) {
        val state = rememberDateRangePickerState()
        DatePickerDialog(
            onDismissRequest = { showCustomRangePicker = false },
            confirmButton = {
                Button(
                    onClick = {
                        val s = state.selectedStartDateMillis
                        val e = state.selectedEndDateMillis
                        if (s != null && e != null) {
                            onSelectPreset(DateFilterPreset.CUSTOM, DateRange(s, e + 86_399_999L))
                        }
                        showCustomRangePicker = false
                    }
                ) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { showCustomRangePicker = false }) { Text("Cancel") }
            }
        ) {
            DateRangePicker(state = state, modifier = Modifier.height(420.dp))
        }
    }
}
