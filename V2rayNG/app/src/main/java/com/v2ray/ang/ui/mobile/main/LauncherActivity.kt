package com.v2ray.ang.ui.mobile.main

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle

// Android 12 and 15 remove tasks started through a disabled alias. Hand the task to
// MainActivity until switching icons no longer disables the launching component.
class LauncherActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(Intent.makeMainActivity(ComponentName(this, MainActivity::class.java)))
        finish()
    }
}
