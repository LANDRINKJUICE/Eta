package io.github.mangi.eta.agent.preset

import android.app.Application
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.ui.state.PresetUiStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * "允许模型修改预设" 开关的契约。
 *
 * 工具页的分组靠 `PresetUiState.allowModelEdit` 作为 Compose 状态来刷新——
 * 直接读 Prefs 不会订阅、不会重组，所以这里必须保证 state 与落盘同步。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PresetUiStoreSwitchTest {

    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun switchUpdatesStateAndPreference() {
        Prefs.initLocal(context)
        val store = PresetUiStore(context, CoroutineScope(Dispatchers.Unconfined))
        assertFalse(store.state.allowModelEdit)

        store.setAllowModelEdit(true)
        assertTrue("state 必须同步翻转，否则工具页分组不会刷新", store.state.allowModelEdit)
        assertTrue("落盘也必须同步，否则请求构建时看不到工具", Prefs.isEnabled(Prefs.Keys.AGENT_PRESET_TOOLS))

        store.setAllowModelEdit(false)
        assertFalse(store.state.allowModelEdit)
        assertFalse(Prefs.isEnabled(Prefs.Keys.AGENT_PRESET_TOOLS))
    }
}
