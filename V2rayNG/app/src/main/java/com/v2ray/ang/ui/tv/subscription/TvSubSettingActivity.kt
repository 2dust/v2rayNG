package com.v2ray.ang.ui.tv.subscription

import android.content.Intent
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import com.v2ray.ang.ui.mobile.SubEditActivity
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.vm.SubscriptionUpdateViewModel
import com.v2ray.ang.vm.SubscriptionsViewModel

class TvSubSettingActivity : BaseComponentActivity() {
    private val subscriptions: SubscriptionsViewModel by viewModels { SubscriptionsViewModel.deferredLoadFactory }
    private val updates: SubscriptionUpdateViewModel by viewModels()

    override fun onResume() {
        super.onResume()
        subscriptions.reloadInBackground()
        updates.loadOptions()
    }

    @Composable
    override fun ScreenContent() {
        TvSubscriptionList(subscriptions, updates, ::finish, ::openEditor)
    }

    // The dedicated list remains useful on its own until the TV editor is available.
    private fun openEditor(subId: String?) {
        startActivity(Intent(this, SubEditActivity::class.java).putExtra("subId", subId))
    }
}
