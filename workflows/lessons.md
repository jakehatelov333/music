# 本地维护经验

仅记录已由仓库或实际执行确认、会影响后续决策的事实。每项注明证据；失效时修订原项，不累积重复规则。

## 2027-01-01：隔离验证输出

- 管理端 `package.json` 的 `build` 先执行目录清理，`scripts/mvn-locked.sh` 也包含递归删除。它们与本机禁止批量删除的要求冲突。本工作流使用独立验证入口，不修改原脚本。
- 后端热更新服务使用 `target/classes`，低内存入口使用独立 JAR；验证在单独源码副本运行，避免共享运行输出。应用改动前先核对实际进程与启动方式，不能把向旧 `target/classes` 复制文件当成 JAR 已更新。
- 本机 Maven 默认 `JAVA_HOME` 与 `java` 命令的位置不同。启动后端时已确认 JDK 21.0.13 可运行本项目；验证需要明确选定兼容的 JDK，不能只看 `java -version`。
- 历史计划已有多项被后续实现覆盖。任务状态以当前代码和验证为准，保留用户已明确放弃的决定。

证据：根 `CLAUDE.md`、管理端 `package.json`、`scripts/mvn-locked.sh`，以及 [首轮执行记录](runs/2027-01-01-001-local-workflow.md)。

## 2027-01-01：恢复 PowerShell 临时环境变量

本机 PowerShell 调用 `.NET SetEnvironmentVariable` 时，普通 `$null` 实参会被绑定为空字符串。检查脚本恢复原本不存在的变量时使用 `[NullString]::Value`，并分别验证原值不存在、为空字符串两种情况，避免影响后续命令。证据见首轮执行记录的异常路径验证。

## 2027-01-01：受限环境的 Node 测试进程

本会话 Node 24 默认 `node --test` 因子进程 `spawn EPERM` 无法执行测试；`node --test --test-isolation=none tests/*.test.mjs` 可在原进程执行同一批测试，本轮 106 项全部通过。应明确记录关闭进程隔离的口径，不将启动失败、空测试集或少跑的文件算作通过。证据见 [性能优化记录](runs/2027-01-01-003-performance.md)。

## 2027-01-01：组件按需加载与内存口径

- 模板组件自动引入不覆盖第三方包内部与直接使用 h(ElComponent) 的组件样式；管理端移除完整 Element Plus CSS 后，必须实际检查表格、分页、表单与上传样式。类型检查不能代替截图和交互检查。
- 构建资源、显式 GC 后的 JavaScript 堆、Chrome 进程树和 Node 服务占用分别记录。静态产物缩小与本地 preview 替代开发服务的内存变化属于不同结果；冷加载暂占不能作为常驻基线。
- 证据见 [MNT-007 执行记录](runs/2027-01-01-006-admin-memory.md)。

## 2027-01-01：后端进程内存与请求长尾

JVM 堆上限不能代表进程占用。对照应使用同一个包、相同 JDK、诊断参数、数据与负载，分别报告进程私有内存、工作集、线程与延迟，避免用运行数小时的热更新旧实例对比新进程。此次 Serial 方案私有内存更低，但读请求阶段发生 Full GC，最慢请求约 122–134 ms；最终 G1 方案保留约 21% 的私有内存降幅且未复现该长尾。选择配置需同时核对 GC 日志与请求延迟，证据见 [MNT-006 执行记录](runs/2027-01-01-005-backend-memory.md)。

## 2027-01-02：SVG 图片地址与组件导入

管理端启用 vite-svg-loader，默认 SVG 导入为 Vue 组件。img 的资源显式使用 ?url，SVG 组件使用 ?component。错误地址可能被 SPA fallback 以 HTTP 200 返回 HTML；验证图片需同时检查 Content-Type、naturalWidth 和实际页面。证据见 [MNT-009 执行记录](runs/2027-01-02-001-admin-login-image.md)。
