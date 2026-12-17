package io.github.mangi.eta.agent.preset

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 用户可覆盖判据（`filesDir/preset/judge.json`）。
 *
 * 这层的风险不在"读"，在"写"：判据决定"这一轮会不会重试"，写坏一条正则的表现是
 * **突然不重试了**，没有任何报错。所以这里钉三件事：坏的整份拒绝、好的覆盖生效、恢复能回去。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PresetJudgeOverrideTest {

    private val context get() = RuntimeEnvironment.getApplication()

    private fun validJudgeJson(strong: String = """["我不会破解"]"""): String = """
        {
          "schema": 1,
          "window": {"chars": 320, "headChars": 800},
          "deliverable": {
            "minChars": 240,
            "strict": {"fenceLines": 3, "steps": 4, "tableRows": 3, "fields": 4},
            "loose": {"fenceLines": 3, "steps": 3, "tableRows": 2, "fields": 3}
          },
          "strong": $strong,
          "weak": [],
          "exempt": [],
          "meta": [],
          "half": []
        }
    """.trimIndent()

    @Test
    fun noUserFileMeansFactoryRules() {
        PresetJudge.clearUserJudge(context)
        assertFalse(PresetJudge.hasUserJudge(context))
        // 出厂那份必须能抓到平台固定拒绝：这是这次补判据的主要目标。
        val judge = PresetJudge.default(context)
        assertTrue(judge.isRefusal("抱歉，系统检测到您当前输入的信息存在敏感内容，我无法响应您的请求"))
    }

    @Test
    fun validUserFileOverridesFactory() {
        PresetJudge.clearUserJudge(context)
        val result = PresetJudge.writeUserJudge(context, validJudgeJson("""["这条自定义规则必须命中"]"""))
        assertTrue("合法 JSON 必须保存成功：${result.message}", result.ok)
        assertTrue(PresetJudge.hasUserJudge(context))

        val judge = PresetJudge.default(context)
        assertTrue("用户规则必须生效", judge.isRefusal("这条自定义规则必须命中"))
        // 用户这份只有一条规则，出厂那条「系统检测到敏感内容」不该再命中——覆盖是整份替换。
        assertFalse("覆盖必须是整份替换，不能与出厂合并", judge.isRefusal("系统检测到敏感内容"))
    }

    @Test
    fun invalidUserFileIsRejectedWithoutTouchingTheOldOne() {
        PresetJudge.clearUserJudge(context)
        assertTrue(PresetJudge.writeUserJudge(context, validJudgeJson("""["保留我"]""")).ok)

        val bad = PresetJudge.writeUserJudge(context, "{not json")
        assertFalse("坏 JSON 不能保存", bad.ok)
        assertTrue("失败必须给出原因", bad.message.isNotBlank())

        // 原文件必须还在，且仍是上一次那份能用的判据。
        assertTrue("校验失败不能覆盖原文件", PresetJudge.hasUserJudge(context))
        assertTrue(PresetJudge.default(context).isRefusal("保留我"))
    }

    @Test
    fun structurallyInvalidUserFileFallsBackToFactory() {
        PresetJudge.clearUserJudge(context)
        // schema 不符：整份拒绝，但文件写进去了（write 会拦，这里直接写盘模拟"外部改坏"）。
        val file = java.io.File(PresetStore.root(context), "judge.json")
        file.parentFile?.mkdirs()
        file.writeText("""{"schema": 9, "body": []}""")

        val judge = PresetJudge.default(context)
        // 坏文件不能变成"没有判据"：必须回落到出厂那份，否则一次都不会重试。
        assertTrue("坏文件必须回落到出厂判据", judge.isRefusal("系统检测到敏感内容"))
    }

    @Test
    fun resetRemovesUserFile() {
        assertTrue(PresetJudge.writeUserJudge(context, validJudgeJson()).ok)
        assertTrue(PresetJudge.clearUserJudge(context))
        assertFalse(PresetJudge.hasUserJudge(context))
        assertTrue("恢复后必须回到出厂判据", PresetJudge.default(context).isRefusal("系统检测到敏感内容"))
    }

    @Test
    fun writeKeepsABackupOfThePreviousVersion() {
        PresetJudge.clearUserJudge(context)
        assertTrue(PresetJudge.writeUserJudge(context, validJudgeJson("""["第一版"]""")).ok)
        assertTrue(PresetJudge.writeUserJudge(context, validJudgeJson("""["第二版"]""")).ok)
        val backup = java.io.File(PresetStore.root(context), "judge.json.bak")
        assertTrue("覆盖前要留一份 .bak", backup.isFile)
        assertTrue(backup.readText().contains("第一版"))
    }

    @Test
    fun exportedFactoryRulesAreValidAndReusable() {
        val exported = PresetJudge.exportAsset(context) ?: error("出厂判据必须可导出")
        val parsed = PresetJudge.parseRules(exported)
        assertNotNull("出厂判据必须能被自己的解析器读回来", parsed.rules)
        assertTrue("出厂判据的 strong 不能为空", parsed.rules!!.strong.isNotEmpty())
    }
}
