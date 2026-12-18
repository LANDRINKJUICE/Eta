# Linux 工作区与工具根统一（设计 / 实施记录）

> 目标：把 Eta 的 Linux 工作区、运行时、工具程序、工具数据、安装清单和暂存统一收进同一个管理根；
> 保留 legacy 回退能力；迁移完成并验证后再删除旧路径和迁移代码。

## 1. 目标布局

宿主路径都位于 App 私有的 `filesDir` 下；Linux 容器里使用固定的绝对路径。

| 宿主路径 | Linux 路径 | 用途 |
|---|---|---|
| `filesDir/linux/workspace` | `/workspace` | 唯一工作区 |
| `filesDir/linux/workspace/eta` | `/workspace/eta` | 唯一工具管理根（宿主视图 / 数据 / 清单） |
| `filesDir/linux/workspace/eta/tools/<distro>` | `/opt/eta` | 当前发行版的程序树 |
| `filesDir/linux/workspace/eta/tools/<distro>/bin` | `/opt/eta/bin` | 命令入口，PATH 最前 |
| `filesDir/linux/workspace/eta/tools/<distro>/lib/node_modules` | `/opt/eta/lib/node_modules` | dsh / pnpm 等 npm 全局包 |
| `filesDir/linux/workspace/eta/tools/<distro>/node` 等 | `/opt/eta/node` 等 | node / uv / opencode / python / apk-analysis / magpie |
| `filesDir/linux/workspace/eta/data` | `/workspace/eta/data` | 跨发行版/后端共享的工具数据 |
| `filesDir/linux/workspace/eta/manifests` | `/workspace/eta/manifests` | 安装清单/标记副本 |
| `filesDir/linux/workspace/eta/staging` | `/workspace/eta/staging` | 安装暂存 |
| `filesDir/linux/workspace/eta/tmp` | `/workspace/eta/tmp` | 工具内部临时 |
| `filesDir/linux/workspace/eta/logs` | `/workspace/eta/logs` | 工具日志（含 daemon） |
| `filesDir/linux/workspace/eta/android` | `/workspace/eta/android` | Android 可见通用目录（Phase 4） |
| `filesDir/eta-runtime` | — | 运行时：busybox、daemon 等 |

程序路径按发行版分开，因为 Node/dsh 原生模块依赖 glibc/musl；数据按工具共享，跨 chroot/PRoot 复用。

### 为什么程序根挂在 `/opt/eta`

程序树按发行版放在宿主 `eta/tools/<distro>`，在 Linux 里 bind 到固定的 `/opt/eta`。
这样 `/opt/eta/node`、`/opt/eta/opencode`、`/opt/eta/magpie` 等已有路径保持稳定，
同时宿主侧能按发行版区分程序。dsh / pnpm 使用 npm 的全局前缀布局：

- `/opt/eta/lib/node_modules/@deepseek-ai/dsh`
- `/opt/eta/lib/node_modules/pnpm`
- `/opt/eta/bin/dsh`、`/opt/eta/bin/pnpm` 等入口

数据类型放在 `/workspace/eta/data`，Linux 和宿主工作区视图都能直接看到，不放 `/opt/eta/data`。

## 2. 当前状态

| 阶段 | 状态 | 说明 |
|---|---|---|
| Phase 1：EtaLayout 与版本开关 | 已完成 | `EtaLayout`、`eta-layout.version`；未迁移时保持 legacy |
| Phase 2：工作区与运行时迁移 | 已完成并真机验证 | 复制 legacy 工作区到 `filesDir/linux/workspace`；迁移 busybox/daemon；v2 启动失败回退 legacy |
| Phase 3：工具根迁移 | 已实现，CI 绿，待真机验证 | 工具程序/数据/manifests/staging 收进 `eta`；`/opt/eta` bind；dsh/opencode/magpie、安装器、版本读取、卸载/扫尾切换路径 |
| Phase 4：Android 视图与默认 Linux | 未开始 | `/android` 宿主视图、`eta/android`、默认 Linux、提示词与 UI 文案 |
| Phase 5：清理与验证 | 未开始 | 删除旧路径、删除迁移代码、更新文档、真机验证 |

Phase 2 真机验证记录（版本 `4.0.0+b7f62ec`）：

- `eta-layout.version=2` 已写入；
- `/workspace` 已挂载 `files/linux/workspace`；
- magpie 3425 返回 200，dsh 面板正常；
- 旧 `/data/local/tmp/eta` 保留，可作为回退。

Phase 3 新增 `eta-tool-layout.version`，与工作区版本分开提交：

- 工具根迁移只在没有任何 `ETA_PROCESS_OWNER`、`ETA_DSH_*`、`ETA_OPENCODE_*`、`ETA_MAGPIE_*`
  进程时执行；否则返回 `IN_USE`，管理器和安装器继续使用旧工具路径；
- 程序优先用 `cp -al` 硬链接，失败时退回 `cp -a`；数据也先复制到共享数据目录；
- 工具根迁移成功后才写 `eta-tool-layout.version`；失败时工作区仍为 v2、工具仍走 legacy；
- v2 下工具启动失败会删除工作区与工具根两个版本标记，回退 legacy；
- 迁移把旧 `.eta-*-ready` 标记复制到 `eta/manifests/<distro>/`；新安装 profile / APK 分析时
  同时写 rootfs 标记和 manifests 副本。就绪读取暂仍以 rootfs 标记为准，等 Phase 5 再切换；
- dsh 的 XDG 四类目录与 pnpm store 也复制到 `/workspace/eta/data/dsh/xdg/{config,cache,data,state}`，
  dsh 进程在工具根就绪时使用这些 XDG 基目录；
- dsh 插件实际会绕过 XDG 直接写 `/root/.cache`（如 dsh-free-search 的 research.db），因此工具根就绪时
  ShellProcessSupervisor / ProotCommandBuilder 把旧路径 bind 到新数据：
  `/root/.dsh`、`/root/.config`、`/root/.cache`、`/root/.local/share`、`/root/.local/state`、
  `/root/.npm`、`/root/.bun`、`/root/.eta/cookies`；未就绪/回退时不 bind，旧路径仍可用；
- cookie 在工具根就绪时写入 `/workspace/eta/data/eta/cookies`（Linux 同一路径可见），同时继续写 legacy
  `/root/.eta/cookies` 以兼容现有提示词和回退；
- OpenCode/Magpie 卸载在工具根就绪后，会通过 Android root shell 清理 rootfs 里的旧 `/opt/eta` 程序副本；
- 命令模式 shell 用 `/bin/sh -lc` 会读 `/etc/profile`，profile 会重置 PATH；因此在 profile 之后追加
  `export PATH=/opt/eta/bin:$PATH`，确保 agent 命令、安装器和 dsh daemon 也优先命中新工具入口。
  交互 session 模式本来就是非 login shell，PATH 直接使用工具根。
- `/opt/eta` 仅在 `eta-tool-layout.version` 就绪后 bind；未迁移时仍是 rootfs 里的旧 `/opt/eta`。

## 3. 迁移策略

1. 迁移只在没有任何 Eta shell/工具进程占用旧工作区时执行；占用时推迟。
2. legacy 工作区、rootfs 工具和数据只复制/硬链接，不删除；迁移失败或 v2 启动失败时旧路径仍然可用。
3. 工作区版本与工具根版本分开提交；工具根迁移失败不阻止工作区继续使用 legacy 工具。
4. dsh/opencode/magpie 启动前会等待工作区和工具根迁移；v2 启动失败会删除版本标记并回退 legacy 重试。
5. 第一版迁移代码在确认稳定后可以删除；版本文件保留，避免重复迁移。

## 4. 工具数据路径

| 工具 | Linux 数据路径 |
|---|---|
| dsh | `/workspace/eta/data/dsh`（`DSH_HOME`） |
| opencode | `/workspace/eta/data/opencode/{config,data,cache,state}`（XDG 基目录） |
| magpie | `/workspace/eta/data/magpie/{config,data,cache,state}`（XDG 基目录） |
| Eta cookie | `/workspace/eta/data/eta/cookies`（v2 写入；legacy 路径 v2 下 bind 到同一目录） |
| dsh npm | `/workspace/eta/data/dsh/npm`（npm cache）、`/workspace/eta/data/dsh/npmrc`（`NPM_CONFIG_USERCONFIG`） |
| dsh bun | `/workspace/eta/data/dsh/bun` |

Phase 3 完成后，`/usr/local` 和 `/root` 不再放 Eta 管理的程序或数据；系统包（apt/apk 安装）仍由发行版管理。

## 5. 涉及功能

- 路径模型：`TerminalRuntime`、`TerminalExecutionContext`、`TerminalPrivateStorage`、`EtaLayout`。
- 挂载：`ShellProcessSupervisor`、`ProotCommandBuilder`；安装 shell 复用同一套基础挂载。
- 安装/卸载：`PinnedLinuxToolInstaller`、`LinuxPackageProfiles`、`LinuxPackageProfileInstaller`、
  `LinuxApkAnalysisInstaller`。
- 工具运行：`DshRuntimeManager`、`OpenCodeRuntimeManager`、`MagpieGatewayManager`。
- 版本/UI：`LinuxToolVersions`、`LinuxEnvironmentScreen`、`WorkspaceFileStore`。
- 运行时：`DetachedTaskSupervisor`、`SiteCookieExport`、`AgentLocalTools`、`RootShellDeviceController`。
- 提示词/文案：`AgentPromptBuilder`、`AgentTerminalToolCatalog`、`AgentFileToolCatalog`、`SiteTools`、`SiteSpec`。
- 迁移：`EtaLayoutMigration`。

## 6. 验收清单

- [x] Phase 2：停掉 magpie/dsh 后迁移；dsh 与 magpie 都能正常启动。
- [x] Phase 2：迁移后工作区文件完整，旧 `/data/local/tmp/eta` 仍可作为回退。
- [ ] Phase 3：dsh/opencode/magpie 程序在 `/opt/eta`，数据在 `/workspace/eta/data`。
- [ ] Phase 3：三个工具的 installed/start/uninstall/版本/进程清扫都使用新路径。
- [ ] Phase 3：卸载彻底清理程序、数据、入口、manifest、staging（旧 rootfs 程序副本已补清理；manifest 读取切换待 Phase 5）。
- [ ] Phase 4：dsh/opencode 可通过 `/android` 访问 Eta 的 Android 数据，不再使用 `/proc/1/root`。
- [ ] Phase 4：默认 Linux；Eta UI 能看到 `eta` 根与 `eta/android`。
- [ ] Phase 5：旧路径无残留，迁移代码可删，全新安装只创建 `eta` 管理根。
