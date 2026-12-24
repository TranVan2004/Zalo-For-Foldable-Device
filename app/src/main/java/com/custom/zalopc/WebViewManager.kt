package com.custom.zalopc

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.*
import android.widget.Toast
import androidx.core.app.NotificationCompat

object WebViewManager {

    const val ZALO_URL = "https://chat.zalo.me/"
    const val MSG_CHANNEL_ID = "zalo_msg_channel"
    private const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private var webView: WebView? = null
    private var contextWrapper: MutableContextWrapper? = null
    private var notifIdCounter = 1000
    private val mainHandler = Handler(Looper.getMainLooper())

    var isAppInForeground: Boolean = false
    var isBackgroundModeEnabled: Boolean = true
    var currentZoomPercent: Int = 100

    var onShowFileChooserCallback: ((ValueCallback<Array<Uri>>, WebChromeClient.FileChooserParams) -> Boolean)? = null
    var onSidebarColorCallback: ((Int) -> Unit)? = null

    @SuppressLint("SetJavaScriptEnabled")
    fun getOrCreateWebView(appContext: Context): WebView {
        if (webView != null) return webView!!

        createMessageNotificationChannel(appContext)
        contextWrapper = MutableContextWrapper(appContext.applicationContext)

        val wv = WebView(contextWrapper!!).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                userAgentString = DESKTOP_USER_AGENT
                useWideViewPort = true
                loadWithOverviewMode = true
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
                allowFileAccess = true
                allowContentAccess = true
                mediaPlaybackRequiresUserGesture = false
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            }

            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(this, true)

            addJavascriptInterface(ZaloJsBridge(appContext.applicationContext), "AndroidBridge")

            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    CookieManager.getInstance().flush()
                    injectNotificationBridge(view)
                    injectSeamlessBarScript(view)
                    applyZoom(currentZoomPercent)
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val targetUrl = request?.url?.toString() ?: return false
                    if (targetUrl.contains("zalo.me") || targetUrl.contains("zaloapp.com") || targetUrl.contains("zdn.vn")) {
                        return false
                    }
                    try {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        appContext.startActivity(intent)
                    } catch (_: Exception) {}
                    return true
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    if (filePathCallback != null && fileChooserParams != null) {
                        return onShowFileChooserCallback?.invoke(filePathCallback, fileChooserParams) ?: false
                    }
                    return false
                }

                override fun onPermissionRequest(request: PermissionRequest?) {
                    request?.grant(request.resources)
                }
            }

            setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
                if (url.startsWith("blob:")) {
                    Toast.makeText(
                        contextWrapper,
                        "File dạng Blob chưa hỗ trợ tải trực tiếp.",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@setDownloadListener
                }
                try {
                    val request = DownloadManager.Request(Uri.parse(url)).apply {
                        setMimeType(mimeType)
                        val cookies = CookieManager.getInstance().getCookie(url)
                        addRequestHeader("cookie", cookies)
                        addRequestHeader("User-Agent", userAgent)
                        val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
                        setTitle(fileName)
                        setDescription("Đang tải từ Zalo...")
                        setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                    }
                    val dm = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                    dm.enqueue(request)
                    Toast.makeText(contextWrapper, "Đang tải file xuống Downloads...", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(contextWrapper, "Lỗi tải file: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }

            loadUrl(ZALO_URL)
        }

        webView = wv
        return wv
    }

    fun attachToActivity(activityContext: Context, container: ViewGroup) {
        val wv = getOrCreateWebView(activityContext.applicationContext)
        contextWrapper?.baseContext = activityContext
        (wv.parent as? ViewGroup)?.removeView(wv)
        container.addView(wv)
        wv.onResume()
        wv.resumeTimers()
        wv.postDelayed({
            wv.evaluateJavascript("window.__zaloUpdateCorner && window.__zaloUpdateCorner();", null)
        }, 150)
    }

    fun detachFromActivity(appContext: Context) {
        val wv = webView ?: return
        (wv.parent as? ViewGroup)?.removeView(wv)
        contextWrapper?.baseContext = appContext.applicationContext
        if (isBackgroundModeEnabled) {
            wv.onResume()
            wv.resumeTimers()
        }
    }

    fun applyZoom(percent: Int) {
        currentZoomPercent = percent.coerceIn(60, 150)
        val scale = currentZoomPercent / 100.0
        webView?.evaluateJavascript(
            "document.body.style.zoom = '" + scale + "'; setTimeout(function(){ window.__zaloUpdateCorner && window.__zaloUpdateCorner(); }, 60);",
            null
        )
    }

    fun reload() {
        webView?.reload()
    }

    fun canGoBack(): Boolean = webView?.canGoBack() == true
    fun goBack() { webView?.goBack() }

    private fun injectNotificationBridge(view: WebView?) {
        val js = """
            (function() {
                if (window.__zaloAndroidBridgeReady) return;
                window.__zaloAndroidBridgeReady = true;

                window.Notification = function(title, options) {
                    try {
                        var body = (options && options.body) ? options.body : 'Bạn có tin nhắn mới';
                        if (window.AndroidBridge) {
                            window.AndroidBridge.onWebNotification(title || 'Zalo', body);
                        }
                    } catch (e) {}
                    return { close: function() {} };
                };
                window.Notification.permission = 'granted';
                window.Notification.requestPermission = function(cb) {
                    if (cb) cb('granted');
                    return Promise.resolve('granted');
                };
            })();
        """.trimIndent()
        view?.evaluateJavascript(js, null)
    }

    private fun injectSeamlessBarScript(view: WebView?) {
        val js = """
            (function() {
                var svgNS = 'http://www.w3.org/2000/svg';
                var cornerId = '__zalo_seamless_corner';
                var topLineId = '__zalo_seamless_topline';
                var observedTab = null;
                var resizeObs = null;
                var attempts = 0;

                function isVisibleColor(bg) {
                    if (!bg || bg === 'transparent' || bg === 'rgba(0, 0, 0, 0)') return false;
                    if (bg.indexOf('rgba') === 0) {
                        var m = bg.match(/rgba\([^,]+,[^,]+,[^,]+,\s*([0-9.]+)\)/);
                        if (m && parseFloat(m[1]) < 0.9) return false;
                    }
                    return true;
                }

                function findSidebar() {
                    var tab = document.getElementById('main-tab');
                    if (tab) return tab;
                    var el = document.elementFromPoint(10, Math.floor(window.innerHeight / 2));
                    while (el && el !== document.body && el !== document.documentElement) {
                        var rect = el.getBoundingClientRect();
                        var bg = getComputedStyle(el).backgroundColor;
                        if (rect.left <= 4 && rect.width >= 40 && rect.width <= 120 && rect.height >= window.innerHeight * 0.6 && isVisibleColor(bg)) {
                            return el;
                        }
                        el = el.parentElement;
                    }
                    return null;
                }

                function ensureTopLine(color) {
                    var line = document.getElementById(topLineId);
                    if (!line) {
                        line = document.createElement('div');
                        line.setAttribute('id', topLineId);
                        line.style.position = 'fixed';
                        line.style.top = '0';
                        line.style.left = '0';
                        line.style.right = '0';
                        line.style.height = '1px';
                        line.style.pointerEvents = 'none';
                        line.style.zIndex = '49';
                        document.documentElement.appendChild(line);
                    }
                    line.style.backgroundColor = color;
                    return line;
                }

                function ensureCorner(color) {
                    var corner = document.getElementById(cornerId);
                    if (!corner) {
                        corner = document.createElementNS(svgNS, 'svg');
                        corner.setAttribute('id', cornerId);
                        corner.setAttribute('viewBox', '-1.5 -1 29.5 29');
                        corner.setAttribute('shape-rendering', 'geometricPrecision');
                        corner.style.position = 'fixed';
                        corner.style.top = '-1px';
                        corner.style.width = '29.5px';
                        corner.style.height = '29px';
                        corner.style.pointerEvents = 'none';
                        corner.style.zIndex = '50';
                        corner.style.display = 'block';
                        var path = document.createElementNS(svgNS, 'path');
                        // Đường cong Cubic Bezier kiểu squircle (mềm mại, không gắt như cung tròn)
                        path.setAttribute('d', 'M-1.5,-1 L28,-1 L28,0 C10,0 0,10 0,28 L-1.5,28 Z');
                        corner.appendChild(path);
                        document.documentElement.appendChild(corner);
                    }
                    var p = corner.firstChild;
                    if (p) p.setAttribute('fill', color);
                    return corner;
                }

                function updateCorner() {
                    var tab = findSidebar();
                    if (!tab) return false;

                    var bg = getComputedStyle(tab).backgroundColor;
                    if (!isVisibleColor(bg)) return false;

                    if (window.AndroidBridge && window.AndroidBridge.onSidebarColorChanged) {
                        window.AndroidBridge.onSidebarColorChanged(bg);
                    }

                    ensureTopLine(bg);
                    var rect = tab.getBoundingClientRect();
                    var corner = ensureCorner(bg);
                    corner.style.left = (rect.right - 1.5) + 'px';

                    if (observedTab !== tab && window.ResizeObserver) {
                        observedTab = tab;
                        if (resizeObs) resizeObs.disconnect();
                        resizeObs = new ResizeObserver(function() { updateCorner(); });
                        resizeObs.observe(tab);
                    }
                    return true;
                }

                window.__zaloUpdateCorner = updateCorner;

                if (!window.__zaloCornerResizeBound) {
                    window.__zaloCornerResizeBound = true;
                    window.addEventListener('resize', function() { updateCorner(); });
                }

                function poll() {
                    attempts++;
                    var ok = updateCorner();
                    if (!ok && attempts < 18) {
                        setTimeout(poll, 700);
                    }
                }
                poll();
            })();
        """.trimIndent()
        view?.evaluateJavascript(js, null)
    }

    private fun createMessageNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                MSG_CHANNEL_ID,
                "Tin nhắn Zalo",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Thông báo tin nhắn mới từ Zalo"
                enableVibration(true)
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private class ZaloJsBridge(private val appContext: Context) {
        @JavascriptInterface
        fun onWebNotification(title: String, body: String) {
            if (isAppInForeground) return

            val openIntent = Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                appContext, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(appContext, MSG_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notif_zalo)
                .setContentTitle(title)
                .setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(notifIdCounter++, notification)
        }

        @JavascriptInterface
        fun onSidebarColorChanged(rgbCss: String) {
            val match = Regex("rgba?\\((\\d+),\\s*(\\d+),\\s*(\\d+)").find(rgbCss) ?: return
            val r = match.groupValues[1].toIntOrNull() ?: return
            val g = match.groupValues[2].toIntOrNull() ?: return
            val b = match.groupValues[3].toIntOrNull() ?: return
            val color = Color.rgb(r, g, b)
            mainHandler.post { onSidebarColorCallback?.invoke(color) }
        }
    }
}
