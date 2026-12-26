package com.v2ray.ang.ui.tv.about

import android.content.Intent
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.activity.viewModels
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.topBarTraversal
import com.v2ray.ang.ui.tv.compose.TvDialogButton
import com.v2ray.ang.ui.tv.compose.TvIconButton
import com.v2ray.ang.ui.tv.compose.dpadClickable
import com.v2ray.ang.ui.tv.compose.dpadFocusOutline
import com.v2ray.ang.ui.tv.compose.dpadLogicalHorizontalNavigation
import com.v2ray.ang.ui.tv.compose.dpadPopupHorizontalNavigation
import com.v2ray.ang.ui.tv.compose.dpadVerticalFocusNavigation
import com.v2ray.ang.ui.tv.compose.isDpadActivationKey
import com.v2ray.ang.ui.tv.compose.requestFocusWhenReady
import com.v2ray.ang.vm.AboutViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class TvAboutActivity : BaseComponentActivity() {
    private val viewModel: AboutViewModel by viewModels()

    @Composable
    override fun ScreenContent() {
        TvAboutScreen(viewModel, ::finish) { startActivity(Intent(this, TvTranslatorsActivity::class.java)) }
    }
}

private enum class AboutAction(val title: Int, val icon: Int) {
    Source(R.string.title_source_code, R.drawable.ic_source_code_24dp),
    Licenses(R.string.title_oss_license, R.drawable.license_24px),
    Translators(R.string.title_translators, R.drawable.ic_translate_24dp),
    Feedback(R.string.title_pref_feedback, R.drawable.ic_feedback_24dp),
    Telegram(R.string.title_tg_channel, R.drawable.ic_telegram_24dp),
    Privacy(R.string.title_privacy_policy, R.drawable.ic_privacy_24dp)
}

@Composable
private fun TvAboutScreen(viewModel: AboutViewModel, onBack: () -> Unit, onTranslators: () -> Unit) {
    val context = LocalContext.current
    val version by produceState("", viewModel) { value = withContext(Dispatchers.IO) { viewModel.versionText } }
    val back = remember { FocusRequester() }
    val rows = remember { AboutAction.entries.associateWith { FocusRequester() } }
    fun rowAt(index: Int) = AboutAction.entries.getOrNull(index)?.let(rows::getValue)
    var returnTo by rememberSaveable { mutableStateOf<AboutAction?>(null) }
    var showLicenses by rememberSaveable { mutableStateOf(false) }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(windowFocused, showLicenses) {
        if (windowFocused && !showLicenses) requestFocusWhenReady(returnTo?.let(rows::getValue) ?: back)
    }

    TvInformationPage(
        stringResource(R.string.title_about), back, onBack,
        onDown = { rows.getValue(AboutAction.entries.first()).requestFocus() },
        onBackFocused = { if (windowFocused && !showLicenses) returnTo = null }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 48.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AboutAction.entries.forEachIndexed { index, action ->
                val target = rows.getValue(action)
                val previous = rowAt(index - 1) ?: back
                val next = rowAt(index + 1)
                Row(Modifier.fillMaxWidth()
                    .dpadLogicalHorizontalNavigation(onMovePrevious = { back.requestFocus() }, onMoveNext = {})
                    .dpadVerticalFocusNavigation(onMoveUp = { previous.requestFocus() }, onMoveDown = { next?.requestFocus() ?: true })
                    .onFocusChanged { if (it.isFocused && windowFocused && !showLicenses) returnTo = action }
                    .dpadFocusOutline(target).dpadClickable {
                        when (action) {
                            AboutAction.Source -> viewModel.openSourceCodeUrl(context)
                            AboutAction.Licenses -> showLicenses = true
                            AboutAction.Translators -> onTranslators()
                            AboutAction.Feedback -> viewModel.openIssuesUrl(context)
                            AboutAction.Telegram -> viewModel.openTelegramChannelUrl(context)
                            AboutAction.Privacy -> viewModel.openPrivacyPolicyUrl(context)
                        }
                    }.padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(action.icon), contentDescription = null)
                    Text(stringResource(action.title), style = MaterialTheme.typography.bodyLarge)
                }
            }
            Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(version, style = MaterialTheme.typography.bodySmall)
                Text(viewModel.appIdText, style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    if (showLicenses) TvLicenseDialog { showLicenses = false }
}

@Composable
private fun TvLicenseDialog(onDismiss: () -> Unit) {
    val close = remember { FocusRequester() }
    val reader = remember { FocusRequester() }
    var reading by rememberSaveable { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.title_oss_license)) },
        text = {
            LaunchedEffect(Unit) { requestFocusWhenReady(if (reading) reader else close) }
            TvLicenseReader(reader, isReading = { reading }) {
                reading = false
                close.requestFocus()
            }
        },
        confirmButton = {
            TvDialogButton(stringResource(R.string.action_ok), onDismiss,
                Modifier.dpadVerticalFocusNavigation(
                    onMoveUp = { reader.requestFocus().also { reading = it } },
                    onMoveDown = { true }
                ),
                focusRequester = close)
        },
        containerColor = MaterialTheme.colorScheme.surface
    )
}

@Composable
private fun TvLicenseReader(reader: FocusRequester, isReading: () -> Boolean, onReturnToClose: () -> Unit) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var offset by rememberSaveable { mutableIntStateOf(0) }

    // WebView keeps a link selected long after it scrolls off screen. Move focus
    // to the reading area before scrolling; only explicit link navigation enters the page.
    Box(Modifier.fillMaxWidth().height(300.dp)
        .dpadPopupHorizontalNavigation(
            onMovePrevious = onReturnToClose,
            onMoveNext = { webView?.focusNextVisibleLink(isReading) }
        )
        .onPreviewKeyEvent { event ->
            val view = webView ?: return@onPreviewKeyEvent false
            if (event.key.isDpadActivationKey()) {
                if (view.hasFocus()) {
                    view.dispatchKeyEvent(event.nativeKeyEvent)
                    if (event.type == KeyEventType.KeyUp) reader.requestFocus()
                }
                return@onPreviewKeyEvent true
            }
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val direction = when (event.key) {
                Key.DirectionUp -> -1
                Key.DirectionDown -> 1
                else -> return@onPreviewKeyEvent false
            }
            if (direction > 0 && !view.canScrollVertically(1)) onReturnToClose()
            else {
                reader.requestFocus()
                view.scrollBy(0, direction * view.height / 4)
            }
            true
        }
        .dpadFocusOutline(reader).focusable().padding(4.dp)) {
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    // Only the bundled document needs DOM access for visible-link navigation.
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.blockNetworkLoads = true
                    settings.javaScriptEnabled = true
                    restoreScrollAfterLoad(offset)
                    setOnScrollChangeListener { _, _, y, _, _ -> offset = y }
                    loadUrl("file:///android_asset/open_source_licenses.html")
                    webView = this
                }
            },
            modifier = Modifier.fillMaxSize(),
            onRelease = WebView::destroy
        )
    }
}

private fun WebView.restoreScrollAfterLoad(offset: Int) {
    if (offset == 0) return
    webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            if (newProgress != 100) return
            view.webChromeClient = null
            // WebView can still shift the scroll position between load completion and the first rendered frame.
            view.postVisualStateCallback(0, object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) {
                    view.scrollTo(0, offset)
                }
            })
        }
    }
}

private fun WebView.focusNextVisibleLink(stillReading: () -> Boolean) {
    // Until Android WebView can traverse just the viewport, exclude off-screen links
    // before requesting focus: otherwise it scrolls back to the first link in the file.
    val startY = scrollY
    evaluateJavascript("""
        (() => {
            const links = Array.from(document.links).filter(link => {
                const rect = link.getBoundingClientRect();
                const visible = rect.top >= 0 && rect.bottom <= innerHeight;
                link.tabIndex = visible ? 0 : -1;
                return visible;
            });
            if (!links.length) return false;
            const next = (links.indexOf(document.activeElement) + 1) % links.length;
            links[next].focus({ preventScroll: true });
            return true;
        })()
    """.trimIndent()) { found ->
        if (found == "true" && stillReading() && scrollY == startY && !hasFocus()) requestFocus()
    }
}

@Composable
internal fun TvInformationPage(
    title: String, back: FocusRequester, onBack: () -> Unit, onDown: () -> Boolean,
    onBackFocused: () -> Unit, content: @Composable (PaddingValues) -> Unit
) {
    Scaffold(topBar = {
        Row(Modifier.topBarTraversal().fillMaxWidth().padding(horizontal = 48.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            TvIconButton(painterResource(R.drawable.ic_tv_arrow_back_24dp), stringResource(R.string.action_back), onBack,
                Modifier.onFocusChanged { if (it.isFocused) onBackFocused() }
                    .dpadVerticalFocusNavigation(onMoveUp = { true }, onMoveDown = onDown), back,
                contentDescription = stringResource(R.string.acc_back))
            Text(title, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleLarge)
        }
    }, content = content)
}
