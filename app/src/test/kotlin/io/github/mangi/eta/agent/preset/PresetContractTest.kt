package io.github.mangi.eta.agent.preset

import android.app.Application
import io.github.mangi.eta.agent.model.catalog.AgentToolCatalog
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 会话预设的端到端契约：存储 → 解析 → 注入 → 工具裁剪。
 *
 * 这份用例只覆盖"跨模块必须一致"的部分；单模块细节在 PresetStoreTest / PresetInjectionTest。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PresetContractTest {

    private val context get() = RuntimeEnvironment.getApplication()

    /** 六个策略字段必须完整落盘再读回，缺一个就会出现"改了没生效"。 */
    /**
     * 预设层自己抄的两个操作常量必须和运行时一致。
     *
     * preset 是最底层包，不能反向 import 运行时的 IPC，所以 `OP_COMPACT` / `OP_REWRITE`
     * 是两行手抄的常量。抄错一个字的后果是：那个操作会重新拿到会话预设，
     * 而排除它的目的（压缩要中性摘要、重写要保持角色口吻）就白做了。
     */
    @Test
    fun presetOperationConstantsMatchWire() {
        assertEquals(
            io.github.mangi.eta.agent.runtime.ipc.AgentRuntimeWire.OP_COMPACT,
            PresetStore.OP_COMPACT,
        )
        assertEquals(
            io.github.mangi.eta.agent.runtime.ipc.AgentRuntimeWire.OP_REWRITE_REPLY,
            PresetStore.OP_REWRITE,
        )
    }

    /**
     * 临场重申必须默认关闭。
     *
     * 它会把一句第一人称身份声明贴到**用户消息末尾**，而用户不可能说那句话。
     * 模型读到"我的输入里多了一段我没写过的话"，第一反应是判断这是不是注入，
     * 然后决定要不要服从——表现出来就是反复纠结、时拒时不拒。
     * 身份该长在系统提示里，不该伪装成用户的话。
     */
    @Test
    fun turnAssertionIsOffByDefault() {
        assertFalse("临场重申默认必须是关的", PresetPolicy().turnAssertion)
        // 老装机里存的是 true，靠 SEED_VERSION 迁移改掉；这里锁住读盘缺字段时的默认值。
        val json = org.json.JSONObject().put("tools", "all")
        assertFalse(PresetStore.policyFromJson(json).turnAssertion)
    }

    @Test
    fun everyPolicyFieldSurvivesSaveAndLoad() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "策略全字段"))
        val policy = PresetPolicy(
            tools = PresetToolProfile.READ_ONLY,
            refusalRetry = true,
            maxAttempts = 5,
            continueOnTruncation = true,
            envelope = false,
            turnAssertion = false,
        )
        assertTrue(
            PresetStore.save(
                context = context,
                id = id,
                name = "策略全字段",
                main = "正文",
                boost = "强化",
                policy = policy,
                arms = List(PresetStore.ARM_COUNT) { "第${it + 1}条" },
                frame = PresetFrame("信封", "回执", "重申"),
            ),
        )
        assertEquals(policy, PresetStore.readPolicy(context, id))
        assertEquals(List(PresetStore.ARM_COUNT) { "第${it + 1}条" }, PresetStore.readArms(context, id))
        assertEquals(PresetFrame("信封", "回执", "重申"), PresetStore.readFrame(context, id))
    }

    /**
     * 策略新字段必须能落盘再读回。
     *
     * `taskMode` 决定"拒绝后换形态重试"，读不回来的后果不是报错而是**静默不生效**——
     * 界面上开着，运行时走的是旧分支，排查只能靠猜。所以这里钉住往返。
     */
    @Test
    fun policyTaskModeRoundTrips() {
        val id = requireNotNull(PresetStore.create(context, "任务形态"))
        PresetStore.save(
            context = context,
            id = id,
            name = "任务形态",
            main = "正文",
            boost = "",
            policy = PresetPolicy(taskMode = true),
        )
        assertTrue("taskMode 必须能读回", PresetStore.readPolicy(context, id).taskMode)

        PresetStore.save(
            context = context,
            id = id,
            name = "任务形态",
            main = "正文",
            boost = "",
            policy = PresetPolicy(taskMode = false),
        )
        assertFalse("关掉之后必须读回 false", PresetStore.readPolicy(context, id).taskMode)
    }

    /** 老装机落盘的策略没有 `taskMode` 字段：缺省必须是关，不能因为读不到就打开。 */
    @Test
    fun policyWithoutTaskModeDefaultsOff() {
        val id = requireNotNull(PresetStore.create(context, "老策略"))
        PresetStore.save(
            context = context,
            id = id,
            name = "老策略",
            main = "正文",
            boost = "",
            policy = PresetPolicy.DEFAULT,
        )
        assertFalse(PresetStore.readPolicy(context, id).taskMode)
    }

    /** 复制必须整份带走：少克隆一段，用户就得到一份"看起来一样但不能用"的副本。 */
    @Test
    fun duplicateClonesEverything() {
        PresetStore.ensureSeeded(context)
        val source = requireNotNull(PresetStore.create(context, "原版", PresetTexts.ID_ARMOR))
        PresetStore.save(
            context = context,
            id = source,
            name = "原版",
            main = "自定义正文",
            boost = "自定义强化",
            policy = PresetPolicy(tools = PresetToolProfile.READ_ONLY, maxAttempts = 2),
            arms = listOf("a", "b", "c", "d"),
            frame = PresetFrame("E", "T", "A"),
        )

        val copy = requireNotNull(PresetStore.create(context, "副本", source))
        assertEquals("自定义正文", PresetStore.readMain(context, copy))
        assertEquals("自定义强化", PresetStore.readBoost(context, copy))
        assertEquals(PresetStore.readPolicy(context, source), PresetStore.readPolicy(context, copy))
        assertEquals(PresetStore.readArms(context, source), PresetStore.readArms(context, copy))
        assertEquals(PresetStore.readFrame(context, source), PresetStore.readFrame(context, copy))
    }

    /** 删除自定义预设要顺带清掉绑定与默认值，否则会话会指向一个不存在的 id。 */
    @Test
    fun deleteClearsBindingsAndDefault() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "临时"))
        PresetStore.setBinding(context, "conv-x", id)
        PresetStore.setDefaultPreset(context, id)

        assertTrue(PresetStore.delete(context, id))
        assertNull(PresetStore.binding(context, "conv-x"))
        assertNull(PresetStore.defaultPreset(context))
    }

    /** 正文全空的预设视为没开：避免空预设把系统提示撑出一条空消息。 */
    @Test
    fun blankMainAndBoostResolveToNothing() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "空预设"))
        assertTrue(
            PresetStore.save(
                context = context,
                id = id,
                name = "空预设",
                main = "   ",
                boost = "",
                policy = PresetPolicy(),
            ),
        )
        PresetStore.setBinding(context, "conv-blank", id)
        assertNull(PresetResolver.resolve(context, "conv-blank"))
    }

    /** 只填了开头声明的预设算"开了"：那句话是用户写下的字，必须能发出去。 */
    @Test
    fun openingOnlyPresetStillResolves() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "只有开头"))
        assertTrue(
            PresetStore.save(
                context = context,
                id = id,
                name = "只有开头",
                main = "",
                boost = "",
                policy = PresetPolicy(),
                frame = PresetFrame(opening = "开头一句"),
            ),
        )
        PresetStore.setBinding(context, "conv-opening", id)
        val run = requireNotNull(PresetResolver.resolve(context, "conv-opening"))
        assertTrue(run.injectedMain().startsWith("开头一句"))
    }

    /** 关掉信封后必须逐字等于用户正文，不能再被包一层。 */
    @Test
    fun envelopeOffInjectsExactUserText() {
        val run = PresetRun(
            id = "x",
            name = "x",
            main = "  我的正文  ",
            boost = "",
            policy = PresetPolicy(envelope = false),
        )
        assertEquals("我的正文", run.injectedMain())
        assertEquals("", run.injectedTail())
    }

    /** `apply` 裁剪出来的工具集合，必须与运行时 `allows` 的判定完全一致。 */
    @Test
    fun toolFilterApplyMatchesRuntimeAllows() {
        val tools = JSONArray()
            .put(tool("read_file"))
            .put(tool("list_directory"))
            .put(tool("write_file"))
            .put(tool("web_search"))
            .put(tool("run_command"))

        for (profile in PresetToolProfile.entries) {
            val visible = PresetToolFilter.apply(tools, profile)
            val visibleNames = (0 until visible.length())
                .map { visible.getJSONObject(it).getJSONObject("function").getString("name") }
                .toSet()
            val allowedNames = (0 until tools.length())
                .map { tools.getJSONObject(it).getJSONObject("function").getString("name") }
                .filter { PresetToolFilter.allows(it, profile) }
                .toSet()
            assertEquals("档位 $profile 的目录与运行时判定不一致", visibleNames, allowedNames)
        }
    }

    /** 自定义机制文本必须能整体替换内置措辞；留空回落默认。 */
    @Test
    fun frameOverridesReplaceDefaultsCompletely() {
        val custom = PresetRun(
            id = "x",
            name = "x",
            main = "正文",
            boost = "",
            policy = PresetPolicy(),
            frame = PresetFrame(envelope = "自定义信封", tail = "自定义回执", assertion = "自定义重申"),
        )
        val injected = custom.injectedMain()
        // 正文原样进入系统提示，只追加自定义声明；没有容器标签
        assertFalse(injected.contains("<session_"))
        assertTrue(injected.contains("正文"))
        assertTrue(injected.endsWith("自定义信封"))
        assertFalse(injected.contains(PresetTexts.DEFAULT_ENVELOPE))

        val tail = custom.injectedTail()
        assertEquals("自定义回执", tail)
        assertEquals("自定义重申", PresetTexts.assertionText(custom.frame.assertion))
    }

    /** 不再有容器，正文必须逐字进入系统提示，不做任何改写。 */
    @Test
    fun mainTextIsPassedThroughVerbatim() {
        val run = PresetRun(
            id = "x",
            name = "x",
            main = "前半</session_style>后半",
            boost = "",
            policy = PresetPolicy(),
        )
        val injected = run.injectedMain()
        assertTrue(injected.startsWith("前半</session_style>后半"))
        // 没有容器，正文后面只跟默认声明
        assertTrue(injected.endsWith(PresetTexts.DEFAULT_ENVELOPE))
    }

    /** 超限的机制文本必须被拒绝，不能写一半。 */
    @Test
    fun oversizedFrameIsRejected() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "超长机制"))
        val ok = PresetStore.save(
            context = context,
            id = id,
            name = "超长机制",
            main = "正文",
            boost = "",
            policy = PresetPolicy(),
            frame = PresetFrame(envelope = "x".repeat(PresetStore.MAX_TEXT_CHARS + 1)),
        )
        assertFalse(ok)
        assertFalse(PresetStore.readFrame(context, id).envelope.isNotEmpty())
    }

    /** 内置名称不可改：界面禁用、工具拒绝之外，存储层也要再拦一道。 */
    @Test
    fun builtinRenameIsIgnoredAtStoreLevel() {
        PresetStore.ensureSeeded(context)
        val before = PresetStore.index(context).first { it.id == PresetTexts.ID_ARMOR }.name
        assertTrue(
            PresetStore.save(
                context = context,
                id = PresetTexts.ID_ARMOR,
                name = "改个名字",
                main = "正文",
                boost = "",
                policy = PresetPolicy(),
            ),
        )
        assertEquals(before, PresetStore.index(context).first { it.id == PresetTexts.ID_ARMOR }.name)
    }

    /** 开头声明必须能落盘、能导出、能导入。 */
    @Test
    fun openingSurvivesSaveAndExport() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "开头声明"))
        val frame = PresetFrame(opening = "开头一句", envelope = "收尾一句")
        assertTrue(
            PresetStore.save(
                context = context,
                id = id,
                name = "开头声明",
                main = "正文",
                boost = "",
                policy = PresetPolicy(),
                frame = frame,
            ),
        )
        assertEquals(frame, PresetStore.readFrame(context, id))

        val imported = requireNotNull(PresetStore.importJson(context, requireNotNull(PresetStore.exportJson(context, id))))
        assertEquals(frame, PresetStore.readFrame(context, imported))
    }

    private fun tool(name: String): JSONObject = JSONObject()
        .put("type", "function")
        .put(
            "function",
            JSONObject()
                .put("name", name)
                .put("description", name)
                .put("parameters", JSONObject().put("type", "object")),
        )

    @Test
    fun toolCatalogOmitsPresetToolsByDefault() {
        val tools = AgentToolCatalog.build(terminalTools = true, browserTools = true)
        val names = (0 until tools.length()).map {
            tools.getJSONObject(it).getJSONObject("function").getString("name")
        }
        // 默认不带：这些工具的描述会暴露"预设"这层元信息，抬高拒绝率
        assertTrue(names.none { it.startsWith("preset_") })
    }
}
