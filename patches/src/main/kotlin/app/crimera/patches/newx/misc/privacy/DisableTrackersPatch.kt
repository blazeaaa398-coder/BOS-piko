/*
 * X Piko Clean: anti-tracker patch, written for this bundle.
 * Based on Piko (crimera/piko) NewX patches structure, GPL-3.0.
 *
 * Everything here is fail-soft: a missing or renamed class, component or
 * permission is simply skipped, so the patch still applies when X changes
 * its bundled SDKs. It cannot stop X's own servers from seeing the account,
 * IP address and requests made while using the service.
 */

package app.crimera.patches.newx.misc.privacy

import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.morphe.patcher.patch.mutableClassDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceXml
import app.morphe.patcher.util.returnEarly

/** Permissions that exist only for advertising / attribution. */
private val TRACKING_PERMISSIONS =
    setOf(
        "com.google.android.gms.permission.AD_ID",
        "android.permission.ACCESS_ADSERVICES_AD_ID",
        "android.permission.ACCESS_ADSERVICES_ATTRIBUTION",
        "android.permission.ACCESS_ADSERVICES_TOPICS",
        "android.permission.BIND_GET_INSTALL_REFERRER_SERVICE",
        "com.google.android.finsky.permission.BIND_GET_INSTALL_REFERRER_SERVICE",
    )

/** Manifest meta-data switches that turn SDK data collection off. */
private val COLLECTION_META_DATA =
    mapOf(
        "firebase_analytics_collection_enabled" to "false",
        "firebase_analytics_collection_deactivated" to "true",
        "firebase_crashlytics_collection_enabled" to "false",
        "firebase_performance_collection_enabled" to "false",
        "firebase_performance_collection_deactivated" to "true",
        "firebase_data_collection_default_enabled" to "false",
        "google_analytics_adid_collection_enabled" to "false",
        "google_analytics_default_allow_ad_storage" to "false",
        "google_analytics_default_allow_analytics_storage" to "false",
        "google_analytics_default_allow_ad_user_data" to "false",
        "google_analytics_default_allow_ad_personalization_signals" to "false",
    )

/** Meta-data that only exists to identify the app to an ad network. */
private val REMOVED_META_DATA =
    setOf(
        "com.google.android.gms.ads.APPLICATION_ID",
        "com.facebook.sdk.ApplicationId",
        "com.facebook.sdk.ClientToken",
    )

/**
 * Component name prefixes of known tracker SDKs. Firebase Messaging (push),
 * FirebaseInitProvider, ComponentDiscoveryService and Firebase Installations
 * are deliberately NOT listed: disabling them breaks notifications, and
 * Installations is what FCM uses for its token.
 */
private val TRACKER_COMPONENT_PREFIXES =
    listOf(
        "com.google.android.gms.measurement.",
        "com.google.android.gms.ads.",
        "com.google.android.gms.tagmanager.",
        "com.google.firebase.analytics.",
        "com.google.firebase.crashlytics.",
        "com.google.firebase.perf.",
        "com.facebook.ads.",
        "com.facebook.appevents.",
        "com.appsflyer.",
        "com.adjust.sdk.",
        "io.sentry.",
    )

/**
 * Known, unobfuscated SDK entry points, by class descriptor and method name.
 * Only void methods are neutralised (plus the two AdvertisingIdClient.Info
 * getters below), so callers never receive an unexpected null.
 */
private val TRACKER_VOID_METHODS: Map<String, Set<String>> =
    mapOf(
        "Lcom/google/firebase/analytics/FirebaseAnalytics;" to
            setOf(
                "logEvent", "setUserId", "setUserProperty", "setAnalyticsCollectionEnabled",
                "setSessionTimeoutDuration", "setDefaultEventParameters", "resetAnalyticsData",
                "setConsent", "setCurrentScreen",
            ),
        "Lcom/google/android/gms/measurement/AppMeasurement;" to
            setOf(
                "logEvent", "setMeasurementEnabled", "setUserProperty", "setUserId",
                "resetAnalyticsData", "setConsent", "setCurrentScreen",
                "beginAdUnitExposure", "endAdUnitExposure",
            ),
        "Lcom/google/firebase/crashlytics/FirebaseCrashlytics;" to
            setOf(
                "log", "recordException", "setUserId", "setCustomKey", "setCustomKeys",
                "setCrashlyticsCollectionEnabled", "sendUnsentReports", "deleteUnsentReports",
            ),
        "Lcom/google/firebase/perf/FirebasePerformance;" to
            setOf("setPerformanceCollectionEnabled", "setDataCollectionEnabled"),
        "Lcom/google/firebase/perf/metrics/Trace;" to
            setOf("start", "stop", "incrementMetric", "putAttribute", "removeAttribute"),
        "Lcom/google/android/gms/ads/MobileAds;" to
            setOf("initialize", "setRequestConfiguration", "setAppMuted", "setAppVolume"),
        "Lio/sentry/Sentry;" to
            setOf("init", "addBreadcrumb", "setUser", "setTag", "setExtra", "setContext"),
        "Lcom/appsflyer/AppsFlyerLib;" to
            setOf("start", "logEvent", "setCustomerUserId", "setCollectAndroidID", "setCollectIMEI"),
        "Lcom/adjust/sdk/Adjust;" to
            setOf("onCreate", "trackEvent", "onResume", "onPause", "setEnabled"),
    )

private val disableTrackersManifestPatch =
    patch(
        description = "Removes advertising permissions, disables tracker components and " +
            "turns off Firebase/Google data collection in the Android manifest.",
    ) {
        finalize {
            resourceXml("AndroidManifest.xml").use { manifest ->
                val root = manifest.root
                val application = manifest.elements("application").firstOrNull()
                    ?: return@use

                // Advertising / attribution permissions.
                root.elements("uses-permission")
                    .filter { it.attribute("android:name") in TRACKING_PERMISSIONS }
                    .toList()
                    .forEach { it.remove() }
                root.elements("uses-permission-sdk-23")
                    .filter { it.attribute("android:name") in TRACKING_PERMISSIONS }
                    .toList()
                    .forEach { it.remove() }

                // Collection switches: overwrite existing values, add missing ones.
                val existingMetaData = application.elements("meta-data").toList()
                existingMetaData
                    .filter { it.attribute("android:name") in REMOVED_META_DATA }
                    .forEach { it.remove() }
                COLLECTION_META_DATA.forEach { (name, value) ->
                    val existing = existingMetaData.firstOrNull {
                        it.attribute("android:name") == name
                    }
                    if (existing != null) {
                        existing.setAttribute("android:value", value)
                    } else {
                        application.appendChild("meta-data") {
                            setAttribute("android:name", name)
                            setAttribute("android:value", value)
                        }
                    }
                }

                // Known tracker components, if the stock app declares any.
                listOf("provider", "service", "receiver", "activity", "activity-alias")
                    .flatMap { application.elements(it).toList() }
                    .filter { component ->
                        val name = component.attribute("android:name").orEmpty()
                        TRACKER_COMPONENT_PREFIXES.any { name.startsWith(it) }
                    }
                    .forEach { component ->
                        component.setAttribute("android:enabled", "false")
                        component.setAttribute("android:exported", "false")
                    }
            }
        }
    }

@Suppress("unused")
val newXDisableTrackersPatch =
    patch(
        name = "NewX: Disable trackers",
        description = "Disables known third-party trackers: removes the advertising ID " +
            "permission, turns off Firebase Analytics/Crashlytics/Performance and Google " +
            "Ads measurement in the manifest, disables their components and neutralises " +
            "their logging entry points. Push notifications (FCM) keep working. X's own " +
            "servers still see the account, IP and requests.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")
        dependsOn(disableTrackersManifestPatch)

        execute {
            TRACKER_VOID_METHODS.forEach { (descriptor, methodNames) ->
                val classDef = mutableClassDefByOrNull(descriptor) ?: return@forEach
                classDef.methods
                    .filter { method ->
                        method.name in methodNames &&
                            method.returnType == "V" &&
                            method.implementation != null
                    }
                    .forEach { it.returnEarly() }
            }

            // Advertising ID: report an empty ID with limit-ad-tracking on.
            mutableClassDefByOrNull(
                "Lcom/google/android/gms/ads/identifier/AdvertisingIdClient\$Info;",
            )?.methods?.forEach { method ->
                if (method.implementation == null) return@forEach
                when {
                    method.name == "getId" && method.returnType == "Ljava/lang/String;" ->
                        method.returnEarly("")
                    method.name == "isLimitAdTrackingEnabled" && method.returnType == "Z" ->
                        method.returnEarly(true)
                }
            }
        }
    }
