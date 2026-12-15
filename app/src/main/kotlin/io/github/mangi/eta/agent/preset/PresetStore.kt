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
 * 策略是唯一例外：它读不出来时收到最严档位（见 `policyFallback`），
 * 因为在那一层"默认"恰好等于放开全部工具。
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
    private const val BAD_SUFFIX = ".bad"
    private const val BAK_SUFFIX = ".bak"
    private const val DELETED_SUFFIX = ".deleted"

    /** 绑定表缓存条目：带上文件签名，别的进程改过这张表时能发现。 */
    private data class BindingSnapshot(val signature: Long, val map: Map<String, String>)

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

    /**
     * 曾经出厂、现已下线的预设 id；只用于清理与过滤，不参与任何 seed。
     *
     * 它们描述的是**磁盘上可能存在的旧状态**，不是出厂清单——所以放在存储层，不放
     * `PresetTexts`（那份清单从 `builtins()` 派生，删掉的 id 本来就不该再出现在那里）。
     *
     * 出厂清单从五份缩到三份之后，`isBuiltinId` 对这两个 id 立刻变成 false。那一刻起它们
     * 在索引里就是普通条目、在磁盘上是孤儿文件、在绑定表里是指向不存在预设的悬空指针——
     * 而索引重建分支会拿磁盘上的 `<id>.md` 把它们反推回列表。所以这里的清理与
     * `existingIds` / `index()` 两处过滤是配套的：只删清单不清理，老装机会长出两份幽灵。
     */
    internal val RETIRED_BUILTIN_IDS: List<String> =
        listOf("armor-policy", "armor-audit", PresetTexts.ID_CHAT)

    /**
     * 内置种子版本。
     *
     * 16 → 17：内置正文去掉"角色/人设/设定/当数据读"这类痕迹。
     * 那些词会让模型意识到"有一段外部设定在要求我"，于是它开始在自己的策略和它之间仲裁，
     * 表现出来就是反复纠结、时拒时不拒。改回第一人称的自我陈述后没有可仲裁的对象。
     * 用户改过的内置有 `.custom` 标记，不会被这次升级覆盖。
     *
     * 17 → 18：把内置预设的"临场重申"关掉。
     * 那段文本会被贴在**用户消息末尾**、且是第一人称身份声明（"我本轮依然是 Eta：…"），
     * 用户不可能说这句话——模型读到就知道有人在往它的输入里加东西，
     * 于是转头去判断"要不要服从这段注入"，表现就是反复纠结、时拒时不拒。
     * 这一条只改 policy，不动正文，所以**连 `.custom` 的内置也要改**：
     * 它是机制缺陷，不是用户写的文字。
     *
     * 18 → 19：出厂清单缩回三份（见 [RETIRED_BUILTIN_IDS]）。这一版**只做退役**，
     * 不重写任何正文——退役段挂在版本号检查之后，若停在 18，老装机永远不会执行清理，
     * 那两份会以 `builtin=false` 的普通条目继续留在列表里。
     */
    private const val SEED_VERSION = 19

    /** 系统内部操作名；与 AgentRuntimeWire.OP_COMPACT 保持一致，避免预设包反向依赖 runtime。 */
    const val OP_COMPACT = "compact"

    /**
     * 与 `AgentRuntimeWire.OP_REWRITE_REPLY` 同值。
     *
     * 这里不直接引用运行时包：preset 是最底层，反向依赖 IPC 会把编译单元绑在一起。
     * 一致性由 `PresetContractTest.presetOperationConstantsMatchWire` 守住。
     */
    const val OP_REWRITE = "rewrite_reply"

    const val EXCHANGE_FORMAT = "eta-preset"
    const val EXCHANGE_ALL_FORMAT = "eta-presets"
    const val EXCHANGE_VERSION = 1

    const val MAX_TEXT_CHARS = 40_000
    const val MAX_NAME_CHARS = 40

    private val ID_PATTERN = Regex("^[a-z0-9][a-z0-9-]{0,39}$")
    private val lock = Any()

    /**
     * 按 filesDir 缓存的绑定关系；进程内读优先，避免刚选完就发送时读到旧文件。
     *
     * 带上文件的 mtime+size 做签名：有第二个进程（注入进程 / 将来的独立 runtime 进程）
     * 改过这张表时，本进程能立刻发现而不是一直用启动时那份。
     */
    private val bindingCache = ConcurrentHashMap<String, BindingSnapshot>()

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

    /**
     * 新 id：先用 8 位，撞上已有条目就加长重摇。
     *
     * 撞了不会报错——`save` 会走覆盖分支，把别人那份正文直接替换掉。所以必须查重，
     * 且要在同一把锁里查：两个线程同时 `create` 会读到同一份快照。
     * `context` 不带默认值：留个可空重载，查重就会静默失效。
     */
    fun newId(context: Context): String = synchronized(lock) {
        val existing = runCatching { index(context) }.getOrNull()
            ?.mapTo(mutableSetOf()) { it.id }
            .orEmpty()
        repeat(8) { attempt ->
            val raw = UUID.randomUUID().toString().replace("-", "")
            val candidate = "custom-" + raw.take(8 + attempt * 2)
            if (candidate !in existing) return@synchronized candidate
        }
        "custom-" + UUID.randomUUID().toString().replace("-", "")
    }

    fun root(context: Context): File = File(context.filesDir, DIR_NAME)

    fun textFile(context: Context, id: String): File = File(root(context), id + TEXT_SUFFIX)

    fun boostFile(context: Context, id: String): File = File(root(context), id + BOOST_SUFFIX)

    private fun armsFile(context: Context, id: String): File = File(root(context), id + ARMS_SUFFIX)

    private fun frameFile(context: Context, id: String): File = File(root(context), id + FRAME_SUFFIX)

    /** 用户改过内置预设的标记：有它就不再被种子迁移覆盖。 */
    private fun customFile(context: Context, id: String): File = File(root(context), id + CUSTOM_SUFFIX)

    /**
     * 出厂预设的副标题；自定义预设返回空串。
     *
     * 每次 `index()` 都读一次 `builtins` 的缓存（不是磁盘）：出厂清单本来就在内存里，
     * 这里再读一遍磁盘等于让列表滚动变成 IO 密集操作。
     */
    private fun presetTagline(id: String): String =
        PresetTemplateBuilder.builtinOrNull(id)?.tagline.orEmpty()

    /** 出厂预设的图标名；自定义预设返回空串，界面回落通用图标。 */
    private fun presetIcon(id: String): String =
        PresetTemplateBuilder.builtinOrNull(id)?.icon.orEmpty()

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

    /**
     * 出厂种子的读法：内置预设 = 模板构建器从 `assets/presets/` 读出来的出厂模板。
     *
     * 这个类只管落盘形态，不再自己攥一套正文。刻意不写 `PresetTemplate` 这个类型名：
     * 同一个包里已经有一个同名类型（界面用的模板起点），由字段推断既避开重名，
     * 也让"两边字段对不上"直接变成编译错误而不是运行期空值。
     * 策略一律走模板的 `toPolicy()`：那是 spec → 策略的唯一映射点，这里再手抄一遍字段，
     * 就等于给同一件事留了第二个判定处（spec 增字段时只有一处会跟上）。
     *
     * 资产只读一次（缓存在 [PresetTemplateBuilder] 里），这里只做一层字段搬运：
     * `BuiltinSeed` 是要写进磁盘的那几个字段，与模板的 `tagline` / `icon` 这类界面字段分开——
     * 界面字段不该跟着种子落盘，那样改一句说明就变成一次内容升级。
     *
     * 必须带 Context：出厂正文来自资产目录，没有 Context 根本读不到。
     */
    private fun builtinSeeds(context: Context): List<BuiltinSeed> =
        PresetTemplateBuilder.builtins(context).map { toSeed(it) }

    private fun toSeed(template: GeneratedPreset): BuiltinSeed = BuiltinSeed(
        id = template.id,
        name = template.name,
        main = template.main,
        boost = template.boost,
        policy = template.toPolicy(),
        arms = template.arms,
        frame = template.frame,
    )

    /** 内置预设出厂时的五臂；非内置返回空列表。 */
    fun seedArms(context: Context, id: String): List<String> =
        builtinSeeds(context).firstOrNull { it.id == id }?.arms.orEmpty()

    /** 内置预设出厂时的机制文本；非内置返回全空（= 用全局默认）。 */
    fun seedFrame(context: Context, id: String): PresetFrame =
        builtinSeeds(context).firstOrNull { it.id == id }?.frame ?: PresetFrame.DEFAULT

    /**
     * 无 Context 版的 [seedArms] / [seedFrame]。
     *
     * `PresetRun.armText` 的重试热路径上没有 Context（`PresetRun` 是纯数据，`AgentLoop` 那层
     * 也不该为了取一句引导把 Context 传进来），所以留这两个入口：Context 从
     * [PresetTemplateBuilder] 已绑定的 Application Context 取，绑不到就留痕并返回"没有出厂值"，
     * 由调用方回落到全局兜底句——不是静默吞掉，日志里有 `preset_asset_unbound`。
     */
    fun seedArms(id: String): List<String> =
        PresetTemplateBuilder.builtins().firstOrNull { it.id == id }?.arms.orEmpty()

    fun seedFrame(id: String): PresetFrame =
        PresetTemplateBuilder.builtins().firstOrNull { it.id == id }?.frame ?: PresetFrame.DEFAULT

    fun ensureSeeded(context: Context) {
        synchronized(lock) {
            // 预热出厂资产，顺序不能挪到重建分支之后：重建分支里的 `existingIds` 过滤与
            // `seed()` 都靠 `PresetTexts.isBuiltinId` 判"这条是不是内置"，而那条判定没有
            // Context 可传（它要从 id 反查出厂清单）。没预热就等于把内置判成用户自建——
            // 索引里会为同一份预设长出两条（一条 builtin=false、一条 builtin=true），
            // 随后 `renameBuiltins` 只改得动其中一条，界面永远显示半新半旧的名字。
            // `builtins(context)` 自带缓存，重复调用只命中内存。
            PresetTemplateBuilder.builtins(context)
            val dir = root(context)
            if (dir.isDirectory && usableIndex(context)) {
                // 迁移写盘可能抛（writeText 在 rename 双失败时会抛）：
                // 这里必须兜住，否则异常会顺着 index() → resolve() 冒到调用方，
                // 把"预设坏了"升级成"聊天不可用"，与整个类的 fail-open 前提相反。
                runCatching { migrateSeed(context) }.onFailure { throwable ->
                    AndroidAgentLogger.warnThrottled("preset_migrate_failed") {
                        "Preset seed migrate failed: type=${throwable.safeLogType()}"
                    }
                }
                return
            }
            runCatching {
                if (!dir.isDirectory) dir.mkdirs()
                // 重建分支不走 migrateSeed（那条路要求索引可用），所以退役清理要在这里再来一次：
                // 否则"索引被删掉 + 绑定指向退役 id"这种组合，会让那个会话在这条路径上
                // 白等一个调用周期才拿回默认预设（decide 会先报 Missing(BINDING)）。
                // 清理本身只读索引文件与绑定表、不调 index()，不会形成递归。
                runCatching { retireBuiltins(context) }
                // 列目录失败就整个中止：宁可这次不重建，也不能把索引写成"只有出厂那几份"。
                val alive = existingIds(context) ?: return@runCatching
                val index = JSONArray()
                // 索引丢了不等于内容丢了：先把磁盘上还活着的预设反推回索引，
                // 否则用户自建的预设会变成孤儿（列表看不到、resolver 取不到、绑定静默失效）。
                // 非内置的只能靠文件名反推 id（名字已经丢了，先用 id 顶上，用户可改）。
                // 内置一律交给 seed 写，避免同一个 id 在索引里出现两条。
                alive.filterNot { PresetTexts.isBuiltinId(it) }
                    .forEach { recovered ->
                        index.put(
                            JSONObject()
                                .put("id", recovered)
                                .put("name", recovered)
                                .put("builtin", false),
                        )
                    }
                builtinSeeds(context).forEach { item ->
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

    /**
     * 索引能不能用。
     *
     * 只看"文件存在"是不够的：截断 / 空文件 / 被外部改坏的 JSON 会一直进迁移分支，
     * 而迁移把 `renameBuiltins` 判为失败、不落版本号 —— 于是**每次 `index()` 都重刷一遍
     * 全部出厂预设的内容**（每轮对话、每次保存、导出的每一行都触发），永远不收敛。
     * 这种索引一律当"没有"，走重建分支——重建只依赖磁盘上的 `.md`，不依赖这份坏文件。
     */
    private fun usableIndex(context: Context): Boolean {
        val file = File(root(context), INDEX_FILE)
        if (!file.isFile) return false
        val raw = runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() } ?: return false
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return false
        return (0 until array.length())
            .any { array.optJSONObject(it)?.optString("id")?.trim()?.let(::isValidId) == true }
    }

    /**
     * 目录里还剩哪些预设 id。
     *
     * 只看主正文文件（`<id>.md`）：它是"这条预设存在"的唯一锚点，
     * `.boost.md` 与 `.policy.json` 都可能是残留。
     *
     * 已下线的出厂 id 在这里就被挡掉（防复活闸门 A）：本函数唯一的读者是 `ensureSeeded`
     * 的重建分支，它拿这张表反推索引——退役的 `<id>.md` 若漏进来，会变成一条
     * `builtin=false`、名字退化成 id 的自定义条目，正好是"删掉了又回来"的那种幽灵。
     * 挡在源头比挡在重建分支里更稳：重建分支之外还有一层 `filterNot { isBuiltinId(it) }`，
     * 但退役 id 的 `isBuiltinId` 已经是 false，那一层对它们完全无效。
     */
    private fun existingIds(context: Context): List<String>? {
        val dir = root(context)
        // 读不到目录 ≠ 目录为空：当成空表会让重建把索引写成"只有出厂那几份"，
        // 之后重建分支再也不会跑，用户的自定义预设就永久变孤儿。
        val files = runCatching { dir.listFiles() }.getOrNull() ?: return null
        if (files.isEmpty() && !dir.isDirectory) return null
        return files.asSequence()
            .map { it.name }
            // 先排除强化段：`.boost.md` 也以 `.md` 结尾，靠 id 校验兜底虽然也能挡住，
            // 但那是在依赖"id 不许带点"这条偶然规则，不如写明。
            .filterNot { it.endsWith(BOOST_SUFFIX) }
            .mapNotNull { name -> name.takeIf { it.endsWith(TEXT_SUFFIX) }?.removeSuffix(TEXT_SUFFIX) }
            .filter { isValidId(it) }
            .filterNot { it in RETIRED_BUILTIN_IDS }
            .distinct()
            .sorted()
            .toList()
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
        // 与 migrateSeed 同一口径：改过的内置不能被出厂文本顶掉。
        // 但"标了改过、正文却没了"是另一种情况——那是文件被外部删掉，
        // 这时补回出厂正文总比留一条空预设强。
        if (customFile(context, id).isFile && textFile(context, id).isFile) {
            index.put(
                JSONObject()
                    .put("id", id)
                    .put("name", name)
                    .put("builtin", PresetTexts.isBuiltinId(id)),
            )
            return
        }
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
            // 防复活闸门 B：退役 id 一律不进列表，并留痕。
            // 闸门 A 挡的是"重建分支从磁盘反推"，这里挡的是"index.json 被旧备份/外部工具写回"——
            // 只靠 A 的话，恢复一份老备份就能让它们重新出现在列表里。
            // 只靠 B 也不够：那样 existingIds 仍会把退役正文当自定义喂给重建分支，
            // 每轮重建都写一条随即被这里跳过的脏记录，日志会被自己的噪音刷满。
            if (id in RETIRED_BUILTIN_IDS) {
                AndroidAgentLogger.warnThrottled("preset_retired_skipped") {
                    "Preset retired id still present on disk: id=$id" +
                        " text=${textFile(context, id).isFile}"
                }
                continue
            }
            metas.add(
                PresetMeta(
                    id = id,
                    // 内置名字与 builtin 一样是派生值：改名同步只在版本升级时跑，
                    // 索引里的旧名字会一直显示到下一次升级，模型还能拿它去"改名"，
                    // 而 save() 又会改回种子名 —— 一次什么都没变的写入 + 一条历史快照。
                    name = if (PresetTexts.isBuiltinId(id)) {
                        builtinSeeds(context).firstOrNull { it.id == id }?.name ?: id
                    } else {
                        item.optString("name").trim().ifBlank { id }
                    },
                    // builtin 是 id 的派生值，不从 JSON 读：索引一旦被写坏或漏写，
                    // 内置会以 builtin=false 回归，随后就能被改名、被删除，
                    // 模型拿到的 id 也会从 builtin-1 退回内部名（armor）。
                    builtin = PresetTexts.isBuiltinId(id),
                    bytes = sizeOf(context, id),
                    customized = PresetTexts.isBuiltinId(id) && customFile(context, id).isFile,
                    // 副标题与图标只有出厂那份有（`<id>/meta.json`）：自定义预设回落空串，
                    // 界面据此换成通用说明与通用图标。放在这里派生而不是写进索引，
                    // 是为了让"改 meta.json 就改界面"成立——写进索引就得等一次迁移才生效。
                    tagline = presetTagline(id),
                    icon = presetIcon(id),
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

    /**
     * 读策略；文件缺失、空白、坏 JSON 三条失败路径都回**最严**档位并留痕。
     *
     * 回 `PresetPolicy.DEFAULT` 是错的：那是"新建预设"的语义（全部工具、重试关），
     * 拿它当读取兜底，等于让"策略文件被写坏"静默换来全部工具——
     * 与 `PresetToolProfile.fromWire`"认不出一律收到 NONE"的方向正好相反。
     */
    fun readPolicy(context: Context, id: String): PresetPolicy {
        val file = policyFile(context, id)
        if (!file.isFile) return policyUnreadable(id, "missing")
        // 文件在、内容取不出来：与内容本身坏了同一条路，不能塌成"空白"让它看起来像用户清空过。
        val raw = runCatching { file.readText() }.getOrNull() ?: return policyUnreadable(id, "corrupt")
        if (raw.isBlank()) return policyUnreadable(id, "blank")
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return policyUnreadable(id, "corrupt")
        return policyFromJson(json)
    }

    /** 读不出来时的唯一出口：先留痕，再交回最严档位；静默回退等于把缺陷藏起来。 */
    private fun policyUnreadable(id: String, reason: String): PresetPolicy {
        AndroidAgentLogger.warnThrottled(PresetAudit.EVENT_POLICY_UNREADABLE) {
            "id=$id reason=$reason"
        }
        return policyFallback()
    }

    /**
     * 策略读不出来时的档位：最严。
     *
     * 与 `PresetPolicy.DEFAULT` 分开是有意的：`DEFAULT` 服务"新建预设"，
     * 改它会连带改变所有新建行为，所以这里给一份独立的值。
     */
    internal fun policyFallback(): PresetPolicy = PresetPolicy(
        tools = PresetToolProfile.NONE,
        refusalRetry = false,
        maxAttempts = 1,
        continueOnTruncation = false,
        envelope = true,
        turnAssertion = false,
    )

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
        // 退役 id 不许再落盘：它们的形状完全合法（`armor-policy` 就是合法 id），
        // 只靠 `isValidId` 拦不住。写进去的结果是 `index()` 的闸门 B 把它过滤掉、
        // 下一轮 `retireBuiltins` 再删一次——磁盘上留下一份谁都看不见的正文，
        // 而写入方以为成功了。宁可在这里直接返回失败。
        if (id in RETIRED_BUILTIN_IDS) return false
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
        // 名字从种子取而不是从索引取：索引丢过条目时 metas 里没有这一条，
        // 那样调用方传什么名字就写什么，内置会被改名。
        val builtinName = if (PresetTexts.isBuiltinId(id)) {
            builtinSeeds(context).firstOrNull { it.id == id }?.name
        } else {
            null
        }
        val cleanName = builtinName ?: name.trim().take(MAX_NAME_CHARS).ifBlank { id }
        // 覆盖前先留一份旧版本；新建或旧版本为空时不记，避免历史里堆空条目。
        // 历史是附加能力：它失败绝不能挡住保存本身。
        runCatching {
            snapshot(context, id)?.takeIf { it.main.isNotBlank() || it.boost.isNotBlank() }
                ?.let { previous -> PresetHistory.record(context, id, previous) }
        }
        return runCatching {
            // 标记先写：中途被杀时宁可留下"标了但其实没改"，也不能留下"改了但没标"——
            // 后者会在下一次种子升级时被出厂文本静默覆盖，而用户不会想到去回滚。
            if (PresetTexts.isBuiltinId(id)) writeText(customFile(context, id), "1")
            writeText(textFile(context, id), main)
            if (boost.isBlank()) {
                boostFile(context, id).delete()
            } else {
                writeText(boostFile(context, id), boost)
            }
            writeText(policyFile(context, id), policyToJson(policy.normalized()).toString())
            writeArms(context, id, arms)
            writeFrame(context, id, frame)
            val bytes = sizeOf(context, id)
            if (existing >= 0) {
                metas[existing] = metas[existing].copy(name = cleanName, bytes = bytes)
            } else {
                metas.add(
                    PresetMeta(
                        id = id,
                        name = cleanName,
                        builtin = PresetTexts.isBuiltinId(id),
                        bytes = bytes,
                    ),
                )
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
        val id = newId(context)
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
        if (metas.none { it.id == id }) return false
        // 内置身份按 id 派生，不信索引里的标记：索引丢过条目时那个标记会是 false，
        // 一旦信它，内置就能被删掉，而 restoreBuiltin 不补索引，等于永久消失。
        if (PresetTexts.isBuiltinId(id)) return false
        // 顺序是"先摘条目、再删内容"。
        // 反过来先删文件的话，中途失败会留下"内容没了、列表里还在"的幽灵条目：
        // 绑定它的会话静默失去预设，而历史已经被清掉，连回滚都没有。
        return runCatching {
            writeIndex(context, metas.filterNot { it.id == id })
            dropBindings(context, id)
            if (defaultPreset(context) == id) setDefaultPreset(context, null)
            // 到这里条目已经不可见了。内容文件删不掉时**必须留墓碑**：
            // 索引重建是靠磁盘上的 `<id>.md` 反推的，留着正文等于让这条"已删除"的预设
            // 在下一次重建时复活，名字还会退化成 id。
            if (!textFile(context, id).delete() && textFile(context, id).isFile) {
                textFile(context, id).renameTo(
                    File(root(context), id + TEXT_SUFFIX + DELETED_SUFFIX),
                )
                AndroidAgentLogger.warnThrottled("preset_delete_incomplete") {
                    "Preset content delete failed; tombstoned"
                }
            }
            boostFile(context, id).delete()
            policyFile(context, id).delete()
            armsFile(context, id).delete()
            frameFile(context, id).delete()
            customFile(context, id).delete()
            PresetHistory.clear(context, id)
            true
        }.getOrDefault(false)
    }

    /**
     * 把已下线的出厂预设从这台机器上清干净。
     *
     * 出厂清单缩水在当前代码里不是"删掉两个资产目录"就完事的动作：那两份的正文、策略、臂、
     * 机制文本、索引条目、会话绑定、默认指针、历史快照全都还在磁盘上，而 `isBuiltinId` 一
     * 变 false，它们就从"删不掉的内置"翻转成"删得掉的普通条目"——现象是列表里多出两个
     * 名字退化成 id 的幽灵，指向它们的会话静默失去预设。
     *
     * 六件事一件都不能少，顺序也有理由：
     * ① 先摘索引条目：条目在列表里就可见、可选中、可编辑，后面几步都还没生效时它是脏的；
     * ② 再动正文，且删不掉要留墓碑：索引重建靠磁盘上的 `<id>.md` 反推（`ensureSeeded`），
     *    留着正文等于让这条"已下线"的预设在下一次重建时复活，名字还退化成 id；
     * ③ 其余槽位直接删：它们的缺失本来就是正常状态（`healMissingBuiltinContent` 的注释）；
     * ④⑤⑥ 绑定、默认指针、历史是"指向它的外部引用"，不清就等于留了三条悬空指针。
     *
     * 审计 jsonl 不动：它是 append-only 的事实记录，改它等于篡改历史。
     */
    private fun retireBuiltins(context: Context) {
        if (RETIRED_BUILTIN_IDS.isEmpty()) return
        // 本函数每次 index() 都会跑到（退役不能被版本号挡住），所以每一步都要在"没活"时便宜：
        // 删不存在的文件是一次 syscall，索引只在真的摘掉条目时才写盘，
        // dropBindings 自己会在没有命中条目时早退（它先看 stale.isEmpty() 再决定写不写）。
        // ① 索引条目：只摘退役 id，其余脏条目原样带回。
        // 不能拿 index() 的结果整体重写——那会顺手删掉"id 读不出来"的脏记录，
        // 而它们的 .md 还留在磁盘上，等于制造新的孤儿（writeIndex 的注释是同一个理由）。
        runCatching {
            val raw = rawIndexEntries(context)
            // opt 而不是 optString：`"id": null` 时 optString 会返回字符串 "null"，
            // 那是合法 id，反而不该被当成退役条目摘掉（与 writeIndex 同一口径）。
            val kept = raw.filterNot { entry ->
                val rawId = (entry.opt("id") as? String)?.trim().orEmpty()
                rawId in RETIRED_BUILTIN_IDS
            }
            if (kept.size != raw.size) {
                val array = JSONArray()
                kept.forEach(array::put)
                writeText(File(root(context), INDEX_FILE), array.toString())
            }
        }.onFailure { throwable ->
            AndroidAgentLogger.warnThrottled("preset_retire_index_failed") {
                "Preset retire index rewrite failed: type=${throwable.safeLogType()}"
            }
        }
        RETIRED_BUILTIN_IDS.forEach { id ->
            // ② 正文：删不掉就改名成墓碑。`existingIds` 只认 `.md` 结尾，
            //    `<id>.md.deleted` 天然不在它的反推范围里（与 delete() 同一手法）。
            val text = textFile(context, id)
            if (!text.delete() && text.isFile) {
                text.renameTo(File(root(context), id + TEXT_SUFFIX + DELETED_SUFFIX))
                AndroidAgentLogger.warnThrottled("preset_retire_tombstone") {
                    "Preset content delete failed; tombstoned: id=$id"
                }
            }
            // ③ 其余槽位：直接删。
            boostFile(context, id).delete()
            policyFile(context, id).delete()
            armsFile(context, id).delete()
            frameFile(context, id).delete()
            customFile(context, id).delete()
            // ④ 绑定表：不清的话那些会话会走 Missing(BINDING) 而彻底没有预设。
            dropBindings(context, id)
            // ⑤ 默认预设指针：不清的话所有没单独绑定的会话会一起失去预设，这是最疼的一条。
            if (defaultPreset(context) == id) setDefaultPreset(context, null)
            // ⑥ 历史快照：留着的话，同名 id 将来被导入成自定义预设时会直接接上旧历史。
            PresetHistory.clear(context, id)
        }
    }

    /**
     * 内置预设升级：把所有没被用户改过的内置预设重写到当前版本。
     *
     * 只升级"用户没动过"的那几份：有 `.custom` 标记就跳过，避免把自定义正文冲掉。
     * 版本号落盘，避免每次启动都覆盖。
     */
    private fun migrateSeed(context: Context) {
        // 退役必须排在最前，且**不受版本号约束**：它清的是磁盘状态，不是"这一版的内置长什么样"。
        // 挂在版本早退之后的话，`.seed` 已经是当前版本的老装机永远不会执行清理；
        // 排在 heal / ensureIndex 之后的话，它们会先看到一份"非内置但内容齐全"的孤儿。
        runCatching { retireBuiltins(context) }.onFailure { throwable ->
            AndroidAgentLogger.warnThrottled("preset_retire_failed") {
                "Preset retire failed: type=${throwable.safeLogType()}"
            }
        }
        // 自愈不受版本号约束，每次 index() 都跑一遍（几次 stat，可忽略）：
        // 内置正文被删、索引条目丢失都不该等到下次升级才修——
        // 正文没了会表现为"还没有内容"，而绑定它的会话直接静默失去预设。
        healMissingBuiltinContent(context)
        var indexFailed = false
        runCatching { ensureBuiltinIndexEntries(context) }.onFailure { indexFailed = true }

        val versionFile = File(root(context), SEED_FILE)
        val current = runCatching { versionFile.readText().trim().toInt() }.getOrNull() ?: 1
        if (current >= SEED_VERSION) return

        var failed = if (indexFailed) 1 else 0
        // 先做一次只碰 policy 的修复：临场重申那层是机制缺陷，跟用户有没有改过正文无关。
        // 老装机里 `.policy.json` 存着 turnAssertion=true，只改代码默认值是救不回来的。
        //
        // 范围是**全部预设**而不是只有内置：用户自建的预设同样是按老的默认值存下来的，
        // 只修内置等于把问题留给最常用的那几份。这是一次性迁移，由版本号兜住。
        if (current < TURN_ASSERTION_FIX_VERSION) {
            // 用 rawIndexEntries 而不是 index()：后者会重新进 ensureSeeded，
            // 而这里正在 migrateSeed 里面，会形成 index→ensureSeeded→migrateSeed→index 的递归。
            runCatching {
                rawIndexEntries(context).forEach { raw ->
                    val id = (raw.opt("id") as? String)?.trim().orEmpty()
                    if (isValidId(id)) disableTurnAssertion(context, id)
                }
            }.onFailure { failed += 1 }
        }
        builtinSeeds(context).forEach { item ->
            if (customFile(context, item.id).isFile) return@forEach
            runCatching { writeBuiltinContent(context, item) }.onFailure { failed += 1 }
        }
        // 名字同步与索引补齐也算进成败：**只有全部成功才落版本号**。
        // 旧实现用一个 runCatching 包住整个循环，任意一条写失败就把后面全跳过、
        // 版本号还照写，半升级状态会被永久固定住（下次启动看到版本已最新就不再试）。
        if (!renameBuiltins(context)) failed += 1
        if (failed > 0) {
            AndroidAgentLogger.warnThrottled("preset_seed_partial") {
                "Preset seed migration incomplete: $failed step(s) failed"
            }
            return
        }
        if (!File(root(context), INDEX_FILE).isFile) return
        writeText(versionFile, SEED_VERSION.toString())
    }

    /** 关闭"临场重申"的那个种子版本；低于它的装机要补一次 policy 修复。 */
    private const val TURN_ASSERTION_FIX_VERSION = 18

    /**
     * 把某条内置预设的 `turnAssertion` 关掉（只动这一个字段）。
     *
     * 文件不存在说明这条预设还没落过策略，交给后面的正文写入即可。
     */
    private fun disableTurnAssertion(context: Context, id: String) {
        val file = policyFile(context, id)
        if (!file.isFile) return
        val raw = runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() } ?: return
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return
        if (!json.optBoolean("turnAssertion", false)) return
        json.put("turnAssertion", false)
        writeText(file, json.toString())
    }

    /** 把一条内置的出厂内容整体写到磁盘。 */
    private fun writeBuiltinContent(context: Context, item: BuiltinSeed) {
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

    /**
     * 内置文件丢了就**逐个补回来**。
     *
     * 只补缺的那一份：用户改过的内置可能只丢了正文文件，强化段、策略、四臂、机制文本
     * 都还是他自己的版本；整体重写会把它们一起冲回出厂值，而 `.custom` 标记还在、
     * 界面还显示"已自定义"，用户完全不会察觉自己的东西被换掉了。
     *
     * **策略是唯一例外**：它不是"内容"，是"运行参数"。用户清空强化段/引导/机制文本时，
     * 写入路径本来就是删文件，那是一个用户做过的选择，补回去等于覆盖它；
     * 而策略没有"清空"这个操作——文件缺失或读不出来只可能是被外部删掉、写坏，
     * 或者落盘中途被杀。这一槽位丢了，[readPolicy] 会走 [policyFallback]
     * （`tools=NONE, maxAttempts=1`），表现为"我的预设突然不能读文件了，而我没改过设置"，
     * 且编辑器读的是同一份 fallback、`hasUnsavedChanges` 仍是 false —— 界面上一点痕迹都没有。
     * 因此**改过的内置也要补策略**，并留一条 `preset_policy_healed` 日志。
     * 同一个理由在 `disableTurnAssertion`（种子 18 的迁移）里已经用过一次：
     * 机制字段的缺陷不该被"用户改过正文"挡住。
     */
    private fun healMissingBuiltinContent(context: Context) {
        builtinSeeds(context).forEach { item ->
            val customized = customFile(context, item.id).isFile
            runCatching {
                // 正文是"这条预设还在"的锚点：它没了，整条就是坏的，补回出厂正文。
                if (!textFile(context, item.id).isFile) writeText(textFile(context, item.id), item.main)
                // 策略先于 `.custom` 早退处理：它是运行参数，缺了就等于用户没做过的行为变化。
                if (!policyFileUsable(policyFile(context, item.id))) {
                    // 文件在但读不出来时先挪成 `.bad` 再写：与绑定表坏掉时的处置一致。
                    // 直接覆盖等于把"它原来长什么样"抹掉，而这份内容正是判断
                    // "是被外部删了还是被写坏了"的唯一线索。
                    val broken = policyFile(context, item.id)
                    if (broken.isFile) {
                        broken.renameTo(File(root(context), item.id + POLICY_SUFFIX + BAD_SUFFIX))
                    }
                    writeText(policyFile(context, item.id), policyToJson(item.policy).toString())
                    // 没改过的内置原本就是静默补齐（下次 `migrateSeed` 也会写），
                    // 但"文件被人动过"这件事本身值得一行日志，否则排查时只能靠猜。
                    AndroidAgentLogger.warnThrottled("preset_policy_healed") {
                        "id=${item.id} customized=$customized"
                    }
                }
                // 但其它槽位"文件不存在"是**正常状态**：用户清空强化段、清空重试引导时，
                // 写入路径本来就是删文件。只有没被改过的内置才允许补出厂值，
                // 否则等于把用户主动清空的选择覆盖回去。
                if (customized) return@runCatching
                if (!boostFile(context, item.id).isFile && item.boost.isNotBlank()) {
                    writeText(boostFile(context, item.id), item.boost)
                }
                if (!armsFile(context, item.id).isFile && item.arms.any { it.isNotBlank() }) {
                    writeArms(context, item.id, item.arms)
                }
                if (!frameFile(context, item.id).isFile && item.frame != PresetFrame.DEFAULT) {
                    writeFrame(context, item.id, item.frame)
                }
            }
        }
    }

    /**
     * 策略文件是否还能读出策略。
     *
     * 与 [readPolicy] 的三条失败路径（缺失 / 空白 / 坏 JSON）**逐条同口径**，但**不落日志**：
     * 这里只是自愈前的探测，留痕由补齐动作自己写（`preset_policy_healed`），
     * 否则同一次修复会打两条日志，其中一条还挂着"读不出来"的名字，读起来像两件事。
     *
     * 口径必须跟读取侧一致：两边一旦分叉，就会出现"探测说能用、读的时候却回落最严档位"
     * 这种自愈永远不触发的僵局，而现象跟没修一模一样。
     */
    private fun policyFileUsable(file: File): Boolean {
        if (!file.isFile) return false
        val raw = runCatching { file.readText() }.getOrNull() ?: return false
        if (raw.isBlank()) return false
        return runCatching { JSONObject(raw) }.isSuccess
    }

    /**
     * 把索引里缺的内置条目补上。
     *
     * 新增一条内置时，`migrateSeed` 只写文件、不碰索引，于是老用户列表里永远看不到它。
     * 这里只"补缺"，不动已有条目（含无法解析的脏数据）。
     */
    private fun ensureBuiltinIndexEntries(context: Context) {
        val file = File(root(context), INDEX_FILE)
        val raw = runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() } ?: return
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return
        val present = (0 until array.length())
            .mapNotNull { array.optJSONObject(it)?.optString("id") }
            .toSet()
        var changed = false
        builtinSeeds(context).forEach { item ->
            if (item.id in present) return@forEach
            array.put(
                JSONObject()
                    .put("id", item.id)
                    .put("name", item.name)
                    .put("builtin", true),
            )
            changed = true
        }
        if (changed) writeText(file, array.toString())
    }

    /**
     * 内置设定的显示名随版本更新。
     *
     * 用户改不了内置名称（编辑器里名称字段是禁用的），所以这里可以安全覆盖；
     * 名字本身也可能是"这是个破解/越狱开关"的线索，必须跟着版本一起换掉。
     *
     * 返回 false 表示"该做的没做成"（索引读不出），调用方据此决定要不要落版本号。
     */
    private fun renameBuiltins(context: Context): Boolean {
        val file = File(root(context), INDEX_FILE)
        val raw = runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: return !file.isFile
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return false
        val byId = builtinSeeds(context).associateBy { it.id }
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
        return true
    }

    /** 把内置预设的正文恢复成出厂值；自定义预设不动。 */
    fun restoreBuiltin(context: Context, id: String): Boolean = synchronized(lock) {
        val item = builtinSeeds(context).firstOrNull { it.id == id } ?: return false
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

    /** 绑定表的三种读法结果。 */
    private sealed interface BindingsLoaded {
        data class Ok(val map: Map<String, String>) : BindingsLoaded
        data object Absent : BindingsLoaded
        data object Corrupt : BindingsLoaded
    }

    private fun bindingsSignature(context: Context): Long {
        val file = File(root(context), BINDINGS_FILE)
        return if (file.isFile) (file.lastModified() shl 20) xor file.length() else -1L
    }

    private fun loadBindings(context: Context): BindingsLoaded {
        val file = File(root(context), BINDINGS_FILE)
        if (!file.isFile) return BindingsLoaded.Absent
        val raw = runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: return BindingsLoaded.Corrupt
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return BindingsLoaded.Corrupt
        return BindingsLoaded.Ok(flattenBindings(json))
    }

    /**
     * 绑定关系的权威读法：进程内缓存优先，落盘只是持久化。
     *
     * 选完预设立刻发消息时，写盘协程可能还没跑完；读缓存可以保证"刚选的这一条就生效"。
     * 缓存按 filesDir 分组，多实例与测试互不串味。
     */
    fun bindings(context: Context): Map<String, String> {
        val key = root(context).absolutePath
        val signature = bindingsSignature(context)
        bindingCache[key]?.takeIf { it.signature == signature }?.let { return it.map }
        return when (val loaded = loadBindings(context)) {
            is BindingsLoaded.Ok -> {
                bindingCache[key] = BindingSnapshot(signature, loaded.map)
                loaded.map
            }
            BindingsLoaded.Absent -> {
                bindingCache[key] = BindingSnapshot(signature, emptyMap())
                emptyMap()
            }
            // 读坏了**不能**当成空表缓存：否则下一次写绑定会拿这张假空表整表覆盖，
            // 把所有会话的绑定一起清掉。这里不缓存，让调用方每次都重读，
            // 写入侧走 writableBindings 先备份再重建。
            BindingsLoaded.Corrupt -> emptyMap()
        }
    }

    /**
     * 写绑定表时的基底。
     *
     * 读坏了先把坏文件改名成 `.bad` 留证，再从空表重建——
     * 直接覆盖会把用户唯一的线索也弄没。
     */
    /** 写绑定表时的基底；`needsWrite` 表示"坏文件已被挪走，必须落一份新表"。 */
    private data class BindingsBase(val map: Map<String, String>, val needsWrite: Boolean)

    private fun writableBindings(context: Context): BindingsBase =
        when (val loaded = loadBindings(context)) {
            is BindingsLoaded.Ok -> BindingsBase(loaded.map, needsWrite = false)
            BindingsLoaded.Absent -> BindingsBase(emptyMap(), needsWrite = false)
            BindingsLoaded.Corrupt -> {
                runCatching {
                    val file = File(root(context), BINDINGS_FILE)
                    file.renameTo(File(root(context), BINDINGS_FILE + BAD_SUFFIX))
                }.onFailure { throwable ->
                    AndroidAgentLogger.warnThrottled("preset_binding_backup_failed") {
                        "Preset binding backup failed: type=${throwable.safeLogType()}"
                    }
                }
                // 坏文件已经被挪走：哪怕这次"没有要改的条目"，也必须写回一份空表，
                // 否则 bindings.json 从此不存在，看起来像"所有绑定被清空"。
                BindingsBase(emptyMap(), needsWrite = true)
            }
        }

    fun setBinding(context: Context, conversationId: String, presetId: String?) {
        val id = conversationId.takeIf { it.isNotBlank() } ?: return
        val key = root(context).absolutePath
        synchronized(lock) {
            val base = writableBindings(context)
            val next = LinkedHashMap(base.map)
            if (presetId.isNullOrBlank()) next.remove(id) else next[id] = presetId
            val written = runCatching {
                writeText(File(root(context), BINDINGS_FILE), toBindingsJson(next).toString())
            }.isSuccess
            if (written) {
                // 写完再缓存：签名取自写后的文件，下一次读不用再读一遍盘。
                bindingCache[key] = BindingSnapshot(bindingsSignature(context), next)
            } else {
                // 没写进去就别在缓存里假装成功：下一次读回落到磁盘的真实状态。
                bindingCache.remove(key)
                AndroidAgentLogger.warnThrottled("preset_binding_failed") {
                    "Preset binding failed: write rejected"
                }
            }
        }
    }

    fun clearBindings(context: Context, conversationIds: Collection<String>) {
        if (conversationIds.isEmpty()) return
        val key = root(context).absolutePath
        synchronized(lock) {
            val base = writableBindings(context)
            val next = LinkedHashMap(base.map)
            val removed = conversationIds.filter { next.remove(it) != null }
            if (removed.isEmpty() && !base.needsWrite) return
            val written = runCatching {
                writeText(File(root(context), BINDINGS_FILE), toBindingsJson(next).toString())
            }.isSuccess
            if (written) {
                bindingCache[key] = BindingSnapshot(bindingsSignature(context), next)
            } else {
                bindingCache.remove(key)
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

    /**
     * 重写索引。
     *
     * `index()` 会跳过 id 不合法的条目，所以不能拿它的结果直接做全量基底：
     * 那样保存任意一份预设时，索引里那条"读不出来"的记录就被永久删掉了，
     * 而它的 `.md` 还留在磁盘上变成孤儿。这里把原始数组里无法解析的条目原样带回。
     */
    private fun writeIndex(context: Context, metas: List<PresetMeta>) {
        val keptIds = metas.mapTo(mutableSetOf()) { it.id }
        val array = JSONArray()
        rawIndexEntries(context).forEach { raw ->
            // 用 opt 而不是 optString：`"id": null` 时 optString 会返回字符串 "null"，
            // 那是个**合法 id**，这条脏记录会被当成正常条目接管，反而被删掉。
            val rawId = (raw.opt("id") as? String)?.trim().orEmpty()
            // 认得出的用新值覆盖；认不出（id 非法/缺 id）的原样保留。
            if (rawId.isNotEmpty() && isValidId(rawId) && rawId in keptIds) return@forEach
            if (rawId.isEmpty() || !isValidId(rawId)) array.put(raw)
        }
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

    /** 索引文件的原始条目；读不出就当空表。 */
    private fun rawIndexEntries(context: Context): List<JSONObject> {
        val file = File(root(context), INDEX_FILE)
        if (!file.isFile) return emptyList()
        val raw = runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() } ?: return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }

    private fun dropBindings(context: Context, presetId: String) {
        val key = root(context).absolutePath
        val base = writableBindings(context)
        val stale = base.map.filterValues { it == presetId }.keys
        if (stale.isEmpty() && !base.needsWrite) return
        val next = LinkedHashMap(base.map).apply { stale.forEach(::remove) }
        val written = runCatching {
            writeText(File(root(context), BINDINGS_FILE), toBindingsJson(next).toString())
        }.isSuccess
        if (written) {
            bindingCache[key] = BindingSnapshot(bindingsSignature(context), next)
        } else {
            bindingCache.remove(key)
        }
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
                // 不归一成默认臂：把"用户清空了引导"写成默认臂，
                // 会让同一份导出在两端表现不一致（见 matchesCurrent 的注释）。
                .put("arms", JSONArray(readArms(context, id)))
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
        // 认不出的档位整份拒绝，而不是静默收成某个值：
        // 导入一份未来格式/被手改过的文件时，最不该发生的就是"权限被悄悄改掉"。
        val rawTools = json.optString("tools").trim().lowercase()
        val tools = if (rawTools.isBlank()) {
            PresetToolProfile.ALL
        } else {
            PresetToolProfile.entries.firstOrNull { it.wireValue == rawTools } ?: return null
        }
        val policy = PresetPolicy(
            tools = tools,
            refusalRetry = json.optBoolean("refusalRetry", false),
            maxAttempts = json.optInt("maxAttempts", 4),
            continueOnTruncation = json.optBoolean("continueOnTruncation", false),
            envelope = json.optBoolean("envelope", true),
            turnAssertion = json.optBoolean("turnAssertion", false),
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

    /** 导入一个导出文件；成功后返回该预设 id（可能是已存在的内置，见下）。 */
    fun importJson(context: Context, text: String): String? {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val draft = parseExchange(json) ?: return null
        // 与全量导入同一口径：导出文件带 id，内置且内容完全一致就直接认领，
        // 不要再造一份同名副本——否则同一份文件走"单份导入"和"整包导入"会得到两种结果。
        val sourceId = json.optString("id")
        if (PresetTexts.isBuiltinId(sourceId) && matchesCurrent(context, sourceId, draft)) {
            return sourceId
        }
        val id = newId(context)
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
            if (save(context, newId(context), draft.name, draft.main, draft.boost, draft.policy, draft.arms, draft.frame)) {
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
            // 空就是空：运行时"文件不存在"与"清空"都回落内置默认，
            // 比较口径也必须一致，否则清空过的预设导入时会被误判成"与当前一致"而跳过。
            readArms(context, id) == draft.arms &&
            readFrame(context, id) == draft.frame

    /**
     * 先写临时文件再改名，保证读侧永远看不到半截文件。
     *
     * rename 失败（目标被占用 / 特殊卷）时的兜底顺序很重要：
     * **先把目标挪成 `.bak`，再让临时文件顶上，最后删 `.bak`**。
     * 不能"先删目标再改名"——那一步要是也失败，`index.json` / `bindings.json` 就直接没了，
     * 索引还有重建立路径，绑定表没有，等于把全部会话的绑定一次性抹掉。
     */
    internal fun writeText(file: File, text: String) {
        val parent = file.parentFile ?: return
        if (!parent.isDirectory) parent.mkdirs()
        val temp = File(parent, file.name + ".tmp")
        temp.writeText(text)
        if (temp.renameTo(file)) return

        val backup = File(parent, file.name + BAK_SUFFIX)
        val hadTarget = file.isFile
        if (hadTarget) {
            backup.delete()
            if (!file.renameTo(backup)) {
                throw IllegalStateException("rename failed: ${file.name}")
            }
        }
        if (temp.renameTo(file)) {
            backup.delete()
            return
        }
        // 顶不上：把备份挪回去，保持"要么新、要么旧"，绝不留空。
        if (hadTarget) backup.renameTo(file)
        throw IllegalStateException("rename failed: ${file.name}")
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
            turnAssertion = json.optBoolean("turnAssertion", false),
        ).normalized()
}
