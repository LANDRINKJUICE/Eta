# Eta 动效规范（shadcn × Fluent 原文口径）

> 文档入口：[`UI文档索引.md`](UI文档索引.md)（2026-12-23 同步）。

> 2026-12-22 第十五轮。规则：**不自创数值**——动效参数只从两个上游抄：shadcn/ui v4 源码、Microsoft Fluent 2 motion tokens；
> 页面导航过渡直接抄 KernelSU manager：`top.yukonga.miuix.kmp.nav.core.NavDisplay`（miuix-nav，`NavDisplayEffects(cornerClipRadius = rememberNavSystemCornerRadius())`）。
> 来源：shadcn-ui/ui `apps/v4/registry/new-york-v4/ui/*.tsx`、tailwindcss theme.css、tw-animate-css；microsoft/fluentui `packages/tokens/src/global/{durations,curves}.ts`；miuix-nav 0.9.5-rc01 `NavTransitions.MiuixDefault`。

## 1. 页面导航（miuix-nav，KSU 同款）

- `NavDisplay(backStack, effects = NavDisplayEffects(cornerClipRadius = rememberNavSystemCornerRadius()), onBack)`，默认过渡 `NavTransitions.MiuixDefault`：
  - 进入页整幅从右（RTL 左）滑入；被盖页 1/4 宽视差 + 10% 渐隐；另加系统圆角裁剪（effect 层）+ 0.5 暗度 scrim。
  - 程序化 push/pop：500ms（`PROGRAMMATIC_DURATION_MILLIS`）；手势松手：临界阻尼 spring（damping 1、stiffness 146，约 500ms）；手势 1:1 跟手。
  - 全屏侧滑：`entry<T>(swipeDismiss = NavSwipeDirection.LeftToRight/RightToLeft)`。
- `EtaNavDisplay` 只是薄包装：`EtaNavKey : NavKey`、`EtaNavBackStack<T> = SnapshotStateList<T>`、`EtaNavSwipeDirection = NavSwipeDirection`。
- **页面导航的滚动/预测返回/页面转场**：全部由 miuix-nav 负责，别再手写（浮层例外见 §4）。

## 2. EtaMotion token（回落到 shadcn/Fluent）

| token | 值 | 出处 |
|---|---:|---|
| `cssDefault` | cubic-bezier(0.4,0,0.2,1) | Tailwind `transition-*` 默认 |
| `cssEase` | cubic-bezier(0.25,0.1,0.25,1) | tw-animate-css `animate-in/out` 默认 |
| `cssEaseInOut` | cubic-bezier(0.42,0,0.58,1) | shadcn Sheet `ease-in-out` |
| `dialogMs` | 200（进=出） | shadcn Dialog `duration-200` |
| `sheetOpenMs` / `sheetCloseMs` | 500 / 300 | shadcn Sheet `duration-500` / `duration-300` |
| `accordionMs` | 200 | shadcn Accordion |
| Dialog zoom | 0.95 → 1 | shadcn `zoom-in-95` |
| Progress | indicator translateX 150ms cssDefault | shadcn Progress `transition-all` |
| Input focus | border/ring 150ms cssDefault | shadcn Input `transition-[color,box-shadow]` |

Fluent 侧（已采纳）：duration 档位 50/100/150/200/250/300/400/500，curveDecelerateMid(0,0,0,1) 入场、curveAccelerateMid(1,0,1,1) 出场、
curveEasyEase(0.33,0,0.67,1) 容器；Button 按压是颜色 token 不是缩放（Eta 保留按压缩放 0.97 的触摸反馈——UI合体规范已定，别混用）。
reduced-motion：`etaMotionMs()` 按系统 ANIMATOR_DURATION_SCALE 等比缩短，0 时直接落终态（沿用）。

## 3. 落地对照（本轮）

- `EtaDialog`: 200/200ms + cssEase + fromScale 0.95。
- `EtaSheetDialog`: 500/300ms + cssEaseInOut；面板纯位移（删 `alpha = p`）。
- `EtaProgress`: `animateFloatAsState` + `graphicsLayer translationX`（不重排）。
- `EtaExpandableCard`: 200ms easeOut 展开/收起。
- `EtaInputField` / `EtaTextField`: 聚焦边框色 150ms cssDefault 过渡。
- `rememberEtaPressedColor`: 150ms cssDefault。

## 4. 浮层（Dialog / Popup）的预测返回（第十七轮）

- Dialog/Popup 是独立窗口：Compose 的 `Dialog` 用父 `CompositionContext` 继承 `CompositionLocal`，`LocalNavigationEventDispatcherOwner` 仍指到 Activity 的 dispatcher，窗口自己的返回事件会被 `DialogWrapper` 无条件回调吞掉。
- 统一做法：浮层内容里用 `ProvideEtaWindowBackOwner`（`LocalView.findViewTreeNavigationEventDispatcherOwner()` → `LocalNavigationEventDispatcherOwner` + `LocalOnBackPressedDispatcherOwner`）再 `rememberEtaPredictiveDismissState(enabled = show)`，`visual = progress * (1 - backProgress)`。
- 已覆盖：`EtaDialog`、`EtaSheetDialog`（含 `EtaBottomSheet` / `EtaModelPickerSheet` / `EtaActionMenu`）、`ChatStatsPopover`、`AgentAppShell` 的 TopBarOverflowMenu。**新浮层一律走 EtaDialog/EtaSheetDialog，不许自建 Dialog/Popup 浮层不走这套。**
- 这条是系统窗口 owner 的适配（不是自创动效）；数值仍按 §2 的 shadcn token（dialogMs 200 + cssEase + zoom 0.95）。
- 2026-12-23 同步：`ChatStatsPopover` / `AnchoredOverflowMenu` 的预测返回动画已统一到其他浮层：`visual = progress * (1 - backProgress)` 只做 `scale 0.95→1 + alpha`（不再用独有 transformOrigin / translationY）。token 面板在输入时采用先收键盘、等输入栏落稳再显示（`WindowInsets.ime==0` + 一帧）；不上浮跟随（上浮方案真机丢手势已撤）。
