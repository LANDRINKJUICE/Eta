package io.github.mangi.eta.agent.site

import android.content.Context
import io.github.mangi.eta.core.AndroidAgentLogger
import java.io.File

/**
 * 站点覆盖层：内置站点可以被用户改，也可以被删。
 *
 * 为什么要它：内置站点的接口写死在代码里，一旦站点改版，用户只能等发版。有了覆盖层，
 * 用户（或模型）改一份 JSON 就能救回来，不用等 App 更新。
 *
 * 落盘约定（都在 `filesDir/sites/`）：
 * - `<id>.json`：完整的站点定义。id 与内置站点相同时**覆盖**内置定义。
 * - `<id>.removed`：删除标记。内置站点被删后写这个文件，否则下次启动又会冒出来。
 *
 * 与 [SiteStore] 的分工：SiteStore 只管"导入自定义站点"，这里管"内置站点的改与删"。
 * 两者共用同一个目录与同一套校验，避免出现两套格式。
 */
internal object SiteOverrides {
    private const val REMOVED_SUFFIX = ".removed"

    /** 把内置站点列表套上覆盖层：被改的替换、被删的剔除。 */
    fun apply(context: Context, builtin: List<SiteDefinition>, imported: List<SiteDefinition>): List<SiteDefinition> =
        merge(builtin, imported, removedIds(context))

    /**
     * 合并规则（纯函数，便于单测）：
     * 1. 内置站点被标记删除 → 整条剔除；
     * 2. 同 id 的导入定义替换内置定义（整份替换，不做字段级合并——否则"删掉一个字段"做不到）；
     * 3. 非内置的导入站点追加在后面。
     */
    fun merge(
        builtin: List<SiteDefinition>,
        imported: List<SiteDefinition>,
        removed: Set<String>,
    ): List<SiteDefinition> {
        val overridden = imported.associateBy { it.id }
        val merged = builtin.mapNotNull { base ->
            if (base.id in removed) return@mapNotNull null
            // 覆盖定义来自用户粘贴的 JSON，里面通常没有 builtin 字段，解析出来是 false。
            // 直接用它会让界面上"内置站点被改过"变成"自定义站点"——身份要跟着 id 走。
            overridden[base.id]?.copy(builtin = true) ?: base
        }
        val builtinIds = builtin.map { it.id }.toSet()
        return merged + imported.filter { it.id !in builtinIds }
    }

    /** 被删除的内置站点 id。 */
    fun removedIds(context: Context): Set<String> {
        val dir = directory(context)
        if (!dir.isDirectory) return emptySet()
        return dir.listFiles { file -> file.isFile && file.name.endsWith(REMOVED_SUFFIX) }
            .orEmpty()
            .mapNotNull { file -> file.name.removeSuffix(REMOVED_SUFFIX).takeIf { it.isNotBlank() } }
            .toSet()
    }

    /**
     * 删除一个内置站点：清掉可能存在的覆盖文件，再写删除标记。
     *
     * 返回 false 表示没落盘——调用方必须提示用户，否则会以为删掉了，重启又回来。
     */
    fun removeBuiltin(context: Context, siteId: String): Boolean {
        val dir = directory(context)
        if (!dir.isDirectory && !dir.mkdirs()) {
            AndroidAgentLogger.warn("site override: cannot create dir for $siteId")
            return false
        }
        return runCatching {
            // 覆盖文件留着会让人以为还能恢复，一并删掉。
            File(dir, siteId + ".json").takeIf { it.isFile }?.delete()
            File(dir, siteId + REMOVED_SUFFIX).writeText("")
            true
        }.getOrElse { error ->
            AndroidAgentLogger.warn("site override: remove $siteId failed -> ${error.message}")
            false
        }
    }

    /** 恢复一个被删的内置站点：只删标记，不动用户可能另存的覆盖文件。 */
    fun restoreBuiltin(context: Context, siteId: String): Boolean {
        val file = File(directory(context), siteId + REMOVED_SUFFIX)
        if (!file.isFile) return true
        return runCatching { file.delete() }.getOrElse { error ->
            AndroidAgentLogger.warn("site override: restore $siteId failed -> ${error.message}")
            false
        }
    }

    /**
     * 保存一份对内置站点的修改。
     *
     * 用与导入完全相同的校验（[SiteStore.saveOverride]），格式不对会把原因说清楚。
     */
    fun saveOverride(context: Context, raw: String): Result<SiteDefinition> =
        SiteStore.saveOverride(context, raw)

    /** 内置站点的当前定义（未被覆盖时是代码里那份）；用于界面展示"恢复默认"。 */
    fun builtinById(siteId: String): SiteDefinition? = SiteCatalog.builtin.firstOrNull { it.id == siteId }

    /** 把内置站点序列化成可编辑的 JSON 文本，供"编辑"入口预填。 */
    fun toJson(site: SiteDefinition): String = SiteJson.encode(site)

    private fun directory(context: Context) = File(context.applicationContext.filesDir, "sites")
}