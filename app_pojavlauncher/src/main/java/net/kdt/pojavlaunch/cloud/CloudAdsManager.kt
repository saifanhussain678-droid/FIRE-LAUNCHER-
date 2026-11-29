package net.kdt.pojavlaunch.cloud

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.startapp.sdk.ads.banner.Banner
import com.startapp.sdk.ads.banner.BannerListener
import com.startapp.sdk.ads.nativead.NativeAdPreferences
import com.startapp.sdk.ads.nativead.StartAppNativeAd
import com.startapp.sdk.adsbase.Ad
import com.startapp.sdk.adsbase.StartAppAd
import com.startapp.sdk.adsbase.StartAppSDK
import com.startapp.sdk.adsbase.adlisteners.AdDisplayListener
import com.startapp.sdk.adsbase.adlisteners.AdEventListener
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Official Start.io Monetization Integration for Cloud Launcher (App ID: 210869947).
 * Runs strictly inside the :launcher process (LauncherActivity) so Minecraft (:game) has zero FPS drop.
 */
object CloudAdsManager {
    const val STARTIO_APP_ID = "210869947"

    private const val BANNER_CONTAINER_TAG = "cloud_startio_banner_box"
    private const val INTERSTITIAL_COOLDOWN_MS = 40_000L

    @Volatile private var sdkInitialized = false
    private var interstitialAd: StartAppAd? = null
    private var interstitialReady = false
    private var lastInterstitialShownAt = 0L
    private var attachedActivityRef: WeakReference<Activity>? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private fun dp(activity: Activity, value: Float): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            activity.resources.displayMetrics
        ).toInt()
    }

    fun attachToLauncher(activity: Activity) {
        mainHandler.post {
            try {
                if (!sdkInitialized) {
                    StartAppSDK.setTestAdsEnabled(false)
                    runCatching { StartAppAd.disableSplash() }
                    runCatching { StartAppAd.disableAutoInterstitial() }
                    StartAppSDK.init(activity.applicationContext, STARTIO_APP_ID, false)
                    runCatching { StartAppSDK.enableReturnAds(false) }
                    sdkInitialized = true
                }
                attachedActivityRef = WeakReference(activity)
                mountBannerBar(activity)
                preloadInterstitial(activity)
            } catch (_: Throwable) {
            }
        }
    }

    private fun mountBannerBar(activity: Activity) {
        val root = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val existing = root.findViewWithTag<View>(BANNER_CONTAINER_TAG)
        if (existing != null) {
            existing.visibility = View.VISIBLE
            return
        }

        val outer = LinearLayout(activity).apply {
            tag = BANNER_CONTAINER_TAG
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(activity, 6f), dp(activity, 3f), dp(activity, 6f), dp(activity, 3f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(activity, 12f).toFloat()
                setColor(Color.parseColor("#EEFFFFFF"))
                setStroke(dp(activity, 1f), Color.parseColor("#5538BDF8"))
            }
            elevation = dp(activity, 8f).toFloat()
            visibility = View.GONE
        }

        val adSlot = FrameLayout(activity)
        val slotLp = LinearLayout.LayoutParams(dp(activity, 320f), dp(activity, 50f))
        outer.addView(adSlot, slotLp)

        val closeBtn = TextView(activity).apply {
            text = "✕"
            setTextColor(Color.parseColor("#64748B"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(activity, 6f), dp(activity, 4f), dp(activity, 4f), dp(activity, 4f))
            setOnClickListener {
                outer.visibility = View.GONE
                // Re-show gently after 90 seconds if user continues browsing launcher
                mainHandler.postDelayed({
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        loadBannerIntoSlot(activity, outer, adSlot)
                    }
                }, 90_000L)
            }
        }
        outer.addView(closeBtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        val rootLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL
        ).apply {
            topMargin = dp(activity, 46f)
        }
        root.addView(outer, rootLp)

        loadBannerIntoSlot(activity, outer, adSlot)
    }

    private fun loadBannerIntoSlot(activity: Activity, outer: View, adSlot: FrameLayout) {
        try {
            adSlot.removeAllViews()
            val bannerView = Banner(activity, object : BannerListener {
                override fun onReceiveAd(banner: View) {
                    outer.visibility = View.VISIBLE
                }

                override fun onFailedToReceiveAd(banner: View) {
                    loadNativeFallbackIntoSlot(activity, outer, adSlot)
                }

                override fun onImpression(banner: View) {}
                override fun onClick(banner: View) {}
            })
            adSlot.addView(
                bannerView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER
                )
            )
        } catch (_: Throwable) {
            loadNativeFallbackIntoSlot(activity, outer, adSlot)
        }
    }

    private fun loadNativeFallbackIntoSlot(activity: Activity, outer: View, adSlot: FrameLayout) {
        try {
            val prefs = NativeAdPreferences().apply {
                isAutoBitmapDownload = true
                adsNumber = 1
            }
            val nativeAd = StartAppNativeAd(activity.applicationContext)
            nativeAd.loadAd(prefs, object : AdEventListener {
                override fun onReceiveAd(ad: Ad) {
                    val list = nativeAd.nativeAds
                    val details = if (list != null && list.isNotEmpty()) list[0] else null
                    if (details == null) return

                    mainHandler.post {
                        if (activity.isFinishing || activity.isDestroyed) return@post
                        adSlot.removeAllViews()

                        val row = LinearLayout(activity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(dp(activity, 6f), dp(activity, 4f), dp(activity, 6f), dp(activity, 4f))
                        }

                        val icon = ImageView(activity).apply {
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            val bmp = details.imageBitmap ?: details.secondaryImageBitmap
                            if (bmp != null) setImageBitmap(bmp) else visibility = View.GONE
                        }
                        row.addView(icon, LinearLayout.LayoutParams(dp(activity, 38f), dp(activity, 38f)).apply {
                            rightMargin = dp(activity, 8f)
                        })

                        val textCol = LinearLayout(activity).apply {
                            orientation = LinearLayout.VERTICAL
                        }
                        val titleTv = TextView(activity).apply {
                            text = "AD · " + (details.title ?: "Sponsored")
                            setTextColor(Color.parseColor("#0F172A"))
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                            typeface = Typeface.DEFAULT_BOLD
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                        }
                        val descTv = TextView(activity).apply {
                            text = details.description ?: "Tap to view offer"
                            setTextColor(Color.parseColor("#475569"))
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                        }
                        textCol.addView(titleTv)
                        textCol.addView(descTv)
                        row.addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

                        val cta = TextView(activity).apply {
                            text = (details.callToAction ?: "OPEN").uppercase()
                            setTextColor(Color.WHITE)
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                            typeface = Typeface.DEFAULT_BOLD
                            setPadding(dp(activity, 10f), dp(activity, 5f), dp(activity, 10f), dp(activity, 5f))
                            background = GradientDrawable().apply {
                                shape = GradientDrawable.RECTANGLE
                                cornerRadius = dp(activity, 8f).toFloat()
                                setColor(Color.parseColor("#0284C7"))
                            }
                        }
                        row.addView(cta, LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { leftMargin = dp(activity, 6f) })

                        adSlot.addView(row, FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        ))
                        details.registerViewForInteraction(row)
                        outer.visibility = View.VISIBLE
                    }
                }

                override fun onFailedToReceiveAd(ad: Ad?) {}
            })
        } catch (_: Throwable) {
        }
    }

    fun preloadInterstitial(activity: Activity) {
        mainHandler.post {
            try {
                val ad = StartAppAd(activity)
                interstitialAd = ad
                interstitialReady = false
                ad.loadAd(StartAppAd.AdMode.AUTOMATIC, object : AdEventListener {
                    override fun onReceiveAd(loaded: Ad) {
                        interstitialReady = true
                    }

                    override fun onFailedToReceiveAd(failed: Ad?) {
                        interstitialReady = false
                    }
                })
            } catch (_: Throwable) {
                interstitialReady = false
            }
        }
    }

    /**
     * Shows a fullscreen Start.io interstitial ad before launching Minecraft (if loaded),
     * then immediately continues into the game once closed. Never blocks if offline/unloaded.
     */
    fun showInterstitialBeforeLaunch(activity: Activity, onContinue: () -> Unit) {
        mainHandler.post {
            val done = AtomicBoolean(false)
            fun finishOnce() {
                if (done.compareAndSet(false, true)) {
                    onContinue()
                }
            }

            try {
                val ad = interstitialAd
                if (ad != null && (interstitialReady || ad.isReady)) {
                    interstitialReady = false
                    lastInterstitialShownAt = System.currentTimeMillis()
                    val shown = ad.showAd(object : AdDisplayListener {
                        override fun adHidden(displayedAd: Ad) {
                            preloadInterstitial(activity)
                            finishOnce()
                        }

                        override fun adDisplayed(displayedAd: Ad) {}

                        override fun adClicked(displayedAd: Ad) {}

                        override fun adNotDisplayed(displayedAd: Ad) {
                            preloadInterstitial(activity)
                            finishOnce()
                        }
                    })
                    if (!shown) {
                        preloadInterstitial(activity)
                        finishOnce()
                    } else {
                        // Safety fallback so game launch can never stall
                        mainHandler.postDelayed({ finishOnce() }, 15_000L)
                    }
                } else {
                    preloadInterstitial(activity)
                    finishOnce()
                }
            } catch (_: Throwable) {
                finishOnce()
            }
        }
    }

    /**
     * Opportunistically displays a Start.io interstitial on Cloud Client / Mod / Instance installs
     * with a 40-second cooldown.
     */
    fun showInterstitialOpportunistic(activity: Activity) {
        mainHandler.post {
            try {
                val now = System.currentTimeMillis()
                if (now - lastInterstitialShownAt < INTERSTITIAL_COOLDOWN_MS) return@post
                val ad = interstitialAd
                if (ad != null && (interstitialReady || ad.isReady)) {
                    interstitialReady = false
                    lastInterstitialShownAt = now
                    val shown = ad.showAd(object : AdDisplayListener {
                        override fun adHidden(displayedAd: Ad) {
                            preloadInterstitial(activity)
                        }

                        override fun adDisplayed(displayedAd: Ad) {}
                        override fun adClicked(displayedAd: Ad) {}
                        override fun adNotDisplayed(displayedAd: Ad) {
                            preloadInterstitial(activity)
                        }
                    })
                    if (!shown) preloadInterstitial(activity)
                } else {
                    preloadInterstitial(activity)
                }
            } catch (_: Throwable) {
            }
        }
    }
}
