package com.example

import com.example.core.util.InputValidator
import com.example.core.util.MoneyUtils
import com.example.core.util.SearchMatcher
import com.example.data.local.entity.CustomerTransactionEntity
import com.example.data.local.entity.ExpenseEntity
import com.example.data.local.entity.SaleEntity
import com.example.data.local.entity.SaleItemEntity
import com.example.domain.AccountingEngine
import com.example.domain.model.CartLineInput
import com.example.domain.model.OverpaymentPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class AccountingAndMoneyUnitTest {

    @Test
    fun `paise parsing and Indian INR formatting work accurately without floats`() {
        assertEquals(123456L, MoneyUtils.parseRupeesToPaise("1,234.56"))
        assertEquals(50000L, MoneyUtils.parseRupeesToPaise("₹500"))
        assertNull(MoneyUtils.parseRupeesToPaise("-10", allowNegative = false))
        assertEquals(-1000L, MoneyUtils.parseRupeesToPaise("-10", allowNegative = true))
        assertEquals("₹1,23,456.78", MoneyUtils.formatInr(12345678L))
        assertEquals("-₹500.00", MoneyUtils.formatInr(-50000L))
    }

    @Test
    fun `customer running balance follows Opening plus Debits minus Credits`() {
        val opening = 50_000L // ₹500
        val txs = listOf(
            tx("1", debit = 30_000L, credit = 0L, date = 1000L),
            tx("2", debit = 0L, credit = 40_000L, date = 2000L),
            tx("3", debit = 20_000L, credit = 0L, date = 3000L)
        )
        val rows = AccountingEngine.computeRunningBalances(opening, txs)
        assertEquals(80_000L, rows[0].runningBalancePaise) // ₹800
        assertEquals(40_000L, rows[1].runningBalancePaise) // ₹400
        assertEquals(60_000L, rows[2].runningBalancePaise) // ₹600
        assertEquals(60_000L, AccountingEngine.computeCustomerBalance(opening, txs))
    }

    @Test
    fun `overpayment respects configurable advance vs block policy`() {
        val advanceRemaining = AccountingEngine.evaluatePayment(
            currentBalancePaise = 50_000L,
            paymentPaise = 75_000L,
            policy = OverpaymentPolicy.CREDIT_ADVANCE
        )
        assertEquals(-25_000L, advanceRemaining)

        assertThrows(IllegalArgumentException::class.java) {
            AccountingEngine.evaluatePayment(
                currentBalancePaise = 50_000L,
                paymentPaise = 75_000L,
                policy = OverpaymentPolicy.BLOCK_OVERPAYMENT
            )
        }
    }

    @Test
    fun `sale totals compute discount, tax, and credit split with integer rounding`() {
        val lines = listOf(
            CartLineInput("p1", "Rice", "Kg", 2500L, 6000L, 4500L), // 2.5 * 60 = 150.00 (15000 paise)
            CartLineInput("p2", "Soap", "Piece", 2000L, 2500L, 1800L) // 2 * 25 = 50.00 (5000 paise)
        )
        val totals = AccountingEngine.computeSaleTotals(
            lines = lines,
            orderDiscountPaise = 1000L, // ₹10 discount
            globalTaxRateBps = 500, // 5%
            taxEnabled = true,
            amountReceivedPaise = 10000L // ₹100 cash
        )
        assertEquals(20000L, totals.subtotalPaise)
        assertEquals(1000L, totals.discountPaise)
        assertEquals(950L, totals.taxPaise) // 5% of ₹190 = ₹9.50
        assertEquals(19950L, totals.totalPayablePaise)
        assertEquals(10000L, totals.amountReceivedPaise)
        assertEquals(9950L, totals.creditAmountPaise)
    }

    @Test
    fun `weighted average cost updates accurately on purchase`() {
        val newCost = AccountingEngine.computeWeightedAverageCostPaise(
            existingStockMillis = 10_000L, // 10 units @ ₹100
            existingUnitCostPaise = 10_000L,
            incomingQtyMillis = 10_000L, // 10 units @ ₹140
            incomingUnitCostPaise = 14_000L
        )
        assertEquals(12_000L, newCost) // ₹120 average
    }

    @Test
    fun `profit calculation distinguishes revenue, COGS, gross profit, expenses, and net profit`() {
        val sale = SaleEntity("s1", "INV-1", null, 20000L, 2000L, 0L, 18000L, 18000L, 0L, "CASH", "", "COMPLETED", 1000L, 1000L)
        val items = listOf(SaleItemEntity("i1", "s1", "p1", "Oil", "L", 1000L, 20000L, 12000L, 2000L, 0L, 18000L))
        val expense = ExpenseEntity("e1", "RENT", 3000L, "Daily share", "CASH", null, 1000L, 1000L, "POSTED")

        val report = AccountingEngine.computeProfitReport(listOf(sale), mapOf("s1" to items), listOf(expense))
        assertEquals(18000L, report.revenuePaise)
        assertEquals(12000L, report.costOfGoodsSoldPaise)
        assertEquals(6000L, report.grossProfitPaise)
        assertEquals(3000L, report.operatingExpensesPaise)
        assertEquals(3000L, report.netOperatingProfitPaise)
    }

    @Test
    fun `FIFO customer ageing distributes unpaid balances across day buckets`() {
        val day = 86_400_000L
        val now = 100 * day
        val txs = listOf(
            tx("t1", debit = 10_000L, credit = 0L, date = now - 95 * day), // >90d
            tx("t2", debit = 20_000L, credit = 0L, date = now - 40 * day), // 31-60d
            tx("t3", debit = 15_000L, credit = 0L, date = now - 3 * day),  // 0-7d
            tx("t4", debit = 0L, credit = 15_000L, date = now - 1 * day)   // pays off oldest 10k + 5k of 31-60d
        )
        val ageing = AccountingEngine.computeCustomerAgeing("c1", "Rahul", "9876543210", 0L, now - 100 * day, txs, now)
        assertEquals(30_000L, ageing.totalOutstandingPaise)
        assertEquals(0L, ageing.bucketOver90Paise)
        assertEquals(15_000L, ageing.bucket31To60Paise)
        assertEquals(15_000L, ageing.bucket0To7Paise)
    }

    @Test
    fun `spreadsheet import sanitizer neutralizes formula injection`() {
        assertEquals("SUM(A1:A2)", InputValidator.sanitizeSpreadsheetCell("=SUM(A1:A2)"))
        assertEquals("cmd", InputValidator.sanitizeSpreadsheetCell("+@cmd"))
    }

    @Test
    fun `fuzzy search matches phonetic and typo variations like hira lal pal and heera lal paap`() {
        val customers = listOf("Ramesh Kumar", "Heera Lal Pal", "Suresh Gupta", "Mohan Lal")

        val exactPhonetic = SearchMatcher.search(customers, "hira lal pal") { listOf(it) }
        assertEquals("Heera Lal Pal", exactPhonetic.items.firstOrNull())

        val singlePhonetic = SearchMatcher.search(customers, "hira") { listOf(it) }
        assertEquals("Heera Lal Pal", singlePhonetic.items.firstOrNull())

        val partial = SearchMatcher.search(customers, "heera lal") { listOf(it) }
        assertEquals("Heera Lal Pal", partial.items.firstOrNull())

        val typoLastWord = SearchMatcher.search(customers, "heera lal paap") { listOf(it) }
        assertEquals("Heera Lal Pal", typoLastWord.items.firstOrNull())

        val unrelated = SearchMatcher.search(customers, "zxywvut") { listOf(it) }
        assertEquals(0, unrelated.items.size)
    }

    private fun tx(id: String, debit: Long, credit: Long, date: Long) = CustomerTransactionEntity(
        id = id,
        customerId = "c1",
        transactionType = if (debit > 0) "MANUAL_UDHAAR" else "PAYMENT_RECEIVED",
        debitPaise = debit,
        creditPaise = credit,
        description = "test",
        transactionDate = date,
        createdAt = date,
        createdBy = "owner"
    )
}
