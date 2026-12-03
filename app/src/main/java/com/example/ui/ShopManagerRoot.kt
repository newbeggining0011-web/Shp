package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.ShopTopBar
import com.example.ui.screens.BackupRestoreScreen
import com.example.ui.screens.CustomerDetailScreen
import com.example.ui.screens.CustomerSharingScreen
import com.example.ui.screens.CustomersScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.ExpensesScreen
import com.example.ui.screens.FirstTimeSetupScreen
import com.example.ui.screens.InventoryScreen
import com.example.ui.screens.KhataScreen
import com.example.ui.screens.PinLoginScreen
import com.example.ui.screens.PurchasesSuppliersScreen
import com.example.ui.screens.ReportsScreen
import com.example.ui.screens.SalesPosScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.ShopManagerTheme
import kotlinx.coroutines.launch

private data class NavSection(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val showInBottomBar: Boolean = false
)

private val SHOP_SECTIONS = listOf(
    NavSection("dashboard", "Dashboard", Icons.Filled.Dashboard, showInBottomBar = true),
    NavSection("sales", "Sales", Icons.Filled.PointOfSale, showInBottomBar = true),
    NavSection("khata", "Khata", Icons.Filled.AccountBalanceWallet, showInBottomBar = true),
    NavSection("customers", "Customers", Icons.Filled.People, showInBottomBar = true),
    NavSection("inventory", "Inventory", Icons.Filled.Inventory2, showInBottomBar = true),
    NavSection("purchases", "Purchases & Suppliers", Icons.Filled.ShoppingBag),
    NavSection("expenses", "Expenses", Icons.Filled.ReceiptLong),
    NavSection("reports", "Reports & Analytics", Icons.Filled.Assessment),
    NavSection("sharing", "Customer Sharing", Icons.Filled.CloudQueue),
    NavSection("backup", "Backup & Restore", Icons.Filled.Backup),
    NavSection("settings", "Settings", Icons.Filled.Settings)
)

@Composable
fun ShopManagerRoot(viewModel: ShopViewModel) {
    val context = LocalContext.current
    val needsSetup by viewModel.needsFirstSetup.collectAsStateWithLifecycle()
    val startupError by viewModel.startupError.collectAsStateWithLifecycle()
    val session by viewModel.session.collectAsStateWithLifecycle()
    val biometricEnabled by viewModel.biometricEnabled.collectAsStateWithLifecycle()
    val lockoutUntilUtc by viewModel.lockoutUntilUtc.collectAsStateWithLifecycle()
    val recoveryQuestion by viewModel.recoveryQuestion.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    val googleConsentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { res ->
        viewModel.handleGoogleAuthResult(res.data)
    }

    LaunchedEffect(Unit) {
        viewModel.uiEvents.collect { event ->
            when (event) {
                is UiEvent.Snackbar -> snackbarHostState.showSnackbar(event.message)
                is UiEvent.ShareIntent -> context.startActivity(event.intent)
                is UiEvent.RequestGoogleConsent -> {
                    val req = IntentSenderRequest.Builder(event.step.pendingIntent.intentSender).build()
                    googleConsentLauncher.launch(req)
                }
            }
        }
    }

    val settingsState = if (needsSetup == false) {
        viewModel.settings.collectAsStateWithLifecycle().value
    } else null
    val policyCfg = remember(settingsState) { viewModel.container.authRepo.parseShopPolicyConfig(settingsState) }

    ShopManagerTheme(themeMode = policyCfg.themeMode) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0)
        ) { outerPadding ->
            Box(modifier = Modifier.fillMaxSize().padding(outerPadding)) {
                when {
                    startupError != null -> {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center
                        ) {
                            Text(
                                text = "Unable to open encrypted shop database",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = startupError ?: "Initialization error",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            Spacer(Modifier.height(16.dp))
                            androidx.compose.material3.Button(onClick = { viewModel.refreshSetupState() }) {
                                Text("Retry")
                            }
                        }
                    }

                    needsSetup == null -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }

                    needsSetup == true -> {
                        FirstTimeSetupScreen(
                            onCompleteSetup = { shop, owner, phone, pin, q, a, backupPass ->
                                viewModel.completeFirstTimeSetup(shop, owner, phone, pin, q, a, backupPass)
                            }
                        )
                    }

                    session == null -> {
                        PinLoginScreen(
                            shopName = settingsState?.shopName ?: "Shop Manager",
                            biometricEnabled = biometricEnabled,
                            lockoutUntilUtc = lockoutUntilUtc,
                            recoveryQuestion = recoveryQuestion,
                            onSubmitPin = { viewModel.loginWithPin(it) },
                            onBiometricSuccess = { viewModel.unlockBiometric() },
                            onRecoverPin = { ans, newPin -> viewModel.recoverPin(ans, newPin) }
                        )
                    }

                    else -> {
                        AuthenticatedShopShell(viewModel = viewModel)
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthenticatedShopShell(viewModel: ShopViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    var currentRoute by remember { mutableStateOf("dashboard") }
    var selectedCustomerId by remember { mutableStateOf<String?>(null) }

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val bannerState by viewModel.bannerState.collectAsStateWithLifecycle()
    val metrics by viewModel.dashboardMetrics.collectAsStateWithLifecycle()
    val preset by viewModel.dashboardPreset.collectAsStateWithLifecycle()
    val securityStatus by viewModel.deviceSecurityStatus.collectAsStateWithLifecycle()
    val customers by viewModel.customers.collectAsStateWithLifecycle()
    val products by viewModel.products.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val sales by viewModel.sales.collectAsStateWithLifecycle()
    val suppliers by viewModel.suppliers.collectAsStateWithLifecycle()
    val purchases by viewModel.purchases.collectAsStateWithLifecycle()
    val expenses by viewModel.expenses.collectAsStateWithLifecycle()
    val shares by viewModel.customerShares.collectAsStateWithLifecycle()

    BackHandler(enabled = selectedCustomerId != null || currentRoute != "dashboard") {
        viewModel.notifyInteraction()
        if (selectedCustomerId != null) {
            selectedCustomerId = null
        } else {
            currentRoute = "dashboard"
        }
    }

    if (selectedCustomerId != null) {
        CustomerDetailScreen(
            customerId = selectedCustomerId!!,
            viewModel = viewModel,
            shares = shares,
            onBack = { selectedCustomerId = null }
        )
        return
    }

    val currentSection = SHOP_SECTIONS.firstOrNull { it.route == currentRoute } ?: SHOP_SECTIONS.first()

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 12.dp)
                ) {
                    Text(
                        text = settings?.shopName ?: "Shop Manager",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                    )
                    Text(
                        text = "Offline-First Ledger",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(6.dp))
                    SHOP_SECTIONS.forEach { sec ->
                        NavigationDrawerItem(
                            icon = { Icon(sec.icon, contentDescription = null) },
                            label = { Text(sec.label) },
                            selected = currentRoute == sec.route,
                            onClick = {
                                viewModel.notifyInteraction()
                                currentRoute = sec.route
                                scope.launch { drawerState.close() }
                            },
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 2.dp)
                                .testTag("drawer_${sec.route}")
                        )
                    }
                }
            }
        }
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isWide = maxWidth >= 600.dp

            Row(modifier = Modifier.fillMaxSize()) {
                if (isWide) {
                    NavigationRail {
                        Spacer(Modifier.height(12.dp))
                        SHOP_SECTIONS.filter { it.showInBottomBar }.forEach { sec ->
                            NavigationRailItem(
                                selected = currentRoute == sec.route,
                                onClick = {
                                    viewModel.notifyInteraction()
                                    currentRoute = sec.route
                                },
                                icon = { Icon(sec.icon, contentDescription = sec.label) },
                                label = { Text(sec.label) }
                            )
                        }
                    }
                }

                Scaffold(
                    topBar = {
                        ShopTopBar(
                            title = currentSection.label,
                            bannerState = bannerState,
                            onOpenDrawer = { scope.launch { drawerState.open() } },
                            onSyncClick = {
                                viewModel.enqueueBackgroundSync(context)
                                currentRoute = "sharing"
                            },
                            onLockClick = { viewModel.lockApp() }
                        )
                    },
                    bottomBar = {
                        if (!isWide) {
                            NavigationBar(windowInsets = WindowInsets.navigationBars) {
                                SHOP_SECTIONS.filter { it.showInBottomBar }.forEach { sec ->
                                    NavigationBarItem(
                                        selected = currentRoute == sec.route,
                                        onClick = {
                                            viewModel.notifyInteraction()
                                            currentRoute = sec.route
                                        },
                                        icon = { Icon(sec.icon, contentDescription = sec.label) },
                                        label = { Text(sec.label, maxLines = 1) },
                                        modifier = Modifier.testTag("nav_${sec.route}")
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        Box(modifier = Modifier.widthIn(max = 840.dp).fillMaxSize()) {
                            when (currentRoute) {
                                "dashboard" -> DashboardScreen(
                                    metrics = metrics,
                                    selectedPreset = preset,
                                    securityStatus = securityStatus,
                                    onSelectPreset = { p, r -> viewModel.setDashboardPreset(p, r) },
                                    onNavigateTo = { route ->
                                        viewModel.notifyInteraction()
                                        currentRoute = route
                                    }
                                )
                                "sales" -> SalesPosScreen(
                                    viewModel = viewModel,
                                    products = products,
                                    customers = customers,
                                    sales = sales
                                )
                                "khata" -> KhataScreen(
                                    viewModel = viewModel,
                                    customers = customers,
                                    onOpenCustomerDetail = { selectedCustomerId = it },
                                    onAddUdhaar = { cid, amt, desc, notes -> viewModel.addUdhaar(cid, amt, desc, notes) },
                                    onReceivePayment = { cid, amt, method, ref, notes -> viewModel.receivePayment(cid, amt, method, ref, notes) }
                                )
                                "customers" -> CustomersScreen(
                                    viewModel = viewModel,
                                    customers = customers,
                                    onOpenCustomerDetail = { selectedCustomerId = it }
                                )
                                "inventory" -> InventoryScreen(
                                    viewModel = viewModel,
                                    products = products,
                                    categories = categories
                                )
                                "purchases" -> PurchasesSuppliersScreen(
                                    viewModel = viewModel,
                                    suppliers = suppliers,
                                    purchases = purchases,
                                    products = products
                                )
                                "expenses" -> ExpensesScreen(
                                    viewModel = viewModel,
                                    expenses = expenses
                                )
                                "reports" -> ReportsScreen(viewModel = viewModel)
                                "sharing" -> CustomerSharingScreen(viewModel = viewModel)
                                "backup" -> BackupRestoreScreen(viewModel = viewModel)
                                "settings" -> SettingsScreen(viewModel = viewModel)
                            }
                        }
                    }
                }
            }
        }
    }
}
