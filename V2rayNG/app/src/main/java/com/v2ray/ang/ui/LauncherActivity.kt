package com.v2ray.ang.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import com.v2ray.ang.ui.mobile.main.MainActivity
import com.v2ray.ang.ui.tv.main.TvMainActivity

/** Some TV home screens use LAUNCHER instead of LEANBACK_LAUNCHER. */
class LauncherActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(mainActivityIntent())
        finish()
    }
}

internal fun Context.mainActivityIntent(): Intent {
    val mode = resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
    val target = if (mode == Configuration.UI_MODE_TYPE_TELEVISION) TvMainActivity::class.java else MainActivity::class.java
    return Intent(this, target)
}
