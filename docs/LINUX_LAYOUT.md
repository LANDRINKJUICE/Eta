# Linux 工作区、home 与工具根统一（设计 / 实施记录）

> **现状（2026-12-19）**：布局已固定为 /workspace、/opt/eta、/root、/tmp；迁移代码与 legacy 回退已全部删除（8592f80e 起）。
> 下面第 3、6、7 节里的“迁移 / 回退 / 阶段”是当时的设计与实施记录，现已不执行，仅作历史参考。

> 目标：Eta 作为宿主统一管理 Linux 环境；所有 agent 共享同一个工作区、home、临时目录和工具根；
> 数据都在一个入口里，插件/新 agent 自然接入；Android 只作为按需读写通道；保留 legacy 回退。

## 1. 目标布局

```text
filesDir/linux/workspace              Linux /workspace   所有 agent 共享工作区
filesDir/linux/workspace/eta          Linux /workspace/eta
  ├── tools/<distro>                  Linux /opt/eta     所有工具程序（按发行版分）
  ├── data/home                       Linux /root        所有 agent/插件数据统一的 home
  ├── manifests                       Linux /workspace/eta/manifests
  ├── staging                         Linux /workspace/eta/staging
  ├── logs                            Linux /workspace/eta/logs
  └── tmp                             Linux /tmp         统一临时目录（已实现）
filesDir/eta-runtime                  —                    busybox / daemon 等运行时
```

Linux 内固定视图：

| Linux 路径 | 宿主路径 | 用途 |
|---|---|---|
| `/workspace` | `filesDir/linux/workspace` | 唯一工作区 |
| `/opt/eta` | `filesDir/linux/workspace/eta/tools/<distro>` | 工具根、PATH `/opt/eta/bin` |
| `/root` | `filesDir/linux/workspace/eta/data/home` | 唯一 home |
| `/tmp` | `filesDir/linux/workspace/eta/tmp` | 唯一临时目录 |
| `/android` | Android 共享存储 | 按需读写通道（已实现） |
| `/workspace/eta/data` | 旧分工具数据目录 | 迁移过渡；最终只保留 `home` |

程序按发行版分开，因为 Node/dsh 原生模块依赖 glibc/musl；**数据不再按工具分目录**。
dsh、opencode、magpie、SSH、uv、Node、APK 分析以及以后新增的 agent，都使用同一个 `/root`。

## 2. 为什么用一个 home

- 插件经常会绕过 XDG，直接写 `~/.cache`、`~/.npm`、`~/.bun`、`~/.ssh` 等旧路径；
  按工具补 bind 永远补不完。整个 home 绑定一次，任何插件、任何新 agent 都自然落进统一目录。
- 数据入口只有一个：宿主 `/workspace/eta/data/home`；Linux 里仍是 `/root`，不需要改工具代码。
- 工作区、home、tmp 都是共享的，agent 之间能看到彼此的文件、配置和输出；临时文件不再散落到 rootfs `/tmp`。
- 回退时 home 仍绑定，legacy 与 v2 使用同一份 home，避免数据分叉；旧 rootfs `/root` 保留为迁移前快照。

## 3. 数据迁移（统一 home）

新增 `eta-home-layout.version=2`，与工作区/工具根版本分开，只在收到标记前执行一次：

1. 创建 `eta/data/home`。
2. 把 rootfs `/root` 整棵树复制/硬链接到 `data/home`（含 `.ssh`、`.config`、`.cache`、`.local`、
   `.npm`、`.bun`、`.dsh`、`.eta`、`.gitconfig`、`go` 等）。
3. 把当前分工具数据合并进 home，**以当前数据为准**：
   - `data/dsh` → `home/.dsh`（去掉合并进去的 `xdg/npm/bun` 附属目录）
   - `data/dsh/xdg/{config,cache,data,state}` → `home/.config`、`home/.cache`、
     `home/.local/share`、`home/.local/state`
   - `data/dsh/npm`、`bun`、`npmrc` → `home/.npm`、`home/.bun`、`home/.npmrc`
   - `data/opencode/{config,data,cache,state}/opencode` → home 对应 XDG 目录
   - `data/magpie/{config,data,cache,state}/magpie` → home 对应 XDG 目录
   - `data/eta/cookies` → `home/.eta/cookies`
4. v2 下把 `eta/data/home` bind 到 `/root`；`eta/tmp` bind 到 `/tmp`；`tools/<distro>` bind 到 `/opt/eta`。
5. 迁移不删除旧 `data/dsh`、`data/opencode`、`data/magpie` 和 rootfs `/root`，验证后再在 Phase 5 清理。

迁移检测 Eta 进程占用；占用时返回 `IN_USE`，旧路径继续可用。回退时删除工作区、工具根版本标记，**保留 home 标记和 home 数据**，避免统一数据丢失。

## 4. 统一临时目录

- v2 下 `/tmp` bind 到 `/workspace/eta/tmp`。
- 进程环境设置 `TMPDIR=/tmp`（或 `/workspace/eta/tmp`），避免工具绕过 `TMPDIR` 写 rootfs `/tmp`。
- `eta/tmp` 加清理策略：按会话/时间清理，避免长期堆积；保留日志与需要诊断的文件。
- `opencode`、`magpie`、`dsh` 的临时目录同样落在 `/tmp` 或各自数据目录下，不再散在 rootfs。

## 5. 默认 Linux 与 Android 快速通道（Phase 4，已实现）

- Agent 默认 `environment=linux`；`environment=android` 只在显式指定时使用。
- 已更新 `AgentPromptBuilder`、`AgentFileToolCatalog`、`AgentTerminalToolCatalog`、`TerminalExecutionContext`、
  `SubagentProfile`、`AgentTraceFormatter` 的默认口径；UI 终端环境顺序 Linux 在前。
- Linux 内固定 `/android` 指向 Android 共享存储，按需读写；共享文件夹继续保留。
- 默认 Linux 负责开发、脚本、包管理、APK 分析；Android 通道只处理 Android 宿主系统/文件。
- 未安装 Linux 环境时，默认 Linux 调用会提示先安装；Android 仍可显式传 `environment=android`。

## 6. 升级与回退

- 程序与数据分离：升级程序只替换 `/opt/eta`，home 不动。
- 迁移只认版本标记，升级不重复执行；新 agent 安装到 `/opt/eta` 即自动看到共享 home/workspace/tmp/android。
- Android App 普通升级保留 `filesDir`；卸载/清除数据会删除整个 Linux 数据。
- 回退 legacy 时删除工作区/工具根标记但不删除 home 标记；home 和统一 tmp 继续 bind，工具根回到 rootfs 旧程序。
  旧 rootfs `/root` 不再作为活动数据路径。
- 卸载按工具清理各自子目录（dsh/opencode/magpie/SSH 等），不能直接删除整个 home。
- 自更新程序（magpie/dsh/opencode）的写入路径需要单独验证，避免 home 里出现第二份程序入口。

## 7. 当前状态

| 阶段 | 状态 | 说明 |
|---|---|---|
| Phase 1：EtaLayout | 已完成 | 路径抽象、legacy/v2 开关 |
| Phase 2：工作区/运行时迁移 | 已完成并真机验证 | `/workspace`、`eta-runtime`、回退 |
| Phase 3：工具根迁移 | 已完成并真机验证 | `/opt/eta`、PATH、dsh/magpie/opencode 启动与数据 |
| Phase 3.5：统一 home + tmp | 已真机验证（合并脚本修复后） | 合并分工具数据、bind `/root`；bind `/tmp` 到 `eta/tmp`、设置 `TMPDIR`；`eta-home-layout.version`；home 独立于 v2/工具根标记；`.eta-home-ready` 完成标记 + tryLock 启动不阻塞 + 超时上限 600s |
| Phase 4：默认 Linux + `/android` | 已实现，待 CI/真机验证 | 默认环境改为 Linux；Linux 内 `/android` 绑定共享存储；显式 `environment=android` 仍可用 |
| Phase 5：清理与升级验证 | 迁移代码已删；旧数据待清 | 已删 `EtaLayoutMigration`、版本标记、legacy 分支与布局迁移卡片；旧 data、/data/local/tmp/eta、rootfs 旧副本待清；升级/卸载验证待做 |

中间提交 `33d1ce60` 的“按工具 data 目录 + 多条旧路径 bind”是过渡实现，最终由统一 home 取代；
在 `eta-home-layout.version=2` 写入并验证前，保留旧路径作为回退。

## 8. 验收清单

- [x] Phase 2：工作区挂载、dsh/magpie 启动。
- [x] Phase 3：工具程序在 `/opt/eta`，PATH 生效，三个服务从新路径启动。
- [x] 统一 home：`/workspace/eta/data/home` bind `/root`，dsh/opencode/magpie 插件数据都在 home。
- [x] 统一 tmp：`/tmp` bind `workspace/eta/tmp`，工具临时文件不落 rootfs。
- [ ] 默认 Linux：不再默认 Android；显式 `environment=android` 仍可用。
- [ ] `/android`：Linux 内可读写 Android 共享存储，按需使用。
- [ ] 升级验证：App 升级、工具升级、自更新路径、卸载按工具清理。
- [ ] Phase 5：旧 data 目录、旧 rootfs 副本、旧 cookie 清理，迁移代码可删。
