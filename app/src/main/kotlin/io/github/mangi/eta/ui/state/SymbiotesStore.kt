package io.github.mangi.eta.ui.state

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mangi.eta.agent.symbiote.SymbioteInstaller
import io.github.mangi.eta.agent.symbiote.SymbioteManifestReader
import io.github.mangi.eta.agent.symbiote.SymbioteMeta
import io.github.mangi.eta.agent.symbiote.SymbioteRuntimeMeta
import io.github.mangi.eta.agent.symbiote.SymbioteStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class SymbiotesUiState(
    val loading: Boolean = true,
    val symbiotes: List<SymbioteMeta> = emptyList(),
    val enabledIds: Set<String> = emptySet(),
    val repoUrl: String = "",
    val message: String? = null,
)

/**
 * Symbiote 页面状态。
 *
 * 磁盘与 remote preferences 读写全部放到 IO 线程，避免在 Compose 主线程做同步 IO。
 * 状态只在主线程更新，保证 Compose 重组安全。
 */
internal class SymbiotesStore(
    private val context: Context,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var state by mutableStateOf(
        SymbiotesUiState(repoUrl = prefs.getString(KEY_REPO_URL, "").orEmpty())
    )
        private set

    fun refresh() {
        scope.launch { reload() }
    }

    fun toggle(id: String, enabled: Boolean) {
        val meta = state.symbiotes.firstOrNull { it.id == id } ?: return
        scope.launch {
            var index = SymbioteStore.readIndex(context)
            meta.target.forEach { packageName ->
                val ids = index.idsFor(packageName).toMutableList()
                if (enabled) {
                    if (!ids.contains(id)) ids += id
                } else {
                    ids.remove(id)
                }
                index = if (ids.isEmpty()) {
                    index.withoutEntry(packageName)
                } else {
                    index.withEntry(packageName, ids)
                }
            }
            if (enabled) {
                index = index.withRuntimes(index.runtimes + (id to SymbioteRuntimeMeta.from(meta)))
            }
            SymbioteStore.writeIndex(context, index)
            reload()
        }
    }

    fun importZip(uri: String) {
        scope.launch {
            val result = runCatching { SymbioteInstaller.installZip(context, Uri.parse(uri)) }
            val message = result.fold(
                onSuccess = { "已安装: $it" },
                onFailure = { "安装失败: ${it.message ?: it.javaClass.simpleName}" },
            )
            reload(message)
        }
    }

    fun remove(id: String) {
        scope.launch {
            SymbioteStore.removePlugin(context, id)
            reload("已删除: $id")
        }
    }

    fun setRepoUrl(url: String) {
        prefs.edit().putString(KEY_REPO_URL, url).apply()
        state = state.copy(repoUrl = url)
    }

    private suspend fun reload(message: String? = null) {
        val metas = SymbioteManifestReader.readAll(context)
        val index = SymbioteStore.syncRuntimes(context)
        val enabled = index.entries.values.flatten().toSet()
        withContext(Dispatchers.Main) {
            state = SymbiotesUiState(
                loading = false,
                symbiotes = metas,
                enabledIds = enabled,
                repoUrl = state.repoUrl,
                message = message,
            )
        }
    }

    private companion object {
        const val PREFS_NAME = "eta_symbiote_ui"
        const val KEY_REPO_URL = "repo_url"
    }
}
