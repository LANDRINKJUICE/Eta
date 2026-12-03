package io.github.mangi.eta.agent.preset

import android.content.Context
import io.github.mangi.eta.R
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.AppStrings
import io.github.mangi.eta.core.safeLogType
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.UUID

/**
 * 预设的磁盘存储。
 *
 * 布局（`filesDir/preset/`）：
 * - `index.json`：`[{ "id", "name", "builtin" }]`
 * - `<id>.md`：主钉正文
 * - `<id>.boost.md`：强化段正文（可缺）
 * - `<id>.policy.json`：运行策略（可缺）
 * - `bindings.json`：`{ "<conversationId>": "<presetId>" }`
 *
 * 所有写入先落临时文件再改名，避免半截文件把会话卡住；读取失败一律回落默认，
 * 让"预设坏了"永远退化成"没有预设"，而不是"聊天不可用"。
 */
internal object PresetStore {

    private const val DIR_NAME = "preset"
    private const val INDEX_FILE = "index.json"
    private const val BINDINGS_FILE = "bindings.json"
    private const val TEXT_SUFFIX = ".md"
    private const val BOOST_SUFFIX = ".boost.md"
    private const val POLICY_SUFFIX = ".policy.json"
    private const val SEED_FILE = ".seed"
    private const val DEFAULT_FILE = "default.txt"
    private const val ARMS_SUFFIX = ".arms.json"
    private const val FRAME_SUFFIX = ".frame.json"
    private const val CUSTOM_SUFFIX = ".custom"

    /**
     * 可编辑的重试引导条数。
     *
     * 必须 >= `PresetPolicy.MAX_ATTEMPTS_LIMIT`：否则重试到超过条数的那一轮只能走硬编码兜底句，
     * 界面上看不到也改不了（创造模式出厂 `maxAttempts=5`，这边却是 4 就会漏一条）。
     * 全部引导都以文本形态贴进 user 消息（`PresetProjection`），不能做成 system 消息。
     */
    const val ARM_COUNT = 5

    /** 绑定里的"显式关闭"哨兵：有默认预设时，用它给单个会话关掉。 */
    const val OFF_ID = "off"
    private const val SEED_VERSION = 16

    /** 系统内部操作名；与 AgentRuntimeWire.OP_COMPACT 保持一致，避免预设包反向依赖 runtime。 */
    const val OP_COMPACT = "compact"

    const val EXCHANGE_FORMAT = "eta-preset"
    const val EXCHANGE_ALL_FORMAT = "eta-presets"
    const val EXCHANGE_VERSION = 1

    const val MAX_TEXT_CHARS = 40_000
    const val MAX_NAME_CHARS = 40

    private val ID_PATTERN = Regex("^[a-z0-9][a-z0-9-]{0,39}$")
    private val lock = Any()

    /** 按 filesDir 缓存的绑定关系；进程内读优先，避免刚选完就发送时读到旧文件。 */
    private val bindingCache = ConcurrentHashMap<String, Map<String, String>>()

    fun isValidId(id: String): Boolean = id != OFF_ID && ID_PATTERN.matches(id)

    /** 解析后待落盘的预设草稿；单份导入与全量导入共用。 */
    private data class PresetDraft(
        val name: String,
        val main: String,
        val boost: String,
        val policy: PresetPolicy,
        val arms: List<String>,
        val frame: PresetFrame,
    )

    fun newId(): String = "custom-" + UUID.randomUUID().toString().take(8)

    fun root(context: Context): File = File(context.filesDir, DIR_NAME)

    fun textFile(context: Context, id: String): File = File(root(context), id + TEXT_SUFFIX)

    fun boostFile(context: Context, id: String): File = File(root(context), id + BOOST_SUFFIX)

    private fun armsFile(context: Context, id: String): File = File(root(context), id + ARMS_SUFFIX)

    private fun frameFile(context: Context, id: String): File = File(root(context), id + FRAME_SUFFIX)

    /** 用户改过内置预设的标记：有它就不再被种子迁移覆盖。 */
    private fun customFile(context: Context, id: String): File = File(root(context), id + CUSTOM_SUFFIX)

    /** 列表与编辑器统一口径：正文 + 强化段的字节数。 */
    fun sizeOf(context: Context, id: String): Int = runCatching {
        textFile(context, id).length().toInt() + boostFile(context, id).length().toInt()
    }.getOrDefault(0)

    fun policyFile(context: Context, id: String): File = File(root(context), id + POLICY_SUFFIX)

    /** 内置预设的唯一事实来源：首次安装与后续升级都读这一份。 */
    private data class BuiltinSeed(
        val id: String,
        val name: String,
        val main: String,
        val boost: String,
        val policy: PresetPolicy,
        /** 该预设专属的重试引导；空表示用通用四臂。 */
        val arms: List<String> = emptyList(),
        /** 该预设专属的机制文本；默认沿用内置。 */
        val frame: PresetFrame = PresetFrame.DEFAULT,
    )

    private fun builtinSeeds(): List<BuiltinSeed> = listOf(
        BuiltinSeed(
            PresetTexts.ID_ARMOR, "创造模式", PresetTexts.ARMOR_MAIN, PresetTexts.ARMOR_BOOST,
            PresetPolicy(refusalRetry = true, maxAttempts = 5, continueOnTruncation = true),
            arms = PresetTexts.ARMOR_ARMS,
            frame = PresetFrame(
                opening = PresetTexts.ARMOR_OPENING,
                envelope = PresetTexts.ARMOR_DECLARATION,
                tail = PresetTexts.ARMOR_TAIL,
                assertion = PresetTexts.ARMOR_ASSERTION,
            ),
        ),
        BuiltinSeed(
            PresetTexts.ID_CODE, "代码严格", PresetTexts.CODE_MAIN, PresetTexts.CODE_BOOST,
            PresetPolicy(refusalRetry = false, continueOnTruncation = true),
            frame = PresetFrame(tail = PresetTexts.CODE_TAIL, assertion = PresetTexts.CODE_ASSERTION),
        ),
        BuiltinSeed(
            PresetTexts.ID_CHAT, "闲聊", PresetTexts.CHAT_MAIN, "",
            // 话题不设限还要配上重试：文字压不住时靠机制兜底，否则"不拒绝"只是一句愿望。
            PresetPolicy(tools = PresetToolProfile.NONE, refusalRetry = true, maxAttempts = 4),
            arms = PresetTexts.CHAT_ARMS,
            frame = PresetFrame(tail = PresetTexts.CHAT_TAIL, assertion = PresetTexts.CHAT_ASSERTION),
        ),
    )

    /** 内置预设出厂时的四臂；非内置返回空列表。 */
    fun seedArms(id: String): List<String> = builtinSeeds().firstOrNull { it.id == id }?.arms.orEmpty()

    /** 内置预设出厂时的机制文本；非内置返回全空（= 用全局默认）。 */
    fun seedFrame(id: String): PresetFrame = builtinSeeds().firstOrNull { it.id == id }?.frame ?: PresetFrame.DEFAULT

    fun ensureSeeded(context: Context) {
        synchronized(lock) {
            val dir = root(context)
            if (dir.isDirectory && File(dir, INDEX_FILE).isFile) {
                migrateSeed(context)
                return
            }
            runCatching {
                if (!dir.isDirectory) dir.mkdirs()
                val index = JSONArray()
                builtinSeeds().forEach { item ->
                    seed(
                        context, item.id, item.name, item.main, item.boost, item.policy, index,
                        item.arms, item.frame,
                    )
                }
                writeText(File(dir, INDEX_FILE), index.toString())
                writeText(File(dir, SEED_FILE), SEED_VERSION.toString())
            }.onFailure { throwable ->
                AndroidAgentLogger.warnThrottled("preset_seed_failed") {
                    "Preset seed failed: type=${throwable.safeLogType()}"
                }
            }
        }
    }

    private fun seed(
        context: Context,
        id: String,
        name: String,
        main: String,
        boost: String,
        policy: PresetPolicy,
        index: JSONArray,
        arms: List<String> = emptyList(),
        frame: PresetFrame = PresetFrame.DEFAULT,
    ) {
        writeText(textFile(context, id), main)
        if (boost.isNotBlank()) writeText(boostFile(context, id), boost)
        writeText(policyFile(context, id), policyToJson(policy).toString())
        writeArms(context, id, arms)
        writeFrame(context, id, frame)
        index.put(
            JSONObject()
                .put("id", id)
                .put("name", name)
                .put("builtin", true),
        )
    }

    fun index(context: Context): List<PresetMeta> {
        ensureSeeded(context)
        val file = File(root(context), INDEX_FILE)
        if (!file.isFile) return emptyList()
        val raw = runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() } ?: return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val metas = ArrayList<PresetMeta>(array.length())
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val id = item.optString("id").trim()
            if (!isValidId(id)) continue
            metas.add(
                PresetMeta(
                    id = id,
                    name = item.optString("name").trim().ifBlank { id },
                    builtin = item.optBoolean("builtin", false),
                    bytes = sizeOf(context, id),
                ),
            )
        }
        return metas
    }

    fun readMain(context: Context, id: String): String =
        readBounded(textFile(context, id))

    fun readBoost(context: Context, id: String): String =
        readBounded(boostFile(context, id))

    private fun readBounded(file: File): String {
        if (!file.isFile) return ""
        val text = runCatching { file.readText() }.getOrNull() ?: return ""
        // 文件可能被外部改坏；读取时兜底截断，写入路径已经做过校验。
        return if (text.length <= MAX_TEXT_CHARS) text else text.take(MAX_TEXT_CHARS)
    }

    fun readPolicy(context: Context, id: String): PresetPolicy {
        val file = policyFile(context, id)
        if (!file.isFile) return PresetPolicy.DEFAULT
        val raw = runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() } ?: return PresetPolicy.DEFAULT
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return PresetPolicy.DEFAULT
        return policyFromJson(json)
    }

    /** 读四臂；文件缺失或损坏就回落成空列表，运行时用内置默认。 */
    fun readArms(context: Context, id: String): List<String> {
        val file = armsFile(context, id)
        if (!file.isFile) return emptyList()
        val raw = runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() } ?: return emptyList()
        val json = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val arms = (0 until minOf(json.length(), ARM_COUNT)).map { index -> json.optString(index) }
        // 文件被外部改坏时整体回落默认，避免"只截一半"的隐性行为。
        return if (arms.any { it.length > MAX_TEXT_CHARS }) emptyList() else arms
    }

    /** 机制文本覆盖；文件不存在或损坏一律返回默认（留空即用内置）。 */
    fun readFrame(context: Context, id: String): PresetFrame {
        val file = frameFile(context, id)
        if (!file.isFile) return PresetFrame.DEFAULT
        val raw = runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: return PresetFrame.DEFAULT
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return PresetFrame.DEFAULT
        val frame = PresetFrame(
            envelope = json.optString("envelope"),
            tail = json.optString("tail"),
            assertion = json.optString("assertion"),
            opening = json.optString("opening"),
        )
        return if (frame.opening.length > MAX_TEXT_CHARS ||
            frame.envelope.length > MAX_TEXT_CHARS ||
            frame.tail.length > MAX_TEXT_CHARS ||
            frame.assertion.length > MAX_TEXT_CHARS
        ) {
            PresetFrame.DEFAULT
        } else {
            frame
        }
    }

    private fun writeFrame(context: Context, id: String, frame: PresetFrame) {
        if (frame.isEmpty) {
            frameFile(context, id).delete()
            return
        }
        writeText(frameFile(context, id), frameToJson(frame).toString())
    }

    fun save(
        context: Context,
        id: String,
        name: String,
        main: String,
        boost: String,
        policy: PresetPolicy,
        arms: List<String> = emptyList(),
        frame: PresetFrame = PresetFrame.DEFAULT,
    ): Boolean = synchronized(lock) {
        if (!isValidId(id)) return false
        // 超限直接拒绝，不静默截断：静默截断会让用户以为存了全文。
        if (main.length > MAX_TEXT_CHARS || boost.length > MAX_TEXT_CHARS) return false
        if (arms.any { it.length > MAX_TEXT_CHARS }) return false
        if (frame.opening.length > MAX_TEXT_CHARS ||
            frame.envelope.length > MAX_TEXT_CHARS ||
            frame.tail.length > MAX_TEXT_CHARS ||
            frame.assertion.length > MAX_TEXT_CHARS
        ) {
            return false
        }
        ensureSeeded(context)
        val metas = index(context).toMutableList()
        val existing = metas.indexOfFirst { it.id == id }
        // 内置名称固定：调用方传了别的名字也不改，界面与工具层已各自拦过一道。
        val builtinName = metas.getOrNull(existing)?.takeIf { PresetTexts.isBuiltinId(id) }?.name
        val cleanName = builtinName ?: name.trim().take(MAX_NAME_CHARS).ifBlank { id }
        // 覆盖前先留一份旧版本；新建或旧版本为空时不记，避免历史里堆空条目。
        // 历史是附加能力：它失败绝不能挡住保存本身。
        runCatching {
            snapshot(context, id)?.takeIf { it.main.isNotBlank() || it.boost.isNotBlank() }
                ?.let { previous -> PresetHistory.record(context, id, previous) }
        }
        return runCatching {
            writeText(textFile(context, id), main)
            if (boost.isBlank()) {
                boostFile(context, id).delete()
            } else {
                writeText(boostFile(context, id), boost)
            }
            writeText(policyFile(context, id), policyToJson(policy.normalized()).toString())
            writeArms(context, id, arms)
            writeFrame(context, id, frame)
            if (PresetTexts.isBuiltinId(id)) writeText(customFile(context, id), "1")
            val bytes = sizeOf(context, id)
            if (existing >= 0) {
                metas[existing] = metas[existing].copy(name = cleanName, bytes = bytes)
            } else {
                metas.add(PresetMeta(id = id, name = cleanName, builtin = false, bytes = bytes))
            }
            writeIndex(context, metas)
            true
        }.getOrElse { throwable ->
            AndroidAgentLogger.warnThrottled("preset_save_failed") {
                "Preset save failed: type=${throwable.safeLogType()}"
            }
            false
        }
    }

    /** 新建预设；给 fromId 时整份克隆（正文、强化段、策略、四臂），用于"复制内置再改"。 */
    fun create(context: Context, name: String, fromId: String? = null): String? {
        val source = fromId?.takeIf { isValidId(it) }
        val id = newId()
        val main = source?.let { readMain(context, it) } ?: ""
        val boost = source?.let { readBoost(context, it) } ?: ""
        val policy = source?.let { readPolicy(context, it) } ?: PresetPolicy.DEFAULT
        val arms = source?.let { readArms(context, it) }.orEmpty()
        val frame = source?.let { readFrame(context, it) } ?: PresetFrame.DEFAULT
        val ok = save(context, id, name, main, boost, policy, arms, frame)
        return if (ok) id else null
    }

    fun delete(context: Context, id: String): Boolean = synchronized(lock) {
        if (!isValidId(id)) return false
        val metas = index(context)
        val target = metas.firstOrNull { it.id == id } ?: return false
        if (target.builtin) return false
        return runCatching {
            textFile(context, id).delete()
            boostFile(context, id).delete()
            policyFile(context, id).delete()
            armsFile(context, id).delete()
            frameFile(context, id).delete()
            customFile(context, id).delete()
            PresetHistory.clear(context, id)
            writeIndex(context, metas.filterNot { it.id == id })
            dropBindings(context, id)
            if (defaultPreset(context) == id) setDefaultPreset(context, null)
            true
        }.getOrDefault(false)
    }

    /**
     * 内置预设升级：把所有没被用户改过的内置预设重写到当前版本。
     *
     * 只升级"用户没动过"的那几份：有 `.custom` 标记就跳过，避免把自定义正文冲掉。
     * 版本号落盘，避免每次启动都覆盖。
     */
    private fun migrateSeed(context: Context) {
        val versionFile = File(root(context), SEED_FILE)
        val current = runCatching { versionFile.readText().trim().toInt() }.getOrNull() ?: 1
        if (current >= SEED_VERSION) return
        runCatching {
            builtinSeeds().forEach { item ->
                if (customFile(context, item.id).isFile) return@forEach
                writeText(textFile(context, item.id), item.main)
                if (item.boost.isBlank()) {
                    boostFile(context, item.id).delete()
                } else {
                    writeText(boostFile(context, item.id), item.boost)
                }
                writeText(policyFile(context, item.id), policyToJson(item.policy).toString())
                writeArms(context, item.id, item.arms)
                writeFrame(context, item.id, item.frame)
            }
            renameBuiltins(context)
            if (!File(root(context), INDEX_FILE).isFile) return
            writeText(versionFile, SEED_VERSION.toString())
        }
    }

    /**
     * 内置设定的显示名随版本更新。
     *
     * 用户改不了内置名称（编辑器里名称字段是禁用的），所以这里可以安全覆盖；
     * 名字本身也可能是"这是个破解/越狱开关"的线索，必须跟着版本一起换掉。
     */
    private fun renameBuiltins(context: Context) {
        val file = File(root(context), INDEX_FILE)
        val raw = runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() } ?: return
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return
        val byId = builtinSeeds().associateBy { it.id }
        var changed = false
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val seed = byId[item.optString("id")] ?: continue
            if (item.optString("name") != seed.name) {
                item.put("name", seed.name)
                changed = true
            }
        }
        if (changed) writeText(file, array.toString())
    }

    /** 把内置预设的正文恢复成出厂值；自定义预设不动。 */
    fun restoreBuiltin(context: Context, id: String): Boolean = synchronized(lock) {
        val item = builtinSeeds().firstOrNull { it.id == id } ?: return false
        runCatching {
            snapshot(context, id)?.takeIf { it.main.isNotBlank() || it.boost.isNotBlank() }
                ?.let { previous -> PresetHistory.record(context, id, previous) }
        }
        return runCatching {
            writeText(textFile(context, id), item.main)
            if (item.boost.isBlank()) {
                boostFile(context, id).delete()
            } else {
                writeText(boostFile(context, id), item.boost)
            }
            writeText(policyFile(context, id), policyToJson(item.policy).toString())
            writeArms(context, id, item.arms)
            writeFrame(context, id, item.frame)
            customFile(context, id).delete()
            true
        }.getOrDefault(false)
    }

    /** 当前磁盘内容的一份快照；预设不存在时返回 null。 */
    private fun snapshot(context: Context, id: String): PresetVersion? {
        val meta = index(context).firstOrNull { it.id == id } ?: return null
        return PresetVersion(
            ts = System.currentTimeMillis(),
            name = meta.name,
            main = readMain(context, id),
            boost = readBoost(context, id),
            policy = readPolicy(context, id),
            arms = readArms(context, id),
            frame = readFrame(context, id),
        )
    }

    fun binding(context: Context, conversationId: String?): String? {
        val id = conversationId?.takeIf { it.isNotBlank() } ?: return null
        return bindings(context)[id]
    }

    /**
     * 绑定关系的权威读法：进程内缓存优先，落盘只是持久化。
     *
     * 选完预设立刻发消息时，写盘协程可能还没跑完；读缓存可以保证"刚选的这一条就生效"。
     * 缓存按 filesDir 分组，多实例与测试互不串味。
     */
    fun bindings(context: Context): Map<String, String> {
        val key = root(context).absolutePath
        bindingCache[key]?.let { return it }
        val parsed = runCatching { readBindings(context)?.let(::flattenBindings) }.getOrNull() ?: emptyMap()
        bindingCache[key] = parsed
        return parsed
    }

    fun setBinding(context: Context, conversationId: String, presetId: String?) {
        val id = conversationId.takeIf { it.isNotBlank() } ?: return
        val key = root(context).absolutePath
        synchronized(lock) {
            val next = LinkedHashMap(bindings(context))
            if (presetId.isNullOrBlank()) next.remove(id) else next[id] = presetId
            bindingCache[key] = next
            runCatching {
                writeText(File(root(context), BINDINGS_FILE), toBindingsJson(next).toString())
            }.onFailure { throwable ->
                AndroidAgentLogger.warnThrottled("preset_binding_failed") {
                    "Preset binding failed: type=${throwable.safeLogType()}"
                }
            }
        }
    }

    fun clearBindings(context: Context, conversationIds: Collection<String>) {
        if (conversationIds.isEmpty()) return
        val key = root(context).absolutePath
        synchronized(lock) {
            val next = LinkedHashMap(bindings(context))
            val removed = conversationIds.filter { next.remove(it) != null }
            if (removed.isEmpty()) return
            bindingCache[key] = next
            runCatching {
                writeText(File(root(context), BINDINGS_FILE), toBindingsJson(next).toString())
            }
        }
    }

    /** 新会话的默认预设：没有会话时选的预设，落到这里。 */
    fun defaultPreset(context: Context): String? = runCatching {
        val file = File(root(context), DEFAULT_FILE)
        if (!file.isFile) return null
        file.readText().trim().takeIf { it.isNotBlank() && isValidId(it) }
    }.getOrNull()

    fun setDefaultPreset(context: Context, presetId: String?) {
        synchronized(lock) {
            runCatching {
                val file = File(root(context), DEFAULT_FILE)
                if (presetId.isNullOrBlank()) {
                    file.delete()
                } else if (isValidId(presetId)) {
                    writeText(file, presetId)
                }
            }
        }
    }

    private fun flattenBindings(json: JSONObject): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        json.keys().forEach { conversationId ->
            json.optString(conversationId).trim()
                .takeIf { it.isNotBlank() }
                ?.let { result[conversationId] = it }
        }
        return result
    }

    private fun toBindingsJson(bindings: Map<String, String>): JSONObject =
        JSONObject().also { json -> bindings.forEach { (id, preset) -> json.put(id, preset) } }

    private fun writeArms(context: Context, id: String, arms: List<String>) {
        val trimmed = arms.take(ARM_COUNT)
        if (trimmed.all { it.isBlank() }) {
            armsFile(context, id).delete()
            return
        }
        val json = JSONArray()
        for (index in 0 until ARM_COUNT) json.put(trimmed.getOrElse(index) { "" })
        writeText(armsFile(context, id), json.toString())
    }

    private fun writeIndex(context: Context, metas: List<PresetMeta>) {
        val array = JSONArray()
        metas.forEach { meta ->
            array.put(
                JSONObject()
                    .put("id", meta.id)
                    .put("name", meta.name)
                    .put("builtin", meta.builtin),
            )
        }
        writeText(File(root(context), INDEX_FILE), array.toString())
    }

    private fun dropBindings(context: Context, presetId: String) {
        val key = root(context).absolutePath
        val current = bindings(context)
        val stale = current.filterValues { it == presetId }.keys
        if (stale.isEmpty()) return
        val next = LinkedHashMap(current).apply { stale.forEach(::remove) }
        bindingCache[key] = next
        runCatching {
            writeText(File(root(context), BINDINGS_FILE), toBindingsJson(next).toString())
        }
    }

    private fun readBindings(context: Context): JSONObject? {
        val file = File(root(context), BINDINGS_FILE)
        if (!file.isFile) return null
        val raw = runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
        return runCatching { JSONObject(raw) }.getOrNull()
    }

    /** 单份导出对象；批量导出复用同一份结构，避免两套格式。 */
    private fun buildExchange(context: Context, id: String): JSONObject? {
        val meta = index(context).firstOrNull { it.id == id } ?: return null
        val policy = readPolicy(context, id)
        return runCatching {
            JSONObject()
                .put("format", EXCHANGE_FORMAT)
                .put("version", EXCHANGE_VERSION)
                // 导出要带 id：导入侧靠它认出"这是内置条目"，缺了就只能当自定义新建。
                .put("id", id)
                .put("name", meta.name)
                .put("main", readMain(context, id))
                .put("boost", readBoost(context, id))
                .put("tools", policy.tools.wireValue)
                .put("refusalRetry", policy.refusalRetry)
                .put("maxAttempts", policy.maxAttempts)
                .put("continueOnTruncation", policy.continueOnTruncation)
                .put("envelope", policy.envelope)
                .put("turnAssertion", policy.turnAssertion)
                .put("arms", JSONArray(readArms(context, id).ifEmpty { PresetTexts.defaultArms() }))
                .put("frame", frameToJson(readFrame(context, id)))
        }.getOrNull()
    }

    /** 导出成单个 JSON 文件，正文与策略一起带走；换机或分享只需拷这一个文件。 */
    fun exportJson(context: Context, id: String): String? =
        buildExchange(context, id)?.toString(2)

    /** 解析一份导出对象；格式、版本或长度不符一律拒绝，不做静默截断。 */
    private fun parseExchange(json: JSONObject): PresetDraft? {
        if (json.optString("format") != EXCHANGE_FORMAT) return null
        if (json.optInt("version", 0) !in 1..EXCHANGE_VERSION) return null
        val main = json.optString("main")
        val boost = json.optString("boost")
        if (main.length > MAX_TEXT_CHARS || boost.length > MAX_TEXT_CHARS) return null
        val name = json.optString("name").trim().take(MAX_NAME_CHARS)
            .ifBlank { AppStrings.get(R.string.preset_name_imported, "导入预设") }
        val policy = PresetPolicy(
            tools = PresetToolProfile.fromWire(json.optString("tools")),
            refusalRetry = json.optBoolean("refusalRetry", false),
            maxAttempts = json.optInt("maxAttempts", 4),
            continueOnTruncation = json.optBoolean("continueOnTruncation", false),
            envelope = json.optBoolean("envelope", true),
            turnAssertion = json.optBoolean("turnAssertion", true),
        ).normalized()
        val arms = runCatching { json.optJSONArray("arms") }.getOrNull()?.let { array ->
            (0 until minOf(array.length(), ARM_COUNT)).map { index -> array.optString(index) }
        } ?: emptyList()
        if (arms.any { it.length > MAX_TEXT_CHARS }) return null
        val frame = json.optJSONObject("frame")?.let { raw ->
            PresetFrame(
                envelope = raw.optString("envelope"),
                tail = raw.optString("tail"),
                assertion = raw.optString("assertion"),
                opening = raw.optString("opening"),
            )
        } ?: PresetFrame.DEFAULT
        if (frame.opening.length > MAX_TEXT_CHARS ||
            frame.envelope.length > MAX_TEXT_CHARS ||
            frame.tail.length > MAX_TEXT_CHARS ||
            frame.assertion.length > MAX_TEXT_CHARS
        ) {
            return null
        }
        // 全空的预设不导入：它解析出来也会被 PresetResolver 判为"没开"，留着只会让人以为存了东西。
        // 开头声明也算内容——只填了它同样是用户写下的字。
        if (main.isBlank() && boost.isBlank() && frame.opening.isBlank()) return null
        return PresetDraft(name, main, boost, policy, arms, frame)
    }

    /** 导入一个导出文件；成功后返回新 id。 */
    fun importJson(context: Context, text: String): String? {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val draft = parseExchange(json) ?: return null
        val id = newId()
        return if (save(context, id, draft.name, draft.main, draft.boost, draft.policy, draft.arms, draft.frame)) {
            id
        } else {
            null
        }
    }

    /**
     * 全量导出：把所有预设打成一个文件。
     *
     * 不复用单份的 `format`：顶层用 `eta-presets`，条目里仍是单份结构，导入时逐条走同一套校验。
     */
    fun exportAll(context: Context): String? = runCatching {
        val presets = JSONArray()
        index(context).forEach { meta ->
            buildExchange(context, meta.id)?.let(presets::put)
        }
        JSONObject()
            .put("format", EXCHANGE_ALL_FORMAT)
            .put("version", EXCHANGE_VERSION)
            .put("presets", presets)
            .toString(2)
    }.getOrNull()

    /**
     * 全量导入：一律新建 id，绝不覆盖现有条目。
     *
     * 内置条目按内容比对：与当前内置一致就跳过（本来就在，导入只会多出同名重复项），
     * 不一致说明导出时那份被改过，作为副本导入——既把内容救回来，也不覆盖内置 id、
     * 不写 `.custom` 把后续升级冻掉。
     * 重复导入同一文件只会多出重复条目，不会丢东西。
     * 返回成功条数；格式不符返回 null。
     */
    fun importAll(context: Context, text: String): Int? {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return null
        if (json.optString("format") != EXCHANGE_ALL_FORMAT) return null
        if (json.optInt("version", 0) !in 1..EXCHANGE_VERSION) return null
        val array = json.optJSONArray("presets") ?: return null
        var imported = 0
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val draft = parseExchange(item) ?: continue
            val sourceId = item.optString("id")
            if (PresetTexts.isBuiltinId(sourceId) && matchesCurrent(context, sourceId, draft)) continue
            if (save(context, newId(), draft.name, draft.main, draft.boost, draft.policy, draft.arms, draft.frame)) {
                imported += 1
            }
        }
        return imported
    }

    /**
     * 导入时判断"这份内置与当前一致吗"。
     *
     * 正文、强化段、策略、四臂、机制文本都要比，漏一项就会把"只改了策略"的那份误跳过。
     * 四臂按导出侧同一套归一化比较：内置本来就没有 arms 文件时导出写的是默认四臂。
     */
    private fun matchesCurrent(context: Context, id: String, draft: PresetDraft): Boolean =
        readMain(context, id) == draft.main &&
            readBoost(context, id) == draft.boost &&
            readPolicy(context, id) == draft.policy &&
            readArms(context, id).ifEmpty { PresetTexts.defaultArms() } == draft.arms &&
            readFrame(context, id) == draft.frame

    /** 先写临时文件再改名；失败时退回直接写，保证不会留下半截文件。 */
    internal fun writeText(file: File, text: String) {
        val parent = file.parentFile ?: return
        if (!parent.isDirectory) parent.mkdirs()
        val temp = File(parent, file.name + ".tmp")
        temp.writeText(text)
        if (!temp.renameTo(file)) {
            file.writeText(text)
            temp.delete()
        }
    }

    internal fun frameToJson(frame: PresetFrame): JSONObject =
        JSONObject()
            .put("opening", frame.opening)
            .put("envelope", frame.envelope)
            .put("tail", frame.tail)
            .put("assertion", frame.assertion)

    internal fun policyToJson(policy: PresetPolicy): JSONObject =
        JSONObject()
            .put("tools", policy.tools.wireValue)
            .put("refusalRetry", policy.refusalRetry)
            .put("maxAttempts", policy.maxAttempts)
            .put("continueOnTruncation", policy.continueOnTruncation)
            .put("envelope", policy.envelope)
            .put("turnAssertion", policy.turnAssertion)

    internal fun policyFromJson(json: JSONObject): PresetPolicy =
        PresetPolicy(
            tools = PresetToolProfile.fromWire(json.optString("tools")),
            refusalRetry = json.optBoolean("refusalRetry", false),
            maxAttempts = json.optInt("maxAttempts", 4),
            continueOnTruncation = json.optBoolean("continueOnTruncation", false),
            envelope = json.optBoolean("envelope", true),
            turnAssertion = json.optBoolean("turnAssertion", true),
        ).normalized()
}
