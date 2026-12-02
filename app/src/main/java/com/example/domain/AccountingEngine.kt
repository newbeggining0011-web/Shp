package com.example.domain

import com.example.core.security.CryptoManager
import com.example.core.util.DateTimeUtils
import com.example.core.util.MoneyUtils
import com.example.data.local.entity.AuditLogEntity
import com.example.data.local.entity.CustomerTransactionEntity
import com.example.data.local.entity.ExpenseEntity
import com.example.data.local.entity.SaleEntity
import com.example.data.local.entity.SaleItemEntity
import com.example.domain.model.AgeingRow
import com.example.domain.model.AuditVerificationResult
import com.example.domain.model.CartLineInput
import com.example.domain.model.ComputedSaleTotals
import com.example.domain.model.LedgerEntryWithRunningBalance
import com.example.domain.model.OverpaymentPolicy
import com.example.domain.model.ProfitReport
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Pure domain accounting engine using exact integer paise arithmetic.
 */
object AccountingEngine {

    /**
     * Builds running balance rows from chronological customer transactions.
     * Formula: Balance = Opening Balance + Total Debits - Total Credits
     */
    fun computeRunningBalances(
        openingBalancePaise: Long,
        chronologicalTransactions: List<CustomerTransactionEntity>
    ): List<LedgerEntryWithRunningBalance> {
        var running = openingBalancePaise
        return chronologicalTransactions.map { tx ->
            running += tx.debitPaise - tx.creditPaise
            LedgerEntryWithRunningBalance(transaction = tx, runningBalancePaise = running)
        }
    }

    fun computeCustomerBalance(
        openingBalancePaise: Long,
        transactions: List<CustomerTransactionEntity>
    ): Long {
        var balance = openingBalancePaise
        for (tx in transactions) {
            balance += tx.debitPaise - tx.creditPaise
        }
        return balance
    }

    /**
     * Validates a payment against the current balance and overpayment policy.
     * Returns resulting remaining balance (may be negative if advance credit is allowed).
     */
    fun evaluatePayment(
        currentBalancePaise: Long,
        paymentPaise: Long,
        policy: OverpaymentPolicy
    ): Long {
        require(paymentPaise > 0L) { "Payment amount must be greater than zero" }
        if (policy == OverpaymentPolicy.BLOCK_OVERPAYMENT && paymentPaise > currentBalancePaise) {
            throw IllegalArgumentException(
                "Payment exceeds outstanding balance of ${MoneyUtils.formatInr(currentBalancePaise)}"
            )
        }
        return currentBalancePaise - paymentPaise
    }

    /**
     * Computes exact subtotal, discount, tax, total payable, and credit split for a POS cart.
     */
    fun computeSaleTotals(
        lines: List<CartLineInput>,
        orderDiscountPaise: Long,
        globalTaxRateBps: Int,
        taxEnabled: Boolean,
        amountReceivedPaise: Long
    ): ComputedSaleTotals {
        require(lines.isNotEmpty()) { "Cart cannot be empty" }
        require(orderDiscountPaise >= 0L) { "Discount cannot be negative" }
        require(amountReceivedPaise >= 0L) { "Amount received cannot be negative" }

        var subtotal = 0L
        var lineDiscountTotal = 0L
        for (line in lines) {
            require(line.quantityMillis > 0L) { "Quantity must be positive for ${line.productName}" }
            require(line.unitPricePaise >= 0L) { "Price cannot be negative for ${line.productName}" }
            require(line.lineDiscountPaise >= 0L) { "Line discount cannot be negative" }
            val lineGross = MoneyUtils.calculateLineAmount(line.quantityMillis, line.unitPricePaise)
            require(line.lineDiscountPaise <= lineGross) { "Discount exceeds line total for ${line.productName}" }
            subtotal += lineGross
            lineDiscountTotal += line.lineDiscountPaise
        }

        val totalDiscount = lineDiscountTotal + orderDiscountPaise
        require(totalDiscount <= subtotal) { "Total discount cannot exceed subtotal" }

        val discountedSubtotal = subtotal - totalDiscount
        val taxPaise = if (taxEnabled && globalTaxRateBps > 0) {
            MoneyUtils.calculatePercentBps(discountedSubtotal, globalTaxRateBps)
        } else {
            0L
        }

        val totalPayable = discountedSubtotal + taxPaise
        require(amountReceivedPaise <= totalPayable) {
            "Amount received cannot exceed total payable (${MoneyUtils.formatInr(totalPayable)})"
        }
        val creditAmount = totalPayable - amountReceivedPaise

        return ComputedSaleTotals(
            subtotalPaise = subtotal,
            discountPaise = totalDiscount,
            taxPaise = taxPaise,
            totalPayablePaise = totalPayable,
            amountReceivedPaise = amountReceivedPaise,
            creditAmountPaise = creditAmount
        )
    }

    /**
     * Computes new weighted average unit cost in paise when receiving a purchase batch.
     */
    fun computeWeightedAverageCostPaise(
        existingStockMillis: Long,
        existingUnitCostPaise: Long,
        incomingQtyMillis: Long,
        incomingUnitCostPaise: Long
    ): Long {
        if (incomingQtyMillis <= 0L) return existingUnitCostPaise
        val effectiveExistingQty = existingStockMillis.coerceAtLeast(0L)
        val totalQty = effectiveExistingQty + incomingQtyMillis
        if (totalQty <= 0L) return incomingUnitCostPaise

        val existingValue = BigDecimal.valueOf(effectiveExistingQty)
            .multiply(BigDecimal.valueOf(existingUnitCostPaise))
        val incomingValue = BigDecimal.valueOf(incomingQtyMillis)
            .multiply(BigDecimal.valueOf(incomingUnitCostPaise))
        return existingValue.add(incomingValue)
            .divide(BigDecimal.valueOf(totalQty), 0, RoundingMode.HALF_UP)
            .longValueExact()
    }

    /**
     * Computes Revenue, COGS, Gross Profit, Expenses, and Net Operating Profit.
     * Excludes REVERSED/RETURNED sales and REVERSED expenses.
     */
    fun computeProfitReport(
        sales: List<SaleEntity>,
        saleItemsBySaleId: Map<String, List<SaleItemEntity>>,
        expenses: List<ExpenseEntity>
    ): ProfitReport {
        val activeSales = sales.filter { it.status == "COMPLETED" }
        var revenue = 0L
        var cogs = 0L
        for (sale in activeSales) {
            revenue += (sale.subtotalPaise - sale.discountPaise)
            val items = saleItemsBySaleId[sale.id].orEmpty()
            for (item in items) {
                cogs += MoneyUtils.calculateLineAmount(
                    item.quantityMillis,
                    item.purchaseCostSnapshotPaise
                )
            }
        }
        val grossProfit = revenue - cogs
        val opExpenses = expenses
            .filter { it.status == "POSTED" }
            .sumOf { it.amountPaise }
        val netProfit = grossProfit - opExpenses
        return ProfitReport(
            revenuePaise = revenue,
            costOfGoodsSoldPaise = cogs,
            grossProfitPaise = grossProfit,
            operatingExpensesPaise = opExpenses,
            netOperatingProfitPaise = netProfit
        )
    }

    /**
     * Computes FIFO-settled ageing buckets (0-7, 8-30, 31-60, 61-90, >90 days) for an outstanding customer.
     */
    fun computeCustomerAgeing(
        customerId: String,
        customerName: String,
        phone: String,
        openingBalancePaise: Long,
        accountCreatedAtUtc: Long,
        chronologicalTransactions: List<CustomerTransactionEntity>,
        asOfUtcMillis: Long = System.currentTimeMillis()
    ): AgeingRow {
        data class DebitLot(val dateUtc: Long, var remainingPaise: Long)

        val lots = mutableListOf<DebitLot>()
        var totalCredits = 0L

        if (openingBalancePaise > 0L) {
            lots.add(DebitLot(accountCreatedAtUtc, openingBalancePaise))
        } else if (openingBalancePaise < 0L) {
            totalCredits += -openingBalancePaise
        }

        for (tx in chronologicalTransactions) {
            if (tx.debitPaise > 0L) {
                lots.add(DebitLot(tx.transactionDate, tx.debitPaise))
            }
            if (tx.creditPaise > 0L) {
                totalCredits += tx.creditPaise
            }
        }

        // Apply credits FIFO to oldest debit lots
        var creditsLeft = totalCredits
        for (lot in lots) {
            if (creditsLeft <= 0L) break
            val applied = minOf(lot.remainingPaise, creditsLeft)
            lot.remainingPaise -= applied
            creditsLeft -= applied
        }

        var b0 = 0L
        var b8 = 0L
        var b31 = 0L
        var b61 = 0L
        var b90 = 0L

        for (lot in lots) {
            if (lot.remainingPaise <= 0L) continue
            val ageDays = DateTimeUtils.daysBetween(lot.dateUtc, asOfUtcMillis)
            when {
                ageDays <= 7 -> b0 += lot.remainingPaise
                ageDays <= 30 -> b8 += lot.remainingPaise
                ageDays <= 60 -> b31 += lot.remainingPaise
                ageDays <= 90 -> b61 += lot.remainingPaise
                else -> b90 += lot.remainingPaise
            }
        }

        val total = b0 + b8 + b31 + b61 + b90
        return AgeingRow(
            customerId = customerId,
            customerName = customerName,
            phone = phone,
            totalOutstandingPaise = total,
            bucket0To7Paise = b0,
            bucket8To30Paise = b8,
            bucket31To60Paise = b31,
            bucket61To90Paise = b61,
            bucketOver90Paise = b90
        )
    }

    fun canonicalizeAuditRecord(
        sequenceNumber: Long,
        userId: String,
        eventType: String,
        entityType: String,
        entityId: String,
        eventData: String,
        createdAt: Long
    ): String {
        return "$sequenceNumber|$userId|$eventType|$entityType|$entityId|$eventData|$createdAt"
    }

    fun verifyAuditChain(
        chronologicalLogs: List<AuditLogEntity>,
        cryptoManager: CryptoManager
    ): AuditVerificationResult {
        var expectedPrevHash = "GENESIS"
        var expectedSeq = 1L
        for (log in chronologicalLogs) {
            if (log.sequenceNumber != expectedSeq) {
                return AuditVerificationResult(
                    isValid = false,
                    totalChecked = chronologicalLogs.size,
                    brokenSequenceNumber = log.sequenceNumber,
                    failureReason = "Audit sequence gap detected at #${log.sequenceNumber}"
                )
            }
            if (log.previousHash != expectedPrevHash) {
                return AuditVerificationResult(
                    isValid = false,
                    totalChecked = chronologicalLogs.size,
                    brokenSequenceNumber = log.sequenceNumber,
                    failureReason = "Previous hash mismatch at #${log.sequenceNumber}"
                )
            }
            val canonical = canonicalizeAuditRecord(
                sequenceNumber = log.sequenceNumber,
                userId = log.userId,
                eventType = log.eventType,
                entityType = log.entityType,
                entityId = log.entityId,
                eventData = log.eventData,
                createdAt = log.createdAt
            )
            if (!cryptoManager.verifyAuditHash(expectedPrevHash, canonical, log.currentHash)) {
                return AuditVerificationResult(
                    isValid = false,
                    totalChecked = chronologicalLogs.size,
                    brokenSequenceNumber = log.sequenceNumber,
                    failureReason = "Hash/HMAC signature verification failed at #${log.sequenceNumber}"
                )
            }
            expectedPrevHash = log.currentHash
            expectedSeq++
        }
        return AuditVerificationResult(isValid = true, totalChecked = chronologicalLogs.size)
    }
}
