package io.github.mangi.eta.ui.state

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mangi.eta.agent.symbiote.RepoPlugin
import io.github.mangi.eta.agent.symbiote.SymbioteClient
import io.github.mangi.eta.agent.symbiote.SymbioteInstaller
import io.github.mangi.eta.agent.symbiote.SymbioteLog
import io.github.mangi.eta.agent.symbiote.SymbioteManifestReader
import io.github.mangi.eta.agent.symbiote.SymbioteMeta
import io.github.mangi.eta.agent.symbiote.SymbioteRepository
import io.github.mangi.eta.agent.symbiote.SymbioteRuntimeMeta
import io.github.mangi.eta.agent.symbiote.SymbioteStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

internal data class SymbiotesUiState(
    val loading: Boolean = true,
    val symbiotes: List<SymbioteMeta> = emptyList(),
    val enabledIds: Set<String> = emptySet(),
    val repoUrl: String = "",
    val repoToken: String = "",
    val repoPlugins: List<RepoPlugin> = emptyList(),
    val repoLoading: Boolean = false,
    val repoError: String? = null,
    val bridgeStatus: Map<String, Boolean> = emptyMap(),
    val logs: List<String> = emptyList(),
    val message: String? = null,
)

/**
 * Symbiote 页面状态。
 *
 * 磁盘、仓库网络、remote preferences 全部在 IO 线程；安装、删除、启停、刷新共用
 * 一把互斥锁，避免同时操作 symbiotes 目录时互相踩。状态只在主线程更新。
 */
internal class SymbiotesStore(
    private val context: Context,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val mutex = Mutex()

    var state by mutableStateOf(
        SymbiotesUiState(
            repoUrl = prefs.getString(KEY_REPO_URL, "").orEmpty(),
            repoToken = prefs.getString(KEY_REPO_TOKEN, "").orEmpty(),
        )
    )
        private set

    fun refresh() {
        scope.launch {
            reload()
            refreshBridgeStatus()
            refreshLogs()
        }
    }

    fun toggle(id: String, enabled: Boolean) {
        val meta = state.symbiotes.firstOrNull { it.id == id } ?: return
        scope.launch {
            mutex.withLock {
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
            }
            reload()
            refreshBridgeStatus()
        }
    }

    fun importZip(uri: String) {
        scope.launch {
            val result = try {
                Result.success(mutex.withLock { SymbioteInstaller.installZip(context, Uri.parse(uri)) })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (throwable: Throwable) {
                Result.failure(throwable)
            }
            val message = result.fold(
                onSuccess = { "已安装: $it" },
                onFailure = { "安装失败: ${it.message ?: it.javaClass.simpleName}" },
            )
            SymbioteLog.append(context, message)
            reload(message)
        }
    }

    fun remove(id: String) {
        scope.launch {
            mutex.withLock { SymbioteStore.removePlugin(context, id) }
            SymbioteLog.append(context, "已删除: $id")
            reload("已删除: $id")
        }
    }

    fun setRepoUrl(url: String) {
        prefs.edit().putString(KEY_REPO_URL, url).apply()
        state = state.copy(repoUrl = url)
    }

    fun setRepoToken(token: String) {
        prefs.edit().putString(KEY_REPO_TOKEN, token).apply()
        state = state.copy(repoToken = token)
    }

    fun refreshRepo() {
        val repo = SymbioteRepository.normalizeRepo(state.repoUrl)
            ?: run {
                state = state.copy(repoError = "仓库地址不合法，填 owner/repo 或 GitHub URL")
                return
            }
        scope.launch {
            withContext(Dispatchers.Main) {
                state = state.copy(repoLoading = true, repoError = null)
            }
            val result = runCatching { SymbioteRepository.fetchIndex(repo, state.repoToken) }
            withContext(Dispatchers.Main) {
                state = result.fold(
                    onSuccess = { plugins ->
                        SymbioteLog.append(context, "仓库刷新成功: $repo, ${plugins.size} 个插件")
                        state.copy(repoLoading = false, repoPlugins = plugins, repoError = null)
                    },
                    onFailure = { throwable ->
                        SymbioteLog.append(context, "仓库刷新失败: ${throwable.message}")
                        state.copy(
                            repoLoading = false,
                            repoError = throwable.message ?: throwable.javaClass.simpleName,
                        )
                    },
                )
            }
        }
    }

    fun installFromRepo(plugin: RepoPlugin) {
        val repo = SymbioteRepository.normalizeRepo(state.repoUrl) ?: return
        scope.launch {
            val result = try {
                Result.success(
                    mutex.withLock {
                        val file = SymbioteRepository.download(context, repo, plugin, state.repoToken)
                        SymbioteInstaller.installZip(context, Uri.fromFile(file))
                    }
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (throwable: Throwable) {
                Result.failure(throwable)
            }
            val message = result.fold(
                onSuccess = { "已安装: $it" },
                onFailure = { "安装失败: ${it.message ?: it.javaClass.simpleName}" },
            )
            SymbioteLog.append(context, message)
            reload(message)
        }
    }

    fun refreshBridgeStatus() {
        scope.launch {
            val packages = state.symbiotes.flatMap { it.target }.distinct()
            val status = packages.associateWith { packageName ->
                runCatching { SymbioteClient(packageName).isAlive() }.getOrDefault(false)
            }
            withContext(Dispatchers.Main) {
                state = state.copy(bridgeStatus = status)
            }
        }
    }

    fun restartTarget(packageName: String) {
        scope.launch {
            mutex.withLock {
                runCatching {
                    val process = Runtime.getRuntime()
                        .exec(arrayOf("su", "-c", "am force-stop $packageName"))
                    process.waitFor(10, TimeUnit.SECONDS)
                }
                val intent = context.packageManager.getLaunchIntentForPackage(packageName)
                if (intent != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                }
            }
            SymbioteLog.append(context, "已重启: $packageName")
            reload("已重启: $packageName")
        }
    }

    fun refreshLogs() {
        scope.launch {
            val logs = SymbioteLog.read(context)
            withContext(Dispatchers.Main) {
                state = state.copy(logs = logs)
            }
        }
    }

    private suspend fun reload(message: String? = null) {
        try {
            val (metas, enabled) = mutex.withLock {
                val metas = SymbioteManifestReader.readAll(context)
                val index = SymbioteStore.syncRuntimes(context)
                metas to index.entries.values.flatten().toSet()
            }
            withContext(Dispatchers.Main) {
                state = state.copy(
                    loading = false,
                    symbiotes = metas,
                    enabledIds = enabled,
                    message = message,
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (throwable: Throwable) {
            withContext(Dispatchers.Main) {
                state = state.copy(
                    loading = false,
                    message = "刷新失败: ${throwable.message ?: throwable.javaClass.simpleName}",
                )
            }
        }
    }

    private companion object {
        const val PREFS_NAME = "eta_symbiote_ui"
        const val KEY_REPO_URL = "repo_url"
        const val KEY_REPO_TOKEN = "repo_token"
    }
}
