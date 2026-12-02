package com.example

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.example.ui.ShopManagerRoot
import com.example.ui.ShopViewModel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    private lateinit var viewModel: ShopViewModel
    private var obscureRecentsEnabled: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as ShopManagerApp).container
        viewModel = ViewModelProvider(this, ShopViewModel.Factory(container))[ShopViewModel::class.java]

        // Hide app preview in system Recents without blacking out the active foreground display
        lifecycleScope.launch {
            container.securePrefs.obscureRecents.collectLatest { obscure ->
                obscureRecentsEnabled = obscure
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    setRecentsScreenshotEnabled(!obscure)
                }
                if (!obscure) {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
        }

        setContent {
            ShopManagerRoot(viewModel = viewModel)
        }
    }

    override fun onPause() {
        super.onPause()
        if (obscureRecentsEnabled && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    override fun onResume() {
        super.onResume()
        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val container = (application as ShopManagerApp).container
        val timeout = viewModel.autoLockSeconds.value
        container.sessionManager.checkAutoLock(timeout)
    }
}
