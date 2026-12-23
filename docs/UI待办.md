# Eta UI 待办 / 未完成清单（2026-12-23 记）

> 用户要求记录未完成项，后续接着做。每条带来源；完成一项就删一条并写进 `Eta改动说明.md`。
> 规则：不破坏原有功能、禁止自创、照 shadcn/Fluent 原文、改完子代理审查。

## A. 交互 / 组件

- **`EtaToast` 未实现**：仓库仍有大量 `Toast.makeText`；需照 shadcn Sonner/Toast 做单 Toaster 模型，再逐步替换（r19 A9）。
- **`EtaTooltip` 锚点按压缩放反馈**未接统一 `rememberEtaPressScale`（r19 复核）。
- **4 处裸 clickable 一致性尾项**：`ConversationPanePanel` 会话行「更多」、`CharacterHero` 描述文本、`PresetScreen` 行 selectable、`ModelProviderListScreen` 行 combinedClickable（r19 verify）。
- **Popup 缺 `dismissOnBackPress=false`** 的旧项需按当前实现重新核对（EtaDialog/EtaTooltip/ChatStatsPopover 已有各自方案；以实际为准，避免旧 backlog 过时）。
- **r19 A 级剩余**：`EtaMotion` 旧 Emil token 残留清理（fast/normal/press/hover 等仍多处消费）；`EtaDialog` 当前 200ms 与 shadcn 现行 style-nova 100ms 的取舍；`EtaButton` 文档/实际视觉高 36dp 校准；`EtaTabs` 尺寸/阴影；`EtaActionMenu` 焦点高亮；`SpeechControls` 自创 spring/时长；`EtaExpandable` 420ms vs accordion 200ms；`EtaDropdownItemWithSummary` 背景等。
- **B 级一致性**：`EtaCheckbox` 勾号自创时长、`EtaCard` 的 EtaHeroCard 32dp 图标、3 处 alpha 0.94 瞬变按压、4 处裸 toggleable、role 语义、pulse/shimmer 时长、pager vs swipeDismiss 契约。

## B. 输入框 / 浮层

- **token 面板**：当前采用退而求其次——输入时点圆环先 `focusManager.clearFocus()+keyboard.hide()`，等 `WindowInsets.ime==0` + 一帧后显示；不能在输入框上浮时跟随（`focusable=false` + navigationevent 方案真机丢手势，已撤回 `6b8f3bf5`）。后续若要上浮跟随需找可靠手势方案（不破坏预测返回）。
- **输入框**：`EtaInputGroup`（96dp 单玻璃容器，快捷入口 block-start LazyRow 不锁宽）已定；后续加更多快捷入口只加 item，不改结构。
- **预测返回**：`ChatStatsPopover` / `AnchoredOverflowMenu` 已统一为 `scale 0.95→1 + alpha`（去掉独有 transformOrigin/slide）；新浮层按 `Eta动效规范.md` §4。

## C. 性能 / 工程

- **Baseline Profile 未做**：无 baselineprofile 模块/Macrobenchmark；首进冷启动仍靠 ART JIT（r22 调研第 4 条）。
- **LazyLayoutCacheWindow**：Compose 1.13 稳定后参数迁到 LazyColumn；待确认运行时版本再接入（r22 调研第 3 条）。
- **`computedStateOf`**：Compose Runtime 1.13 新推荐；待确认依赖版本后替换轻量 `derivedStateOf`（r22 调研第 6 条）。
- **`@Immutable/@Stable` 复核**：仅对「Lazy + 大数据集/深层集合」移除，别全局动（r22 第 7 条）。
- **`onGloballyPositioned` → `onLayoutRectChanged`/`onVisibilityChanged`**：`AgentAppShell`、`ChatImageViewer`、`ChatMessageItem`、`GeneratedImageMessageCard`、`SiteCardMessageCard`、`AgentChatInputBar` 等待逐点评估（r22 第 9 条）。
- **站点页首帧性能**：r23 的逐站预热/逐行 lazy 造成首帧闪+掉帧，已回退 `SitesScreen/SiteDetailScreen` 到 7bbbfef3；需要 Perfetto 证据后重做（不可再猜）。
- **聊天输入栏 / 侧栏 Haze 玻璃**：已做；后续若改结构，保持 `etaHazeBlur` source/effect 同层，不叠二次 tint。

## D. 文档 / 规范

- `docs/ui-reference/` 每月 1 日 09:00 自动提醒更新（`UPDATE.md`、`update_upstream.py --check`；schedule id `schedule-8e329e4f-9808-4f19-9eb4-133eab393bcf`）。
- 旧 UI 文档已清理：`UI_COMPONENTS.md`、`UI重做方案.md`、`Radium风格规范.md` 已删；现行入口见 `docs/UI文档索引.md`。
