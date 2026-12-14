package io.github.mangi.eta.agent.preset

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 回落规则的纯逻辑回归：三层来源（显式 / 绑定 / 默认）里只要有一层点了名，
 * 就不能安静地换成另一份——用户以为在跑 A、实际跑的是默认，连工具档位一起换掉。
 *
 * 只测 [PresetResolver.decide]：它的输入是 id 与"索引里有没有"，不碰 `Context`，
 * 所以不需要 Robolectric。加载正文那半边由 `PresetStoreTest` 覆盖。
 */
class PresetResolverTest {

    @Test
    fun explicitMissingDoesNotFallBackToBindingOrDefault() {
        val decision = PresetResolver.decide(
            requested = "gone-explicit",
            bound = "has-binding",
            default = "has-default",
        ) { it != "gone-explicit" }
        assertEquals(
            "显式点名却找不到时必须报出来，不能改用会话绑定或默认预设",
            PresetDecision.Missing("gone-explicit", MissingSource.EXPLICIT),
            decision,
        )
    }

    /** 这是 `resolve()` 唯一一处行为变化：形状不合法的显式 id 以前会安静地回落到绑定/默认。 */
    @Test
    fun explicitIdOfInvalidShapeDoesNotFallBack() {
        val decision = PresetResolver.decide(
            requested = "Not An Id",
            bound = "has-binding",
            default = "has-default",
        ) { true }
        assertEquals(
            "显式 id 形状不合法也是明确的输入，同样不允许回落到别的预设",
            PresetDecision.Missing("Not An Id", MissingSource.EXPLICIT),
            decision,
        )
    }

    @Test
    fun explicitIdWinsAndIsTrimmed() {
        val decision = PresetResolver.decide(
            requested = "  has-explicit  ",
            bound = "has-binding",
            default = "has-default",
        ) { true }
        assertEquals(
            "显式 id 优先，绑定与默认都不该参与",
            PresetDecision.Use("has-explicit"),
            decision,
        )
    }

    @Test
    fun explicitOffIsOff() {
        val decision = PresetResolver.decide(
            requested = PresetStore.OFF_ID,
            bound = "has-binding",
            default = "has-default",
        ) { true }
        assertEquals(
            "显式关闭直接生效，绑定与默认都不该参与",
            PresetDecision.Off,
            decision,
        )
    }

    @Test
    fun boundOffIsOff() {
        val decision = PresetResolver.decide(
            requested = null,
            bound = PresetStore.OFF_ID,
            default = "has-default",
        ) { true }
        assertEquals(
            "会话绑定为 off 时不能再回落到默认预设",
            PresetDecision.Off,
            decision,
        )
    }

    @Test
    fun bindingMissingIsReportedAndDoesNotFallBackToDefault() {
        val decision = PresetResolver.decide(
            requested = null,
            bound = "gone-binding",
            default = "has-default",
        ) { it != "gone-binding" }
        assertEquals(
            "绑定指向一份已被删掉的预设时要报出来，同样不能回落到默认",
            PresetDecision.Missing("gone-binding", MissingSource.BINDING),
            decision,
        )
    }

    @Test
    fun bindingUsedWhenNoExplicitId() {
        val decision = PresetResolver.decide(
            requested = null,
            bound = "has-binding",
            default = "has-default",
        ) { true }
        assertEquals(
            "没有显式 id 时用会话绑定",
            PresetDecision.Use("has-binding"),
            decision,
        )
    }

    /** 落盘里被改坏的绑定值按"没有绑定"处理：一个坏字符不该让整轮对话彻底没有预设。 */
    @Test
    fun bindingOfInvalidShapeFallsBackToDefault() {
        val decision = PresetResolver.decide(
            requested = null,
            bound = "Broken Binding!",
            default = "has-default",
        ) { it == "has-default" }
        assertEquals(
            "形状不合法的绑定值按没有绑定处理，回落到默认预设",
            PresetDecision.Use("has-default"),
            decision,
        )
    }

    /** 空白显式 id（`presetId = ""`）与"没传"等价，这是既有行为，不能被这次改动收紧。 */
    @Test
    fun blankExplicitIdFallsBackToBinding() {
        val decision = PresetResolver.decide(
            requested = "   ",
            bound = "has-binding",
            default = "has-default",
        ) { true }
        assertEquals(
            "空白显式 id 应当当作没传，回落到会话绑定",
            PresetDecision.Use("has-binding"),
            decision,
        )
    }

    @Test
    fun defaultMissingIsReported() {
        val decision = PresetResolver.decide(
            requested = null,
            bound = null,
            default = "gone-default",
        ) { false }
        assertEquals(
            "默认预设指向一份已被删掉的 id 时要报出来",
            PresetDecision.Missing("gone-default", MissingSource.DEFAULT),
            decision,
        )
    }

    @Test
    fun defaultUsedWhenNothingElseConfigured() {
        val decision = PresetResolver.decide(
            requested = null,
            bound = null,
            default = "has-default",
        ) { true }
        assertEquals(
            "什么都没配时用默认预设",
            PresetDecision.Use("has-default"),
            decision,
        )
    }

    @Test
    fun nothingConfiguredIsNone() {
        val decision = PresetResolver.decide(
            requested = null,
            bound = null,
            default = null,
        ) { true }
        assertEquals(
            "三层都没有来源时结论是没开预设",
            PresetDecision.None,
            decision,
        )
    }
}
