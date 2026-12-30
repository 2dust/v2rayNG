package com.v2ray.ang.shizuku

import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.helper.MessageHelper

/** Forwards app-foreground events needed to recover a replaced Shizuku Binder. */
internal object ShizukuForegroundRecovery : Application.ActivityLifecycleCallbacks {
    private var startedActivities = 0

    fun register(application: Application) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            Application.getProcessName() != application.packageName ||
            !application.resources.getBoolean(R.bool.shizuku_tethering_enabled)
        ) return
        application.registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityStarted(activity: Activity) {
        if (++startedActivities != 1) return
        // Retry an unacknowledged launch on all supported APIs. On API 34+ this also lets the
        // daemon request a Binder when Android deferred delivery while the app was cached.
        MessageHelper.sendMsg2Service(activity, AppConfig.MSG_SHIZUKU_APP_FOREGROUND, "")
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) {
        startedActivities--
    }
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
