# Eta UI 合体规范：shadcn 结构 × Fluent 标准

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

**不要抄**：`rikkahub/rikkahub`（AGPL-3.0）的代码只能看视觉，不能拷进 GPL-3.0 的 Eta。
**Compose 落地**：组件层自建薄封装，Fluent Compose 只作参考/挑着 vendor；不要整套依赖它的主题，否则和 Eta 的玻璃、Monet、纯黑设置打架。

## 二、合并规则

1. **结构用 shadcn**：分组卡片（默认无内线、无外框，靠 card/canvas 色阶与圆角分组；`EtaDivider` 用 α .55 的 `divider` token，非必要不用）、`Item` 行、`Bubble/Message/Trace` 聊天解剖、`Button` 六种变体、`Field` 的 label/description/error。
2. **数值用 Fluent**：颜色取 Fluent 官方 token，字阶用 Fluent type ramp，间距用 Fluent spacing，圆角用 Fluent radius scale，描边 1px，阴影用 Fluent shadow2/4/8/16。
3. **配色走中性低饱和（2026-12-21 全局整改）**：主色/品牌色用中性石板灰阶（浅 `#44515E` / 深 `#5C6975`），语义色全部去饱和（success `#4C6B57`、warning `#7A6440`、destructive `#8C4444`；深色 `#9BB6A4/#C2AE86/#C99A9A`）。用户偏好中性、低饱和；强调色仍由 `AppearanceAccentColor`/Monet 推导，`EtaAccentPalette.fromSeed` 会先把 seed 去饱和 55%。以下为 Fluent 语义映射（数值已按低饱和改）：
   - 按钮/徽标填充 = `colorBrandBackground`（浅 `#0F6CBD` / 深 `#115EA3`）；
   - 文字/链接/图标 = `colorBrandForeground1`（浅 `#0F6CBD` / 深 `#479EF5`）；
   - 开关/复选/滑杆 = `colorCompoundBrandBackground`（浅 `#0F6CBD` / 深 `#479EF5`）；
   - 填充上的文字/滑块 = `colorNeutralForegroundOnBrand` 或 `colorNeutralForegroundInverted`（浅白 / 深 `#242424`）。
   - 强调色仍由 Eta 现有 `AppearanceAccentColor` / Monet 推导，不写死；浅色用深一档、深色用亮一档。
4. **圆角**：Fluent 官方 scale，映射到 shadcn 名称：`sm 4`（Checkbox）/ `md 6`（按钮、输入、选择）/ `lg 8`（卡片）/ `xl 12`（对话框、底部面板）/ `full`（开关、徽标、头像、发送按钮）。
5. **控件高度**：Fluent 32dp 视觉高度（sm 28 / lg 36）；Android 触控热区 ≥48dp 由行/外层保证，不靠放大视觉控件。
6. **玻璃/模糊质感**：`EtaColors.glass/glassBorder/glassHighlight` + `Modifier.etaGlassSurface`（半透明底 + 高光描边）；EtaCard、EtaDialog、EtaActionMenu、EtaBottomSheet、EtaModelPickerSheet 已统一用玻璃表面。列表行背景透明，让玻璃透出；不给整页铺玻璃。

## 三、语义色 token（浅色默认，深色同一组角色）

| token | 浅色 | 深色 | Fluent 对应 |
| --- | --- | --- | --- |
| `background` | `#F5F5F5` | `#1F1F1F` | `colorNeutralBackground3` / `colorNeutralBackground2` |
| `foreground` | `#242424` | `#FFFFFF` | `colorNeutralForeground1` |
| `card` | `#FFFFFF` | `#292929` | `colorNeutralBackground1` |
| `popover` | `#FFFFFF` | `#333333` | `colorNeutralBackground1` / `colorNeutralCardBackground` |
| `primary` | `#44515E` | `#5C6975` | colorBrandBackground（中性低饱和） |
| `primary-hover` | `#37424D` | `#67747F` | colorBrandBackgroundHover |
| `primary-pressed` | `#2A333C` | `#4A545D` | colorBrandBackgroundPressed |
| `primary-foreground` | `#FFFFFF` | `#FFFFFF` | `colorNeutralForegroundOnBrand` |
| `primary-subtle` | `#EBF3FC` | `#082338` | `colorBrandBackground2` |
| `brand-foreground` | `#0F6CBD` | `#479EF5` | `colorBrandForeground1` |
| `brand-compound` | `#0F6CBD` | `#479EF5` | `colorCompoundBrandBackground` |
| `on-compound` | `#FFFFFF` | `#242424` | `colorNeutralForegroundInverted` |
| `secondary` / `muted` / `accent` | `#F0F0F0` | `#333333` | `colorNeutralBackground4` / `colorNeutralBackground6` |
| `muted-foreground` | `#616161` | `#ADADAD` | `colorNeutralForeground3` |
| `destructive` | `#B10E1C` | `#E37D80` | `colorStatusDangerForeground1`；深色改用 `colorPaletteRedForeground1` 过 AA |
| `destructive-subtle` | `#FDF3F4` | `#3B0509` | `colorStatusDangerBackground1` |
| `destructive-border` | `#EEACB2` | `#C50F1F` | `colorStatusDangerBorder1` |
| `success` / `success-subtle` | `#0E700E` / `#F1FAF1` | `#54B054` / `#052505` | `colorStatusSuccessForeground1` / `colorStatusSuccessBackground1` |
| `warning` / `warning-subtle` | `#BC4B09` / `#FFF9F5` | `#FAA06B` / `#4A1E04` | `colorStatusWarningForeground1` / `colorStatusWarningBackground1` |
| `border` | `#E0E0E0` | `#525252` | `colorNeutralStroke2` |
| `border-subtle` | `#F0F0F0` | `#3D3D3D` | `colorNeutralStroke3` |
| `input` | `#D1D1D1` | `#666666` | `colorNeutralStroke1` |
| `ring` | `#0F6CBD` | `#479EF5` | `colorCompoundBrandStroke` |
| `disabled` | `#BDBDBD` | `#5C5C5C` | `colorNeutralForegroundDisabled` |

对比度：正文/说明/危险色在浅色、深色两套上都 ≥ 4.5:1（已用脚本算过；深色危险色因此用 `#E37D80`，不用 `#DC626D`）。
`pureBlack` 只覆盖深色的 `background` / `card`，不改变浅色。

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

- 间距：Fluent `2 / 4 / 6 / 8 / 10 / 12 / 16 / 20 / 24 / 32`；页面左右 16，分组间距 20–24，卡片内边距 16，行内图标-文字 12。
- 圆角：`4 / 6 / 8 / 12 / 16 / 9999`（见上）。
- 描边：1px（`border` / `border-subtle` / `input`）；焦点 2px `ring`，offset 2；输入框聚焦再加 3px 半透明 ring。
- 阴影：卡片 2dp 轻阴影 + 玻璃表面；对话框 shadow16；玻璃卡 = 半透明底 + 1px 高光渐变描边 + 轻阴影。
- 动效：`EtaMotion` token（motion-design + micro-interactions-feedback 技能）：color 150 / press 220 / hover 250 / page 280 / pop 350 / open 420 / close 160 / stagger 28 ms；`easeOut/easeIn/easeBack` + `snappy()/settle()/layout()` 弹簧；按压 0.95 缩放、颜色不过冲、关闭更快。

## 六、组件清单（两边合体后的 Eta 组件）

| Eta 组件 | shadcn 解剖 | Fluent 标准 |
| --- | --- | --- |
| `EtaButton` | 六变体：primary / secondary / outline / ghost / destructive / link；sm/default/lg/icon | 32dp 高、6dp 圆角、14/20 600、主按钮 `colorBrandBackground`、按下 1px、焦点 2px |
| `EtaCard` | 分组卡、header/title/description/content/footer | 8dp 圆角、1px `border`、footer `muted` + 顶线 |
| `EtaItem` | Item / ItemMedia / ItemContent / ItemTitle / ItemDescription / ItemActions | 52dp 最小高、20dp 图标、14/20 600 标题、12/16 说明、发丝线 |
| `EtaSwitch` | Switch 根 + thumb | 40×20、轨道 1px `muted-foreground` 边、thumb 18、选中 `brand-compound`、thumb `on-compound` |
| `EtaCheckbox` / `EtaRadio` | Checkbox / RadioGroup | 16dp、4dp 圆角、选中 `brand-compound` + `on-compound` 勾 |
| `EtaInput` / `EtaTextarea` / `EtaField` | Input / Textarea / Field（label、description、error） | 32dp 高、6dp 圆角、1px `input` 边、聚焦 `ring` |
| `EtaSelect` | Select / Combobox | 32dp 高、6dp 圆角、14dp chevron |
| `EtaTabs` | Tabs list + trigger | 32dp 高、3dp 内边距、8dp 圆角、选中卡面 + shadow2 |
| `EtaBadge` | Badge 六变体 | 20dp 高、full 圆角、12/16 600 |
| `EtaDialog` | Dialog header/title/description/footer | 12dp 圆角、shadow16、footer `muted` |
| `EtaSheet` | Sheet 底部面板 | 顶部 12dp 圆角、handle 32×4 |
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
