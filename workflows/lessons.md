# 本地维护经验

仅记录已由仓库或实际执行确认、会影响后续决策的事实。每项注明证据；失效时修订原项，不累积重复规则。

## 2027-01-01：隔离验证输出

- 管理端 `package.json` 的 `build` 先执行目录清理，`scripts/mvn-locked.sh` 也包含递归删除。它们与本机禁止批量删除的要求冲突。本工作流使用独立验证入口，不修改原脚本。
- 后端开发服务使用 `target/classes`；验证在单独源码副本运行，避免 Maven 输出与运行中的 DevTools 共享目录。
- 本机 Maven 默认 `JAVA_HOME` 与 `java` 命令的位置不同。启动后端时已确认 JDK 21.0.13 可运行本项目；验证需要明确选定兼容的 JDK，不能只看 `java -version`。
- 历史计划已有多项被后续实现覆盖。任务状态以当前代码和验证为准，保留用户已明确放弃的决定。

证据：根 `CLAUDE.md`、管理端 `package.json`、`scripts/mvn-locked.sh`，以及 [首轮执行记录](runs/2027-01-01-001-local-workflow.md)。

## 2027-01-01：恢复 PowerShell 临时环境变量

本机 PowerShell 调用 `.NET SetEnvironmentVariable` 时，普通 `$null` 实参会被绑定为空字符串。检查脚本恢复原本不存在的变量时使用 `[NullString]::Value`，并分别验证原值不存在、为空字符串两种情况，避免影响后续命令。证据见首轮执行记录的异常路径验证。

## 2027-01-01：受限环境的 Node 测试进程

本会话 Node 24 默认 `node --test` 因子进程 `spawn EPERM` 无法执行测试；`node --test --test-isolation=none tests/*.test.mjs` 可在原进程执行同一批测试，本轮 106 项全部通过。应明确记录关闭进程隔离的口径，不将启动失败、空测试集或少跑的文件算作通过。证据见 [性能优化记录](runs/2027-01-01-003-performance.md)。
