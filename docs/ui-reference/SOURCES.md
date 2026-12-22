# Eta UI 上游来源总表（SOURCES）

- 拉取日期：**2026-12-22**
- 对应 Eta 提交：`feat/presets` @ `7bbbfef3894c74fb6e89052de842b5e20e5c6de8`
- 合规边界：**本目录所有上游文件只作设计 / API / 数值参考，不把外部代码拷进 GPL-3.0 的 Eta 主源码。** Eta 组件层为自建薄封装，按 shadcn 结构 + Fluent 数值在 Compose 中独立实现；若未来确需 vendor，必须先核对许可兼容性与归属声明（`docs/THIRD_PARTY_NOTICES.md`）。

## 1. shadcn-ui/ui（组件结构、解剖、语义 token 命名）

| 项 | 值 |
| --- | --- |
| 仓库 URL | <https://github.com/shadcn-ui/ui> |
| 分支 | `main` |
| commit SHA | `b37b8de86abf8da35698ac8a0249118959330ed6` |
| commit 日期 | 2026-12-18T17:48:07Z |
| 许可 | MIT（<https://github.com/shadcn-ui/ui/blob/b37b8de86abf8da35698ac8a0249118959330ed6/LICENSE.md>） |
| 存档目录 | `docs/ui-reference/shadcn-ui/` |
| 拉取内容 | `apps/v4/registry/new-york-v4/ui/` 全部 61 个 `*.tsx` + `_registry.ts`；`apps/v4/registry/styles/style-nova.css`；`LICENSE.md` |
| 文件 URL 模板 | `https://raw.githubusercontent.com/shadcn-ui/ui/b37b8de86abf8da35698ac8a0249118959330ed6/<path>` |

关键文件直链：
- <https://github.com/shadcn-ui/ui/tree/b37b8de86abf8da35698ac8a0249118959330ed6/apps/v4/registry/new-york-v4/ui>
- <https://raw.githubusercontent.com/shadcn-ui/ui/b37b8de86abf8da35698ac8a0249118959330ed6/apps/v4/registry/styles/style-nova.css>
- 与上轮规范的关系：`docs/UI合体规范.md` §一 引用 `apps/v4/registry/bases/base/ui/*.tsx`（同 commit，同 v4 registry 体系）；本次按任务补存 `new-york-v4/ui/`。

## 2. microsoft/fluentui `@fluentui/tokens`（数值规范）

| 项 | 值 |
| --- | --- |
| 仓库 URL | <https://github.com/microsoft/fluentui> |
| 分支 | `master` |
| commit SHA | `5c5f85992e8ceef8187f985a5d7fe58bd1ddc024` |
| commit 日期 | 2026-12-21T04:59:00Z |
| 包版本 | `@fluentui/tokens` `1.0.0-alpha.25`（`packages/tokens/package.json`） |
| 许可 | MIT（`packages/tokens/LICENSE`、仓库根 `LICENSE`） |
| 存档目录 | `docs/ui-reference/fluentui/` |
| 拉取内容 | `packages/tokens/src/global/{durations,curves,fonts,spacings,borderRadius,colors,colorPalette,brandColors,strokeWidths,typographyStyles,index}.ts`；`packages/tokens/src/utils/shadows.ts`；`packages/tokens/src/themes/web/{lightTheme,darkTheme}.ts`；`package.json`；`LICENSE` ×2 |
| 文件 URL 模板 | `https://raw.githubusercontent.com/microsoft/fluentui/5c5f85992e8ceef8187f985a5d7fe58bd1ddc024/<path>` |

目录差异留痕：任务列出的 `packages/tokens/src/global/shadows.ts` 在该 commit **不存在**，阴影实际定义在 `packages/tokens/src/utils/shadows.ts`（`createShadowTokens`：shadow2/4/8/16/28/64），已按实际路径存档。

## 3. miuix-nav（`NavDisplay` / `NavTransitions.MiuixDefault`）

| 项 | 值 |
| --- | --- |
| 仓库 URL | <https://github.com/compose-miuix-ui/miuix> |
| 分支 | `main` |
| commit SHA | `b316aa37fc7485c11fb3fa72fbab0ea7a4ff3aad` |
| commit 日期 | 2026-12-21T14:10:56Z |
| 许可 | Apache-2.0（仓库根 `LICENSE`） |
| 存档目录 | `docs/ui-reference/miuix-nav/` |
| 拉取内容 | `miuix-nav/src/commonMain/kotlin/top/yukonga/miuix/kmp/nav/core/NavDisplay.kt`、`transition/NavTransitions.kt`（`MiuixDefault` L95 / `Modal` L118）、`transition/NavMotion.kt`、`runtime/NavSettleEasing.kt`、`miuix-nav/build.gradle.kts`、`docs/guide/miuix-nav.md` |
| 官方在线文档 | <https://compose-miuix-ui.github.io/miuix/guide/miuix-nav> |
| 文件 URL 模板 | `https://raw.githubusercontent.com/compose-miuix-ui/miuix/b316aa37fc7485c11fb3fa72fbab0ea7a4ff3aad/<path>` |

KernelSU 关系核实：`top.yukonga.miuix.kmp.nav.core.NavDisplay` / `NavTransitions.MiuixDefault` **不在 KernelSU 仓库**；KernelSU 是 miuix 的下游消费者（见 [tiann/KernelSU@f261dc4](https://github.com/tiann/KernelSU/commit/f261dc4a3dc3f137ebbf38cd1fcbd06d2858c494) `manager: bump miuix from 0.9.0 to 0.9.1`，KernelSU `main` HEAD `dc48a9d7b929957d5d0204390aaa1d4f6e37f8e6`）。故上游按真实来源 `compose-miuix-ui/miuix` 存档，KernelSU 仅作关联链接，不编造其内存在 NavDisplay 源文件。

## 4. lucide-icons/lucide（线性图标说明）

| 项 | 值 |
| --- | --- |
| 仓库 URL | <https://github.com/lucide-icons/lucide> |
| 分支 | `main` |
| commit SHA | `4b22f8baf30548409000fb1ce59d00d634ccd4b6` |
| commit 日期 | 2026-12-22T11:39:47Z |
| 许可 | ISC（`LICENSE`，其中 Feather 派生图标为 MIT） |
| 存档目录 | `docs/ui-reference/lucide/` |
| 拉取内容 | `README.md`、`LICENSE`、`package.json`（按任务要求不整包拉 icons 数据） |
| 图标目录 | <https://lucide.dev/icons/> |

## 5. 其他在 `docs/UI合体规范.md` 中引用的来源（本轮未整包存档）

| 来源 | URL | 许可 | 说明 |
| --- | --- | --- | --- |
| compose-fluent/compose-fluent-ui | <https://github.com/compose-fluent/compose-fluent-ui> | Apache-2.0 | Compose 侧组件尺寸对照（Switch 40×20、Button 32dp 高、Dialog / Expander / InfoBar）；规范中已记数值，未整包存档，commit SHA 以 `docs/UI合体规范.md` 与上游 tag 为准 |
| rikkahub/rikkahub | <https://github.com/rikkahub/rikkahub> | AGPL-3.0 | **明确不抄代码**，仅视觉参考；与 GPL-3.0 主源码不兼容 |

## 校验

所有 91 个上游存档文件的字节数与 SHA-256 见 `MANIFEST.md`；各目录 `SOURCE.md` 另保留包级来源摘要。


## 2026-12-22 全量补全（shadcn v4，同一 commit b37b8de86abf8da35698ac8a0249118959330ed6）

- `apps/v4/registry/bases/aria/ui/` 62 文件、`bases/base/ui/` 65、`bases/radix/ui/` 64、`bases/ui-sdk/ui/` 63（共 254）
- `apps/v4/registry/styles/` 8 个 theme CSS（style-{vega,nova,maia,lyra,mira,luma,sera,rhea}.css）
- `apps/v4/content/docs/components/` 203 个组件文档 (.mdx)

全量 530/530 已核对，见 COMPLETENESS.md。
