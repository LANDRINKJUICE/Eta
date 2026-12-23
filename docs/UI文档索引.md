# Eta UI 文档索引（2026-12-23 同步）

> 用户原则：极致工整美学、中性色为主保留强调色、禁止自创交互/手势/组件/动效、不破坏原有功能、完成前子代理独立审查。详见仓库根 `AGENTS.md`。

## 现行规范（唯一口径）

| 文档 | 负责什么 |
|---|---|
| [`UI合体规范.md`](UI合体规范.md) | 总则、shadcn × Fluent 来源、语义 token、组件结构/高度/圆角、全局唯一主题 |
| [`UI排版规范.md`](UI排版规范.md) | 竖向网格（页面16→卡片16→图标槽20→间距12→文字起点64）、图标/文字硬规则、`UiLayoutContractTest` 门禁 |
| [`Eta动效规范.md`](Eta动效规范.md) | shadcn/Fluent 动效 token、miuix-nav 导航、浮层预测返回 |
| [`界面文案规范.md`](界面文案规范.md) | 界面文案、删摘要原则、文案写法 |
| [`ui-reference/README.md`](ui-reference/README.md) | shadcn/Fluent/miuix-nav/Lucide 上游全量离线存档（530/530）、适配速查表、每月 1 日更新 |
| [`UI待办.md`](UI待办.md) | UI 尚未完成/待复查清单（下一轮从这里接） |

## 已删除的过时文档（2026-12-23 清理）

- `UI_COMPONENTS.md`：旧 Miuix/Glass 组件时代文档，与现行 Eta UI 冲突。
- `UI重做方案.md`：2026-12-17 的旧调研/方向草稿，已被 `UI合体规范.md` 取代。
- `Radium风格规范.md`：未采用的视觉草稿，无引用。

历史改动见 [`Eta改动说明.md`](Eta改动说明.md)；不要从历史段落推断当前实现，以本索引的现行规范 + 代码为准。
