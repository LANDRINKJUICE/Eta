# Eta UI 合体规范：shadcn 结构 × Fluent 标准

> **Eta UI 总则（2026-12-22 第十七轮用户定稿，最高优先）**
> 1. **极致工整美学**：对齐第一——同一列表的图标尺寸、文字起点、垂直中线、左右 padding 必须一模一样，整整齐齐、板板正正。
> 2. **不必要的文字摘要不要**：能一个词说清就不写解释句；删废话文案、删多余摘要。**排版工整高于一切**：图标/文字/网格对齐必须严格一致，不齐不准过（见 §布局契约）。
> 3. **中性色为主、不是全部去色**：以 shadcn/ui neutral 规范为底（大部分中性灰）；该有的强调色要有——用户选的 accent、主要操作/选中/状态用语义色做局部点缀，别把颜色改没，也别乱改整套配色规范。
> 4. **一套全局规范**：外观主题是全局唯一主题源（EtaTheme）；所有页面/浮层消费同一 token，不许各页自造。
> 5. **一切照 shadcn/ui + Fluent 原文抄，不自创**：交互、动效、组件解剖都有出处；见 docs/Eta动效规范.md。规则越少越硬。
> 6. **每个改动交子代理全盘审查**：不只看编译，要看逻辑冲突（同属性双动画、同手势双处理器、同事件双反馈）。

> 2026-12-20 决定：Eta 新 UI 不单独选 Fluent 或 shadcn，而是把两边的标准合起来。
> 结构、组件解剖、语义 token 命名抄 shadcn/ui；色值、字阶、间距、圆角、描边、阴影、动效抄 Fluent UI v9。
> 画布原型：`合体 · 设置 浅色/深色`、`合体 · 对话 浅色/深色`、`合体 · 组件 浅色/深色`（id 见文末）。

## 一、来源（都已从 GitHub / npm 拉过源码）

| 来源 | 许可 | 抄什么 |
| --- | --- | --- |
| [shadcn-ui/ui](https://github.com/shadcn-ui/ui) · `apps/v4/registry/bases/base/ui/*.tsx`、`apps/v4/registry/styles/style-nova.css` | MIT | 组件清单、组件解剖（Button / Card / Item / Switch / Input / Field / Tabs / Dialog / Sheet / Badge / Empty / Kbd / Bubble / Message / Trace / Code Block / Attachment / Marker 等）、语义 token 命名 |
| [microsoft/fluentui](https://github.com/microsoft/fluentui) · `@fluentui/tokens` 1.0.0-alpha.25 `webLightTheme` / `webDarkTheme`（brandWeb） | MIT | 色板、语义色、字阶、间距、圆角、描边、阴影、动效 |
| [compose-fluent/compose-fluent-ui](https://github.com/compose-fluent/compose-fluent-ui) | Apache-2.0 | Compose 侧组件对照：Switch 40×20、Button 32dp 高、Dialog / Expander / InfoBar 的尺寸与状态 |
| [lucide-icons/lucide](https://github.com/lucide-icons/lucide) | ISC | 线性图标（20dp，线宽 1.6，按钮内 16dp） |

> **完整存档见 `docs/ui-reference/README.md`**（2026-12-22 第二十三轮冻结：shadcn v4 `new-york-v4/ui/` 全套 61 个 `*.tsx` + `style-nova.css`、Fluent `@fluentui/tokens` 1.0.0-alpha.25 数值源、miuix-nav `NavDisplay`/`NavTransitions.MiuixDefault`、Lucide 说明；含 commit SHA、逐文件 SHA-256 与 Eta 组件适配速查表）。

**不要抄**：`rikkahub/rikkahub`（AGPL-3.0）的代码只能看视觉，不能拷进 GPL-3.0 的 Eta。
**Compose 落地**：组件层自建薄封装，Fluent Compose 只作参考/挑着 vendor；不要整套依赖它的主题，否则和 Eta 的玻璃、Monet、纯黑设置打架。

## 二、合并规则

1. **结构用 shadcn**：分组卡片（默认无内线、无外框，靠 card/canvas 色阶与圆角分组；`EtaDivider` 用 α .55 的 `divider` token，非必要不用）、`Item` 行、`Bubble/Message/Trace` 聊天解剖、`Button` 六种变体、`Field` 的 label/description/error。
2. **数值用 Fluent**：颜色取 Fluent 官方 token，字阶用 Fluent type ramp，间距用 Fluent spacing，圆角用 Fluent radius scale，描边 1px，阴影用 Fluent shadow2/4/8/16。
3. **配色走 shadcn/ui neutral（2026-12-21 第十轮）**：纯中性灰阶，不掺蓝绿，也不再“统一降饱和成灰蓝”——那是上一轮被用户否掉的脏灰方案。默认强调色就是 neutral 的黑/白；用户选了强调色才从 seed 推导，且 `fromSeed` **不预先洗淡 seed**，只在对比度不够时朝黑/白走最小步长（浅色压深托住近白字、深色提亮托住近深字）。
   - 按钮/徽标填充 = `primary`（浅 `#171717` / 深 `#E5E5E5`）；
   - 填充上的文字 = `primaryForeground`（浅 `#FAFAFA` / 深 `#171717`）；
   - 文字/链接/图标 = `brandForeground`；
   - 开关/复选/滑杆 = `brandCompound`，其上的滑块/勾 = `onCompound`。
4. **圆角**：shadcn `radius = 0.625rem`（10dp）派生：`sm 4`（Checkbox）/ `md 8`（按钮、输入、选择）/ `lg 10`（卡片）/ `xl 14`（对话框、底部面板）/ `chatBubble`（用户气泡 14dp + 右下 4dp 收角）/ `sheetTop` 14 / `full`（开关、徽标、头像、发送按钮）。
5. **控件高度**：Fluent 32dp 视觉高度（sm 28 / lg 36）；Android 触控热区 ≥48dp 由行/外层保证，不靠放大视觉控件。
6. **玻璃/模糊质感（第十轮重做）**：真模糊用 Haze 2.0.0（`haze` + `haze-blur`）。`Modifier.etaHazeBlur(hazeState, shape, blurRadius)` 走 `HazeInput.Sources`，tint 取 `EtaColors.hazeTint`（浅 20% 白 / 深 22% 黑），更高会把模糊盖死成灰块。当前接入点：Home 顶栏 + 聊天输入栏共用壳层 `rememberHazeState()`（经 `LocalHomeHazeState` 下发，消息流 `hazeSource`；顶栏内容叠放、内容先画顶栏后画）。`progressiveBlurEnabled` 开关真正控制「模糊 / 实底渐变」。浮层/菜单/卡片**不用 Haze 玻璃**（Popup 独立 window 用不了 Haze；锁定 popup 用 `etaPopoverSurface(background = popover.copy(alpha=.93f))` + `EtaPopupScrim` 的半透明玻璃感）：`etaPopoverSurface`（实底 `popover` + 1px `border`）、`etaSubtleSurface`（行内 `muted` 底 + `borderSubtle`）、`EtaCard`（实底 `card` + 1px `border`，无阴影）。旧的 `glass/glassBorder/glassHighlight` token 与 `etaGlassSurface` 已删除。

## 三、语义色 token（浅色 / 深色，shadcn neutral 实值）

| token | 浅色 | 深色 |
| --- | --- | --- |
| `background` | `#FFFFFF` | `#0A0A0A` |
| `foreground` | `#0A0A0A` | `#FAFAFA` |
| `card` | `#FFFFFF` | `#171717` |
| `popover` | `#FFFFFF` | `#171717` |
| `primary` | `#171717` | `#E5E5E5` |
| `primaryHover` | `#2E2E2E` | `#F5F5F5` |
| `primaryPressed` | `#0A0A0A` | `#D4D4D4` |
| `primaryForeground` | `#FAFAFA` | `#171717` |
| `primarySubtle` | `#F5F5F5` | `#262626` |
| `secondary` / `muted` / `accent` | `#F5F5F5` | `#262626` |
| `secondaryPressed` | `#E5E5E5` | `#3F3F3F` |
| `mutedForeground` | `#737373` | `#A1A1A1` |
| `destructive` / subtle / border | `#B42318` / `#FEF3F2` / `#F3C6C3` | `#F97066` / `#2A1616` / `#5A2A26` |
| `success` / subtle / border | `#1F6B4A` / `#F1F7F4` / `#C3E0D2` | `#6ECFA3` / `#12241C` / `#24543C` |
| `warning` / subtle / border | `#8A6516` / `#FBF6E9` / `#E8D9B0` | `#E0B65A` / `#2A2213` / `#5A4A1F` |
| `border` | `#E5E5E5` | `#1FFFFFFF`（12% 白） |
| `borderSubtle` | `#EDEDED` | `#14FFFFFF`（8% 白） |
| `input` | `#D4D4D4` | `#26FFFFFF`（15% 白） |
| `outlineBorder` | `#A3A3A3` | `#737373` |
| `ring` | `#737373` | `#737373` |
| `disabled` / `disabledBackground` | `#8A8A8A` / `#F5F5F5` | `#7A7A7A` / `#262626` |
| `scrim` | `#66000000`（40%） | `#99000000`（60%） |

对比度：`EtaAccentTest` 守 `primary/primaryForeground ≥ 4.5`、`brandForeground` 对 card/canvas ≥ 4.5、
`primarySubtleForeground` 对 subtle ≥ 4.5、`onCompound` 对 compound ≥ 3、`ring` 对 canvas ≥ 4.5。
`pureBlack` 只覆盖深色的 `background` / `card` / `popover` / 边框与 input。

## 四、字阶（Fluent type ramp）

| 角色 | 字号/行高/字重 | 用途 |
| --- | --- | --- |
| `title2` | 28/36 · 600 | 设置等页面标题 |
| `title3` | 24/32 · 600 | 二级页标题 |
| `subtitle1` | 20/28 · 600 | 对话框标题 |
| `subtitle2` | 16/22 · 600 | 卡片标题 |
| `body2` | 16/22 · 400 | 聊天气泡正文 |
| `body1Strong` | 14/20 · 600 | 列表项标题、按钮 |
| `body1` | 14/20 · 400 | 普通正文 |
| `caption1Strong` | 12/16 · 600 | 分组标签 |
| `caption1` | 12/16 · 400 | 行说明、时间、统计 |
| `caption2` | 10/14 · 400 | 极小标签 |

字体：`Segoe UI` 栈（Android 上回落系统中文），代码用现有 `JetBrains Mono`；不随包 Segoe，也不引 Inter。

## 五、间距 / 圆角 / 描边 / 阴影 / 动效

- 间距：Fluent `2 / 4 / 6 / 8 / 10 / 12 / 16 / 20 / 24 / 32`；页面左右 16（`EtaDimens.pageHorizontalPadding`，`EtaSectionHeader` 文本起点同此值），分组间距 20–24，卡片内边距 16（`EtaDimens.cardContentPadding`），行内图标-文字 12。
- 热区：所有可点控件外层 ≥48dp（`EtaDimens.touchTarget`），按压缩放 0.97 只作用于内层视觉（`rememberEtaPressScale`），按压底色走 150ms 过渡（`rememberEtaPressedColor`），不瞬变。
- 圆角：`4 / 8 / 10 / 14 / 9999`（见上）。
- 描边：1px（`border` / `borderSubtle` / `input`）；按钮描边用 `outlineBorder`（比 `input` 深，深色下也要能看出边界）；焦点 2px `ring`；输入框聚焦只把边框换成 `ring`，不再叠第二层 ring。
- 阴影：卡片不加阴影（实底 + 1px 边框）；对话框/面板 `dialogShadow`；气泡与菜单 `cardShadow`，阴影形状必须与裁切形状一致。
- 动效（第十轮按 emil-design-eng 重定）：color 150 / press 120 / hover 150 / page 260 / pop 220 / open 300 / close 150 / stagger 30 ms；
  `easeOut = cubic-bezier(0.23,1,0.32,1)`、`easeIn = cubic-bezier(0.4,0,1,1)`、`easeBack = easeOut`（去过冲）；
  `snappy() 0.85/600`、`settle() 1f/320`、`layout() 1f/420`；按压 0.97 缩放（缩放只作用于内层视觉，不缩热区）、
  退出比进入快、系统动画半速按 `etaMotionMs()` 等比缩短、缩放为 0 直接落终态。
  **2026-12-22 第十六轮起以 `docs/Eta动效规范.md` 为准：动效数值照 shadcn/ui 原文 + Fluent 2 motion tokens（不自创）；本段旧 emil 数值作废仅留档。**

## 六、组件清单（两边合体后的 Eta 组件）

| Eta 组件 | shadcn 解剖 | Fluent 标准 |
| --- | --- | --- |
| `EtaButton` | 五变体：primary / secondary / outline / ghost / destructive | 40dp 视觉高（32+8）、48dp 热区、8dp 圆角、14/20 600、按压缩放 0.97、焦点 2px |
| `EtaCard` | 分组卡、header/title/description/content/footer | 8dp 圆角、1px `border`、footer `muted` + 顶线 |
| `EtaItem` | Item / ItemMedia / ItemContent / ItemTitle / ItemDescription / ItemActions | 52dp 最小高、20dp 图标、14/20 600 标题、12/16 说明、发丝线 |
| `EtaSwitch` | Switch 根 + thumb | 40×20、轨道 1px `muted-foreground` 边、thumb 18、选中 `brand-compound`、thumb `on-compound` |
| `EtaCheckbox` / `EtaRadio` | Checkbox / RadioGroup | 16dp、4dp 圆角、选中 `brand-compound` + `on-compound` 勾 |
| `EtaInput` / `EtaTextarea` / `EtaField` | Input / Textarea / Field（label、description、error） | `background` 白底、8dp 圆角、1px `input` 边、聚焦换 `ring` |
| `EtaSelect` | Select / Combobox | 32dp 高、6dp 圆角、14dp chevron |
| `EtaTabs` | Tabs list + trigger | 32dp 高、3dp 内边距、8dp 圆角、选中卡面 + shadow2 |
| `EtaBadge` | Badge 六变体 | 20dp 高、full 圆角、12/16 600 |
| `EtaDialog` | Dialog header/title/description/footer | 14dp 圆角、shadow16、footer 无底色横条、按钮右对齐 |
| `EtaSheet` | Sheet 底部面板 | 顶部 14dp 圆角、handle 32×4、`EtaSheetDialog` 统一进出场与预测返回 |
| `EtaInfoBar` / `EtaToast` | Toast / Alert | Fluent InfoBar 语义色 + 图标 |
| `EtaMenu` / `EtaTooltip` | DropdownMenu / Tooltip | 32dp 行、4dp 行圆角；Tooltip 反色 |
| `EtaMessage` / `EtaBubble` | Message / Bubble（default / muted / ghost） | 气泡 12dp 圆角、16/22、用户主色气泡、助手 ghost |
| `EtaTrace` | Trace + 折叠头 | Fluent Expander 行 + 代码块 |
| `EtaCodeBlock` | Code Block（header/body/copy） | `muted` 底、6dp 圆角、12/18 mono |
| `EtaAttachment` | Attachment（media/title/description/action） | 8dp 圆角、40dp 图标块 |
| `EtaMarker` | Marker（分隔线 + 文案） | 12/16 muted |
| `EtaEmpty` | Empty | 48dp 圆形图标底、标题 + 说明 + 按钮 |
| `EtaProgress` / `EtaSpinner` / `EtaSkeleton` | Progress / Spinner / Skeleton | `brand-compound` 指示色 |
| `EtaAvatar` / `EtaKbd` / `EtaSeparator` | Avatar / Kbd / Separator | 32/40dp、20dp kbd、1px 线 |

## 七、Compose 落地规则

1. 先落 `ui/design/EtaTokens.kt`：上表语义色（浅/深）、字阶、间距、圆角、描边、阴影、动效；接入 `AppearanceSettings` 的 Monet / 强调色 / 纯黑。
2. 组件放 `ui/design/components/`，只消费 token；**禁止裸 `Color(0x…)` 和裸 dp**（写成契约脚本）。
3. 页面只 import `ui/design/components`，不直接 import Miuix；玻璃和 TopLayer 包进 `EtaGlass` 适配层。
4. 触控热区 ≥48dp；焦点可见；浅色/深色各跑一遍对比度；字体缩放 200% 不裁切。
5. 迁移顺序：设置 → 会话预设 → 首页/对话 → 其余 90 个 screen；旧 Miuix 冻结但暂留，引用清零后删依赖。

## 八、画布对照

| 页面 | 画布 id |
| --- | --- |
| 合体 · 设置 浅色 | `page-merged-settings-light` |
| 合体 · 设置 深色 | `page-merged-settings-dark` |
| 合体 · 对话 浅色 | `page-merged-chat-light` |
| 合体 · 对话 深色 | `page-merged-chat-dark` |
| 合体 · 组件 浅色 | `page-merged-components-light` |
| 合体 · 组件 深色 | `page-merged-components-dark` |

组件页底部标注了标准来源；本机没装 Chrome，画布审阅截图跑不了，视觉验收以用户在画布上实际查看为准。

## 九、实现状态（2026-12-20）

- 已落 token：`app/src/main/kotlin/io/github/mangi/eta/ui/design/EtaTheme.kt`
  （`EtaColors` / `EtaTypography` / `EtaShapes` / `EtaSpacing` / `EtaDimens` / `EtaMotion` /
  `EtaAccentPalette` / `EtaTheme`）。
- 已落组件：`ui/design/components/` —— `EtaScaffoldPage` / `EtaPageHeader` / `EtaSectionHeader` /
  `EtaIconButton` / `EtaCard` / `EtaNavItem` / `EtaSwitchItem` / `EtaInfoItem` / `EtaDropdownItem` /
  `EtaSwitchIndicator` / `EtaButton` / `EtaDialog` / `EtaConfirmDialog` / `EtaSelectDialog` /
  `EtaLanguageItem` / `EtaText` / `EtaIcon`。
- 已迁移页面：`SettingsScreen`、`AppearanceSettingsScreen`。
- 2026-12-20 追加：`ConversationTitleSettingsScreen`、`AssistantOverlaySettingsScreen` 迁到新 UI，
  新增 `EtaModelPickerSheet`（替代 `GlassBottomSheet + OptionalModelPickerContent`）；`ui/screens/settings/`
  四页已全量新 UI。
- 未迁移：其余 90+ screen 仍用 Miuix；旧组件留给旧页面，等引用清零再删依赖。
- 约束：组件层不直接写 `Color(0x…)` / `dp`（全部走 token）；`EtaTheme` 挂在 `AgentAppTheme`
  的 `MiuixTheme` 内层；新增 `EtaAccentTest` 守住强调色对比度。

### 全量来源清单（从官方仓库拉取）

**shadcn/ui base-nova 全量组件（apps/v4/registry/bases/base/ui + style-nova.css）**：
Accordion、Alert、Alert Dialog、Aspect Ratio、Attachment、Avatar、Badge、Breadcrumb、Bubble、Button、
Button Group、Calendar、Card、Carousel、Chart、Checkbox、Code Block、Collapsible、Combobox、Command、
Context Menu、Data Table、Date Picker、Dialog、Direction、Drawer、Dropdown Menu、Empty、Field、
Hover Card、Input、Input Group、Input OTP、Item、Kbd、Label、Marker、Menubar、Message、Message Scroller、
Native Select、Navigation Menu、Pagination、Popover、Progress、Questionnaire、Radio Group、Resizable、
Scroll Area、Select、Separator、Sheet、Sidebar、Skeleton、Slider、Spinner、Switch、Table、Tabs、Textarea、
Toast、Toggle、Toggle Group、Tooltip、Trace、Typography。

**Fluent UI v9 组件/模式（对照 @fluentui/react-components 与 compose-fluent-ui）**：
Button、ToggleSwitch、TextBox、ComboBox、Dialog、InfoBar、Expander、ProgressBar、ProgressRing、
Tooltip、Menu、NavigationView、ListItem、Card、Badge、Avatar、Checkbox、Radio、Slider、SpinButton、
TabList、Toast、Spinner、Skeleton、Field、Text、Textarea。

**已落代码（本轮）**：`EtaText`、`EtaIcon`、`EtaScaffoldPage`、`EtaPageHeader`、`EtaSectionHeader`、
`EtaIconButton`、`EtaCard`、`EtaNavItem`、`EtaSwitchItem`、`EtaInfoItem`、`EtaDropdownItem`、
`EtaSwitchIndicator`、`EtaButton`、`EtaDialog`、`EtaConfirmDialog`、`EtaSelectDialog`、
`EtaLanguageItem`、`EtaModelPickerSheet`、`EtaModifiers`。
2026-12-20 第二批：`EtaTextButton`、`EtaBadge`、`EtaChip`、`EtaEmptyState`、`EtaProgressIndicator`、
`EtaProgress`、`EtaDivider`、`EtaTabs`、`EtaActionMenu`、`EtaCheckbox`、`EtaTextField`、
`EtaTextArea`、`EtaField`、`EtaContentScaffoldPage`、`EtaNoticeDialog`。
已迁移页面追加：`SystemEnhanceScreen`、`PermissionHealthScreen`、`AgentSkillsScreen`、
`SkillSwitchRow`、`AgentMemoryScreen`（commit `22222387`）；`ui/screens/presets/` 10 个文件全量迁移
（`EtaExpandableCard` / `EtaExpandableText` / `EtaHeroCard`，commit `ed3228e1`）。
2026-12-20 追加：`providers` 9 个 UI 文件与 `voice` 9 个 UI 文件全量迁移；新增 `EtaInputField`、
`EtaSecureTextField`、`EtaBottomSheet`、`EtaDropdownItemWithSummary`、`EtaStatusItem`。
2026-12-20 第三批：chat/pane/home、terminal、characters、capabilities、scheduled、browser、tools、
sites、imagegen、subagent、mcp、backup 共 56 个文件迁到 Eta UI；新增 `EtaActionTextField` / `EtaRichText`。
**画布原型（合体 · 组件 浅色/深色）**：已把 Button/Card/Item/Switch/Checkbox/Radio/Slider/Tabs/Badge/
Kbd/Avatar/Input/Field/Textarea/Select/Bubble/Message/Trace/Code Block/Attachment/Marker/InfoBar/
Toast/Progress/Skeleton/Spinner/Empty/Dialog/Sheet/Menu/Tooltip 的形态画全，后续按表逐个落 Kotlin。
**2026-12-21 第四批**：共享/壳层全量迁到 Eta UI（ui/components、ui/markdown、ui/navigation、ui/app、agent overlay/voice）；新增 EtaBackdrop/EtaTopBarDefaults/EtaPopupPositionProvider/EtaTooltip/EtaNav/EtaAvatarPalette/EtaNavDisplay；删 11 个无引用旧组件。全仓 Miuix 只剩 AgentAppTheme.kt 的 9 行桥接根。

**未落代码**：其余 shadcn 全量组件按上表排期；不一次性造无人调用的空壳（项目硬约束：新增符号必须有调用者）。

## 布局契约（自动门禁，2026-12-22 第十八轮）

- `app/src/test/.../ui/components/UiLayoutContractTest.kt` 扫全部 Kotlin 源码：`startAction = { EtaIcon(...) }` 必须自带 `padding(end = EtaSpacing.m)`（行内图标-文字 12dp，规范 §五）；0 间距、低于 token 的 xs/s 均判失败、CI 单测直接挂。
- 已封装的图标 helper（SettingsIcon / ProviderBrandIcon / ProviderIcon / PresetIcon / StatusDot / SiteAvatar / CapabilityRadio）自带间距，白名单放行。
- 原则：**布局文字图标不整齐不能过**。新增列表行图标必须先过这条契约。
