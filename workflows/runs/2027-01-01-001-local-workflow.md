# MNT-001：建立本地开发维护工作流

- 日期：2027-01-01（本机时间）
- 来源：用户同意先采用本地开发、会话触发的工作流。
- 状态：done

## 工作树基线

创建工作流前 `git status --short` 已有未跟踪项：`$null`、`.preview/`、`AGENTS.md`、`vibe-music-admin/dev-20261028.err.log`、`vibe-music-admin/dev-20261028.log`、`vibe-music-admin/dev-admin.log`。保留这些文件；在现有 `AGENTS.md` 末尾补维护入口。

本轮不改业务代码或现有服务配置，不触发产品功能开发。分支为 `test1`，提交为 `60dc7b5e3b5708c914a2ebbe385ae056898daf43`。最终工作树只新增工作流文件，并在原有 `AGENTS.md`、`CLAUDE.md` 中补入口；其余已有文件保留。

## 验收

- 根 `AGENTS.md`、`CLAUDE.md` 均可导航到统一入口。
- 任务有状态、验收条件和可恢复的执行记录。
- 默认巡检可报告服务现状，验证可按模块运行，并正确保存退出码。
- 后端验证隔离输出；前端构建不调用清理脚本，不清空现有产物。
- 记录检查失败和未执行项，不把基线问题顺手扩为业务修复。

## 本轮改动

新增 `workflows/maintenance.md`、`tasks.md`、`lessons.md`、本执行记录和 `scripts/check.ps1`；根规则增加入口。

## 验证

执行时间：2027-01-01 18:54–18:57（+08:00）。

| 检查 | 结果 | 证据 |
| --- | --- | --- |
| PowerShell 语法与本地文档链接 | 通过 | Parser 检查无错误；工作流文件链接目标存在 |
| `check.ps1 -Mode Verify -Target all -Build -Smoke -Plan` | 退出 0 | 展示验证计划；运行目录数量不变 |
| `check.ps1` 默认巡检 | 退出 0，17 项通过 | [巡检报告](../../out/maintenance/20270101-185409-9beff360/report.md) |
| `check.ps1 -Mode Verify -Target all -Build -Smoke -JavaHome 'D:/jdk/jdk-21.0.13+9'` | 退出 0，23 项检查通过 | [综合报告](../../out/maintenance/20270101-185409-34a6df31/report.md) |
| 用户端 | 类型检查通过；88 项逻辑测试通过；Vite 构建通过 | 综合报告目录下 `02-client-vue-types.log`、`03-client-tests.log`、`04-client-build.log` |
| 管理端 | 两项类型检查通过；20 项逻辑测试通过；Vite 构建通过 | 综合报告目录下 `05-admin-typescript.log` 至 `08-admin-build.log` |
| 后端源码副本 | 661 项：660 通过、0 失败、0 错误、1 条件跳过 | 综合报告目录下 `11-server-offline-tests.log` 和 `server-worktree/target/surefire-reports/` |
| Agent 离线评测 | 50/50 通过 | 综合报告目录下 `server-worktree/target/agent-eval/report.json` |
| 异常路径探针 | 子进程退出 7 被记录为 failed；退出 0 记录为 passed；临时变量在未设置/空值两种情况下均恢复 | [探针报告](../../out/maintenance-runner-probe-20270101-185723/report.json)；这里的 expected-native-failure 是刻意构造的验证 |
| 无效 JDK 路径 | 整体 blocked，`$LASTEXITCODE` 为 2 | [受阻报告](../../out/maintenance/20270101-185724-f5b0363a/report.md)，用于确认不会误报通过 |

后端跳过的是 `LyricsMatchScoreProbe.reportArtistDimensionScores`，原因是未设置 `lyrics.probe`。两项真实依赖测试和在线模型评测按工作流规则排除，未调用真实模型；不能据此声称这些集成测试已通过。

两个前端的独立输出目录均生成 `index.html`。后端副本中不存在 `.env`；应用原输出目录未用于本轮测试。验证后六个端口的进程与开始时一致，后端启动日志仍只有 17:56:19 的一次启动记录。

本轮没有修改业务 UI，因此未执行浏览器交互验收。管理端构建验证按规则关闭压缩插件，本次结果不代替压缩发布模式的验证。Browserslist 数据陈旧告警不阻断本轮构建，留待后续维护评估。

## 下一步

当前没有阻塞，MNT-001 已完成。下一轮默认执行 [MNT-002](../tasks.md)，核实头像/Banner 清理、上传过期补偿和 CI 测试选择的现状，记录代码证据后再决定后续修复任务。工作流当前由用户消息触发，没有配置定时任务或后台模型调度。
