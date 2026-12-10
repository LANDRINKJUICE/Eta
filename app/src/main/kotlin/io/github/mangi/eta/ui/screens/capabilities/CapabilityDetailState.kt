package io.github.mangi.eta.ui.screens.capabilities

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.site.SiteArguments
import io.github.mangi.eta.agent.site.SiteCapabilityBinding
import io.github.mangi.eta.agent.site.SiteOperation
import io.github.mangi.eta.agent.site.SiteTester
import io.github.mangi.eta.data.model.WebToolBackend
import io.github.mangi.eta.data.repository.WebToolsSettingsRepository
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** 二级页里可选的来源；每个能力只列自己支持的那几个。 */
internal enum class CapabilitySource { BuiltinBing, BuiltinRead, DeepSeek, Custom, Sites }

internal class CapabilityDetailState(
    private val context: Context,
    private val scope: CoroutineScope,
    private val capability: CapabilityKind,
) {
    var loaded by mutableStateOf(false)
        private set
    var failure by mutableStateOf<String?>(null)
        private set
    var sources by mutableStateOf<List<CapabilitySource>>(emptyList())
        private set
    var selectedSource by mutableStateOf<CapabilitySource?>(null)
        private set
    var deepSeekConfigured by mutableStateOf(false)
        private set
    var sites by mutableStateOf<List<CapabilitySite>>(emptyList())
        private set
    var selectedSiteId by mutableStateOf<String?>(null)
        private set
    var testing by mutableStateOf(false)
        private set
    var result by mutableStateOf<CapabilityTestResult?>(null)
        private set

    // 页面内选过就不再被磁盘状态覆盖：来源切换目前只改界面状态，还没接内部路由。
    private var sourcePicked = false
    private var sitePicked = false

    init {
        refresh()
    }

    fun refresh() {
        scope.launch {
            try {
                val snapshot = withContext(Dispatchers.IO) { loadCapabilitySnapshot(context) }
                sources = sourcesFor(snapshot)
                if (!sourcePicked) selectedSource = initialSource(snapshot)
                deepSeekConfigured = snapshot.deepSeekConfigured
                sites = snapshot.sites.filter { it.gallery != null }
                if (!sitePicked || sites.none { it.id == selectedSiteId }) {
                    selectedSiteId = sites.firstOrNull()?.id
                }
                failure = null
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                failure = error.message ?: error.javaClass.simpleName
            } finally {
                loaded = true
            }
        }
    }

    fun select(source: CapabilitySource) {
        selectedSource = source
        sourcePicked = true
        result = null
        persistSource(source)
    }

    fun selectSite(siteId: String) {
        selectedSiteId = siteId
        sitePicked = true
        result = null
        if (selectedSource == CapabilitySource.Sites) persistSource(CapabilitySource.Sites)
    }

    /**
     * 来源切换必须真的生效：内置/DeepSeek/自定义写回 WebToolsSettings；
     * 站点来源把 capability 写进站点操作；切回内置就清掉声明。
     */
    private fun persistSource(source: CapabilitySource) {
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val capabilityName = when (capability) {
                        CapabilityKind.Search -> "web_search"
                        CapabilityKind.Read -> "fetch_url"
                        CapabilityKind.Image -> "search_images"
                    }
                    if (source == CapabilitySource.Sites) {
                        val site = sites.firstOrNull { it.id == selectedSiteId }
                        val operation = site?.gallery ?: site?.primary
                        if (site != null && operation != null) {
                            SiteCapabilityBinding.bind(context, capabilityName, site.id, operation.name)
                        }
                    } else {
                        // 先清掉站点接管，否则内置来源会被遮蔽。
                        SiteCapabilityBinding.bind(context, capabilityName, null, null)
                        if (capability != CapabilityKind.Image) {
                            val settings = WebToolsSettingsRepository.settings()
                            val backend = when (source) {
                                CapabilitySource.DeepSeek -> WebToolBackend.DEEPSEEK
                                CapabilitySource.Custom -> WebToolBackend.CUSTOM
                                else -> WebToolBackend.BUILTIN
                            }
                            WebToolsSettingsRepository.save(
                                if (capability == CapabilityKind.Search) {
                                    settings.copy(searchBackend = backend)
                                } else {
                                    settings.copy(fetchBackend = backend)
                                },
                            )
                        }
                    }
                }
                failure = null
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // 写回失败必须让用户看见：否则界面显示"已切换"但实际没变。
                failure = error.message ?: error.javaClass.simpleName
            }
        }
    }

    fun test(probeKeyword: String, sample: CapabilityTestResult) {
        if (testing) return
        val site = sites.firstOrNull { it.id == selectedSiteId }
        val operation = site?.gallery
        // 只有落到具体站点操作时才真发请求；内置来源还没有可直接调用的连通性探针。
        if (selectedSource != CapabilitySource.Sites || site == null || operation == null) {
            result = sample
            return
        }
        testing = true
        scope.launch {
            val started = SystemClock.elapsedRealtime()
            try {
                val response = withContext(Dispatchers.IO) {
                    SiteTester.test(context, site.id, operation.name, probeArguments(operation, probeKeyword))
                }
                result = siteTestResult(response, SystemClock.elapsedRealtime() - started)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // 试跑器已经兜住引擎异常，这里只兜构造参数这类它碰不到的失败。
                result = CapabilityTestResult(
                    ok = false,
                    sample = false,
                    metrics = listOf(
                        CapabilityMetric(
                            R.string.capability_kv_elapsed,
                            formatElapsed(SystemClock.elapsedRealtime() - started),
                        ),
                    ),
                    preview = null,
                    hint = error.message ?: error.javaClass.simpleName,
                )
            } finally {
                testing = false
            }
        }
    }

    private fun sourcesFor(snapshot: CapabilitySnapshot): List<CapabilitySource> = when (capability) {
        CapabilityKind.Search -> listOf(
            CapabilitySource.BuiltinBing,
            CapabilitySource.DeepSeek,
            CapabilitySource.Custom,
            CapabilitySource.Sites,
        )
        // 读取也支持 DeepSeek 后端；只在真的选了它时才多出这一行，否则页面会显示"内置"而实际不是。
        CapabilityKind.Read -> if (snapshot.fetchBackend == WebToolBackend.DEEPSEEK) {
            listOf(CapabilitySource.BuiltinRead, CapabilitySource.DeepSeek, CapabilitySource.Custom)
        } else {
            listOf(CapabilitySource.BuiltinRead, CapabilitySource.Custom)
        }
        // 有站点接管这个能力时把「站点」排前面：UI 要如实反映当前生效的来源。
        CapabilityKind.Image -> if ("search_images" in snapshot.taken) {
            listOf(CapabilitySource.Sites, CapabilitySource.BuiltinBing)
        } else {
            listOf(CapabilitySource.BuiltinBing, CapabilitySource.Sites)
        }
    }

    private fun initialSource(snapshot: CapabilitySnapshot): CapabilitySource = when (capability) {
        CapabilityKind.Search -> snapshot.searchBackend.toSource(CapabilitySource.BuiltinBing)
        CapabilityKind.Read -> snapshot.fetchBackend.toSource(CapabilitySource.BuiltinRead)
        CapabilityKind.Image -> if ("search_images" in snapshot.taken) {
            CapabilitySource.Sites
        } else {
            CapabilitySource.BuiltinBing
        }
    }

    private fun WebToolBackend.toSource(builtin: CapabilitySource): CapabilitySource = when (this) {
        WebToolBackend.BUILTIN -> builtin
        WebToolBackend.DEEPSEEK -> CapabilitySource.DeepSeek
        WebToolBackend.CUSTOM -> CapabilitySource.Custom
    }

    /** 试跑要真发一次请求：必填参数没有默认值的按类型填探针值，否则引擎直接报缺参。 */
    private fun probeArguments(operation: SiteOperation, keyword: String): JSONObject {
        val properties = runCatching {
            JSONObject(operation.parametersJson).optJSONObject("properties")
        }.getOrNull()
        val defaults = SiteArguments.defaults(operation)
        val arguments = JSONObject()
        SiteArguments.required(operation).forEach { name ->
            if (name in defaults) return@forEach
            when (properties?.optJSONObject(name)?.optString("type")) {
                "integer", "number" -> arguments.put(name, 1)
                "boolean" -> arguments.put(name, false)
                else -> arguments.put(name, keyword)
            }
        }
        return arguments
    }

    private fun siteTestResult(response: JSONObject, elapsedMs: Long): CapabilityTestResult {
        val ok = response.optBoolean("ok", false)
        val status = response.optInt("http_status", 0).takeIf { it > 0 }
        val code = response.optString("code").takeIf { it.isNotBlank() }
        val preview = response.optString("preview").takeIf { it.isNotBlank() }
        val message = response.optString("message").takeIf { it.isNotBlank() }
        return CapabilityTestResult(
            ok = ok,
            sample = false,
            metrics = buildList {
                code?.let { add(CapabilityMetric(R.string.capability_kv_code, it)) }
                status?.let { add(CapabilityMetric(R.string.capability_kv_http, it.toString())) }
                add(CapabilityMetric(R.string.capability_kv_elapsed, formatElapsed(elapsedMs)))
            },
            preview = preview.takeIf { ok },
            hint = message.takeIf { !ok },
        )
    }
}

private fun formatElapsed(ms: Long): String =
    if (ms < 1_000) "${ms}ms" else String.format(Locale.US, "%.1fs", ms / 1_000.0)
