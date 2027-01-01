# MNT-003：个人听歌统计

- 来源：用户明确要求「按工作流开发：增加个人听歌统计功能」。
- 状态：done。
- 日期：2027-01-01，Asia/Shanghai。

## 工作树基线

- 分支：`test1`；提交：`60dc7b5e3b5708c914a2ebbe385ae056898daf43`。
- 已有修改：`CLAUDE.md`；未跟踪：`$null`、`.preview/`、`AGENTS.md`、`workflows/`、管理端的三个开发日志。保留这些内容，不暂存或覆盖无关文件。
- 8080 后端和 8090 用户端已运行。验证优先使用隔离产物，运行中的服务单独核对。

## 范围与验收条件

1. 登录用户拥有独立的听歌统计页，支持近 7 天和近 30 天（含今天，按北京时间）。
2. 展示实际收听时长、有效播放次数、不同歌曲数、活跃天数、补零的每日趋势及常听歌曲。
3. 沿用有效播放门槛：正常歌曲累计实际收听 5 秒，短歌为歌曲的一半。暂停/恢复不增加播放次数；一次新的播放尝试可再计一次。
4. 新增独立的按播放尝试和自然日去重的累计时长上报，重复、乱序请求不重复累计；拖动和暂停不计时，跨日和账号切换隔离。
5. 现有历史表只有每首歌的总次数与最后时间，不能还原日分布或真实时长。新统计从功能启用后采集，不回填估算值，也不改变最近播放与 AI 画像的既有含义。
6. 游客不可读写统计；用户身份仅来自服务端认证；有空状态、错误重试、加载状态，窄屏可用。
7. 通过相关数据库业务测试、真实鉴权链测试、前端采集逻辑测试、类型检查、构建及浏览器交互验证。

## 实施与设计计划

- 后端：新增表迁移、累计上报接口和有日期范围的聚合查询，复用 `/play-history/` 的登录权限。保留旧历史接口。
- 前端：独立的收听跟踪器接入现有音频实例，节流上报并在暂停/切歌结算；使用服务端一致的北京时间自然日。
- 入口：侧栏「我的 → 听歌统计」，独立路由 `/listening-stats`，避免与开发环境的接口代理路径混用。
- 页面设计使用 frontend-design 技能：复用蓝色 `#2a68fa`、深字色 `#0f172a`、次要字色 `#64748b`、浅蓝 `#dbeafe` 和项目明暗主题变量；沿用现有中文无衬线字体，数字等宽。标题与周期控件左/右对齐，概览数据横排，下方以每日节奏柱图作为主要视觉，歌曲榜单保持安静清晰。
- 设计复核：不为每个数字增加独立卡片或新渐变，复用现有布局和组件；图表支持键盘查看及屏幕阅读。
- 浏览器验证使用 playwright-browser-automation 技能；测试不会调用真实 AI 或外部音乐源。

## 实际修改

新增收听累计快照、统计查询和用户端页面。完整口径见 [功能说明](../../vibe-music-server/docs/phase13-listening-statistics.md)。

- `ListeningStatisticsController`、`ListeningStatisticsService`、`ListeningStatisticsMapper`：私有上报和统计接口，服务端认证身份、日期边界、单语句幂等 upsert、补零日趋势及前十歌曲。
- `ListeningRecordDTO`、`ListeningStatisticsVO`：请求校验和固定响应结构，日期明确使用 ISO 格式。
- `sql/phase13_listening_statistics.sql`：新增 `tb_listening_session`；每用户/播放尝试/自然日一行，账号与歌曲删除走级联。
- 用户端 `utils/listeningStats.ts` 和 `api/listeningStats.ts`：独立收听跟踪、实际时间约束、北京时间拆日和累计快照上报。
- `hooks/useAudioPlayer.ts`：接入播放、暂停、拖动、缓冲、结束、换歌、页面离开和换号；统计刷新先结算当前快照。
- `pages/listening-stats/index.vue`、路由及侧栏：7/30 天、四项概览、可选日期图表、可直接播放的歌曲榜单、加载/空/失败/游客状态；明暗主题与窄屏适配。
- 根 README、功能文档、新增测试和本工作流记录。未实施旧维护任务 MNT-002。

本地运行状态：

- 已在本机 MySQL 应用新增表迁移。真实 MySQL 的业务验证记录放在连接内临时表，未写入实际听歌记录。
- 将隔离验证产物中的 8 个新增 class 文件发布到原后端 classpath，DevTools 已重新加载。`jcmd 24700 VM.class_hierarchy` 确认控制器和服务类均已加载，8 个文件与验证产物哈希一致。
- 8080、8090 仍分别由原进程 24700、25860 监听；没有另起重复服务。
- 没有提交、推送、部署服务器或调用真实模型；原有修改与日志文件保留。

## 验证

| 检查 | 结果 | 证据 |
| --- | --- | --- |
| 新增前端采集测试 | 15/15，退出 0；覆盖有效门槛、短歌、持续计时、暂停、拖动、缓冲、倍速、后台、跨日、换号、退出上报、API 参数 | `node --test --test-isolation=none tests/listening-stats.test.mjs`；随后纳入正式入口全量测试 |
| 用户端最终验证 | 103/103 测试通过；类型检查、独立目录 Vite 构建通过，退出 0 | [最终报告](../../out/maintenance/20270101-193344-b35da851/report.md)，入口 `check.ps1 -Mode Verify -Target client -Build` |
| 后端隔离全量回归 | 672 项：671 通过、0 失败、0 错误、1 条件跳过，退出 0 | [后端报告](../../out/maintenance/20270101-192206-c322aaeb/report.md)，入口 `check.ps1 -Mode Verify -Target server -JavaHome 'D:/jdk/jdk-21.0.13+9'` |
| 最终新增后端回归 | 累计写入改为单语句 upsert 并明确日期序列化后，重跑 11/11，退出 0 | [针对性日志](../../out/listening-statistics/backend-targeted.log)，`mvn -o -B -ntp test -Dtest=ListeningStatisticsServiceTest,ListeningStatisticsEndpointTest -Donline=false`；仍在上述隔离目录运行 |
| 真实 MySQL | 新增表 DDL 成功；对实际 Mapper SQL 在临时表验证重复、乱序、不同播放、歌曲不变性和账号隔离，退出 0 | [MySQL 日志](../../out/listening-statistics/mysql-verification.log)；辅助代码仅位于忽略的 out 目录，不含凭据 |
| 隔离浏览器 | 7 组检查通过：周期、键盘图表、桌面/暗色/390px 布局、实际 Vue 播放器采集接线、迟到响应的换号隔离、失败重试/空态、游客登录入口 | [浏览器报告](../../out/listening-statistics/browser-report.json)，`node out/listening-statistics/browser-check.mjs`；使用已安装 Edge、模拟账号与无音频替身，未访问外部音乐源 |
| 用户当前浏览器 | 用户明确授权代开后，通过浏览器连接器打开实际用户端统计页；当前为未登录状态，标题和游客登录提示正常显示，页面已保留供用户使用 | 实际地址 `http://localhost:8090/listening-stats`；未读取私人统计，未播放音乐或写入收听记录 |
| 本地加载和差异 | 控制器与服务类已加载；8 个 class 与验证版本一致；`git diff --check` 通过 | jcmd 与文件哈希检查；端口进程保持原编号 |

前端构建不清空旧产物，后端测试不使用原 `target`。初轮后端测试暴露 H2 将 `day` 视为保留字的问题，已为 SQL 别名加引号，后续全量与针对性测试均通过。最终 upsert 不依赖驱动的 affected-rows 行数判断，避免已有最近播放实现曾遇到的 MySQL/H2 差异。

后端条件跳过仍是未启用 `lyrics.probe` 的 `LyricsMatchScoreProbe`；两个真实依赖 SpringBootTest 和真实模型在线评测按工作流排除，不能据此声称它们通过。

界面证据使用测试数据，分别为 [桌面](../../out/listening-statistics/desktop.png)、[暗色](../../out/listening-statistics/dark.png)、[手机](../../out/listening-statistics/mobile.png) 和 [空态](../../out/listening-statistics/empty.png)，不代表用户真实收听统计。

## 限制与访问审批

- 历史表缺少真实时长，不回填估算值。统计仅记录功能启用后的登录播放，网络断开或强制关闭时可能丢失最后未上报的一段。
- 当前没有自动清理收听回执的任务；查询固定限制在最近 7/30 天，心跳不会增加回执行数。
- 首次请求浏览器连接器访问本地 origin 时被自动审批拒绝，随后用户明确回复「允许代开操作」。获得授权后已通过同一连接器打开 `http://localhost:8090/listening-stats`，确认当前用户端未登录，显示「登录后，查看只属于你的听歌统计」，并保留该页面。实际账号的统计数据仍需登录后查看；没有代填凭据、播放音乐或写入收听记录。隔离浏览器验收与实际游客页面复核分别记录，不将模拟数据视为用户真实数据。

## 下一步

用户刷新用户端，从「我的 → 听歌统计」或 `/listening-stats` 进入；登录并正常播放一首歌后刷新统计即可看到新记录。默认下一轮维护仍是 MNT-002；本轮不会自动追加新产品功能。
