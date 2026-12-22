# UI 参考库更新办法（定期）

节奏：**每月 1 日 09:00（Asia/Shanghai）** 自动提醒一次；上游有更新就刷新快照，没有就只报「无变化」。
来源与 pinned SHA 见 `SOURCES.md`；核对结果见 `COMPLETENESS.md`。

## 步骤

1. `python3 docs/ui-reference/update_upstream.py --check`
   - 查询 shadcn-ui/ui、microsoft/fluentui、compose-miuix-ui/miuix、lucide-icons/lucide 的 main/master HEAD，与 `SOURCES.md` 的 pinned SHA 对比，打印是否有新提交。
2. 有新提交：`python3 docs/ui-reference/update_upstream.py --update`
   - 拉取四个上游的组件/ token / 导航文件（保持同一目录布局），重算 `MANIFEST.md` 与 `COMPLETENESS.md` 计数，更新 `SOURCES.md` 的 SHA 和日期。
   - 更新后 `git diff --stat docs/ui-reference` 复核；仅 docs，不碰 app 源码。
3. 跑 `--check` 确认 0 差异后提交：`docs(ui-reference): monthly upstream refresh <date> [skip ci]`。
4. 若上游改了组件 API/默认值：对照 `README.md` 适配速查表，登记到 `docs/Eta改动说明.md`，不要直接改 app 代码（另开 UI 任务）。

本轮（2026-12-22）已补：`shadcn-ui/registry/bases/{aria,base,radix,ui-sdk}/ui/` 254 个 + 8 styles + 203 component docs；另见 `COMPLETENESS.md`。
