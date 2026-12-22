# Eta UI 排版规范（第十八轮用户定稿，硬性）

> 目的：新功能以后也必须照着这张表做，布局文字图标不整齐不能过。
> 与 `docs/UI合体规范.md`（结构/数值来源）和 `docs/Eta动效规范.md`（动效数值）冲突时：以 `UI合体规范.md` 顶部的《Eta UI 总则》和本文件为准。

## 1. 一条竖向网格（所有页面/卡片/行共用）

| 起点 | 值 | 说明 |
|---|---:|---|
| 页面左右边 | `EtaDimens.pageHorizontalPadding` = 16dp | 所有卡片/段标题共用 |
| 卡片内容左 | 16 + `EtaDimens.cardContentPadding`(16) = 32dp | EtaSectionHeader 文字起点=32dp（`horizontalPadding = pageHorizontalPadding + cardContentPadding`） |
| 行内图标槽 | 20dp 宽，紧贴卡片内容左（32dp） | `EtaDimens.icon`；同一列表的图标槽必须完全同宽同左 |
| 图标后间距 | `EtaSpacing.m` = 12dp | **固定**；`startAction = { EtaIcon(...) }` 必须带 `modifier = Modifier.padding(end = EtaSpacing.m)` |
| 文字起点 | 32 + 20 + 12 = 64dp | 同一组行里的标题、说明必须在同一竖线上 |
| 行最小高 | `EtaDimens.itemMinHeight` / `itemMinHeightTwoLine` | 由 EtaItemLayout 管，不许自己写 padding 挤 |

## 2. 图标硬规则

1. 同一组/同一张卡片里**要么每行都有图标，要么一行都没有**，不许有的有有的无（文字起点会 48 vs 16 错开 → 丑）。
2. **动态列表不要加图标**：Skills、MCP 服务器等以后会增加新条目的列表——不要给行加图标（新加的条目没图标会难看）。图标只给固定的静态入口/固定功能用。
3. 图标尺寸只许 `EtaDimens.icon`(20) / `iconSmall`(16)；不许 `EtaSpacing.xxl` 当尺寸、不许裸 dp。
4. 图标必须经 `startAction` 槽放在文字左侧；不得塞进 title 文本。
5. 封装好的 `SettingsIcon` / `ProviderBrandIcon` / `ProviderIcon` / `PresetIcon` / `StatusDot` / `SiteAvatar` / `CapabilityRadio` 自带 end padding（白名单），可直接用。

## 3. 文字硬规则

1. 标题用 `Eta.typography.body1Strong`，说明 `caption1`，数字/状态 `caption1`。样式只能来自 `Eta.typography`。
2. **不必要的文字摘要不要**：一句话说清；不要给每个开关加说明句；不要把说明重复标题。
3. 同一列表里 title 与 summary 左缘必须同一条线上；换行后在同列，不许 summary 比 title 缩进。

## 4. 颜色

- 中性色为主（大部分）：shadcn/ui neutral 底（background/card/popover/muted/border）。
- 该有的强调色要有：用户 accent、主操作、选中态、状态语义色做**局部点缀**，不许一把全去色。
- 不裸 `Color(0x…)`（除 EtaTheme 的强调色种子）、不裸 dp（除 EtaTheme token）。

## 5. 门禁（必须失败才算数）

- `app/src/test/kotlin/io/github/mangi/eta/ui/components/UiLayoutContractTest.kt`：
  - `startAction = { EtaIcon(...) }` 必须有 `padding(end = EtaSpacing.m)`；
  - 不允许 xs/s/裸 dp 的 end padding；
  - 已加入 `.github/workflows/magpie-build.yml` 的 `--tests` 白名单，单测失败 = CI 红 = 不能过。
- 新 UI 必须过 `./gradlew :app:testDebugUnitTest --tests "...UiLayoutContractTest"`；改完还要子代理全盘复扫。
- 规则：**排版文字图标不整齐 ⇒ 不能通过**。
