package io.github.mangi.eta.ui.screens.browser

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.lifecycle.lifecycleScope
import io.github.mangi.eta.agent.browser.AgentBrowserSession
import io.github.mangi.eta.agent.browser.BrowserFileChooserRequest
import io.github.mangi.eta.agent.browser.BrowserSessionRegistry
import io.github.mangi.eta.data.repository.AppearanceSettingsRepository
import io.github.mangi.eta.ui.app.AgentAppTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** WebView 保持在固定窗口内，进出动画由系统合成窗口，避免整页裁剪介入网页渲染。 */
class AgentBrowserActivity : ComponentActivity() {
    private var session: AgentBrowserSession? = null
    private var pendingFileResult: ((List<Uri>) -> Unit)? = null

    /** 网页里的"选择文件"：挂在 Activity 上才拿得到系统文件选择器的结果。 */
    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val callback = pendingFileResult
            pendingFileResult = null
            callback?.invoke(collectPickedUris(result.data))
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val sessionKey = intent.getStringExtra(EXTRA_SESSION_KEY)?.takeIf { it.isNotBlank() }
        if (sessionKey == null) {
            finish()
            return
        }
        enableEdgeToEdge()
        val target = BrowserSessionRegistry.get(sessionKey)
        session = target
        target.fileChooser = { request, callback -> openFileChooser(request, callback) }
        // 先发起导航再挂界面：页面在离屏 WebView 里加载，窗口出现时通常已经有内容，
        // 不会出现"点一下白屏、再点一下才动"的等待。
        navigateTo(target, intent.getStringExtra(EXTRA_INITIAL_URL))
        lifecycleScope.launch {
            val initialAppearance = AppearanceSettingsRepository.settings()
            setContent {
                val appearance by AppearanceSettingsRepository.settingsFlow().collectAsStateWithLifecycle(initialValue = initialAppearance)
                AgentAppTheme(
                    appearance = appearance,
                    provideGlassHost = true,
                    onResolvedDarkModeChange = { isDark ->
                        val style = if (isDark) {
                            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                        } else {
                            SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                        }
                        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                    },
                ) {
                    AgentBrowserScreen(session = target, onBack = ::finish)
                }
            }
        }
    }

    /** singleTop：窗口已经在最前时再点一次，也要真的导航过去，而不是什么都不发生。 */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val target = session ?: return
        navigateTo(target, intent.getStringExtra(EXTRA_INITIAL_URL))
    }

    private fun openFileChooser(request: BrowserFileChooserRequest, callback: (List<Uri>) -> Unit) {
        pendingFileResult = callback
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = request.acceptTypes.firstOrNull { it.contains("/") } ?: "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, request.multiple)
        }
        runCatching { fileChooserLauncher.launch(Intent.createChooser(intent, "选择文件")) }
            .onFailure {
                pendingFileResult = null
                callback(emptyList())
            }
    }

    private fun collectPickedUris(data: Intent?): List<Uri> {
        if (data == null) return emptyList()
        val uris = mutableListOf<Uri>()
        data.clipData?.let { clip ->
            for (index in 0 until clip.itemCount) clip.getItemAt(index)?.uri?.let(uris::add)
        }
        data.data?.let(uris::add)
        return uris
    }

    private fun navigateTo(session: AgentBrowserSession, url: String?) {
        val target = url?.trim()?.takeIf { it.isNotEmpty() } ?: return
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { session.navigateFromUser(applicationContext, target) }
        }
    }

    companion object {
        private const val EXTRA_SESSION_KEY = "io.github.mangi.eta.extra.BROWSER_SESSION_KEY"
        private const val EXTRA_INITIAL_URL = "io.github.mangi.eta.extra.BROWSER_INITIAL_URL"

        fun createIntent(
            context: Context,
            sessionKey: String,
            initialUrl: String? = null,
        ): Intent {
            require(sessionKey.isNotBlank())
            return Intent(context, AgentBrowserActivity::class.java)
                .putExtra(EXTRA_SESSION_KEY, sessionKey)
                .apply { initialUrl?.takeIf { it.isNotBlank() }?.let { putExtra(EXTRA_INITIAL_URL, it) } }
        }
    }
}