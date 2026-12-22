# Eta UI 参考快照（唯一上游依据）

> 本目录是 Eta UI 规范的**离线上游存档**：把 Eta 所依赖的组件来源、设计 token 数值、导航转场与图标规范一次性拉下来归档，供后续「好找、好对照、好适配」，并让 Eta 形成自己的一套稳定规范风格。
> **只作设计/API 参考，不把外部代码拷进 GPL-3.0 主源码**（见 `SOURCES.md`）。

## 为什么有这套

`docs/UI合体规范.md` 定下总则：**结构、组件解剖、语义 token 命名抄 shadcn/ui；色值、字阶、间距、圆角、描边、阴影、动效抄 Fluent UI v9；导航转场参考 miuix-nav；线性图标用 Lucide**。此前这些依据散落在 GitHub / npm / 在线文档，版本随上游 main 漂移，回溯困难。本目录把当时实际使用的版本冻结为本地快照（含 commit SHA、许可、逐文件 SHA-256），使任何一次 UI 改动都能回答「这条规范出自哪一行原文」。

- 拉取日期：**2026-12-22**
- 对应 Eta 仓库：`feat/presets` @ `7bbbfef3894c74fb6e89052de842b5e20e5c6de8`
- 上游快照规模：**566 个文件 / 约 3.29 MB**（2026-12-22 全量补全：新增 bases 四套 ui 254 + 8 styles + 203 docs；逐文件校验见 `MANIFEST.md`，全量核对见 `COMPLETENESS.md`）
- 定期更新：每月 1 日 09:00（Asia/Shanghai）提醒，流程见 `UPDATE.md`，检查脚本 `update_upstream.py --check`

## 目录结构

```
docs/ui-reference/
├── README.md                 ← 本索引 + 适配速查表（Eta 组件 → 上游）
├── SOURCES.md                ← 全部 URL / commit SHA / 日期 / license / 合规边界
├── MANIFEST.md               ← 文件数、总大小、逐文件 SHA-256
├── shadcn-ui/
│   ├── SOURCE.md             ← 来源、commit、MIT
│   ├── LICENSE.md            ← MIT 原文
│   ├── style-nova.css        ← apps/v4/registry/styles/style-nova.css
│   └── ui/                   ← apps/v4/registry/new-york-v4/ui/ 全套 61 个 *.tsx + _registry.ts
├── fluentui/
│   ├── SOURCE.md             ← 来源、commit、MIT、@fluentui/tokens 1.0.0-alpha.25
│   ├── LICENSE / ROOT-LICENSE
│   ├── package.json
│   └── src/
│       ├── global/           ← durations / curves / fonts / spacings / borderRadius / colors / colorPalette / brandColors / strokeWidths / typographyStyles / index
│       ├── utils/shadows.ts  ← 注意：仓库中 shadows.ts 实际位于 utils/，不在 global/
│       └── themes/web/       ← lightTheme.ts / darkTheme.ts
├── miuix-nav/
│   ├── SOURCE.md             ← compose-miuix-ui/miuix（Apache-2.0）与 KernelSU 的关系说明
│   ├── ROOT-LICENSE
│   └── miuix-nav/src/commonMain/kotlin/top/yukonga/miuix/kmp/nav/
│       ├── core/NavDisplay.kt
│       ├── transition/NavTransitions.kt   ← NavTransitions.MiuixDefault（L95）
│       ├── transition/NavMotion.kt
│       └── runtime/NavSettleEasing.kt
│   └── docs/miuix-nav.md     ← 官方导航指南快照
└── lucide/
    ├── SOURCE.md             ← ISC
    ├── README.md / LICENSE / package.json
```

## 上游版本一览

| 上游 | commit SHA | 日期 | 许可 | 存档内容 |
| --- | --- | --- | --- | --- |
| [shadcn-ui/ui](https://github.com/shadcn-ui/ui) `main` | `b37b8de86abf8da35698ac8a0249118959330ed6` | 2026-12-18 | MIT | `apps/v4/registry/new-york-v4/ui/` 全套 61 个 `*.tsx` + `_registry.ts`、`apps/v4/registry/styles/style-nova.css`、`LICENSE.md` |
| [microsoft/fluentui](https://github.com/microsoft/fluentui) `master` | `5c5f85992e8ceef8187f985a5d7fe58bd1ddc024` | 2026-12-21 | MIT | `@fluentui/tokens` `1.0.0-alpha.25` 的 `packages/tokens/src/global/*`、`utils/shadows.ts`、`themes/web/*` |
| [compose-miuix-ui/miuix](https://github.com/compose-miuix-ui/miuix) `main` | `b316aa37fc7485c11fb3fa72fbab0ea7a4ff3aad` | 2026-12-21 | Apache-2.0 | `miuix-nav` 的 `NavDisplay.kt`、`NavTransitions.kt`（`MiuixDefault`）、`NavMotion.kt`、`NavSettleEasing.kt`、官方指南 |
| [lucide-icons/lucide](https://github.com/lucide-icons/lucide) `main` | `4b22f8baf30548409000fb1ce59d00d634ccd4b6` | 2026-12-22 | ISC（Feather 派生部分 MIT） | `README.md`、`LICENSE`、`package.json`（不整包拉图标） |
| [compose-fluent/compose-fluent-ui](https://github.com/compose-fluent/compose-fluent-ui) | 见 `SOURCES.md` | — | Apache-2.0 | Compose 侧尺寸对照（Switch 40×20、Button 32dp、Dialog / Expander / InfoBar），未整包存档 |

> 说明：`docs/UI合体规范.md` §一 记录的是 `apps/v4/registry/bases/base/ui/*.tsx`；本次按任务要求补存更完整的 `apps/v4/registry/new-york-v4/ui/`（含 `bubble.tsx` / `message.tsx` / `attachment.tsx` / `code-block.tsx` / `marker.tsx` / `trace.tsx` 等聊天解剖组件），并同时存 `style-nova.css`。两者同属 shadcn v4 registry，语义 token 命名一致。

## 适配速查表（Eta 组件 → shadcn 结构 → Fluent 数值 → Eta 落地）

「shadcn 源文件」相对 `shadcn-ui/`；「Fluent 数值来源」相对 `fluentui/`；「Eta 落地文件」相对 `app/src/main/kotlin/io/github/mangi/eta/ui/design/`。Eta 公共 token 定义在 `EtaTheme.kt`（`EtaShapes` / `EtaSpacing` / `EtaDimens` / `EtaMotion` / `EtaAlpha`），为所有组件的统一入口。

| Eta 组件 | 对应 shadcn 源文件 | Fluent 数值来源 | Eta 落地文件 |
| --- | --- | --- | --- |
| `EtaButton` | `ui/button.tsx` + `style-nova.css` (`.cn-button`) | `src/global/spacings.ts` (m=12 / l=16)、`src/global/borderRadius.ts` (borderRadiusXLarge=8px)、`src/global/durations.ts` (durationFast=150ms) | `components/EtaButton.kt` |
| `EtaIconButton` | `ui/button.tsx`、`ui/button-group.tsx` | `src/global/spacings.ts` (s=8)、`EtaDimens.touchTarget=48dp` | `components/EtaScaffold.kt` |
| `EtaTextButton` | `ui/button.tsx` (ghost / link) | `src/global/curves.ts` (curveDecelerateMax)、`src/global/durations.ts` (durationFast) | `components/EtaTextButton.kt` |
| `EtaCard` | `ui/card.tsx` | `src/global/borderRadius.ts` (borderRadiusXLarge=8 / 2XLarge=12)、`src/utils/shadows.ts` (shadow2/4) | `components/EtaCard.kt` |
| `EtaHeroCard` | `ui/card.tsx` + `ui/item.tsx` | `src/global/spacings.ts` (l=16)、`src/global/fonts.ts` (fontSizeBase500=20) | `components/EtaCard.kt` |
| `EtaDangerActionCard` | `ui/alert.tsx` (destructive) | `src/global/colors.ts` (red palette)、`src/global/borderRadius.ts` | `components/EtaDangerActionCard.kt` |
| `EtaDialog` | `ui/dialog.tsx` | `src/global/durations.ts` (durationNormal=200ms)、`src/global/curves.ts` (curveDecelerateMax)、`src/utils/shadows.ts` (shadow16) | `components/EtaDialog.kt` |
| `EtaConfirmDialog` / `EtaNoticeDialog` / `EtaSelectDialog` | `ui/alert-dialog.tsx`、`ui/dialog.tsx` | `src/global/spacings.ts` (l=16)、`src/global/borderRadius.ts` (borderRadius3XLarge=16) | `components/EtaDialog.kt` |
| `EtaBottomSheet`（EtaSheet） | `ui/sheet.tsx`、`ui/drawer.tsx` | `src/global/durations.ts` (durationSlow=300 / durationUltraSlow=500)、`src/global/curves.ts` (curveEasyEase) | `components/EtaBottomSheet.kt` |
| `EtaInputField` | `ui/field.tsx`、`ui/input.tsx`、`ui/label.tsx` | `src/global/fonts.ts` (fontSizeBase300=14 / lineHeightBase300=20)、`src/global/spacings.ts` | `components/EtaInputField.kt` |
| `EtaTextField` / `EtaTextArea` / `EtaField` | `ui/textarea.tsx`、`ui/field.tsx` | `src/global/fonts.ts`、`src/global/spacings.ts` (s=8 / m=12) | `components/EtaTextField.kt` |
| `EtaSecureTextField` | `ui/input.tsx`、`ui/input-group.tsx` | `src/global/fonts.ts`、`src/global/spacings.ts` | `components/EtaSecureTextField.kt` |
| `EtaActionTextField` | `ui/input-group.tsx`、`ui/button.tsx` | `src/global/spacings.ts` (xxs=2 / xs=4 / s=8) | `components/EtaActionTextField.kt` |
| `EtaSearchField` | `ui/input-group.tsx`、`ui/command.tsx` | `src/global/spacings.ts` (m=12)、`src/global/borderRadius.ts` | `components/EtaSearchField.kt` |
| `EtaProgress` / `EtaProgressIndicator` | `ui/progress.tsx` | `src/global/durations.ts` (durationSlow=300)、`src/global/curves.ts` (curveDecelerateMax) | `components/EtaProgress.kt` |
| `EtaSwitchItem` / `EtaSwitchIndicator` | `ui/switch.tsx` | `src/global/borderRadius.ts` (borderRadiusCircular)、`src/global/durations.ts` (durationFast=150)；尺寸 40×20 见 `SOURCES.md` Compose 对照 | `components/EtaCard.kt` |
| `EtaCheckbox` | `ui/checkbox.tsx` | `src/global/borderRadius.ts` (borderRadiusMedium=4)、`src/global/durations.ts` (durationFast) | `components/EtaCheckbox.kt` |
| `EtaTabs` | `ui/tabs.tsx` | `src/global/durations.ts` (durationFast=150)、`src/global/curves.ts` (curveEasyEase)、`src/global/spacings.ts` | `components/EtaTabs.kt` |
| `EtaBadge` | `ui/badge.tsx` | `src/global/fonts.ts` (fontSizeBase200=12 / lineHeightBase200=16)、`src/global/borderRadius.ts` (borderRadiusCircular) | `components/EtaBadge.kt` |
| `EtaChip` | `ui/badge.tsx`、`ui/toggle.tsx` | `src/global/spacings.ts` (xs=4 / s=8)、`src/global/borderRadius.ts` | `components/EtaChip.kt` |
| `EtaTooltipBox`（EtaTooltip） | `ui/tooltip.tsx` | `src/global/durations.ts` (durationFast=150)、`src/global/curves.ts` (curveDecelerateMax)、`src/utils/shadows.ts` (shadow4) | `components/EtaTooltip.kt` |
| `EtaDropdownItem` | `ui/dropdown-menu.tsx`、`ui/item.tsx` | `src/global/spacings.ts` (m=12)、`EtaDimens.itemMinHeight=52dp` | `components/EtaCard.kt` |
| `EtaDropdownItemWithSummary` | `ui/dropdown-menu.tsx`、`ui/item.tsx` | `src/global/fonts.ts` (Base300=14 / Base200=12)、`src/global/spacings.ts` | `components/EtaDropdownItemWithSummary.kt` |
| `EtaActionMenu` | `ui/dropdown-menu.tsx`、`ui/context-menu.tsx` | `src/global/spacings.ts`、`src/utils/shadows.ts` (shadow8) | `components/EtaActionMenu.kt` |
| `EtaEmptyState` | `ui/empty.tsx` | `src/global/spacings.ts` (xxl=24 / xxxl=32)、`src/global/fonts.ts` | `components/EtaEmptyState.kt` |
| `EtaInfoBar` | `ui/alert.tsx` | `src/global/colors.ts`、`src/global/borderRadius.ts` (borderRadiusLarge=6)、`src/global/spacings.ts` | `components/EtaFeedback.kt` |
| `EtaSkeleton` | `ui/skeleton.tsx` | `src/global/durations.ts` (durationUltraSlow=500；shadcn pulse 2000ms 见 `style-nova.css`) | `components/EtaFeedback.kt` |
| `EtaText` | `ui/item.tsx`、`ui/field.tsx` | `src/global/fonts.ts` (fontSizes / lineHeights / fontWeights)、`src/global/typographyStyles.ts` | `components/EtaText.kt` |
| `EtaIcon` | Lucide 线性图标规范（`lucide/README.md`） | `EtaDimens.icon=20dp` / `iconSmall=16dp`、`src/global/spacings.ts` | `components/EtaText.kt` |
| `EtaModelPickerSheet` | `ui/sheet.tsx`、`ui/select.tsx`、`ui/item.tsx` | `src/global/spacings.ts` (m=12 / l=16)、`EtaDimens.itemMinHeight=52dp` | `components/EtaModelPickerSheet.kt` |
| `EtaScaffoldPage` / `EtaContentScaffoldPage` | `ui/sidebar.tsx`、`ui/sheet.tsx` | `src/global/spacings.ts` (l=16)、`EtaDimens.topBarHeight=52dp` | `components/EtaScaffold.kt` |
| `EtaSectionHeader` | `ui/item.tsx`、`ui/separator.tsx` | `src/global/fonts.ts` (fontSizeBase300=14 / fontWeightSemibold=600)、`src/global/spacings.ts` | `components/EtaScaffold.kt` |
| `EtaDivider` | `ui/separator.tsx` | `src/global/strokeWidths.ts` (strokeWidthThin=1px) | `components/EtaDivider.kt` |
| `EtaExpandableCard` / `EtaExpandableText` | `ui/collapsible.tsx`、`ui/accordion.tsx` | `src/global/durations.ts` (durationNormal=200)、`src/global/curves.ts` | `components/EtaExpandable.kt` |
| `EtaStatusItem` / `EtaInfoItem` / `EtaNavItem` / `EtaLanguageItem` | `ui/item.tsx` | `src/global/spacings.ts`、`src/global/fonts.ts`、`EtaDimens.itemMinHeight=52dp` | `components/EtaStatusItem.kt` / `EtaCard.kt` / `EtaLanguageItem.kt` |
| `EtaRichText` | `ui/message.tsx`、`ui/bubble.tsx` | `src/global/fonts.ts`、`src/global/spacings.ts` | `components/EtaRichText.kt` |
| `EtaOverlay` / `EtaBackdrop` | `ui/dialog.tsx` (Overlay)、`ui/sheet.tsx` (Overlay) | `src/global/durations.ts` (durationFast=150)、`src/global/colors.ts` | `components/EtaOverlay.kt` / `EtaBackdrop.kt` |

### 导航转场（非组件层）

`NavDisplay` / `NavTransitions.MiuixDefault` 对应 `compose-miuix-ui/miuix` 的 `miuix-nav`：**连续栈深度由单个 `Animatable<Float>` 驱动**，`MiuixDefault` 为 `navGraphicsTransition(opaqueDepth = 1f)`，`Modal` 为 `opaqueDepth = 2f`（`miuix-nav/.../transition/NavTransitions.kt:95,118`）。Eta 侧预测返回与页面转场参考 `EtaTheme.kt` 的 `EtaMotion`、`ui/app/PredictiveBackController.kt`；仅参考 API 与动效参数，未引入 `miuix-nav` 依赖。

## 怎么查

1. 已知 Eta 组件 → 上表找 shadcn 解剖与 Fluent 数值 → 打开对应本地快照核对原文。
2. 已知 token（如 `spacingHorizontalM` / `durationFast` / `curveDecelerateMax`）→ `grep` 本目录 `fluentui/src/global/`。
3. 需要确认快照完整性 → `MANIFEST.md` 逐文件 SHA-256 与 `sha256sum` 对照。
