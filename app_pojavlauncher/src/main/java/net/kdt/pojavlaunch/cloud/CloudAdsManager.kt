package net.kdt.pojavlaunch.cloud

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.app.Dialog
import android.content.Intent
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.startapp.sdk.adsbase.StartAppAd
import com.startapp.sdk.adsbase.StartAppSDK
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Guaranteed App-Open & Pre-Launch Fullscreen Ad Manager for Cloud Launcher.
 * Primary Network: Direct Smartlink (Zone ID: 32556217 -> https://auctionr.org/4/b550949f7f573d73f3f27a1b221a8f78)
 * rendered inside a top-level fullscreen Android Dialog so it ALWAYS appears immediately in front
 * of the user when opening Cloud Launcher and before launching Minecraft, with zero Play Store requirement.
 * Runs strictly in :launcher process — zero ads or FPS drop inside Minecraft (:game).
 */
object CloudAdsManager {
    const val DIRECT_AD_URL = "https://auctionr.org/4/b550949f7f573d73f3f27a1b221a8f78"
    const val DIRECT_AD_ZONE_ID = "32556217"
    const val STARTIO_APP_ID = "210869947"

    private const val COOLDOWN_APP_OPEN_MS = 12_000L
    private const val COOLDOWN_RESUME_MS = 45_000L
    private const val COOLDOWN_OPPORTUNISTIC_MS = 60_000L
    private const val COUNTDOWN_SECONDS = 5

    @Volatile private var sdkInitialized = false
    @Volatile private var lifecycleRegistered = false
    @Volatile private var launcherWentBackground = false
    @Volatile private var openedExternalOfferAt = 0L
    @Volatile private var activeDialog: Dialog? = null
    private var lastAdShownAt = 0L
    private val mainHandler = Handler(Looper.getMainLooper())

    private fun dp(activity: Activity, value: Float): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            activity.resources.displayMetrics
        ).toInt()
    }

    private fun isOnline(activity: Activity): Boolean {
        return try {
            val cm = activity.getSystemService(Activity.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val net = cm.activeNetwork ?: return false
                val caps = cm.getNetworkCapabilities(net) ?: return false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            } else {
                @Suppress("DEPRECATION")
                cm.activeNetworkInfo?.isConnected == true
            }
        } catch (_: Throwable) {
            true
        }
    }

    fun attachToLauncher(activity: Activity) {
        mainHandler.post {
            try {
                if (!sdkInitialized) {
                    runCatching {
                        StartAppSDK.setTestAdsEnabled(false)
                        StartAppAd.disableSplash()
                        StartAppSDK.init(activity.applicationContext, STARTIO_APP_ID, false)
                    }
                    sdkInitialized = true
                }

                if (!lifecycleRegistered) {
                    lifecycleRegistered = true
                    val launcherClassName = activity.javaClass.name
                    activity.application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                        override fun onActivityCreated(a: Activity, s: Bundle?) {}
                        override fun onActivityStarted(a: Activity) {}
                        override fun onActivityResumed(a: Activity) {
                            if (a.javaClass.name == launcherClassName && launcherWentBackground) {
                                launcherWentBackground = false
                                val nowTs = System.currentTimeMillis()
                                // Don't stack another ad if user just returned from clicking an ad offer < 8s ago
                                if (nowTs - openedExternalOfferAt > 8_000L &&
                                    activeDialog?.isShowing != true &&
                                    nowTs - lastAdShownAt >= 6_000L
                                ) {
                                    mainHandler.postDelayed({
                                        if (!a.isFinishing && !a.isDestroyed && activeDialog?.isShowing != true) {
                                            showDirectAdDialog(
                                                activity = a,
                                                closeLabelAfterTimer = "✕ Close Ad",
                                                onClosed = null
                                            )
                                        }
                                    }, 300L)
                                }
                            }
                        }

                        override fun onActivityPaused(a: Activity) {}
                        override fun onActivityStopped(a: Activity) {
                            if (a.javaClass.name == launcherClassName && !a.isChangingConfigurations) {
                                launcherWentBackground = true
                            }
                        }

                        override fun onActivitySaveInstanceState(a: Activity, outState: Bundle) {}
                        override fun onActivityDestroyed(a: Activity) {}
                    })
                }

                // Show Fullscreen Direct Ad Dialog immediately every time Cloud Launcher opens!
                val now = System.currentTimeMillis()
                if (activeDialog?.isShowing != true && (now - lastAdShownAt >= COOLDOWN_APP_OPEN_MS)) {
                    mainHandler.postDelayed({
                        if (!activity.isFinishing && !activity.isDestroyed && activeDialog?.isShowing != true) {
                            showDirectAdDialog(
                                activity = activity,
                                closeLabelAfterTimer = "✕ Close Ad",
                                onClosed = null
                            )
                        }
                    }, 250L)
                }
            } catch (_: Throwable) {
            }
        }
    }

    fun onLauncherResumed(activity: Activity) {
        mainHandler.post {
            val now = System.currentTimeMillis()
            if (activeDialog?.isShowing == true) return@post
            if (now - lastAdShownAt >= COOLDOWN_RESUME_MS) {
                showDirectAdDialog(
                    activity = activity,
                    closeLabelAfterTimer = "✕ Close Ad",
                    onClosed = null
                )
            }
        }
    }

    fun showInterstitialBeforeLaunch(activity: Activity, onContinue: () -> Unit) {
        mainHandler.post {
            val done = AtomicBoolean(false)
            fun proceedOnce() {
                if (done.compareAndSet(false, true)) {
                    onContinue()
                }
            }

            if (activity.isFinishing || activity.isDestroyed || !isOnline(activity)) {
                proceedOnce()
                return@post
            }

            showDirectAdDialog(
                activity = activity,
                closeLabelAfterTimer = "✕ Close & Launch Game",
                onClosed = { proceedOnce() }
            )
        }
    }

    fun showInterstitialOpportunistic(activity: Activity) {
        mainHandler.post {
            val now = System.currentTimeMillis()
            if (now - lastAdShownAt < COOLDOWN_OPPORTUNISTIC_MS) return@post
            if (activeDialog?.isShowing == true) return@post
            if (!isOnline(activity)) return@post
            showDirectAdDialog(
                activity = activity,
                closeLabelAfterTimer = "✕ Close Ad",
                onClosed = null
            )
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun showDirectAdDialog(
        activity: Activity,
        closeLabelAfterTimer: String,
        onClosed: (() -> Unit)?
    ) {
        if (activity.isFinishing || activity.isDestroyed) {
            onClosed?.invoke()
            return
        }
        if (activeDialog?.isShowing == true) {
            if (onClosed != null) {
                onClosed.invoke()
            }
            return
        }
        if (!isOnline(activity)) {
            onClosed?.invoke()
            return
        }

        lastAdShownAt = System.currentTimeMillis()
        val closedGuard = AtomicBoolean(false)

        val dialog = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCancelable(false)
        dialog.setCanceledOnTouchOutside(false)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.parseColor("#E60B192C")))
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
        }

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F172A"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // Top Bar (Sponsored Badge + Open in Browser + Countdown / Close Button)
        val topBar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(activity, 14f), dp(activity, 6f), dp(activity, 10f), dp(activity, 6f))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor("#0F2442"), Color.parseColor("#163560"))
            )
        }

        val badgeTv = TextView(activity).apply {
            text = "⚡ CLOUD SPONSORED AD"
            setTextColor(Color.parseColor("#E0F2FE"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
        }
        topBar.addView(badgeTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val openExternalBtn = TextView(activity).apply {
            text = "Open Offer ↗"
            setTextColor(Color.parseColor("#38BDF8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(activity, 10f), dp(activity, 5f), dp(activity, 10f), dp(activity, 5f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(activity, 8f).toFloat()
                setColor(Color.parseColor("#1E3A5F"))
                setStroke(dp(activity, 1f), Color.parseColor("#38BDF8"))
            }
        }
        topBar.addView(openExternalBtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { rightMargin = dp(activity, 8f) })

        val closeBtn = TextView(activity).apply {
            text = "Skip Ad in ${COUNTDOWN_SECONDS}s"
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            isEnabled = false
            setPadding(dp(activity, 14f), dp(activity, 6f), dp(activity, 14f), dp(activity, 6f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(activity, 999f).toFloat()
                setColor(Color.parseColor("#1E293B"))
                setStroke(dp(activity, 1f), Color.parseColor("#475569"))
            }
        }
        topBar.addView(closeBtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        root.addView(topBar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        // Thin sky-blue progress line under top bar
        val progressBar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 18
        }
        root.addView(progressBar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(activity, 3f)
        ))

        // Ad WebView Stage
        val stage = FrameLayout(activity).apply {
            setBackgroundColor(Color.WHITE)
        }

        // Clean loading backdrop while Smartlink redirects (0.4s - 1.2s)
        val loadingBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#F0F7FF"))
            setPadding(dp(activity, 24f), dp(activity, 24f), dp(activity, 24f), dp(activity, 24f))
        }
        val spinner = ProgressBar(activity)
        val loadingTitle = TextView(activity).apply {
            text = "Loading Sponsored Offer..."
            setTextColor(Color.parseColor("#0F172A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(activity, 10f), 0, dp(activity, 4f))
        }
        val loadingSub = TextView(activity).apply {
            text = "Supporting Cloud Launcher Free Updates · Ad #$DIRECT_AD_ZONE_ID"
            setTextColor(Color.parseColor("#475569"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            gravity = Gravity.CENTER
        }
        loadingBox.addView(spinner, LinearLayout.LayoutParams(dp(activity, 36f), dp(activity, 36f)))
        loadingBox.addView(loadingTitle)
        loadingBox.addView(loadingSub)

        var userTouchedAd = false
        var currentLoadedUrl: String = DIRECT_AD_URL

        val adWebView = WebView(activity).apply {
            setBackgroundColor(Color.WHITE)
            setOnTouchListener { _, ev ->
                if (ev.action == MotionEvent.ACTION_DOWN || ev.action == MotionEvent.ACTION_UP) {
                    userTouchedAd = true
                }
                false
            }
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                loadsImagesAutomatically = true
                javaScriptCanOpenWindowsAutomatically = true
                setSupportMultipleWindows(false)
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                mediaPlaybackRequiresUserGesture = false
                useWideViewPort = true
                loadWithOverviewMode = true
                cacheMode = WebSettings.LOAD_NO_CACHE
                // Use genuine Android Chrome UA (strip '; wv') for 100% advertiser fill & highest CPM
                val rawUa = runCatching { WebSettings.getDefaultUserAgent(activity) }.getOrNull() ?: userAgentString
                userAgentString = rawUa
                    .replace("; wv)", ")")
                    .replace("; wv;", ";")
                    .replace("Version/4.0 ", "")
            }
        }

        runCatching {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                cm.setAcceptThirdPartyCookies(adWebView, true)
            }
        }

        fun openInExternalBrowser(urlToOpen: String) {
            openedExternalOfferAt = System.currentTimeMillis()
            runCatching {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(urlToOpen)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                activity.startActivity(intent)
            }
        }

        openExternalBtn.setOnClickListener {
            val target = if (currentLoadedUrl.startsWith("http")) currentLoadedUrl else DIRECT_AD_URL
            openInExternalBrowser(target)
        }

        adWebView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progressBar.progress = newProgress
                if (newProgress >= 45) {
                    loadingBox.visibility = View.GONE
                }
                if (newProgress >= 100) {
                    progressBar.visibility = View.GONE
                }
            }
        }

        adWebView.webViewClient = object : WebViewClient() {
            override fun onPageCommitVisible(view: WebView?, url: String?) {
                super.onPageCommitVisible(view, url)
                loadingBox.visibility = View.GONE
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (!url.isNullOrBlank() && url.startsWith("http")) {
                    currentLoadedUrl = url
                }
                loadingBox.visibility = View.GONE
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase() ?: return false
                val full = uri.toString()

                if (scheme == "http" || scheme == "https") {
                    currentLoadedUrl = full
                    // If user explicitly tapped Play Store link, open Play Store natively
                    if (userTouchedAd && (uri.host?.contains("play.google.com") == true)) {
                        openInExternalBrowser(full)
                        return true
                    }
                    // Keep HTTP/HTTPS redirect chain inside our fullscreen ad WebView!
                    return false
                }

                // Handle intent:// or market:// schemes
                if (scheme == "intent") {
                    runCatching {
                        val parsed = Intent.parseUri(full, Intent.URI_INTENT_SCHEME)
                        if (userTouchedAd) {
                            parsed.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            activity.startActivity(parsed)
                            return true
                        }
                        val fallback = parsed.getStringExtra("browser_fallback_url")
                        if (!fallback.isNullOrBlank() && fallback.startsWith("http")) {
                            view?.loadUrl(fallback)
                            return true
                        }
                    }
                    return true
                }

                if (scheme == "market" || userTouchedAd) {
                    if (userTouchedAd) {
                        openInExternalBrowser(full)
                    }
                    return true
                }

                return true
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    loadingTitle.text = "Cloud Launcher Sponsored Partner"
                    loadingSub.text = "Tap 'Open Offer ↗' above or close when timer finishes."
                }
            }
        }

        stage.addView(adWebView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        stage.addView(loadingBox, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))

        root.addView(stage, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

        dialog.setContentView(root)

        fun dismissCleanly() {
            if (closedGuard.compareAndSet(false, true)) {
                activeDialog = null
                runCatching {
                    adWebView.stopLoading()
                    (adWebView.parent as? ViewGroup)?.removeView(adWebView)
                    adWebView.destroy()
                }
                runCatching {
                    if (dialog.isShowing && !activity.isFinishing && !activity.isDestroyed) {
                        dialog.dismiss()
                    }
                }
                onClosed?.invoke()
            }
        }

        closeBtn.setOnClickListener {
            if (closeBtn.isEnabled) {
                dismissCleanly()
            }
        }

        dialog.setOnDismissListener {
            if (closedGuard.compareAndSet(false, true)) {
                activeDialog = null
                runCatching {
                    adWebView.stopLoading()
                    adWebView.destroy()
                }
                onClosed?.invoke()
            }
        }

        // Start 5-second countdown so ad impression registers cleanly, then unlock bright Close button!
        var remaining = COUNTDOWN_SECONDS
        val ticker = object : Runnable {
            override fun run() {
                if (closedGuard.get() || activity.isFinishing || activity.isDestroyed) return
                remaining -= 1
                if (remaining > 0) {
                    closeBtn.text = "Skip Ad in ${remaining}s"
                    mainHandler.postDelayed(this, 1000L)
                } else {
                    closeBtn.text = closeLabelAfterTimer
                    closeBtn.isEnabled = true
                    closeBtn.setTextColor(Color.WHITE)
                    closeBtn.background = GradientDrawable(
                        GradientDrawable.Orientation.LEFT_RIGHT,
                        intArrayOf(Color.parseColor("#0284C7"), Color.parseColor("#2563EB"))
                    ).apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(activity, 999f).toFloat()
                    }
                    dialog.setCancelable(true)
                }
            }
        }

        try {
            activeDialog = dialog
            dialog.show()
            adWebView.loadUrl(DIRECT_AD_URL)
            mainHandler.postDelayed(ticker, 1000L)
        } catch (_: Throwable) {
            activeDialog = null
            onClosed?.invoke()
        }
    }
}
