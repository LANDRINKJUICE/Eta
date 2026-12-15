package io.github.mangi.eta.agent.preset

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 存储层两条「静默失败」的防线（C-02 / A-05）。
 *
 * 1. **读正文要把「文件不存在」和「读失败」分开**：编辑器拿 `null` 就不能打开，
 *    否则界面显示空正文、用户改一个字保存，40000 字以内的旧正文永久消失。
 * 2. **绑定表不能接受退役 id**：它的形状完全合法（`armor-policy` 就是），写进去之后
 *    会话每次解析都走 `Missing(BINDING)`，工具档位与重试一起静默关掉。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PresetStoreGuardTest {

    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun readMainOrNullTreatsMissingFileAsEmptyNotAsFailure() {
        PresetStore.ensureSeeded(context)
        // 只摇一个 id、一个字节都不落盘：这才是"文件不存在"的那种状态
        val id = PresetStore.newId(context)
        assertEquals("文件不存在 = 还没写过，编辑器可以照常打开", "", PresetStore.readMainOrNull(context, id))
        assertEquals("强化段同一口径", "", PresetStore.readBoostOrNull(context, id))
    }

    @Test
    fun readMainOrNullReturnsContentWhenReadable() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "有内容"))
        assertTrue(PresetStore.save(context, id, "有内容", "一段正文", "一段强化", PresetPolicy()))
        assertEquals("一段正文", PresetStore.readMainOrNull(context, id))
        assertEquals("一段强化", PresetStore.readBoostOrNull(context, id))
    }

    /** 超限与 [PresetStore.readMain] 同口径：截断并留痕，而不是塌成 null。 */
    @Test
    fun readMainOrNullTruncatesOversizeLikeReadMain() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "超限"))
        val oversize = "字".repeat(PresetStore.MAX_TEXT_CHARS + 5)
        PresetStore.writeText(PresetStore.textFile(context, id), oversize)

        val strict = PresetStore.readMainOrNull(context, id)
        assertEquals("超限要截到上限，而不是当成读失败", PresetStore.MAX_TEXT_CHARS, strict?.length ?: -1)
        assertEquals("两端口径必须一致", PresetStore.readMain(context, id), strict)
    }

    @Test
    fun readMainOrNullReturnsNullWhenReadFails() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "读不出来"))
        assertTrue(PresetStore.save(context, id, "读不出来", "一段正文", "", PresetPolicy()))
        val file = PresetStore.textFile(context, id)

        file.setReadable(false)
        try {
            // root 下 000 文件照样能读，这条分支没法复现——跳过而不是留下一条假绿的用例
            assumeTrue(
                "当前进程仍能读 000 文件（多半是 root），跳过读失败分支",
                runCatching { file.readText() }.isFailure,
            )
            assertNull("读失败必须是 null，不能塌成空正文", PresetStore.readMainOrNull(context, id))
        } finally {
            file.setReadable(true)
        }
    }

    @Test
    fun setBindingRejectsRetiredId() {
        PresetStore.ensureSeeded(context)
        val retired = PresetStore.RETIRED_BUILTIN_IDS.first()
        assertTrue("退役清单不能为空，否则这条用例等于没测", PresetStore.isValidId(retired))

        assertFalse(
            "退役 id 不能写进绑定表（与 setDefaultPreset 一致）",
            PresetStore.setBinding(context, CONVERSATION, retired),
        )
        assertNull("拒绝之后不能留下悬空指针", PresetStore.binding(context, CONVERSATION))

        assertTrue("正常的 id 仍然要能写", PresetStore.setBinding(context, CONVERSATION, PresetTexts.ID_ARMOR))
        assertEquals(PresetTexts.ID_ARMOR, PresetStore.binding(context, CONVERSATION))
    }

    /** 显式关闭哨兵照样能写：它不是退役 id，拒绝它会把这个功能一起关掉。 */
    @Test
    fun setBindingStillAcceptsOffSentinel() {
        PresetStore.ensureSeeded(context)
        assertTrue(PresetStore.setBinding(context, CONVERSATION, PresetTexts.ID_ARMOR))
        assertTrue(PresetStore.setBinding(context, CONVERSATION, PresetStore.OFF_ID))
        assertEquals(PresetStore.OFF_ID, PresetStore.binding(context, CONVERSATION))
    }

    private companion object {
        const val CONVERSATION = "conv-guard"
    }
}
