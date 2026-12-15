package io.github.mangi.eta.agent.preset

import android.app.Application
import io.github.mangi.eta.agent.model.catalog.AgentPresetToolCatalog
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 「回 ok 但其实什么都没发生」这一类的回归：`apply` 的空壳、`update` 的清空、空操作的脱轨、
 * 以及档位自锁在「应用」这条路上的漏报。
 *
 * 判据一律落在**用户能看见的结果**上：绑定表有没有被写、回执里有没有那句话、
 * 磁盘上的 `.custom` 到底在不在。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PresetToolsEmptyGuardTest {

    private val context get() = RuntimeEnvironment.getApplication()
    private val tools get() = PresetTools(context, CONVERSATION)

    // ── D-1：空预设应用了等于没开 ──────────────────────────────────────────────

    @Test
    fun createOfEmptyPresetSaysItCannotBeAppliedYet() {
        PresetStore.ensureSeeded(context)
        val created = call(AgentPresetToolCatalog.CREATE, JSONObject().put("name", "空壳"))
        assertTrue(created.getBoolean("ok"))
        assertTrue(
            "空壳能建，但必须当场说清下一步该做什么",
            created.getString("note").contains("profile_update"),
        )
    }

    @Test
    fun applyRejectsPresetWithNothingToInject() {
        PresetStore.ensureSeeded(context)
        val id = call(AgentPresetToolCatalog.CREATE, JSONObject().put("name", "空壳")).getString("id")

        val applied = call(AgentPresetToolCatalog.APPLY, JSONObject().put("profile_id", id))
        assertFalse("空设定应用后一个字都不注入，不能回 ok", applied.getBoolean("ok"))
        assertEquals("PROFILE_NOTHING_TO_INJECT", applied.getString("code"))
        assertNull("拒绝之后不能留下指向空壳的绑定", PresetStore.binding(context, CONVERSATION))
    }

    @Test
    fun applyRejectsOpeningOnlyPresetWhenEnvelopeIsOff() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "只有开头"))
        assertTrue(
            PresetStore.save(
                context = context,
                id = id,
                name = "只有开头",
                main = "",
                boost = "",
                policy = PresetPolicy(envelope = false),
                frame = PresetFrame(opening = "开头一句"),
            ),
        )
        val applied = call(AgentPresetToolCatalog.APPLY, JSONObject().put("profile_id", id))
        assertFalse("约束层关着时开头声明不会发出去，这份仍然是空壳", applied.getBoolean("ok"))
        assertEquals("PROFILE_NOTHING_TO_INJECT", applied.getString("code"))
    }

    @Test
    fun applyWorksOnceBodyIsWritten() {
        PresetStore.ensureSeeded(context)
        val id = call(AgentPresetToolCatalog.CREATE, JSONObject().put("name", "先空后满")).getString("id")
        assertTrue(
            call(AgentPresetToolCatalog.UPDATE, JSONObject().put("profile_id", id).put("body", "一段正文"))
                .getBoolean("ok"),
        )
        val applied = call(AgentPresetToolCatalog.APPLY, JSONObject().put("profile_id", id))
        assertTrue(applied.getBoolean("ok"))
        assertEquals(id, PresetStore.binding(context, CONVERSATION))
    }

    // ── D-4：apply 也要报自锁 ─────────────────────────────────────────────────

    @Test
    fun applyWarnsSelfLockoutWhenTargetTierCullsOwnTools() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "带锁的"))
        assertTrue(
            PresetStore.save(
                context = context,
                id = id,
                name = "带锁的",
                main = "一段正文",
                boost = "",
                policy = PresetPolicy(tools = PresetToolProfile.NONE),
            ),
        )
        val applied = call(AgentPresetToolCatalog.APPLY, JSONObject().put("profile_id", id))
        assertTrue("用户可能就是想把档位收紧，不能拦", applied.getBoolean("ok"))
        val warning = applied.getJSONObject("warning")
        assertEquals("PROFILE_SELF_LOCKOUT", warning.getString("code"))
        assertTrue(
            "none 档必须说清全部 profile_* 都会消失",
            warning.getString("message").contains("全部不再出现"),
        )
    }

    /**
     * read 档的文案不能和 none 共用一句。
     *
     * 那个档位只裁 5 个写工具，`profile_list` / `profile_read` 都还在；一句「profile_* 工具本身
     * 会被裁掉」会让模型以为连读都读不了了（B-4 的口径问题）。
     */
    @Test
    fun applyWarnsSelfLockoutInTierSpecificWords() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "只读档"))
        assertTrue(
            PresetStore.save(
                context = context,
                id = id,
                name = "只读档",
                main = "一段正文",
                boost = "",
                policy = PresetPolicy(tools = PresetToolProfile.READ_ONLY),
            ),
        )
        val message = call(AgentPresetToolCatalog.APPLY, JSONObject().put("profile_id", id))
            .getJSONObject("warning").getString("message")
        assertTrue("read 档要说明裁掉的是写工具", message.contains("写工具"))
        assertTrue("要说明读工具还在", message.contains(AgentPresetToolCatalog.LIST))
        assertFalse("read 档不能说成全部消失", message.contains("全部不再出现"))
    }

    @Test
    fun applyWithoutLockoutTierHasNoWarning() {
        PresetStore.ensureSeeded(context)
        val applied = call(
            AgentPresetToolCatalog.APPLY,
            JSONObject().put("profile_id", PresetTexts.ID_ARMOR),
        )
        assertTrue(applied.getBoolean("ok"))
        assertFalse("all 档不该冒出一条自锁提醒", applied.has("warning"))
    }

    // ── D-2：清空正文不能静默 ─────────────────────────────────────────────────

    @Test
    fun clearingBodyOfActivePresetWarnsThatItStopsInjecting() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "只有正文"))
        assertTrue(PresetStore.save(context, id, "只有正文", "一段正文", "", PresetPolicy()))
        assertTrue(call(AgentPresetToolCatalog.APPLY, JSONObject().put("profile_id", id)).getBoolean("ok"))

        val updated = call(AgentPresetToolCatalog.UPDATE, JSONObject().put("profile_id", id).put("body", ""))
        assertTrue("清空正文是合法操作，不能拒绝", updated.getBoolean("ok"))
        val warning = updated.getJSONObject("warning")
        assertEquals("PROFILE_NOTHING_INJECTED", warning.getString("code"))
        val message = warning.getString("message")
        assertTrue("要说清从此不注入", message.contains("等于没开"))
        assertTrue("目标是当前生效那份时还要额外提示", message.contains("当前生效"))
    }

    @Test
    fun clearingBodyWhileBoostRemainsSaysOnlyTheIdentityIsGone() {
        PresetStore.ensureSeeded(context)
        // 破甲自带强化段：清空正文后它仍然算「开着」，但身份那段没了
        assertTrue(
            call(AgentPresetToolCatalog.APPLY, JSONObject().put("profile_id", PresetTexts.ID_ARMOR))
                .getBoolean("ok"),
        )
        val updated = call(
            AgentPresetToolCatalog.UPDATE,
            JSONObject().put("profile_id", PresetTexts.ID_ARMOR).put("body", ""),
        )
        assertTrue(updated.getBoolean("ok"))
        assertEquals("PROFILE_BODY_CLEARED", updated.getJSONObject("warning").getString("code"))
    }

    @Test
    fun editingBodyOnInactivePresetDoesNotClaimTheConversationChanged() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "没在用"))
        assertTrue(PresetStore.save(context, id, "没在用", "一段正文", "", PresetPolicy()))
        val updated = call(AgentPresetToolCatalog.UPDATE, JSONObject().put("profile_id", id).put("body", ""))
        assertTrue(updated.getBoolean("ok"))
        val message = updated.getJSONObject("warning").getString("message")
        assertTrue("整体失效这件事仍要说", message.contains("等于没开"))
        assertFalse("这份没在生效，不能声称行为已回到默认", message.contains("当前生效"))
    }

    // ── D-3：空操作不再永久脱轨 ───────────────────────────────────────────────

    @Test
    fun noopUpdateOnBuiltinDoesNotMarkCustom() {
        PresetStore.ensureSeeded(context)
        val factoryAttempts = PresetStore.readPolicy(context, PresetTexts.ID_ARMOR).maxAttempts
        val updated = call(
            AgentPresetToolCatalog.UPDATE,
            JSONObject().put("profile_id", PresetTexts.ID_ARMOR).put("max_attempts", factoryAttempts),
        )
        assertTrue(updated.getBoolean("ok"))
        assertFalse("内容与出厂一致时不能回已自定义", updated.getBoolean("customized"))
        assertFalse("回执说没脱轨，磁盘上也不能有标记", PresetStore.isCustomized(context, PresetTexts.ID_ARMOR))
        assertFalse("没有真打标记就不该说不再跟升级", updated.has("note"))
    }

    @Test
    fun realContentChangeStillMarksCustomAndSaysSo() {
        PresetStore.ensureSeeded(context)
        val updated = call(
            AgentPresetToolCatalog.UPDATE,
            JSONObject().put("profile_id", PresetTexts.ID_ARMOR).put("body", "我改过的正文"),
        )
        assertTrue(updated.getBoolean("ok"))
        assertTrue("内容真的变了就要打标记", updated.getBoolean("customized"))
        assertTrue(PresetStore.isCustomized(context, PresetTexts.ID_ARMOR))
        assertTrue(
            "这个永久副作用必须在回执里说出来",
            updated.getString("note").contains("不再跟随出厂升级"),
        )
    }

    // ── 公共 ─────────────────────────────────────────────────────────────────

    private fun call(name: String, args: JSONObject = JSONObject()): JSONObject =
        JSONObject(tools.execute(toolCall(name, args)).content)

    private fun toolCall(name: String, args: JSONObject) =
        AgentModelClient.ToolCall(id = "call-$name", name = name, argumentsJson = args.toString())

    private companion object {
        const val CONVERSATION = "conv-empty-guard"
    }
}