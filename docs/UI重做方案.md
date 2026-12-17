# Eta UI 重做方案（2026-12-17）

> 用户决定：重做 Eta 所有 UI，移除现有 UI 组件，换成一套统一的 UI 语言。
> 这份文件是开工前的调研 + 组合方案，不是设计稿。

## 一、现状（为什么必须重做，而不是再调细节）

| 事实 | 数字 |
|---|---|
| 引用 Miuix 的 Kotlin 文件 | 136 / 773 |
| 直接在 screen 里用 Miuix 组件的 | 74 处 |
| Eta 自己的组件（`ui/components/`） | 35 个 |
| 主题层 | `AgentAppTheme` 整体套 `MiuixTheme`，颜色/字号/圆角都是 Miuix 给的 |

**问题不在某一页没调好，在于没有自己的设计语言**：颜色、字号、间距、圆角都由
Miuix 决定，页面只是"把组件拼起来"。所以：

- 想改一个间距，得改组件调用处，改不到 token；
- 每个页面看起来都"像 Miuix"，不像 Eta；
- 视觉问题只能靠肉眼发现，没有可检查的规则（这轮 UI 反复改、反复返工就是这个原因）。

**结论**：先把设计语言（token）立起来，再写自己的组件，页面最后迁移。

## 二、GitHub 上可用的资源（调研结果）

按"能补什么能力"分四类。**注意：这些几乎都是 Web/React 导向，方法论可以借，
CSS/组件实现不能直接搬（Eta 是 Compose）。**

### 1. 方向与审美（选一个视觉方向，别默认俗套）

| 资源 | 能补什么 |
|---|---|
| [anthropics/skills · frontend-design](https://github.com/anthropics/skills) | 官方 skill。核心是"先定方向再动手"：purpose / tone / constraints / differentiation；明确列出要避开的套路（Inter、紫色渐变、三等分卡片）。**方法论可以直接用** |
| [Ilm-Alan/frontend-design](https://github.com/Ilm-Alan/frontend-design) | 8 个"美学锚点"，每个锚点锁定一套 palette / 字体 / 纹理。挑一个就用到底，避免中途变风格 |
| [nextlevelbuilder/ui-ux-pro-max-skill](https://github.com/nextlevelbuilder/ui-ux-pro-max-skill) | 可查询的设计数据库：67 种风格、96 套配色、57 组字体搭配、UX 准则；带 BM25 搜索脚本。**当参考库查** |
| [Ferousco-dev/anti-slop-design](https://github.com/Ferousco-dev/anti-slop-design) | 专门反"AI 味设计"的 skill：把通用 AI 审美一条条列出来让你避开 |
| [yanliudesign/design-style-skill](https://github.com/yanliudesign/design-style-skill) | 67 种视觉风格，每种给 palette + CSS + 提示词 |

### 2. 规范与平台（Android 特有）

| 资源 | 能补什么 |
|---|---|
| [dinoy-raj/material-3-expressive-skill](https://github.com/dinoy-raj/material-3-expressive-skill) | M3 Expressive 的 token、组件、**Jetpack Compose theme**、SKILL.md——最贴 Eta 的一份 |
| [300Ech/android-m3-expressive-review](https://github.com/300Ech/android-m3-expressive-review) | 按 Android 准则 + M3 Expressive **审查 Compose 页面**的 skill，支持按项目自定义设计系统映射 |
| [gonzaloen/design-director](https://github.com/gonzaloen/design-director) | 综合型：build / study / redesign / audit / polish 六种模式，含反模式检测 |
| [master5d/claude-design-skills](https://github.com/master5d/claude-design-skills) | UI/UX、排版、动效三类 skill 合集 |

### 3. Token 与色彩工具

| 资源 | 能补什么 |
|---|---|
| W3C **DTCG** design tokens 规范 | token 的标准结构（$value / $type / alias），跨工具可读 |
| [thomaseyaa/token-format-validator](https://github.com/thomaseyaa/token-format-validator) | 校验 token 文件是否符合 DTCG——**token 写错能自动查** |
| [yaroslavzghoba/material-color-utilities-kotlin](https://github.com/yaroslavzghoba/material-color-utilities-kotlin) / [r0adkll/SwatchBuckler](https://github.com/r0adkll/SwatchBuckler) | 从种子色生成色板（现在这块是 Miuix 在干） |
| [compose-miuix-ui/miuix](https://github.com/compose-miuix-ui/miuix) | 现有库（要移除），**参考它怎么做 Compose 主题** |

### 4. 审查与回归

| 资源 | 能补什么 |
|---|---|
| `anti-slop-design` 的清单 | 交付前自查：有没有紫色渐变、三等分卡片、默认字体、emoji 当图标 |
| `android-m3-expressive-review` | 按 Android 准则审查页面 |
| 本机 `dsh-canvas` 的 `audit`（contract / a11y / visual） | 原型阶段的自动检查；注意本机没装 Chrome，`review` 跑不了，`contract` 能跑 |

## 三、推荐的技能组合（4 层）

**一条原则**：审美不是靠"再调一次"，是靠**约束**。每一层都要能在 CI 或脚本里查。

```
第 1 层  设计语言（token）      ← 颜色 / 字号 / 间距 / 圆角 / 动效
第 2 层  组件库（Eta 自己的）    ← 只消费 token，不允许直接写色值
第 3 层  页面                  ← 只用第 2 层组件
第 4 层  审查闭环               ← 自动检查 + 截图比对
```

### 第 1 层：token（先做，做到能自动校验）

- 一份 `EtaTokens`（Kotlin 对象或 JSON），含：色板（浅/深各一套）、字号阶梯、
  行高、间距阶梯（4 的倍数）、圆角、阴影、动效时长
- **规则**：除 token 文件外，UI 代码里**不许出现 `Color(0x…)` 和裸 dp**——
  这条可以写成脚本查，是"有规范"和"没规范"的分水岭
- 参考 DTCG 结构，但不必照搬 JSON（Compose 里 Kotlin 常量更直接）

### 第 2 层：组件库（`ui/design/`，替代 Miuix）

第一版至少这些，够覆盖绝大多数页面：

`EtaScaffold` 页面骨架 · `EtaSection` 分组标题 · `EtaRow` 列表行（图标+标题+右侧）
`EtaSwitchRow` / `EtaNavRow` · `EtaButton`（主/次/描边） · `EtaCard`
`EtaTextField` · `EtaDialog` · `EtaTabs` · `EtaDivider` · `EtaEmpty`

**每个组件必须有**：三种状态（默认/按下/禁用）、深色适配、点击区域 ≥ 44dp、
对比度 ≥ 4.5:1。

### 第 3 层：页面

只允许用第 2 层的组件。迁移顺序：**预设页 → 设置页 → 会话页 → 其余**。
（预设页刚重做过，是最熟的样板。）

### 第 4 层：审查（可自动化，不靠眼睛）

1. **契约检查**（脚本）：UI 代码里没有裸色值 / 裸 dp；组件调用只出现在 `ui/screens`
2. **对比度检查**：token 里的前景/背景组合逐一算，< 4.5 就报错
3. **截图比对**：验收时截 3 个宽度（390 / 768 / 1440），人工看一次
4. **反套路清单**：紫色渐变、三等分卡片、emoji 图标、默认字体——出现就改

## 四、组合起来是什么样（一句话）

> 用 **frontend-design 的方法论**定方向 → 用 **M3 Expressive / 自家规范**定 token →
> 用 **`ui/design/` 组件库**锁死实现 → 用 **contract 检查 + 截图**验收。

单个 skill 都不够：`frontend-design` 只管"别俗"，`material-3-expressive-review` 只管
"符不符合 Android 准则"，`anti-slop-design` 只管"别 AI 味"。**四个一起才闭环**。

## 五、开工前要定的三件事

1. **视觉方向**：走哪一套？（可以先用 `dsh-canvas` 的画布做 2 个方向对比，选定后锁死）
   - 深色为主（现在就是这样）
   - 浅色为主
   - 跟随系统双套
2. **移除范围**：Miuix 全删，还是保留少数（比如玻璃/模糊 `Backdrop`）？
   —— 玻璃效果是整个 Eta 视觉的基础，全删等于重写所有背景层，工作量差一个量级
3. **首批迁移页面**：建议预设页（刚重做，最熟）+ 设置页（组件类型最全，能验证组件库够不够）

## 六、不要做的事

- 不要一边定 token 一边改页面——token 没定就改页面等于白改
- 不要把 Web 那套 CSS/React 组件直接搬进来（Eta 是 Compose）
- 不要照搬 Miuix 的组件命名和结构——要的是新语言，不是换皮

---

## 七、直接抄开源：候选清单（2026-12-17 用 gh api 查过）

用工作区的 GitHub token 查了活跃度与许可（`gh api repos/...`）。

### A. 整套设计系统文档（最省事，能直接抄）

**[Meliwat/awesome-ios-design-md](https://github.com/Meliwat/awesome-ios-design-md)** ⭐676
200 个真实 App 的设计系统，**每个都有 4 个版本，其中一个是 `DESIGN-android.md`**
（Jetpack Compose + Material 3）。每份约 15–30KB，含：

- 颜色 token（Kotlin `object XxxColors { val Canvas = Color(0xFF…) }`，直接可粘贴）
- Typography（`Typography` + `FontFamily`）
- 签名组件（带完整 `@Composable` 代码）
- Motion / haptics / 无障碍注意事项

分类：productivity / messaging / music / misc / social / finance / dating / fitness / food / travel / video。
AI 相关都在 `misc/`：claude、chatgpt、deepseek、gemini、grok、copilot、perplexity。
许可 MIT；READ ME 说这些是"逆向出来的设计系统"，商标归各自所有者。

**推荐候选（都是深色、AI/工具类，与 Eta 最接近）**：

| App | 视觉特征 | 适配度 |
|---|---|---|
| **deepseek** | 近黑 `#0E0E10` + 单蓝 `#4D6BFE`；推理过程用"下沉的灰块 + 蓝左边条"；两个 toggle 的输入区 | 最贴近：Eta 本来就是 AI agent，且有"思考过程/工具调用"这类结构 |
| **linear** | 近 OLED `#08090A` + 单紫 `#5E6AD2`；密度高、行紧凑；命令面板 Cmd+K | 适合"工具型"质感 |
| **chatgpt** | 单色极简，无气泡的助手文本，圆形发送按钮 | 适合"聊天为主" |
| **claude** | 暖纸色 `#F8F4ED` + 陶土橙 `#D97757`，衬线正文 | 视觉最有辨识度，但和 Eta 深色、玻璃基调相反 |

### B. Compose 组件库（想连组件一起抄）

| 库 | ⭐ | 最近推送 | 许可 | 说明 |
|---|---|---|---|---|
| compose-miuix-ui/miuix | 1983 | 2026-12-15 | Apache-2.0 | 现在用的，要移除 |
| **compose-fluent/compose-fluent-ui** | 750 | 2026-12-02 | Apache-2.0 | 微软 Fluent Design 的 Compose 实现 |
| **Moriafly/SaltUI** | 471 | 2026-12-16 | Apache-2.0 | 跨平台 UI 工具包，组件 + 原生窗口 |
| cinkhangin/serene | 325 | 2026-07-29 | MIT | 表达性 Compose Multiplatform 组件 |
| gabrieldrn/carbon-compose | 335 | 2026-12-15 | Apache-2.0 | IBM Carbon 的 Compose 实现 |
| alexzhirkevich/compose-cupertino | 1679 | 2025-10-05 | Apache-2.0 | iOS/Cupertino 风格（已半年没动） |
| duckie-team/quack-quack-android | 121 | 2026-12-16 | MIT | Modifier 驱动的设计系统 |

**注意**：这些库大多只做"视觉组件"，**不做整套设计语言**（token 要自己定）。
`DESIGN-android.md` 补的正好是 token 这一层。两者组合 = token（抄 DESIGN.md）+ 组件（抄库或自己写薄封装）。

### C. 官方

- **Material 3 Expressive**（Compose Material 3 1.5.0 已 stable，2026-11-18）
  ——最合规、最省事，但"Android 味"重，和 Eta 想要的辨识度冲突。

### D. 设计系统提取工具

- [Manavarya09/design-extract](https://github.com/Manavarya09/design-extract) ⭐5345
  ——从任意网站提取完整设计系统（DTCG token），能导出 Android Compose 代码。
  适合"抄某个产品官网/App 的视觉"这条路径。
- [thomaseyaa/token-format-validator](https://github.com/thomaseyaa/token-format-validator)
  ——校验 token 是否符合 W3C DTCG。

## 八、多个 skill 怎么组合成流程（用户要的"制定流程"）

单个 skill 管一件事，串起来才是流程。建议装/写这四个，按顺序用：

| 顺序 | skill | 干什么 | 产出 |
|---|---|---|---|
| 1 | 方向选择（`frontend-design` / `design-director`） | 定一个视觉方向并锁死：不许中途换风格 | 一份"设计意向"（色调/字体气质/密度/动效） |
| 2 | **抄设计系统**（`awesome-ios-design-md` 的 `DESIGN-android.md`） | 拿到具体 token（色值、字阶、组件规格、动效曲线） | `EtaTokens.kt` + 组件规格 |
| 3 | 实现约束（自家规范 + contract 脚本） | 组件只消费 token，不许裸色值/裸 dp | `ui/design/` 组件库 |
| 4 | 审查（`anti-slop-design` + `android-m3-expressive-review` + 截图） | 交付前逐条过：反套路、对齐、对比度、无障碍 | 审查结论 |

**为什么必须多个**：
- `frontend-design` 只管"别俗"，定不了 token；
- `DESIGN-android.md` 给 token 和组件代码，但不管"你有没有一致地用它"；
- `anti-slop` 只管"别 AI 味"，`android-m3-expressive-review` 只管"符不符合 Android 准则"；
- 自家 contract 脚本才管"有没有裸色值"。

## 九、推荐落法（一句话）

> **抄 `deepseek` 的 `DESIGN-android.md` 作为 Eta 的新设计语言**（AI agent 语境最贴：近黑 + 单蓝、推理过程下沉块、
> 两个 toggle 的输入区），把 token 落成 `ui/design/EtaTokens.kt`，
> 再用它替换 `ui/components/` 与 136 个 Miuix 引用。

备选：`linear`（工具感更强）、`chatgpt`（更极简）。

---

## 十、对现有 Eta 风格的诊断（2026-12-17，看用户 4 张截图）

截图：工具能力、外观与主题、设置、会话侧栏。

| 问题 | 具体表现 |
|---|---|
| **强调色泛滥** | 蓝同时用在分节标题、动作文字、选中 chip、开关、分段选中——五处抢注意力，等于没有主次 |
| **筛选叠两层** | 「当前设备/全部能力」分段 + 「全部/屏幕与控件/文本与剪贴板/…」chips，占了顶部近 1/3 屏 |
| **卡片套卡片** | 大圆角卡片 + 行内大留白，一屏只能放 5–6 行 |
| **行高不齐** | 说明有一段一行、有一段两行（「观察屏幕」1 行 vs「呈现到主屏」2 行），列表看着参差 |
| **ⓘ 噪声** | 每一行都插一个 ⓘ，既不常点、又和开关抢同一行的位置 |
| **图标不一致** | 设置页行有图标、外观页行没有；分段与 chip 的圆角、开关的蓝色和 chip 的蓝色不是同一个色 |
| **标题断层** | 页面标题约 34sp，下面分节标签 13sp 蓝色——差近 3 倍，视线断在中间 |
| **底部空** | 内容少的页面（设置 3 组、外观 2 组）下方大片空白，页面显得"没做完" |

**结论**：这些不是"某页没调好"，是**没有设计语言**——颜色/字号/间距/圆角都由 Miuix 决定，
页面只是把组件拼起来。所以只能整层重做。

## 十一、建议的新方向：「仪表」（Instrument）

**一句话**：接近黑的地面 + 一根发丝线 + 一个强调色，只让"当前选中的东西"亮。

| 轴 | 取值 |
|---|---|
| 地面 | `#0A0B0D`（画布）/ `#111317`（面）/ `#181B20`（浮起） |
| 线 | `rgba(255,255,255,.07)`，1px 发丝，不用阴影 |
| 文字 | `#ECEDEF` / `#9A9DA6` / `#5F636B` 三级 |
| 强调 | **只有一个**（用户可选的强调色，默认 `#4D6BFE`），只给：选中态、主按钮、开关开启 |
| 字号 | 26/17/15/13 —— 4 档，页面标题最多 26sp |
| 行 | 单行 56dp；带说明 72dp；左图标 20dp；右侧**只放一个**操作 |
| 圆角 | 卡片 10 / 按钮 8 / chip 6，不出现大于 12 的圆角 |
| 卡片 | 默认**不用卡片**：分组标签 + 发丝线 + 行；只有需要浮起的（弹层、对话框）才用面 |
| 动效 | 150/200ms ease-out，不用弹簧、不做装饰动画 |
| 图标 | 全线框、线宽 1.6、统一 20dp |

**和现在的区别**：不是换皮，是**把"卡片"拆掉**——分组靠留白和一根线，不靠框；
把蓝从"到处用"收回到"只有选中/主操作"。

## 十二、三个候选方向（可对比）

| 方向 | 来源 | 性格 | 是否推荐 |
|---|---|---|---|
| **仪表**（In​strument） | Linear / DeepSeek 的 DESIGN-android.md | 冷、准、密度高、少装饰 | **推荐**：Eta 是工具型 app |
| **M3 Expressive** | material-3-expressive skill | 跳跃、大形状、弹簧动效 | 不合：Eta 要克制 |
| **暖纸** | Claude DESIGN-android.md | 序、衬线、陶土色 | 不合：和 Eta 深色基调相反 |
