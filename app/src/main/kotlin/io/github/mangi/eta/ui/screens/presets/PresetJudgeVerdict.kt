package io.github.mangi.eta.ui.screens.presets

import io.github.mangi.eta.agent.preset.PresetJudge

/**
 * 判定结果文案。
 *
 * 抽成纯函数是因为这里的分支（空输入 / 命中某条规则 / 没命中）只能靠喂文本复现，
 * Compose 侧没法断言排版。`hitLabel`/`missLabel` 由调用方用 `stringResource` 准备好：
 * 拼串这一步不该被绑进组合期。
 *
 * 判据实例由调用方注入（`PresetJudge.default(context)` 读用户覆盖或出厂资产），
 * **不**用静态兼容入口（已于 2026-12-17 删除，代码里不再镜像词表）：
 * 那组入口跑的是代码里的 fallback 镜像，与运行时真正用的词表不是同一份；
 * 只要 `judge.json` 与代码有一字之差，面板就会显示一个运行时根本不会命中的规则编号——
 * 那比没有面板更糟。
 */
internal fun judgeVerdictText(
    judge: PresetJudge,
    probe: String,
    hitLabel: String,
    missLabel: String,
): String {
    val index = judge.matchIndex(probe)
    return if (index >= 0) {
        "$hitLabel #$index：${judge.ruleText(index).orEmpty()}"
    } else {
        missLabel
    }
}
