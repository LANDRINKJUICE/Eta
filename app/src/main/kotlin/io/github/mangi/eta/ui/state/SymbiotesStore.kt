package io.github.mangi.eta.ui.state

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
    var state by mutableStateOf(SymbiotesUiState())
        private set

    fun refresh() {
        scope.launch {
            val metas = SymbioteManifestReader.readAll(context)
            val index = SymbioteStore.syncRuntimes(context)
            val enabled = index.entries.values.flatten().toSet()
            withContext(Dispatchers.Main) {
                state = SymbiotesUiState(
                    loading = false,
                    symbiotes = metas,
                    enabledIds = enabled,
                )
            }
        }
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
            refresh()
        }
    }
}
