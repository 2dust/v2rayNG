package com.v2ray.ang.ui.tv.logcat

import android.content.ClipData
import android.content.Intent
import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.vm.LogcatViewModel
import kotlinx.coroutines.launch

class TvLogcatActivity : BaseComponentActivity() {
    private val viewModel: LogcatViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A saved bundle can outlive the process, but only a retained activity has the previous log snapshot.
        if (lastNonConfigurationInstance == null) viewModel.loadLogcat()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.viewModelEvent.collect { event ->
                    if (event is LogcatViewModel.LogcatViewModelEvent.ShareLogcat) {
                        val share = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_STREAM, event.uri)
                            putExtra(Intent.EXTRA_SUBJECT, event.title)
                            putExtra(Intent.EXTRA_TITLE, event.title)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            clipData = ClipData.newUri(contentResolver, event.title, event.uri)
                        }
                        startActivity(Intent.createChooser(share, getString(R.string.logcat_share)))
                    }
                }
            }
        }
    }

    @Composable
    override fun ScreenContent() {
        TvLogcatScreen(viewModel, ::finish) { viewModel.shareLogcat(cacheDir) }
    }
}
