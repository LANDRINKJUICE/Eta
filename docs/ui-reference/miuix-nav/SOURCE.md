# miuix-nav（NavDisplay / NavTransitions.MiuixDefault）快照来源

- 包与类：`top.yukonga.miuix.kmp.nav.core.NavDisplay`、`top.yukonga.miuix.kmp.nav.transition.NavTransitions.MiuixDefault`
- 实际上游仓库：<https://github.com/compose-miuix-ui/miuix>（不是 KernelSU 仓库；KernelSU 只消费 miuix 发布包，见 [tiann/KernelSU@f261dc4](https://github.com/tiann/KernelSU/commit/f261dc4a3dc3f137ebbf38cd1fcbd06d2858c494) `manager: bump miuix from 0.9.0 to 0.9.1`）
- 分支 / commit：`main` @ `b316aa37fc7485c11fb3fa72fbab0ea7a4ff3aad`（2026-12-21T14:10:56Z）
- 许可：Apache-2.0（见 `ROOT-LICENSE`）
- 拉取日期：2026-12-22
- 目录对应（包内相对路径）：
  - `miuix-nav/src/commonMain/kotlin/top/yukonga/miuix/kmp/nav/core/NavDisplay.kt`
  - `miuix-nav/src/commonMain/kotlin/top/yukonga/miuix/kmp/nav/transition/NavTransitions.kt`（`MiuixDefault` 定义在第 95 行，`opaqueDepth = 1f`；`Modal` 第 118 行，`opaqueDepth = 2f`）
  - `miuix-nav/src/commonMain/kotlin/top/yukonga/miuix/kmp/nav/transition/NavMotion.kt`
  - `miuix-nav/src/commonMain/kotlin/top/yukonga/miuix/kmp/nav/runtime/NavSettleEasing.kt`
  - `miuix-nav/build.gradle.kts`、`docs/miuix-nav.md`（官方导航指南快照，取自仓库 `docs/guide/miuix-nav.md`）
- 在线文档：<https://compose-miuix-ui.github.io/miuix/guide/miuix-nav>
- 用途：连续栈深度导航转场、预测返回与容器圆角/遮挡参数的参考；仅作设计/API 参考。
