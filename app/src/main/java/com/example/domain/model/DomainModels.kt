package com.example.domain.model

import com.example.core.security.UserRole
import com.example.data.local.entity.AuditLogEntity
import com.example.data.local.entity.CustomerTransactionEntity

enum class SyncOperationMode {
    OFFLINE,
    ONLINE_IDLE,
    SYNCING,
    SYNC_ERROR
}

enum class OverpaymentPolicy {
    CREDIT_ADVANCE,
    BLOCK_OVERPAYMENT
}

enum class PaymentMethod(val label: String) {
    CASH("Cash"),
    UPI("UPI"),
    BANK_TRANSFER("Bank Transfer"),
    CREDIT("Credit / Udhaar"),
    OTHER("Other")
}

enum class CustomerTxType(val label: String) {
    OPENING_BALANCE("Opening Balance"),
    CREDIT_SALE("Credit Sale"),
    MANUAL_UDHAAR("Manual Udhaar"),
    PAYMENT_RECEIVED("Payment Received"),
    PARTIAL_PAYMENT("Partial Payment"),
    FULL_PAYMENT("Full Payment"),
    SALES_RETURN("Sales Return"),
    PAYMENT_REVERSAL("Payment Reversal"),
    CREDIT_ADJUSTMENT("Credit Adjustment"),
    DEBIT_ADJUSTMENT("Debit Adjustment"),
    TRANSACTION_CORRECTION("Correction"),
    OPENING_BALANCE_CORRECTION("Opening Correction")
}

enum class StockMovementType(val label: String) {
    OPENING_STOCK("Opening Stock"),
    PURCHASE_RECEIVED("Purchase Received"),
    SALE("Sale"),
    CUSTOMER_RETURN("Customer Return"),
    SUPPLIER_RETURN("Supplier Return"),
    DAMAGED_GOODS("Damaged Goods"),
    EXPIRED_GOODS("Expired Goods"),
    MANUAL_ADJUSTMENT("Manual Adjustment"),
    CORRECTION("Correction")
}

enum class ExpenseCategory(val label: String) {
    RENT("Rent"),
    ELECTRICITY("Electricity"),
    EMPLOYEE_SALARY("Employee Salary"),
    TRANSPORT("Transport"),
    MAINTENANCE("Maintenance"),
    PACKAGING("Packaging"),
    INTERNET("Internet"),
    OTHER("Other")
}

data class TaxConfig(
    val enabled: Boolean = false,
    val defaultRateBps: Int = 0, // e.g., 1800 = 18.00%
    val label: String = "GST"
)

data class BackupConfig(
    val dailyEnabled: Boolean = true,
    val keepDaily: Int = 7,
    val keepWeekly: Int = 4,
    val keepMonthly: Int = 3
)

data class ShopPolicyConfig(
    val allowNegativeStock: Boolean = false,
    val overpaymentPolicy: OverpaymentPolicy = OverpaymentPolicy.CREDIT_ADVANCE,
    val defaultPaymentMethod: PaymentMethod = PaymentMethod.CASH,
    val themeMode: String = "SYSTEM" // SYSTEM | LIGHT | DARK
)

data class LedgerEntryWithRunningBalance(
    val transaction: CustomerTransactionEntity,
    val runningBalancePaise: Long
)

data class DashboardMetrics(
    val totalSalesPaise: Long = 0L,
    val cashAndDirectSalesPaise: Long = 0L,
    val creditSalesPaise: Long = 0L,
    val paymentsReceivedPaise: Long = 0L,
    val expensesPaise: Long = 0L,
    val totalCustomerUdhaarPaise: Long = 0L,
    val activeCustomerCount: Int = 0,
    val totalProductCount: Int = 0,
    val lowStockCount: Int = 0,
    val outOfStockCount: Int = 0,
    val totalPurchasesPaise: Long = 0L,
    val supplierOutstandingPaise: Long = 0L,
    val estimatedGrossProfitPaise: Long = 0L,
    val netOperatingResultPaise: Long = 0L
)

data class CartLineInput(
    val productId: String,
    val productName: String,
    val unit: String,
    val quantityMillis: Long,
    val unitPricePaise: Long,
    val purchaseCostSnapshotPaise: Long,
    val lineDiscountPaise: Long = 0L,
    val taxRateBps: Int = 0
)

data class ComputedSaleTotals(
    val subtotalPaise: Long,
    val discountPaise: Long,
    val taxPaise: Long,
    val totalPayablePaise: Long,
    val amountReceivedPaise: Long,
    val creditAmountPaise: Long
)

data class AgeingRow(
    val customerId: String,
    val customerName: String,
    val phone: String,
    val totalOutstandingPaise: Long,
    val bucket0To7Paise: Long,
    val bucket8To30Paise: Long,
    val bucket31To60Paise: Long,
    val bucket61To90Paise: Long,
    val bucketOver90Paise: Long
)

data class ProfitReport(
    val revenuePaise: Long,
    val costOfGoodsSoldPaise: Long,
    val grossProfitPaise: Long,
    val operatingExpensesPaise: Long,
    val netOperatingProfitPaise: Long
)

data class AuditVerificationResult(
    val isValid: Boolean,
    val totalChecked: Int,
    val brokenSequenceNumber: Long? = null,
    val failureReason: String? = null
)

data class NetworkAndSyncBannerState(
    val isOnline: Boolean,
    val mode: SyncOperationMode,
    val pendingQueueCount: Int,
    val errorQueueCount: Int,
    val googleAccountEmail: String?
)

data class EmployeeSummary(
    val id: String,
    val name: String,
    val role: UserRole,
    val status: String
)
