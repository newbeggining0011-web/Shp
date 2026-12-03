package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.security.CryptoManager
import com.example.core.security.EmployeePermissions
import com.example.core.security.SecurePreferences
import com.example.core.security.SessionManager
import com.example.core.security.UserRole
import com.example.data.export.ExportManager
import com.example.data.export.ImportedKhatabookEntryType
import com.example.data.export.KhatabookImportParser
import com.example.data.export.SpreadsheetImportHelper
import com.example.data.export.TableExportSpec
import com.example.data.local.ShopDatabase
import com.example.data.local.entity.CustomerShareEntity
import com.example.data.repository.AuditAndOutboxHelper
import com.example.data.repository.AuthAndSettingsRepository
import com.example.data.repository.BusinessOperationsRepository
import com.example.data.repository.CustomerAndLedgerRepository
import com.example.data.repository.InventoryAndSalesRepository
import com.example.data.repository.PinLoginResult
import com.example.domain.AccountingEngine
import com.example.domain.model.CartLineInput
import com.example.domain.model.ExpenseCategory
import com.example.domain.model.PaymentMethod
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OfflineShopIntegrationRobolectricTest {

    private lateinit var db: ShopDatabase
    private lateinit var crypto: CryptoManager
    private lateinit var sessionManager: SessionManager
    private lateinit var authRepo: AuthAndSettingsRepository
    private lateinit var customerRepo: CustomerAndLedgerRepository
    private lateinit var salesRepo: InventoryAndSalesRepository
    private lateinit var businessRepo: BusinessOperationsRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = ShopDatabase.createInMemoryForTest(context)
        crypto = CryptoManager(useAndroidKeystore = false)
        val securePrefs = SecurePreferences(context, crypto)
        sessionManager = SessionManager()
        val audit = AuditAndOutboxHelper(db, crypto)
        authRepo = AuthAndSettingsRepository(db, crypto, securePrefs, sessionManager, audit)
        customerRepo = CustomerAndLedgerRepository(db, sessionManager, audit)
        salesRepo = InventoryAndSalesRepository(db, sessionManager, audit)
        businessRepo = BusinessOperationsRepository(db, sessionManager, audit)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `complete offline shop lifecycle preserves ledger, stock, outbox, and audit integrity`() = runBlocking {
        // 1. First-time owner setup (offline)
        authRepo.completeFirstTimeSetup(
            shopName = "Kirana Store",
            ownerName = "Ramesh",
            shopPhone = "9876543210",
            pin = "1357",
            recoveryQuestion = "City?",
            recoveryAnswer = "Jaipur",
            backupPassphrase = "BackupSecret123"
        )

        // 2. Add customer with ₹500 opening balance & enable sharing record
        val custId = customerRepo.addCustomer("Amit Sharma", "9988776655", "amit@example.com", null, null, 50_000L)
        db.syncDao().upsertShare(
            CustomerShareEntity(
                id = "sh1",
                customerId = custId,
                googleAccountEmail = "amit@example.com",
                spreadsheetId = "sheet_123",
                spreadsheetUrl = "https://docs.google.com/spreadsheets/d/sheet_123",
                sharingStatus = "ENABLED",
                permissionStatus = "READER_GRANTED",
                createdAt = 1000L,
                updatedAt = 1000L
            )
        )

        // 3. Add product with 10 Kg opening stock
        val catId = db.categoryDao().getAllOnce().first().id
        val prodId = salesRepo.addProduct("Basmati Rice", "RICE1", "89012345", catId, "Royal", "Kilogram", 8_000L, 11_000L, 10_000L, 2_000L, "")

        // 4. Record POS sale of 3 Kg (₹330): ₹130 cash + ₹200 udhaar credit
        val saleId = salesRepo.recordSale(
            customerId = custId,
            lines = listOf(CartLineInput(prodId, "Basmati Rice", "Kilogram", 3_000L, 11_000L, 8_000L)),
            orderDiscountPaise = 0L,
            taxEnabled = false,
            taxRateBps = 0,
            paymentMethod = PaymentMethod.CASH,
            amountReceivedPaise = 13_000L
        )

        // Verify derived stock = 7 Kg
        assertEquals(7_000L, db.productDao().getCurrentStockMillis(prodId))

        // Verify customer balance = ₹500 opening + ₹200 udhaar = ₹700
        val customerAfterSale = db.customerDao().observeCustomerWithBalance(custId).first()!!
        assertEquals(70_000L, customerAfterSale.balancePaise)

        // 5. Receive partial payment ₹400 via UPI -> balance should be ₹300
        customerRepo.receivePayment(custId, 40_000L, PaymentMethod.UPI, referenceNumber = "UPI123")
        val customerAfterPay = db.customerDao().observeCustomerWithBalance(custId).first()!!
        assertEquals(30_000L, customerAfterPay.balancePaise)

        // 6. Reverse the sale -> stock restored to 10 Kg, credit ₹200 reversed -> balance ₹100
        salesRepo.reverseSale(saleId, "Customer returned unopened bag")
        assertEquals(10_000L, db.productDao().getCurrentStockMillis(prodId))
        val customerAfterReverse = db.customerDao().observeCustomerWithBalance(custId).first()!!
        assertEquals(10_000L, customerAfterReverse.balancePaise)

        // 7. Record an expense
        businessRepo.addExpense(ExpenseCategory.ELECTRICITY, 15_000L, PaymentMethod.CASH, "Shop bill")

        // 8. Verify offline sync outbox queued all customer ledger events
        val outbox = db.syncDao().getEligibleOutboxItems(Long.MAX_VALUE)
        assertEquals(3, outbox.size) // sale credit + payment + sale reversal

        // 9. Verify hash-chained audit log integrity across all mutations
        val auditLogs = db.auditDao().getAllChronologicalOnce()
        assertTrue(auditLogs.size >= 7)
        val verification = AccountingEngine.verifyAuditChain(auditLogs, crypto)
        assertTrue(verification.isValid)

        // 10. Verify employee PIN creation & login (while locked/different user)
        authRepo.createEmployee("Cashier Anita", "2468", EmployeePermissions())
        sessionManager.lock()
        val loginRes = authRepo.loginWithPin("2468", lockoutUntilUtc = 0L, currentFailedCount = 0)
        assertTrue(loginRes is PinLoginResult.Success)
        assertEquals(UserRole.EMPLOYEE, (loginRes as PinLoginResult.Success).session.role)
    }

    @Test
    fun `offline exports and CSV import sanitization work without internet`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val exporter = ExportManager(context)
        val spec = TableExportSpec(
            title = "Test Statement",
            subtitleLines = listOf("Shop: Kirana"),
            headers = listOf("Description", "Amount"),
            rows = listOf(
                listOf("=HYPERLINK(\"http://evil\")", "-500.00"),
                listOf("Sugar", "120.00")
            ),
            numericColumnIndices = setOf(1)
        )

        val xlsx = exporter.generateXlsxBytes(spec)
        assertTrue(xlsx.size > 100)
        assertEquals("PK", String(xlsx.copyOfRange(0, 2)))

        val csv = String(exporter.generateCsvBytes(spec))
        assertTrue(csv.contains("\"'=HYPERLINK"))
        assertTrue(csv.contains("\"-500.00\""))

        val importer = SpreadsheetImportHelper(context)
        val parsed = importer.parseCsv(ByteArrayInputStream("Name,Price\n=Evil,50\nRice,60\n".toByteArray()))
        assertEquals("Evil", parsed.rows[0][0])
        assertEquals(1, parsed.warnings.size)
    }

    @Test
    fun `first launch keeps FLAG_SECURE disabled so display and streaming preview remain visible`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val crypto = CryptoManager(useAndroidKeystore = false)
        val prefs = SecurePreferences(context, crypto)
        val defaultObscure = runBlocking { prefs.obscureRecents.first() }
        assertEquals(false, defaultObscure)
    }

    @Test
    fun `physical khatabook parser extracts udhaar and payment rows cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val importer = SpreadsheetImportHelper(context)
        val parser = KhatabookImportParser(context, importer)

        val rawOcr = """
            Date  Description  Debit  Credit
            12/05/2026 Sugar 5kg & Oil 450.00
            14/05/2026 Cash jama 200
            16-05-26 Atta 10kg 380 Dr
            18/05/2026 UPI GPay payment 150
        """.trimIndent()

        val entries = parser.parseLinesFromText(rawOcr)
        assertEquals(4, entries.size)
        assertEquals(ImportedKhatabookEntryType.UDHAAR, entries[0].type)
        assertEquals(45_000L, entries[0].amountPaise)
        assertEquals(ImportedKhatabookEntryType.PAYMENT, entries[1].type)
        assertEquals(20_000L, entries[1].amountPaise)
        assertEquals(ImportedKhatabookEntryType.UDHAAR, entries[2].type)
        assertEquals(38_000L, entries[2].amountPaise)
        assertEquals(ImportedKhatabookEntryType.PAYMENT, entries[3].type)
        assertEquals(15_000L, entries[3].amountPaise)
    }

    @Test
    fun `attractive customer XLSX embeds banner image, read-only sheetProtection, and PDF wraps long rows`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val exporter = ExportManager(context)
        val spec = TableExportSpec(
            title = "Kirana Store — Customer Statement",
            subtitleLines = listOf(
                "Customer: Heera Lal Pal (9876543210)",
                "Opening Balance: ₹500.00"
            ),
            headers = listOf("Date", "Time", "Type", "Description", "Debit", "Credit", "Balance"),
            rows = (1..35).map { idx ->
                listOf(
                    "02 Dec 2026",
                    "10:15 AM",
                    "MANUAL_UDHAAR",
                    "Item batch #$idx with a very long physical khatabook description including Basmati Rice, Mustard Oil, Sugar & Spices",
                    "250.00",
                    "0.00",
                    "${250 * idx}.00"
                )
            },
            summaryLines = listOf("Closing Outstanding Balance: ₹8,750.00"),
            numericColumnIndices = setOf(4, 5, 6),
            shopBannerLabel = "Kirana Store"
        )

        val xlsxFile = exporter.writeCustomerProtectedExcel("cust_heera", spec)
        assertTrue(xlsxFile.exists() && xlsxFile.length() > 500)

        val entryNames = mutableListOf<String>()
        var sheetXml = ""
        ZipInputStream(xlsxFile.inputStream()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entryNames.add(entry.name)
                if (entry.name == "xl/worksheets/sheet1.xml") {
                    sheetXml = String(zis.readBytes())
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        assertTrue(entryNames.contains("xl/media/image1.png"))
        assertTrue(entryNames.contains("xl/drawings/drawing1.xml"))
        assertTrue(sheetXml.contains("<sheetProtection"))
        assertTrue(sheetXml.contains("<drawing r:id=\"rId1\"/>"))

        val pageBitmaps = mutableListOf<android.graphics.Bitmap>()
        val pageCount = exporter.renderPdfPages(
            spec = spec,
            onStartPage = {
                val bmp = android.graphics.Bitmap.createBitmap(595, 842, android.graphics.Bitmap.Config.ARGB_8888)
                pageBitmaps.add(bmp)
                android.graphics.Canvas(bmp)
            },
            onFinishPage = {}
        )
        assertTrue(pageCount >= 2)
        assertEquals(pageCount, pageBitmaps.size)
        pageBitmaps.forEach { it.recycle() }

        val widths = exporter.computeProportionalWidths(spec.headers, spec.numericColumnIndices, 539f)
        assertTrue(widths[3] > widths[0]) // Description column wider than Date column
        assertEquals("919876543210", exporter.normalizeWhatsAppPhone("+91 98765-43210"))
        assertEquals("919876543210", exporter.normalizeWhatsAppPhone("9876543210"))

        // Preserve DB schema version 1 so upgrades never wipe existing customer data
        assertEquals(1, ShopDatabase.SCHEMA_VERSION)
    }
}
