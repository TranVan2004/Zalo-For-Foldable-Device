package com.custom.zalopc

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.webkit.ValueCallback
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class MainActivity : AppCompatActivity() {

    private lateinit var webViewContainer: FrameLayout
    private lateinit var statusBarSpacer: View
    private lateinit var navBarSpacer: View
    private lateinit var insetsController: WindowInsetsControllerCompat
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uris = if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val data = result.data!!
            val clipData = data.clipData
            if (clipData != null) {
                Array(clipData.itemCount) { i -> clipData.getItemAt(i).uri }
            } else {
                data.data?.let { arrayOf(it) }
            }
        } else null

        filePathCallback?.onReceiveValue(uris)
        filePathCallback = null
    }

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && WebViewManager.isBackgroundModeEnabled) {
            startKeepAliveService()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT

        setContentView(R.layout.activity_main)

        webViewContainer = findViewById(R.id.webViewContainer)
        statusBarSpacer = findViewById(R.id.statusBarSpacer)
        navBarSpacer = findViewById(R.id.navBarSpacer)

        insetsController = WindowInsetsControllerCompat(window, window.decorView)
        insetsController.isAppearanceLightStatusBars = false
        insetsController.isAppearanceLightNavigationBars = true

        setupSystemBarInsets()
        setupFileChooser()
        setupBackNavigation()

        WebViewManager.onSidebarColorCallback = { color ->
            val statusBarColor = if (ColorUtils.calculateLuminance(color) > 0.5) {
                color
            } else {
                // Đổi 0.82f thành 1.0f nếu muốn thanh trạng thái trùng y hệt màu cột menu
                darkenColor(color, 0.82f)
            }
            statusBarSpacer.setBackgroundColor(statusBarColor)
            webViewContainer.setBackgroundColor(color)
            insetsController.isAppearanceLightStatusBars =
                ColorUtils.calculateLuminance(statusBarColor) > 0.5
        }

        WebViewManager.attachToActivity(this, webViewContainer)

        requestNotificationPermissionAndStartService()
        requestIgnoreBatteryOptimization()
    }

    private fun darkenColor(color: Int, factor: Float = 0.82f): Int {
        val r = (Color.red(color) * factor).toInt().coerceIn(0, 255)
        val g = (Color.green(color) * factor).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) * factor).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun setupSystemBarInsets() {
        val rootView = statusBarSpacer.parent as View
        ViewCompat.setOnApplyWindowInsetsListener(rootView) { view, windowInsets ->
            val topInsets = windowInsets.getInsets(
                WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val navInsets = windowInsets.getInsets(WindowInsetsCompat.Type.navigationBars())
            val imeInsets = windowInsets.getInsets(WindowInsetsCompat.Type.ime())

            if (statusBarSpacer.layoutParams.height != topInsets.top) {
                statusBarSpacer.layoutParams = statusBarSpacer.layoutParams.apply {
                    height = topInsets.top
                }
            }

            val bottomHeight = maxOf(navInsets.bottom, imeInsets.bottom)
            if (navBarSpacer.layoutParams.height != bottomHeight) {
                navBarSpacer.layoutParams = navBarSpacer.layoutParams.apply {
                    height = bottomHeight
                }
            }

            view.setPadding(topInsets.left, 0, topInsets.right, 0)
            windowInsets
        }
    }

    private fun setupFileChooser() {
        WebViewManager.onShowFileChooserCallback = { callback, params ->
            filePathCallback?.onReceiveValue(null)
            filePathCallback = callback
            try {
                val intent = params.createIntent().apply {
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
                fileChooserLauncher.launch(intent)
                true
            } catch (e: Exception) {
                filePathCallback = null
                false
            }
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (WebViewManager.canGoBack()) {
                    WebViewManager.goBack()
                } else {
                    moveTaskToBack(true)
                }
            }
        })
    }

    private fun requestNotificationPermissionAndStartService() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        if (WebViewManager.isBackgroundModeEnabled) {
            startKeepAliveService()
        }
    }

    private fun startKeepAliveService() {
        val intent = Intent(this, KeepAliveService::class.java)
        ContextCompat.startForegroundService(this, intent)
    }

    @SuppressLint("BatteryLife")
    private fun requestIgnoreBatteryOptimization() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            try {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            } catch (_: Exception) {}
        }
    }

    override fun onResume() {
        super.onResume()
        WebViewManager.isAppInForeground = true
    }

    override fun onPause() {
        super.onPause()
        WebViewManager.isAppInForeground = false
    }

    override fun onDestroy() {
        WebViewManager.onShowFileChooserCallback = null
        WebViewManager.onSidebarColorCallback = null
        WebViewManager.detachFromActivity(applicationContext)
        super.onDestroy()
    }
}
