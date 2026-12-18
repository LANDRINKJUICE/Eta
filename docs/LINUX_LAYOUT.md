# Linux 工作区与工具根统一（设计 / 实施记录）

> 目标：把 Eta 的 Linux 工作区、运行时、工具程序、工具数据、安装清单和暂存统一收进同一个管理根；
> 保留 legacy 回退能力；迁移完成并验证后再删除旧路径和迁移代码。

## 1. 目标布局

宿主路径都位于 App 私有的 `filesDir` 下；Linux 容器里使用固定的绝对路径。

| 宿主路径 | Linux 路径 | 用途 |
|---|---|---|
| `filesDir/linux/workspace` | `/workspace` | 唯一工作区 |
| `filesDir/linux/workspace/eta` | `/opt/eta` | 唯一工具管理根 |
| `filesDir/linux/workspace/eta/tools/<distro>` | `/opt/eta/tools/<distro>` | 当前发行版的程序树 |
| `filesDir/linux/workspace/eta/data` | `/opt/eta/data` | 跨发行版/后端共享的工具数据 |
| `filesDir/linux/workspace/eta/manifests` | `/opt/eta/manifests` | 安装清单/标记 |
| `filesDir/linux/workspace/eta/staging` | `/opt/eta/staging` | 安装暂存 |
| `filesDir/linux/workspace/eta/tmp` | `/opt/eta/tmp` | 工具内部临时 |
| `filesDir/linux/workspace/eta/logs` | `/opt/eta/logs` | 工具日志 |
| `filesDir/linux/workspace/eta/android` | `/opt/eta/android` | Android 可见通用目录（后续绑定到共享存储） |
| `filesDir/eta-runtime` | — | 运行时：busybox、daemon 等 |

程序路径按发行版分开，因为 Node/dsh 原生模块依赖 glibc/musl；数据按工具共享，跨 chroot/PRoot 复用。

## 2. 当前状态

| 阶段 | 状态 | 说明 |
|---|---|---|
| Phase 1：EtaLayout 与版本开关 | 已完成 | `EtaLayout`、`eta-layout.version`；未迁移时保持 legacy |
| Phase 2：工作区与运行时迁移 | 已完成，待真机验证 | 复制 legacy 工作区到 `filesDir/linux/workspace`；迁移 busybox/daemon 到 `filesDir/eta-runtime`；v2 启动失败回退 legacy |
| Phase 3：工具根迁移 | 未开始 | 把 rootfs 内工具程序、数据、manifest、staging 收进 `eta` 根；更新 manager/installer/版本/卸载/进程清扫 |
| Phase 4：Android 视图与默认 Linux | 未开始 | `/android` 宿主视图、`eta/android`、默认 Linux、提示词与 UI 文案 |
| Phase 5：清理与验证 | 未开始 | 删除旧路径、删除迁移代码、更新文档、真机验证 |

Phase 2 的第一次真机安装发现：工作区和运行时已经复制，但 `eta-layout.version` 未写入，dsh/magpie 以 legacy 启动。
旧代码的 root 命令上限为 30 秒，且迁移末尾还有递归 `chmod`；已放宽为 120 秒（root 上限 180 秒）、去掉不必要的递归 chmod，
并新增 `eta-layout-migration.log` 记录迁移/回退结果。该修复需要重新安装验证。

## 3. 迁移策略

1. 迁移只在没有任何 Eta shell/工具进程占用旧工作区时执行；任何 `ETA_PROCESS_OWNER`、`ETA_DSH_*`、
   `ETA_OPENCODE_*`、`ETA_MAGPIE_*` 进程都会让迁移推迟。
2. legacy 工作区只复制、不删除；迁移失败或 v2 启动失败时，旧路径仍然可用。
3. 复制完成后才写 `eta-layout.version`；写入前任何失败都不会切换布局。
4. dsh/opencode/magpie 启动前会等待迁移；如果在 v2 下启动失败，会自动删除版本标记并回退 legacy 重试。
5. 第一版迁移代码在确认稳定后可以删除；`eta-layout.version` 保留，避免重复迁移。

## 4. 工具数据路径（Phase 3 目标）

| 工具 | Linux 数据路径 |
|---|---|
| dsh | `/opt/eta/data/dsh`（`DSH_HOME`） |
| opencode | `/opt/eta/data/opencode/{config,data,cache,state}`（XDG 基目录） |
| magpie | `/opt/eta/data/magpie/{config,cache,state}`（XDG 基目录） |
| Eta cookie | `/opt/eta/data/eta/cookies` |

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

- [ ] Phase 2：停掉 magpie/dsh 后迁移；dsh 与 magpie 都能正常启动。
- [ ] Phase 2：迁移后工作区文件完整，旧 `/data/local/tmp/eta` 仍可作为回退。
- [ ] Phase 3：dsh/opencode/magpie 程序在 `/opt/eta/tools/<distro>`，数据在 `/opt/eta/data`。
- [ ] Phase 3：三个工具的 installed/start/uninstall/版本/进程清扫都使用新路径。
- [ ] Phase 3：卸载彻底清理程序、数据、入口、manifest、staging。
- [ ] Phase 4：dsh/opencode 可通过 `/android` 访问 Eta 的 Android 数据，不再使用 `/proc/1/root`。
- [ ] Phase 4：默认 Linux；Eta UI 能看到 `eta` 根与 `eta/android`。
- [ ] Phase 5：旧路径无残留，迁移代码可删，全新安装只创建 `eta` 管理根。
