# shadcn/ui v4 全量完整性核对（2026-12-22）

基准：`shadcn-ui/ui` `main` @ `b37b8de86abf8da35698ac8a0249118959330ed6`（GitHub Git Tree API recursive，2026-12-22 实查）。

| 上游目录 | 上游文件 | 本地文件 | 状态 |
|---|---:|---:|---|
| `apps/v4/registry/new-york-v4/ui/` | 62 | 62 | 全量 |
| `apps/v4/registry/bases/aria/ui/` | 62 | 62 | 全量 |
| `apps/v4/registry/bases/base/ui/` | 65 | 65 | 全量 |
| `apps/v4/registry/bases/radix/ui/` | 64 | 64 | 全量 |
| `apps/v4/registry/bases/ui-sdk/ui/` | 63 | 63 | 全量 |
| `apps/v4/registry/styles/`（8 套 theme CSS） | 8 | 8 | 全量 |
| `apps/v4/content/docs/components/`（组件文档） | 203 | 203 | 全量 |
| **合计（shadcn 部分）** | **530** | **530** | **已全量** |

本地落盘：`shadcn-ui/ui/`（new-york-v4 全集）、`shadcn-ui/registry/bases/{aria,base,radix,ui-sdk}/ui/`、`shadcn-ui/registry/styles/`、`shadcn-ui/content/docs/components/`。
注：`code-block.tsx` / `trace.tsx` / `questionnaire.tsx` / `toast.tsx` 属于 `bases/base/ui` 等变体，不在 new-york-v4/ui；本轮已补。
未拉：`registry/blocks` / examples（页面示例，非组件库），`lucide` 未整包图标（只存 README/LICENSE/package）。
全目录（含 fluentui、miuix-nav、lucide 与本地索引）：**566 文件 / 约 3.29 MB**。
