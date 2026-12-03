package com.example.ui

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.core.security.ActiveSession
import com.example.core.security.DeviceSecurityStatus
import com.example.core.security.EmployeePermissions
import com.example.core.security.RootDetector
import com.example.core.util.DateFilterPreset
import com.example.core.util.DateRange
import com.example.core.util.DateTimeUtils
import com.example.core.util.InputValidator
import com.example.core.util.MoneyUtils
import com.example.data.backup.BackupPreviewInfo
import com.example.data.export.ImportedKhatabookEntryType
import com.example.data.export.ImportedSpreadsheetPreview
import com.example.data.export.KhatabookImportResult
import com.example.data.export.ParsedKhatabookEntry
import com.example.data.export.TableExportSpec
import com.example.data.integration.OAuthStepResult
import com.example.data.integration.SyncWorker
import com.example.data.local.dao.CustomerBalanceRow
import com.example.data.local.dao.CustomerShareWithCustomerRow
import com.example.data.local.dao.ProductWithStockRow
import com.example.data.local.dao.PurchaseWithSupplierRow
import com.example.data.local.dao.SaleWithCustomerRow
import com.example.data.local.dao.SupplierBalanceRow
import com.example.data.local.entity.AppSettingsEntity
import com.example.data.local.entity.AuditLogEntity
import com.example.data.local.entity.BackupHistoryEntity
import com.example.data.local.entity.CategoryEntity
import com.example.data.local.entity.CustomerEntity
import com.example.data.local.entity.CustomerTransactionEntity
import com.example.data.local.entity.ExpenseEntity
import com.example.data.local.entity.PaymentEntity
import com.example.data.local.entity.SaleItemEntity
import com.example.data.local.entity.StockMovementEntity
import com.example.data.local.entity.SupplierTransactionEntity
import com.example.data.local.entity.SyncHistoryEntity
import com.example.data.local.entity.SyncOutboxEntity
import com.example.data.local.entity.UserEntity
import com.example.data.repository.PinLoginResult
import com.example.data.repository.PurchaseLineInput
import com.example.domain.AccountingEngine
import com.example.domain.model.AgeingRow
import com.example.domain.model.AuditVerificationResult
import com.example.domain.model.BackupConfig
import com.example.domain.model.CartLineInput
import com.example.domain.model.DashboardMetrics
import com.example.domain.model.ExpenseCategory
import com.example.domain.model.NetworkAndSyncBannerState
import com.example.domain.model.PaymentMethod
import com.example.domain.model.ProfitReport
import com.example.domain.model.ShopPolicyConfig
import com.example.domain.model.StockMovementType
import com.example.domain.model.SyncOperationMode
import com.example.domain.model.TaxConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed class UiEvent {
    data class Snackbar(val message: String, val isError: Boolean = false) : UiEvent()
    data class ShareIntent(val intent: Intent) : UiEvent()
    data class RequestGoogleConsent(val step: OAuthStepResult.NeedsUserConsent) : UiEvent()
}

@OptIn(ExperimentalCoroutinesApi::class)
class ShopViewModel(val container: AppContainer) : ViewModel() {

    private val _uiEvents = MutableSharedFlow<UiEvent>()
    val uiEvents = _uiEvents.asSharedFlow()

    private val _needsFirstSetup = MutableStateFlow<Boolean?>(null)
    val needsFirstSetup: StateFlow<Boolean?> = _needsFirstSetup.asStateFlow()

    private val _recoveryQuestion = MutableStateFlow<String?>(null)
    val recoveryQuestion: StateFlow<String?> = _recoveryQuestion.asStateFlow()

    private val _deviceSecurityStatus = MutableStateFlow(RootDetector.evaluate())
    val deviceSecurityStatus: StateFlow<DeviceSecurityStatus> = _deviceSecurityStatus.asStateFlow()

    private val _isSyncingNow = MutableStateFlow(false)

    // Re-bind trigger after database restore
    private val _dbEpoch = MutableStateFlow(0)

    private val _startupError = MutableStateFlow<String?>(null)
    val startupError: StateFlow<String?> = _startupError.asStateFlow()

    val session: StateFlow<ActiveSession?> = container.sessionManager.session

    val biometricEnabled: StateFlow<Boolean> = container.securePrefs.biometricEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val obscureRecents: StateFlow<Boolean> = container.securePrefs.obscureRecents
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val autoLockSeconds: StateFlow<Int> = container.securePrefs.autoLockSeconds
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 300)

    val failedAttempts: StateFlow<Int> = container.securePrefs.failedAttempts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val lockoutUntilUtc: StateFlow<Long> = container.securePrefs.lockoutUntilUtc
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0L)

    val settings: StateFlow<AppSettingsEntity?> = _dbEpoch.flatMapLatest {
        container.authRepo.settingsFlow
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val customers: StateFlow<List<CustomerBalanceRow>> = _dbEpoch.flatMapLatest {
        container.customerRepo.customersFlow
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val products: StateFlow<List<ProductWithStockRow>> = _dbEpoch.flatMapLatest {
        container.inventorySalesRepo.productsFlow
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val categories: StateFlow<List<CategoryEntity>> = _dbEpoch.flatMapLatest {
        container.inventorySalesRepo.categoriesFlow
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val sales: StateFlow<List<SaleWithCustomerRow>> = _dbEpoch.flatMapLatest {
        container.inventorySalesRepo.salesFlow
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allSaleItems: StateFlow<List<SaleItemEntity>> = _dbEpoch.flatMapLatest {
        container.inventorySalesRepo.allSaleItemsFlow
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val payments: StateFlow<List<PaymentEntity>> = _dbEpoch.flatMapLatest {
        container.database.paymentDao().observeAllPayments()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val suppliers: StateFlow<List<SupplierBalanceRow>> = _dbEpoch.flatMapLatest {
        container.businessRepo.suppliersFlow
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val purchases: StateFlow<List<PurchaseWithSupplierRow>> = _dbEpoch.flatMapLatest {
        container.businessRepo.purchasesFlow
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val expenses: StateFlow<List<ExpenseEntity>> = _dbEpoch.flatMapLatest {
        container.businessRepo.expensesFlow
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val auditLogs: StateFlow<List<AuditLogEntity>> = _dbEpoch.flatMapLatest {
        container.authRepo.auditLogsFlow
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeUsers: StateFlow<List<UserEntity>> = _dbEpoch.flatMapLatest {
        container.authRepo.activeUsersFlow
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val customerShares: StateFlow<List<CustomerShareWithCustomerRow>> = _dbEpoch.flatMapLatest {
        container.sheetSyncService.customerSharesFlow
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val syncOutbox: StateFlow<List<SyncOutboxEntity>> = _dbEpoch.flatMapLatest {
        container.sheetSyncService.outboxFlow
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val syncHistory: StateFlow<List<SyncHistoryEntity>> = _dbEpoch.flatMapLatest {
        container.sheetSyncService.syncHistoryFlow
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val backupHistory: StateFlow<List<BackupHistoryEntity>> = _dbEpoch.flatMapLatest {
        container.database.backupDao().observeBackups()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val bannerState: StateFlow<NetworkAndSyncBannerState> = combine(
        container.networkObserver.observeOnline(),
        _dbEpoch.flatMapLatest { container.sheetSyncService.pendingCountFlow },
        _dbEpoch.flatMapLatest { container.sheetSyncService.errorCountFlow },
        container.securePrefs.googleAccountEmail,
        _isSyncingNow
    ) { online, pending, errors, email, syncing ->
        val mode = when {
            !online -> SyncOperationMode.OFFLINE
            syncing -> SyncOperationMode.SYNCING
            errors > 0 -> SyncOperationMode.SYNC_ERROR
            else -> SyncOperationMode.ONLINE_IDLE
        }
        NetworkAndSyncBannerState(
            isOnline = online,
            mode = mode,
            pendingQueueCount = pending,
            errorQueueCount = errors,
            googleAccountEmail = email
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        NetworkAndSyncBannerState(false, SyncOperationMode.OFFLINE, 0, 0, null)
    )

    private val _dashboardPreset = MutableStateFlow(DateFilterPreset.TODAY)
    val dashboardPreset: StateFlow<DateFilterPreset> = _dashboardPreset.asStateFlow()

    private val _customDateRange = MutableStateFlow<DateRange?>(null)

    val dashboardMetrics: StateFlow<DashboardMetrics> = combine(
        _dashboardPreset,
        _customDateRange,
        settings,
        sales,
        allSaleItems,
        payments,
        expenses,
        customers,
        products,
        purchases,
        suppliers
    ) { values ->
        val preset = values[0] as DateFilterPreset
        val custom = values[1] as DateRange?
        val s = values[2] as AppSettingsEntity?
        @Suppress("UNCHECKED_CAST")
        val salesList = values[3] as List<SaleWithCustomerRow>
        @Suppress("UNCHECKED_CAST")
        val itemsList = values[4] as List<SaleItemEntity>
        @Suppress("UNCHECKED_CAST")
        val paymentList = values[5] as List<PaymentEntity>
        @Suppress("UNCHECKED_CAST")
        val expenseList = values[6] as List<ExpenseEntity>
        @Suppress("UNCHECKED_CAST")
        val customerList = values[7] as List<CustomerBalanceRow>
        @Suppress("UNCHECKED_CAST")
        val productList = values[8] as List<ProductWithStockRow>
        @Suppress("UNCHECKED_CAST")
        val purchaseList = values[9] as List<PurchaseWithSupplierRow>
        @Suppress("UNCHECKED_CAST")
        val supplierList = values[10] as List<SupplierBalanceRow>

        val range = DateTimeUtils.rangeForPreset(
            preset = preset,
            tzId = s?.timezone,
            customStart = custom?.startUtcMillis,
            customEnd = custom?.endUtcMillis
        )
        val inRangeSales = salesList.filter {
            it.status == "COMPLETED" && it.saleDate in range.startUtcMillis..range.endUtcMillis
        }
        val itemsBySale = itemsList.groupBy { it.saleId }
        val inRangePayments = paymentList.filter {
            it.status == "COMPLETED" && it.paymentDate in range.startUtcMillis..range.endUtcMillis
        }
        val inRangeExpenses = expenseList.filter {
            it.status == "POSTED" && it.expenseDate in range.startUtcMillis..range.endUtcMillis
        }
        val inRangePurchases = purchaseList.filter {
            it.status == "COMPLETED" && it.purchaseDate in range.startUtcMillis..range.endUtcMillis
        }

        val totalSales = inRangeSales.sumOf { it.totalPaise }
        val cashSales = inRangeSales.sumOf { it.amountReceivedPaise }
        val creditSales = inRangeSales.sumOf { it.creditAmountPaise }
        val totalPayments = inRangePayments.sumOf { it.amountPaise }
        val totalExpenses = inRangeExpenses.sumOf { it.amountPaise }
        val totalPurchases = inRangePurchases.sumOf { it.totalPaise }

        val activeCustomers = customerList.filter { it.status == "ACTIVE" }
        val totalUdhaar = customerList.sumOf { it.balancePaise.coerceAtLeast(0L) }
        val activeProducts = productList.filter { it.status == "ACTIVE" }
        val lowStock = activeProducts.count { it.availableStockMillis > 0L && it.availableStockMillis <= it.minimumStockMillis }
        val outOfStock = activeProducts.count { it.availableStockMillis <= 0L }
        val supplierPayable = supplierList.sumOf { it.payablePaise.coerceAtLeast(0L) }

        var grossRevenue = 0L
        var cogs = 0L
        for (sale in inRangeSales) {
            grossRevenue += (sale.subtotalPaise - sale.discountPaise)
            for (item in itemsBySale[sale.id].orEmpty()) {
                cogs += MoneyUtils.calculateLineAmount(item.quantityMillis, item.purchaseCostSnapshotPaise)
            }
        }
        val grossProfit = grossRevenue - cogs
        val netResult = grossProfit - totalExpenses

        DashboardMetrics(
            totalSalesPaise = totalSales,
            cashAndDirectSalesPaise = cashSales,
            creditSalesPaise = creditSales,
            paymentsReceivedPaise = totalPayments,
            expensesPaise = totalExpenses,
            totalCustomerUdhaarPaise = totalUdhaar,
            activeCustomerCount = activeCustomers.size,
            totalProductCount = activeProducts.size,
            lowStockCount = lowStock,
            outOfStockCount = outOfStock,
            totalPurchasesPaise = totalPurchases,
            supplierOutstandingPaise = supplierPayable,
            estimatedGrossProfitPaise = grossProfit,
            netOperatingResultPaise = netResult
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DashboardMetrics())

    init {
        refreshSetupState()
    }

    fun refreshSetupState() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _startupError.value = null
                // Warm up encrypted database on IO dispatcher
                container.database
                val required = container.authRepo.isFirstTimeSetupRequired()
                val recovery = container.securePrefs.getRecoveryChallenge()?.first
                _needsFirstSetup.value = required
                _recoveryQuestion.value = recovery
            } catch (e: Exception) {
                _startupError.value = e.localizedMessage ?: "Failed to initialize encrypted database"
            }
        }
    }

    fun setDashboardPreset(preset: DateFilterPreset, customRange: DateRange? = null) {
        _dashboardPreset.value = preset
        if (customRange != null) _customDateRange.value = customRange
    }

    fun notifyInteraction() = container.sessionManager.recordInteraction()
    fun lockApp() = container.sessionManager.lock()

    private fun launchSafely(
        successMessage: String? = null,
        block: suspend () -> Unit
    ) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
                if (!successMessage.isNullOrBlank()) {
                    _uiEvents.emit(UiEvent.Snackbar(successMessage))
                }
            } catch (e: Exception) {
                val safeMsg = e.message?.take(140) ?: "Operation failed"
                _uiEvents.emit(UiEvent.Snackbar(safeMsg, isError = true))
            }
        }
    }

    fun completeFirstTimeSetup(
        shopName: String,
        ownerName: String,
        shopPhone: String,
        pin: String,
        recoveryQuestion: String,
        recoveryAnswer: String,
        backupPassphrase: String
    ) = launchSafely("Shop setup completed! Database encrypted.") {
        container.authRepo.completeFirstTimeSetup(
            shopName = shopName,
            ownerName = ownerName,
            shopPhone = shopPhone,
            pin = pin,
            recoveryQuestion = recoveryQuestion,
            recoveryAnswer = recoveryAnswer,
            backupPassphrase = backupPassphrase
        )
        _needsFirstSetup.value = false
        _recoveryQuestion.value = recoveryQuestion
    }

    fun loginWithPin(pin: String) {
        viewModelScope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    container.authRepo.loginWithPin(pin, lockoutUntilUtc.value, failedAttempts.value)
                }
                when (res) {
                    is PinLoginResult.Success -> Unit
                    is PinLoginResult.Failed -> _uiEvents.emit(
                        UiEvent.Snackbar("Incorrect PIN (${res.remainingBeforeLockout} attempts before cooldown)", isError = true)
                    )
                    is PinLoginResult.LockedOut -> {
                        val secs = ((res.lockoutUntilUtc - System.currentTimeMillis()) / 1000L).coerceAtLeast(1L)
                        _uiEvents.emit(UiEvent.Snackbar("Too many failed attempts. Wait ${secs}s.", isError = true))
                    }
                }
            } catch (e: Exception) {
                _uiEvents.emit(UiEvent.Snackbar(e.message ?: "Login error", isError = true))
            }
        }
    }

    fun unlockBiometric() = launchSafely {
        container.authRepo.unlockViaBiometric()
    }

    fun recoverPin(answer: String, newPin: String) = launchSafely("Owner PIN updated") {
        container.authRepo.resetPinWithRecovery(answer, newPin)
    }

    fun changePin(currentPin: String, newPin: String) = launchSafely("PIN changed successfully") {
        container.authRepo.changeOwnerPin(currentPin, newPin)
    }

    fun addCustomer(
        name: String,
        phone: String,
        email: String?,
        address: String?,
        notes: String?,
        openingBalancePaise: Long
    ) = launchSafely("Customer saved locally") {
        val cid = container.customerRepo.addCustomer(name, phone, email, address, notes, openingBalancePaise)
        refreshCustomerProtectedExcel(cid)
    }

    fun updateCustomer(
        customerId: String,
        name: String,
        phone: String,
        email: String?,
        address: String?,
        notes: String?
    ) = launchSafely("Customer updated & Excel synced") {
        container.customerRepo.updateCustomer(customerId, name, phone, email, address, notes)
        refreshCustomerProtectedExcel(customerId)
        triggerBackgroundSync()
    }

    fun toggleCustomerStatus(customerId: String, active: Boolean) = launchSafely(
        if (active) "Customer activated" else "Customer deactivated (history preserved)"
    ) {
        container.customerRepo.setCustomerActiveStatus(customerId, active)
        refreshCustomerProtectedExcel(customerId)
    }

    fun mergeCustomers(sourceId: String, targetId: String) = launchSafely("Customer accounts merged with audit trail") {
        container.customerRepo.mergeCustomers(sourceId, targetId)
        refreshCustomerProtectedExcel(targetId)
        triggerBackgroundSync()
    }

    fun addUdhaar(
        customerId: String,
        amountPaise: Long,
        description: String,
        notes: String,
        dateUtc: Long = System.currentTimeMillis()
    ) = launchSafely("Udhaar saved & customer statement updated") {
        container.customerRepo.addManualUdhaar(customerId, amountPaise, description, dateUtc, notes)
        refreshCustomerProtectedExcel(customerId)
        triggerBackgroundSync()
    }

    fun receivePayment(
        customerId: String,
        amountPaise: Long,
        method: PaymentMethod,
        referenceNumber: String,
        notes: String,
        dateUtc: Long = System.currentTimeMillis()
    ) = launchSafely("Payment recorded & customer statement updated") {
        val policy = container.authRepo.parseShopPolicyConfig(settings.value).overpaymentPolicy
        container.customerRepo.receivePayment(
            customerId = customerId,
            amountPaise = amountPaise,
            paymentMethod = method,
            paymentDateUtc = dateUtc,
            referenceNumber = referenceNumber,
            notes = notes,
            overpaymentPolicy = policy
        )
        refreshCustomerProtectedExcel(customerId)
        triggerBackgroundSync()
    }

    fun reverseCustomerTx(
        txId: String,
        reason: String,
        replacementDebitPaise: Long? = null,
        replacementCreditPaise: Long? = null,
        replacementDesc: String? = null
    ) = launchSafely("Reversal entry posted (original preserved)") {
        val existingTx = container.database.customerTransactionDao().getById(txId)
        container.customerRepo.reverseAndOptionallyCorrectTransaction(
            originalTxId = txId,
            reason = reason,
            replacementDebitPaise = replacementDebitPaise,
            replacementCreditPaise = replacementCreditPaise,
            replacementDescription = replacementDesc
        )
        if (existingTx != null) {
            refreshCustomerProtectedExcel(existingTx.customerId)
        }
        triggerBackgroundSync()
    }

    fun addProduct(
        name: String,
        sku: String,
        barcode: String,
        categoryId: String,
        brand: String,
        unit: String,
        purchasePricePaise: Long,
        sellingPricePaise: Long,
        openingStockMillis: Long,
        minimumStockMillis: Long,
        description: String
    ) = launchSafely("Product added") {
        container.inventorySalesRepo.addProduct(
            name, sku, barcode, categoryId, brand, unit,
            purchasePricePaise, sellingPricePaise, openingStockMillis, minimumStockMillis, description
        )
    }

    fun updateProduct(
        productId: String,
        name: String,
        sku: String,
        barcode: String,
        categoryId: String,
        brand: String,
        unit: String,
        purchasePricePaise: Long,
        sellingPricePaise: Long,
        minimumStockMillis: Long,
        description: String,
        status: String
    ) = launchSafely("Product updated") {
        container.inventorySalesRepo.updateProduct(
            productId, name, sku, barcode, categoryId, brand, unit,
            purchasePricePaise, sellingPricePaise, minimumStockMillis, description, status
        )
    }

    fun addCategory(name: String) = launchSafely("Category added") {
        container.inventorySalesRepo.addCategory(name)
    }

    fun adjustStock(
        productId: String,
        type: StockMovementType,
        deltaMillis: Long,
        reason: String
    ) = launchSafely("Stock movement recorded") {
        container.inventorySalesRepo.recordStockAdjustment(productId, type, deltaMillis, reason)
    }

    fun recordSale(
        customerId: String?,
        lines: List<CartLineInput>,
        discountPaise: Long,
        paymentMethod: PaymentMethod,
        amountReceivedPaise: Long,
        overrideNegativeStock: Boolean,
        notes: String,
        onCreated: (String) -> Unit = {}
    ) = launchSafely("Sale completed & saved locally") {
        val tax = container.authRepo.parseTaxConfig(settings.value)
        val policy = container.authRepo.parseShopPolicyConfig(settings.value)
        val saleId = container.inventorySalesRepo.recordSale(
            customerId = customerId,
            lines = lines,
            orderDiscountPaise = discountPaise,
            taxEnabled = tax.enabled,
            taxRateBps = tax.defaultRateBps,
            paymentMethod = paymentMethod,
            amountReceivedPaise = amountReceivedPaise,
            allowNegativeStockOverride = overrideNegativeStock || policy.allowNegativeStock,
            notes = notes
        )
        if (!customerId.isNullOrBlank()) {
            refreshCustomerProtectedExcel(customerId)
        }
        triggerBackgroundSync()
        withContext(Dispatchers.Main) { onCreated(saleId) }
    }

    fun reverseSale(saleId: String, reason: String) = launchSafely("Sale reversed & stock restored") {
        val sale = container.database.salesDao().getSaleById(saleId)
        container.inventorySalesRepo.reverseSale(saleId, reason)
        if (!sale?.customerId.isNullOrBlank()) {
            refreshCustomerProtectedExcel(sale!!.customerId!!)
        }
        triggerBackgroundSync()
    }

    fun addSupplier(
        name: String,
        phone: String,
        email: String,
        address: String,
        openingPayablePaise: Long,
        notes: String
    ) = launchSafely("Supplier added") {
        container.businessRepo.addSupplier(name, phone, email, address, openingPayablePaise, notes)
    }

    fun recordPurchase(
        supplierId: String,
        invoiceNumber: String,
        lines: List<PurchaseLineInput>,
        amountPaidPaise: Long,
        paymentMethod: PaymentMethod,
        notes: String
    ) = launchSafely("Purchase recorded & stock updated") {
        container.businessRepo.recordPurchase(supplierId, invoiceNumber, lines, amountPaidPaise, paymentMethod, notes)
    }

    fun returnPurchase(purchaseId: String, reason: String) = launchSafely("Purchase returned") {
        container.businessRepo.returnPurchase(purchaseId, reason)
    }

    fun paySupplier(supplierId: String, amountPaise: Long, method: PaymentMethod, notes: String) =
        launchSafely("Supplier payment recorded") {
            container.businessRepo.paySupplier(supplierId, amountPaise, method, notes)
        }

    fun addExpense(category: ExpenseCategory, amountPaise: Long, method: PaymentMethod, description: String) =
        launchSafely("Expense recorded") {
            container.businessRepo.addExpense(category, amountPaise, method, description)
        }

    fun reverseExpense(expenseId: String, reason: String) = launchSafely("Expense reversed") {
        container.businessRepo.reverseExpense(expenseId, reason)
    }

    fun updateShopProfile(
        shopName: String,
        address: String,
        phone: String,
        email: String,
        invoicePrefix: String,
        timezone: String
    ) = launchSafely("Shop profile saved") {
        container.authRepo.updateShopProfile(shopName, address, phone, email, invoicePrefix, timezone)
    }

    fun updatePolicies(tax: TaxConfig, policy: ShopPolicyConfig, backup: BackupConfig) =
        launchSafely("Policies & configuration saved") {
            container.authRepo.updateTaxAndPolicies(tax, policy, backup)
        }

    fun setBiometricEnabled(enabled: Boolean) = launchSafely {
        container.securePrefs.setBiometricEnabled(enabled)
    }

    fun setObscureRecents(enabled: Boolean) = launchSafely {
        container.securePrefs.setObscureRecents(enabled)
    }

    fun setAutoLockSeconds(seconds: Int) = launchSafely {
        container.securePrefs.setAutoLockSeconds(seconds)
    }

    fun createEmployee(name: String, pin: String, permissions: EmployeePermissions) =
        launchSafely("Employee account added") {
            container.authRepo.createEmployee(name, pin, permissions)
        }

    fun verifyAuditChain(onResult: (AuditVerificationResult) -> Unit) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { container.authRepo.verifyAuditIntegrity() }
            onResult(res)
        }
    }

    // Google OAuth & Sheets Sync
    fun connectGoogleAccount() {
        viewModelScope.launch {
            val step = withContext(Dispatchers.IO) { container.googleAuthManager.requestAuthorization() }
            when (step) {
                is OAuthStepResult.Authorized -> _uiEvents.emit(UiEvent.Snackbar("Connected ${step.email}"))
                is OAuthStepResult.NeedsUserConsent -> _uiEvents.emit(UiEvent.RequestGoogleConsent(step))
                is OAuthStepResult.Failed -> _uiEvents.emit(UiEvent.Snackbar(step.message, isError = true))
            }
        }
    }

    fun handleGoogleAuthResult(data: Intent?) {
        viewModelScope.launch {
            val step = withContext(Dispatchers.IO) { container.googleAuthManager.handleActivityResultIntent(data) }
            when (step) {
                is OAuthStepResult.Authorized -> _uiEvents.emit(UiEvent.Snackbar("Connected ${step.email}"))
                is OAuthStepResult.Failed -> _uiEvents.emit(UiEvent.Snackbar(step.message, isError = true))
                else -> Unit
            }
        }
    }

    fun disconnectGoogleAccount() = launchSafely("Google account disconnected (local data untouched)") {
        container.googleAuthManager.disconnectAccount()
    }

    fun enableCustomerSharing(customerId: String, email: String) =
        launchSafely("Customer read-only Google Sheet created & synced") {
            container.sheetSyncService.enableSharingForCustomer(customerId, email)
        }

    fun revokeCustomerSharing(customerId: String) =
        launchSafely("Customer Google Sheet access revoked") {
            container.sheetSyncService.revokeCustomerAccess(customerId)
        }

    fun syncNow() {
        viewModelScope.launch {
            _isSyncingNow.value = true
            try {
                val count = withContext(Dispatchers.IO) {
                    container.sheetSyncService.retryAllFailed()
                    container.sheetSyncService.processPendingOutbox()
                }
                _uiEvents.emit(
                    UiEvent.Snackbar(
                        if (count > 0) "Synced $count queued customer update(s)" else "Sync queue checked"
                    )
                )
            } catch (e: Exception) {
                _uiEvents.emit(UiEvent.Snackbar(e.message ?: "Sync failed", isError = true))
            } finally {
                _isSyncingNow.value = false
            }
        }
    }

    private fun triggerBackgroundSync() {
        SyncWorker.enqueueWhenConnected(container.appContext)
    }

    fun enqueueBackgroundSync(context: android.content.Context) {
        SyncWorker.enqueueWhenConnected(context)
    }

    // Backup & Restore
    fun createManualBackup(passphrase: String, safUri: Uri? = null) =
        launchSafely(if (safUri != null) "Encrypted backup exported & verified" else "Local encrypted backup verified") {
            val cfg = container.authRepo.parseBackupConfig(settings.value)
            container.backupManager.createVerifiedBackup(
                passphrase = passphrase.toCharArray(),
                backupType = "MANUAL",
                destinationUri = safUri,
                retentionConfig = cfg
            )
        }

    fun inspectBackupUri(uri: Uri, passphrase: String, context: android.content.Context, onPreview: (BackupPreviewInfo, ByteArray) -> Unit) {
        viewModelScope.launch {
            try {
                val (preview, bytes) = withContext(Dispatchers.IO) {
                    val b = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("Cannot read backup file")
                    val p = container.backupManager.inspectAndVerifyBackup(b, passphrase.toCharArray())
                    p to b
                }
                onPreview(preview, bytes)
            } catch (e: Exception) {
                _uiEvents.emit(UiEvent.Snackbar(e.message ?: "Backup verification failed", isError = true))
            }
        }
    }

    fun confirmRestoreBackup(bytes: ByteArray, passphrase: String) =
        launchSafely("Database restored & verified safely") {
            container.backupManager.restoreFromEncryptedBytes(bytes, passphrase.toCharArray())
            _dbEpoch.value = _dbEpoch.value + 1
        }

    // Export & Print
    fun exportAndShare(fileName: String, mimeType: String, bytes: ByteArray, safUri: Uri? = null) {
        viewModelScope.launch {
            try {
                if (safUri != null) {
                    withContext(Dispatchers.IO) { container.exportManager.writeToSafUri(safUri, bytes) }
                    _uiEvents.emit(UiEvent.Snackbar("Saved $fileName"))
                } else {
                    val intent = withContext(Dispatchers.IO) {
                        container.exportManager.shareTempFile(fileName, mimeType, bytes)
                    }
                    _uiEvents.emit(UiEvent.ShareIntent(Intent.createChooser(intent, "Share $fileName")))
                }
            } catch (e: Exception) {
                _uiEvents.emit(UiEvent.Snackbar(e.message ?: "Export failed", isError = true))
            }
        }
    }

    fun printTablePdf(jobName: String, spec: TableExportSpec) {
        viewModelScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { container.exportManager.generatePdfBytes(spec) }
                container.exportManager.printPdf(jobName, bytes)
            } catch (e: Exception) {
                _uiEvents.emit(UiEvent.Snackbar(e.message ?: "Print failed", isError = true))
            }
        }
    }

    fun importProductsPreview(uri: Uri, onPreview: (ImportedSpreadsheetPreview) -> Unit) {
        viewModelScope.launch {
            try {
                val preview = withContext(Dispatchers.IO) { container.importHelper.parseUri(uri) }
                onPreview(preview)
            } catch (e: Exception) {
                _uiEvents.emit(UiEvent.Snackbar(e.message ?: "Import parse failed", isError = true))
            }
        }
    }

    fun commitImportedProducts(preview: ImportedSpreadsheetPreview) =
        launchSafely("Products imported") {
            val defaultCatId = categories.value.firstOrNull()?.id
                ?: container.inventorySalesRepo.addCategory("General")
            var imported = 0
            for (row in preview.rows) {
                val name = row.getOrNull(0)?.trim().orEmpty()
                if (name.isEmpty()) continue
                val sku = row.getOrNull(1)?.trim().orEmpty()
                val barcode = row.getOrNull(2)?.trim().orEmpty()
                val unit = row.getOrNull(3)?.trim()?.ifEmpty { "Piece" } ?: "Piece"
                val buyPaise = MoneyUtils.parseRupeesToPaise(row.getOrNull(4).orEmpty()) ?: 0L
                val sellPaise = MoneyUtils.parseRupeesToPaise(row.getOrNull(5).orEmpty()) ?: buyPaise
                val qtyMillis = MoneyUtils.parseQuantityToMillis(row.getOrNull(6).orEmpty(), allowZero = true) ?: 0L
                container.inventorySalesRepo.addProduct(
                    name = name,
                    sku = sku,
                    barcode = barcode,
                    categoryId = defaultCatId,
                    brand = "",
                    unit = unit,
                    purchasePricePaise = buyPaise,
                    sellingPricePaise = sellPaise,
                    openingStockMillis = qtyMillis,
                    minimumStockMillis = 5_000L,
                    description = "Imported via spreadsheet"
                )
                imported++
            }
            require(imported > 0) { "No valid product rows found (expected: Name, SKU, Barcode, Unit, BuyPrice, SellPrice, Stock)" }
        }

    // Physical Khatabook Import (Photo / PDF / Excel / CSV / Pasted Text)
    fun parseKhatabookUri(
        uri: Uri,
        forcedKind: String? = null,
        onResult: (KhatabookImportResult) -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    container.khatabookImportParser.parseUri(uri, forcedKind)
                }
                onResult(res)
            } catch (e: Exception) {
                val msg = e.message ?: "Could not read physical khatabook file"
                onError(msg)
                _uiEvents.emit(UiEvent.Snackbar(msg, isError = true))
            }
        }
    }

    fun reparseKhatabookText(rawText: String, sourceLabel: String = "Manual / OCR Text"): KhatabookImportResult {
        val entries = container.khatabookImportParser.parseLinesFromText(rawText)
        return KhatabookImportResult(
            sourceLabel = sourceLabel,
            rawExtractedText = rawText,
            entries = entries,
            warnings = if (entries.isEmpty()) listOf("No valid amount rows parsed from text.") else emptyList()
        )
    }

    fun commitKhatabookEntries(
        customerId: String,
        entries: List<ParsedKhatabookEntry>,
        paymentMethod: PaymentMethod = PaymentMethod.CASH
    ) = launchSafely("Physical Khatabook entries imported") {
        val selected = entries.filter { it.selected && it.amountPaise > 0L }
            .sortedBy { it.dateMillis }
        require(selected.isNotEmpty()) { "Select at least one valid entry to import" }
        val policy = container.authRepo.parseShopPolicyConfig(settings.value).overpaymentPolicy

        for (entry in selected) {
            val cleanDesc = entry.description.trim().ifBlank {
                if (entry.type == ImportedKhatabookEntryType.UDHAAR) "Imported Khata Udhaar" else "Imported Khata Payment"
            }
            if (entry.type == ImportedKhatabookEntryType.UDHAAR) {
                container.customerRepo.addManualUdhaar(
                    customerId = customerId,
                    amountPaise = entry.amountPaise,
                    description = cleanDesc,
                    transactionDateUtc = entry.dateMillis,
                    notes = "Imported from physical khatabook"
                )
            } else {
                container.customerRepo.receivePayment(
                    customerId = customerId,
                    amountPaise = entry.amountPaise,
                    paymentMethod = paymentMethod,
                    paymentDateUtc = entry.dateMillis,
                    referenceNumber = "",
                    notes = cleanDesc,
                    overpaymentPolicy = policy
                )
            }
        }
        refreshCustomerProtectedExcel(customerId)
        triggerBackgroundSync()
    }

    // Customer Protected Auto-Synced Excel & WhatsApp Sharing
    suspend fun buildCustomerStatementSpec(customerId: String): TableExportSpec {
        val customer = container.database.customerDao().getById(customerId)
            ?: throw IllegalArgumentException("Customer not found")
        val shopSettings = container.database.settingsDao().getSettingsOnce()
        val shopName = shopSettings?.shopName ?: "Shop Manager"
        val tz = shopSettings?.timezone ?: DateTimeUtils.DEFAULT_TIMEZONE
        val rawLedger = container.database.customerTransactionDao().getCustomerLedgerOnce(customerId)
        val runningRows = AccountingEngine.computeRunningBalances(customer.openingBalancePaise, rawLedger)
        val totalDebits = rawLedger.sumOf { it.debitPaise }
        val totalCredits = rawLedger.sumOf { it.creditPaise }
        val closingBalance = runningRows.lastOrNull()?.runningBalancePaise ?: customer.openingBalancePaise

        return TableExportSpec(
            title = "$shopName — Customer Statement",
            subtitleLines = listOf(
                "Customer: ${customer.name} (${customer.phone})",
                "Generated: ${DateTimeUtils.formatDateTime(System.currentTimeMillis(), tz)} · Currency: INR (₹)",
                "Opening Balance: ${MoneyUtils.formatInr(customer.openingBalancePaise)}"
            ),
            headers = listOf("Date", "Time", "Type", "Description", "Debit", "Credit", "Balance"),
            rows = runningRows.map { entry ->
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
                "Total Debit: ${MoneyUtils.formatInr(totalDebits)} | Total Credit: ${MoneyUtils.formatInr(totalCredits)}",
                "Closing Outstanding Balance: ${MoneyUtils.formatInr(closingBalance)}"
            ),
            numericColumnIndices = setOf(4, 5, 6),
            shopBannerLabel = shopName
        )
    }

    suspend fun refreshCustomerProtectedExcel(customerId: String): java.io.File {
        val spec = buildCustomerStatementSpec(customerId)
        return container.exportManager.writeCustomerProtectedExcel(customerId, spec)
    }

    fun getCustomerExcelLastUpdated(customerId: String): Long? =
        container.exportManager.getCustomerSheetLastUpdated(customerId)

    fun shareCustomerExcelToWhatsApp(customerId: String) {
        viewModelScope.launch {
            try {
                val intent = withContext(Dispatchers.IO) {
                    val customer = container.database.customerDao().getById(customerId)
                        ?: throw IllegalArgumentException("Customer not found")
                    val shopSettings = container.database.settingsDao().getSettingsOnce()
                    val shopName = shopSettings?.shopName ?: "Shop Manager"
                    val ledger = container.database.customerTransactionDao().getCustomerLedgerOnce(customerId)
                    val balance = AccountingEngine.computeCustomerBalance(customer.openingBalancePaise, ledger)
                    val xlsxFile = refreshCustomerProtectedExcel(customerId)
                    container.exportManager.buildWhatsAppExcelIntent(
                        customerName = customer.name,
                        customerPhone = customer.phone,
                        shopName = shopName,
                        balanceText = MoneyUtils.formatInr(balance),
                        xlsxFile = xlsxFile
                    )
                }
                _uiEvents.emit(UiEvent.ShareIntent(intent))
            } catch (e: Exception) {
                _uiEvents.emit(UiEvent.Snackbar(e.message ?: "WhatsApp Excel share failed", isError = true))
            }
        }
    }

    fun shareCustomerSheetLinkToWhatsApp(customerId: String, sheetUrl: String) {
        viewModelScope.launch {
            try {
                val intent = withContext(Dispatchers.IO) {
                    val customer = container.database.customerDao().getById(customerId)
                        ?: throw IllegalArgumentException("Customer not found")
                    val shopSettings = container.database.settingsDao().getSettingsOnce()
                    val shopName = shopSettings?.shopName ?: "Shop Manager"
                    val ledger = container.database.customerTransactionDao().getCustomerLedgerOnce(customerId)
                    val balance = AccountingEngine.computeCustomerBalance(customer.openingBalancePaise, ledger)
                    val message = buildString {
                        append("Namaste ${customer.name},\n")
                        append("View your live auto-updated read-only Khata ledger from $shopName:\n")
                        append("$sheetUrl\n")
                        append("Current Outstanding Balance: ${MoneyUtils.formatInr(balance)}")
                    }
                    container.exportManager.buildWhatsAppMessageIntent(customer.phone, message)
                }
                _uiEvents.emit(UiEvent.ShareIntent(intent))
            } catch (e: Exception) {
                _uiEvents.emit(UiEvent.Snackbar(e.message ?: "WhatsApp link share failed", isError = true))
            }
        }
    }

    fun rebuildAllCustomerProtectedExcels() = launchSafely("Updated all customer read-only Excel sheets") {
        val allCustomers = container.database.customerDao().getAllCustomersOnce()
        for (c in allCustomers) {
            if (c.status == "ACTIVE") {
                refreshCustomerProtectedExcel(c.id)
            }
        }
    }

    // Helpers for reports & customer detail
    fun observeCustomer(customerId: String) = container.customerRepo.observeCustomer(customerId)
    fun observeCustomerLedger(customerId: String) = container.customerRepo.observeCustomerLedger(customerId)
    fun observeProductMovements(productId: String) = container.inventorySalesRepo.observeProductMovements(productId)
    fun observeSupplierLedger(supplierId: String) = container.businessRepo.observeSupplierLedger(supplierId)
    suspend fun getSaleItemsOnce(saleId: String) = container.inventorySalesRepo.getSaleItems(saleId)
    suspend fun findDuplicatePhone(phone: String): List<CustomerEntity> = container.customerRepo.findDuplicatePhoneMatches(phone)
    suspend fun findProductByBarcode(barcode: String) = container.inventorySalesRepo.findProductByBarcode(barcode)

    suspend fun buildAgeingReport(): List<AgeingRow> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val allCust = container.database.customerDao().getAllCustomersOnce()
        val allTxs = container.database.customerTransactionDao().getAllOnce().groupBy { it.customerId }
        allCust.mapNotNull { cust ->
            val txs = allTxs[cust.id].orEmpty().sortedWith(compareBy({ it.transactionDate }, { it.createdAt }))
            val row = AccountingEngine.computeCustomerAgeing(
                customerId = cust.id,
                customerName = cust.name,
                phone = cust.phone,
                openingBalancePaise = cust.openingBalancePaise,
                accountCreatedAtUtc = cust.createdAt,
                chronologicalTransactions = txs,
                asOfUtcMillis = now
            )
            if (row.totalOutstandingPaise > 0L) row else null
        }.sortedByDescending { it.totalOutstandingPaise }
    }

    fun computeProfitReportForRange(preset: DateFilterPreset): ProfitReport {
        val range = DateTimeUtils.rangeForPreset(preset, tzId = settings.value?.timezone)
        val filteredSales = sales.value
            .filter { it.saleDate in range.startUtcMillis..range.endUtcMillis }
            .map {
                com.example.data.local.entity.SaleEntity(
                    id = it.id,
                    invoiceNumber = it.invoiceNumber,
                    customerId = it.customerId,
                    subtotalPaise = it.subtotalPaise,
                    discountPaise = it.discountPaise,
                    taxPaise = it.taxPaise,
                    totalPaise = it.totalPaise,
                    amountReceivedPaise = it.amountReceivedPaise,
                    creditAmountPaise = it.creditAmountPaise,
                    paymentMethod = it.paymentMethod,
                    notes = it.notes,
                    status = it.status,
                    saleDate = it.saleDate,
                    createdAt = it.createdAt
                )
            }
        val filteredExpenses = expenses.value.filter { it.expenseDate in range.startUtcMillis..range.endUtcMillis }
        val itemsBySale = allSaleItems.value.groupBy { it.saleId }
        return AccountingEngine.computeProfitReport(filteredSales, itemsBySale, filteredExpenses)
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ShopViewModel(container) as T
        }
    }
}
