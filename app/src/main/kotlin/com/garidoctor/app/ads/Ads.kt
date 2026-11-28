package com.garidoctor.app.ads

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.garidoctor.app.BuildConfig
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback

/**
 * AdMob in the free tier only: a small banner on the home screen, and a rewarded ad that gives one
 * extra AI read when the daily quota runs out. Pro users never see ads.
 */
object Ads {
    /**
     * Ad consent (Google User Messaging Platform): asks EEA/UK users before any ad is requested, and
     * only then starts AdMob. Elsewhere the form isn't required and ads start straight away.
     */
    fun gatherConsentThenInit(activity: Activity) {
        val info = com.google.android.ump.UserMessagingPlatform.getConsentInformation(activity)
        val params = com.google.android.ump.ConsentRequestParameters.Builder().build()
        info.requestConsentInfoUpdate(activity, params, {
            com.google.android.ump.UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { _ ->
                if (info.canRequestAds()) init(activity.applicationContext)
            }
        }, { _ -> if (info.canRequestAds()) init(activity.applicationContext) })
        // A consent given in an earlier session lets ads start without waiting for the update.
        if (info.canRequestAds()) init(activity.applicationContext)
    }

    /** True where the user must be able to change their ad choices later (EEA/UK): show "Ad privacy choices". */
    fun privacyOptionsRequired(context: Context): Boolean =
        com.google.android.ump.UserMessagingPlatform.getConsentInformation(context).privacyOptionsRequirementStatus ==
            com.google.android.ump.ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED

    fun showPrivacyOptions(activity: Activity) =
        com.google.android.ump.UserMessagingPlatform.showPrivacyOptionsForm(activity) { _ -> }

    private var rewarded: RewardedAd? = null
    private var initialised = false

    fun init(context: Context) {
        if (initialised) return
        initialised = true
        MobileAds.initialize(context) { preloadRewarded(context) }
    }

    fun preloadRewarded(context: Context) {
        if (rewarded != null) return
        RewardedAd.load(context, BuildConfig.ADMOB_REWARDED, AdRequest.Builder().build(), object : RewardedAdLoadCallback() {
            override fun onAdLoaded(ad: RewardedAd) { rewarded = ad }
            override fun onAdFailedToLoad(error: LoadAdError) { rewarded = null }
        })
    }

    val rewardedReady: Boolean get() = rewarded != null

    /** Shows the rewarded ad; [onReward] runs only if the user watched it to the end. */
    fun showRewarded(activity: Activity, onReward: () -> Unit): Boolean {
        val ad = rewarded ?: run { preloadRewarded(activity); return false }
        rewarded = null
        ad.show(activity) { onReward() }
        preloadRewarded(activity)
        return true
    }
}

@Composable
fun BannerAd(modifier: Modifier = Modifier.fillMaxWidth()) {
    // Adaptive anchored banner: fills the available width instead of a fixed 320dp strip.
    val widthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp - 32
    AndroidView(modifier = modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)), factory = { ctx ->
        AdView(ctx).apply {
            setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(ctx, widthDp))
            adUnitId = BuildConfig.ADMOB_BANNER
            loadAd(AdRequest.Builder().build())
        }
    })
}
