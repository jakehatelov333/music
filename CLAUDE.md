# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

AI 日常开发维护的统一入口是 [workflows/maintenance.md](workflows/maintenance.md)。用户触发维护或要求继续上次任务时，按该入口、[任务清单](workflows/tasks.md) 和执行记录接续；本地检查使用 `workflows/scripts/check.ps1`。

## 项目概览

Vibe Music 是一个全栈音乐流媒体平台，包含三个独立子项目（无父级 POM/工作空间）：

| 子项目 | 类型 | 端口 | 核心技术 |
|---|---|---|---|
| `vibe-music-server/` | Spring Boot 3 后端 | 8080 | Java 17, Maven, MyBatis-Plus 3.5.9, MySQL, Redis, MinIO, LangChain4j 0.36.2 |
| `vibe-music-admin/` | 管理端 SPA | 8089 | Vue 3, Vite 6, Pinia, Element Plus, Tailwind CSS, vue-pure-admin |
| `vibe-music-client/` | 用户端 SPA | 8090 | Vue 3, Vite 6, Pinia, Element Plus, Tailwind CSS, ArtPlayer |

**远程仓库：** `github.com/jakehatelov333/music`（当前分支 `test1`）

## 常用命令

### 服务端 (`vibe-music-server/`)

本机日常使用优先从仓库根目录在 PowerShell 7 运行低内存入口：

```powershell
& ./workflows/scripts/start-backend.ps1 -JavaHome 'D:/jdk/jdk-21.0.13+9'
```

入口离线打包到新的 `out/backend-runs/` 目录，再用独立 Java 进程启动，日志与 PID 记录也在该目录。默认 32 MiB 初始堆、256 MiB 最大堆、G1 GC、四核内部池预算和 2–32 个 Tomcat 工作线程；这不是进程总内存上限。代码修改后重新启动入口以加载新包；需要开发热更新时使用下方原有命令。端口已占用时入口保留已有服务并报错。可用 `-Collector Serial` 进一步降低内存，实测存在更长的偶发暂停。详见 [后端内存说明](vibe-music-server/docs/backend-memory.md)。

```bash
cd vibe-music-server
mvn spring-boot:run                        # 启动开发服务器 (8080)
mvn -B -ntp verify                         # 构建 + 全部测试（CI 使用的命令）
mvn test -Dtest='!RedisConnectionTest,!VibeMusicServerApplicationTests'   # 离线全量回归
mvn test -Dtest=AgentEvalReportTest        # 只跑 Agent 离线评测（cases.json 用例集）
mvn test -Dtest=SongArtistContractTest#方法名 -DfailIfNoTests=false   # 单个测试方法

# 真实模型在线评测（会产生付费调用；三者缺一则整类跳过并写报告说明原因）
AI_EVAL_ONLINE=1 DASHSCOPE_API_KEY=<key> mvn test -Dtest=AgentOnlineEvalTest -Donline=true
```

> `RedisConnectionTest` / `VibeMusicServerApplicationTests` 是仅有的两个需要真实 MySQL/Redis/MinIO + `.env` 的 `@SpringBootTest`；离线开发与本地回归必须排除它们。

### 管理端 (`vibe-music-admin/`)

本机日常使用可从仓库根目录以 PowerShell 7 运行：

```powershell
& ./workflows/scripts/start-admin.ps1
```

入口将管理端构建到新的 `out/admin-runs/` 目录，再提供本地预览和 `/api` 代理，不常驻源码监听和开发转换缓存。它保留 8089 端口；端口占用时保留已有服务并报错。代码修改后需重建、重启，开发热更新仍用下方 `pnpm dev`。这是本机使用模式，不作为生产部署入口；使用方式与测量限制见 [管理端性能说明](vibe-music-admin/docs/admin-memory.md)。

```bash
cd vibe-music-admin
pnpm install && pnpm dev     # 安装依赖 + 启动 (8089)
pnpm build                   # 生产构建
pnpm lint                    # ESLint + Prettier + Stylelint 全量检查并自动修复
pnpm typecheck               # tsc --noEmit && vue-tsc --noEmit --skipLibCheck
pnpm test                    # node:test；含纯逻辑和真实 Vue renderer 的图表生命周期测试
```

### 用户端 (`vibe-music-client/`)

```bash
cd vibe-music-client
pnpm install && pnpm dev     # 安装依赖 + 启动 (8090)
pnpm build                   # 生产构建
pnpm lint                    # ESLint 检查（lint:fix 自动修复）
pnpm type-check              # vue-tsc --noEmit
pnpm test                    # node:test 纯 TS 测试（tests/*.test.mjs，无需挂载 Vue）
```

### CI (`.github/workflows/ci.yml`)

三个常规 job：后端 `mvn -B -ntp verify`（含离线评测报告上传）、用户端 `pnpm type-check && pnpm build`、管理端 `pnpm build`。
另有手动触发的 `online-eval`：需仓库 Secret `DASHSCOPE_API_KEY` + `-Donline=true`，执行 `AgentOnlineEvalTest`（真实模型）并上传 `agent-online-eval-report` artifact。缺 Secret 时只输出 `::warning::` 说明未执行 —— 不要把它当成通过。
workflow 只在 `main` / `master` / `develop` 的 push 和所有 PR 上触发，当前开发分支 `test1` 的 push 不会自动跑 CI。后端 job 直接执行 `mvn verify`，没有加 `-Dtest` 排除真实依赖用例（见上）。

## 服务端架构 (`cn.edu.seig.vibemusic`)

**包结构：** `controller/`（27 个 REST 控制器）、`service/` + `service/impl/`、`service/agent/`、`service/ai/`、`service/artist/`（QQ 音乐歌手资料）、`service/cover/`（专辑封面检索）、`service/lyrics/`、`mapper/`（接口 + `resources/mapper/*.xml`）、`model/entity|dto|vo|agent`、`config/`、`interceptor/`、`security/`、`memory/`、`task/`、`tool/`、`handler/`、`result/`、`util/`、`constant/`、`enumeration/`（12 个枚举）

### 认证与鉴权链路

- JWT（Auth0 java-jwt），密钥 `VIBE_MUSIC`，有效期 6 小时，Token 存 Redis（database 1）。
- `WebConfig` 注册两个拦截器：`LoginInterceptor`（order 0，`/**`）→ `RateLimitInterceptor`（order 1，`/**`）。注意「不经过登录校验」有两种来源，语义不同：`excludePathPatterns` 是 **`LoginInterceptor` 完全不执行（`RateLimitInterceptor` 仍生效）**，`PathConstant` 白名单是 **`LoginInterceptor` 执行但匿名放行**。
- `LoginInterceptor` 的逻辑是「先查 token，再判路径」：无 token 时若路径命中 `PathConstant` 白名单（歌单列表/详情、歌手详情、歌曲列表/详情、专辑、`/ai/**`）或拦截器内联的 `/playlist/getRecommendedPlaylists`，则放行，否则 401。有 token 时校验 Redis 中的 token 存在性 + `RolePermissionManager.hasPermission(role, uri)`，失败返回 403。`WebConfig.excludePathPatterns` 里的登录/注册/验证码、Banner 列表、歌手列表、推荐歌曲、搜索等路径**完全不经过拦截器**；这些老接口若需要可选登录身份，是在 Service 里手动解析 `Authorization`（如 `SongServiceImpl`），不是读 `ThreadLocalUtil`。
- 角色-路径映射在 `application.yml` 的 `role-path-permissions.permissions`（`ROLE_ADMIN` → `/admin/`；`ROLE_USER` → `/user/ /playlist/ /artist/ /song/ /album/ /favorite/ /play-history/ /comment/ /banner/ /feedback/ /ai/`），由 `RolePathPermissionsConfig` 绑定。
  - ⚠️ 匹配用的是 `requestURI.startsWith(prefix)`，前缀带斜杠。因此**不能**设计 `DELETE /play-history` 这种「前缀本身」的路径（会被 403），要写成 `/play-history/clear`。
- **新增公开端点先确定身份语义，不要无脑改两处**：
  - 「匿名可读、登录后个性化」→ 只加 `PathConstant` 白名单。拦截器会运行：无 token 放行、有 token 校验并把身份放进 `ThreadLocalUtil`，Service 用 `optionalUserId()` 读取。
  - 完全公开、不读取身份 → 加 `WebConfig.excludePathPatterns`（拦截器不运行）。
  - 需要登录的路径两处都不能加。`PlayHistoryEndpointSecurityTest` 用生产 `WebConfig` + `LoginInterceptor` 验证这条线。
- 身份通过 `ThreadLocalUtil` 传递；`security/PlaylistAccessService.requireUserId()` 取强制登录用户（游客抛 401），`optionalUserId()` 取可选登录用户（用于「匿名可见但登录后个性化」的端点）。
- 限流在 `security/RedisRateLimiter` + `RateLimitInterceptor`。

### Agent（AI 对话）—— 本项目最核心的子系统

模型：DashScope `qwen-flash`（`langchain4j.dashscope.model-name`），阻塞式 + 流式两套模型。

**每次请求装配一套独立实例**（`service/ai/AiAssistantFactory`）。四件事：

1. **可信上下文**：`AgentContext.of(userId, chatId, taskId, sink)` —— **工具方法签名里没有任何用户标识参数**，模型无法伪造身份。工具 bean 是 Spring 单例但本身无状态，通过 `withContext(context)` 派生带上下文的新实例，因此并发请求天然隔离，不依赖 ThreadLocal。
2. **指标采集**：`MeteredChatModels` 包装模型，把调用次数与**真实** Token 用量（取自 `Response#tokenUsage()`，拿不到记 `UNAVAILABLE`，绝不估算）写入 `AgentMetrics` → `tb_ai_task_metric`。
3. **事件出口**：`AgentEventSink` 让工具层直接上报工具开始/结束/结构化结果/等待确认。
4. **系统提示词**：由 `AgentSystemPrompt#build(userId, chatId)` 运行时组装。⚠️ **`MusicAssistant` 上的 `@SystemMessage` 必须保持删除状态** —— LangChain4j 0.36.2 的注解优先会让 `systemMessageProvider` **静默失效**（不报错，个性化悄悄不生效）。回归手段：`SystemMessageInjectionTest`。

**工具返回协议**（`tool/MusicTools.java` 9 个只读工具 + `tool/PlaylistActionTools.java` 1 个写工具）：
统一返回 `ToolResult` 的 **JSON 文本**（不是让框架序列化对象 —— LangChain4j 对非 String 返回值会走自己的 `Json.toJson`，字段不可控）。序列化统一走 `model/agent/AgentJson`（注册 JSR-310 模块；曾因裸 `ObjectMapper` 导致 `confirm` 事件里的 `LocalDateTime` 退化成 `{}`）。
`code` 语义：`OK` / `EMPTY`（查询成功但无命中，**不是失败**）/ `INVALID_ARGUMENT` / `UNAUTHORIZED` / `REJECTED` / `NOT_FOUND` / `ERROR`。
`kind` 决定前端渲染组件：`SONG_LIST` / `ARTIST_LIST` / `ARTIST_DETAIL` / `PLAYLIST_LIST` / `PLAYLIST_PREVIEW`（确认卡片）/ `PLAYLIST_CREATED` / `TEXT`。前端只依据 `kind` 选组件，不解析 `message`。
工具经 `MusicTools#withContext` 暴露，`AgentToolCodes` / `AgentToolKinds` 集中管理取值。

**SSE 协议**（`POST /ai/chat/stream`，事件名 = `AgentEvent.type()`，data 一律纯文本）：
`start` → (`tool` / `songs` / `confirm`)\* → `token`\* → `task` → `done`（失败时 `task(false, failureCategory)` → `error`）。
`taskId` 关联同一任务的多个事件，`toolCallId` 关联同一次工具调用的 start/end/结构化数据。
`token`/`done`/`error` 沿用旧格式，新增事件是叠加的（旧前端不会报错）。

**输出护栏（重要契约）**：`done` 是权威最终文本，`token` 只是渐进预览。模型有概率跳过写工具却声称「已生成预览，请在下方确认卡片中确认」——用服务端事实校正：声称有待确认卡片必须真的产生过 `pendingTaskId`，声称已创建必须真的有 `playlistId`，否则替换为如实说明并置 `outputGuarded=true`（落库到 `tb_ai_task_metric.output_guarded`）。第三类是**声称「已按播放历史过滤」**：当前没有任何工具具备该能力（`searchPlaylistCandidates` 排除的是「本会话近期歌单用过的歌」，与 `tb_play_history` 无关），故一律校正；判定依赖 `AgentMetrics.playedHistoryFiltered` 这个事实位（默认 false），将来真加了能力只需在工具里调 `markPlayedHistoryFiltered()` 即可放行。正则要求完成态标记，不误伤「你是想让我去掉听过的歌吗」这类复述与建议。**前端必须用 `done` 覆盖已累积的 `token` 文本**。

**异常结算**：`AiController.StreamSession.settle()` 用 CAS 保证「写指标 + 释放会话租约 + 关闭通道」只执行一次；成功/失败/超时/客户端断开都走同一路径（断开时 `failureCategory=INTERRUPTED`），页面不会永久停在加载态。

**待确认任务状态机**（`service/agent/PendingActionService`，表 `tb_agent_pending_action`）：
`PENDING → EXECUTING → SUCCEEDED|FAILED`，旁支 `CANCELLED` / `EXPIRED`（默认 30 分钟 TTL，`ai.pending-action-ttl-minutes`）。
三层数据库级防护：① 用 `UPDATE ... WHERE status='PENDING'` 抢占（返回 1 才执行，其余返回已落库结果）；② `EXECUTING` 超 60 秒视为僵死进程残留，允许同 `taskId` 重新抢占；③ 真实创建复用 `tb_playlist_create_request` 收据表，崩溃重试命中收据返回同一歌单。另有乐观锁 `version` 防止「确认的是旧预览、执行的是新内容」。
**确认时每次重新鉴权**：从当前 JWT 重取身份（游客 401）→ 校验任务归属（非本人一律 404，不泄漏存在性）→ 校验状态与有效期 → 校验版本 → 校验歌曲仍存在 → 校验业务规则。客户端参数一律不信任。
接口：`GET /ai/actions/pending?chatId=`、`GET|PUT /ai/actions/{taskId}`、`POST /ai/actions/{taskId}/confirm?version=`、`POST /ai/actions/{taskId}/cancel`（全部要求登录）。
预览与执行**共享同一份 `PlaylistDraft`**，因此不存在「看到的和写进去的不一致」（评测用例 `mismatch-01` 有数据库级断言）。

**个性化与记忆**（文档：`vibe-music-server/docs/agent-protocol.md`、`agent-personalization.md`）：
- 系统提示词 = 基础提示词 + `ChatSummaryService.renderSummaryBlock(chatId)`（滚动摘要，`ai.summary.*`）+ `UserMusicProfileService.renderPreferenceBlock(userId)`（音乐画像，游客只拿摘要、不拿画像）。注入内容**全部来自服务端数据库**，请求路径上不额外调模型。
- 画像事实来自收藏与自建歌单（**显式信号**）+ 播放历史（**隐式信号**，独立字段），TTL 内直接读库；偏好概述用 qwen-flash 生成并按事实指纹缓存。
  - **显式与隐式绝不能混**：`top_styles` / `top_artists` 只由收藏与自建歌单产生；播放历史只进 `played_song_count` / `recent_play_artists`，**绝不写入 `top_artists`**，也绝不覆盖用户手动设置的偏好。
  - 隐式信号门槛：一位歌手至少要有 **2 首不同歌曲**被播放过才进入 `recent_play_artists`（单曲循环 500 次也不算）；SQL 按「播放过的不同歌曲数」排序，而不是总播放次数。没有固定权重、没有衰减算法。
- 会话结束**异步**整理记忆与画像（`scheduleMemoryMaintenance`，延迟 1 秒），失败只记日志。
- `GET /ai/profile` 只返回当前登录用户自己的画像（游客 401）。
- 选曲去重：读取当前用户当前会话最近 N 条歌单预览（`ai.playlist-history.lookback`），在 SQL 层排除已用歌曲，避免连续创建同类歌单时整组重复。

**预算**：`ai.max-tool-calls`（当前 6）、`ai.timeout-seconds`（60）、`ai.max-output-tokens`（512），由 `AiRunBudget` + `BoundedChatModels` 约束。工具/模型调用超限抛异常，被 `AiController.classify()` 归到 `TOOL_ERROR`。

### 其它要点

- **多歌手**：`tb_song_artist` 关系表 + `SongArtistService` / `ArtistNameParser`。`SongRef.artists` 是结构化列表，`artistName` 是兼容用展示串（「银临 / Aki阿杰」）。详见 `docs/phase6-song-multiple-artists.md`。
- **两段式建库**：专辑/单曲上传「确认后创建」，`ArtistProvisioningService` 负责缺失歌手的创建。上传草稿只存在 Redis（歌曲用 `SongUploadServiceImpl.UPLOAD_TTL_HOURS`、专辑用 `album-upload.session-ttl-hours`，均为 12 小时，按最后活动时间续期）；**没有进程内会话回退**，过期即不可恢复，暂存文件由每小时任务回收。详见 `docs/phase6-*.md`、`docs/plans/2026-10-19-backlog-task-list.md`。
- **媒体清理管线（改删除逻辑前必读）**：业务删除不直接删 MinIO 对象，而是在事务内 `MediaCleanupService.enqueue()` 登记 `tb_media_cleanup_task`，提交后 worker 核对 7 类引用列，无引用才删。可靠性只来自任务表（不依赖 `afterCommit` 或内存）；引用判据是「URL 以对象键结尾」（同一对象并存多种主机名前缀）；状态机 `PENDING → RUNNING(租约+代次) → SUCCEEDED / RETRY_WAIT / FAILED / RETAINED`，`MediaCleanupRetryTask` 每 30 秒兜底。**只允许删除单个完整对象 key，禁止前缀/通配符/批量删除**。详见根 `README.md`「媒体清理与对象存储生命周期」。
- **账号删除**：管理员单删/批删与用户自助注销统一走 `AccountDeletionService`；`tb_feedback.user_id` 是 `ON DELETE RESTRICT`，必须先删反馈；头像与自建歌单封面登记媒体清理任务，`tb_account_cleanup_task` 只放无法做引用核对的资源（如 Redis token）。
- **歌手资料与封面检索**：`service/artist/`（QQ 音乐歌手候选/资料/头像）、`service/cover/`（按专辑搜封面）。接口只返回 CDN 候选、不落盘；管理员选中后才下载到 staging。歌手头像按 mid 拼地址并校验格式，接口不接受任意 URL（防 SSRF）。
- **上传清理**：`task/SongUploadCleanupTask`、`AlbumUploadCleanupTask` 清理过期暂存；待确认任务过期由 `AgentPendingActionExpiryTask` 扫描；媒体对象删除由 `MediaCleanupRetryTask` 兜底。
- **AI 可观测性（Trace/Span）**：`service/agent/trace/`（采集 `AgentTraceRecorder` / `AgentTrace`、脱敏 `TraceRedactor`、快照 `TraceSnapshotBuilder`、查询 `AiTraceQueryService`、费用 `AiCostCalculator`）+ `controller/AdminAiTraceController`（`/admin/ai/**`，仅 `ROLE_ADMIN`）。**采集点只有两处**：`MeteredChatModels`（真实 messages/tools/响应/tokenUsage）与 `TracedToolExecutors`（模型原始 Tool Call + 真实执行）。工具侧用 `ToolCallScope` 把服务端 `span_id` 绑进 `AgentContext.nextToolCallId`，因此 **SSE `toolCallId` == `tb_ai_trace_tool_call.span_id`**，关联不靠时间接近。系统提示词按 SHA-256 建版本库（`tb_ai_trace_prompt`），动态块注入状态来自 `AgentSystemPrompt.assemble()` 的实测结果。**采集是旁路：异常只计数不抛出**。口径/隐私/费用/一致性规则见 `docs/ai-observability.md`，改这里之前先读它。
- **排序白名单**：列表接口的排序字段必须经 `util/SortWhitelistUtil` 校验，禁止直接拼接前端传入的列名。
- **MinIO**：`MinioService` 封装；对象名解析对端点迁移做了兼容。另见 `docs/` 下相关记录。
- **数据库脚本**：`vibe-music-server/sql/`。`vibe_music.sql` 是初始建表，其余为幂等增量迁移：`phase2_*`（聊天/收藏/个人歌单）、`phase3_playlist_state_and_cover.sql`、`phase4_agent_actions.sql`、`phase5_personalization.sql`、`phase6_*`（多歌手，含 `_rollback`）、`phase7_conversations.sql`、`phase8_ai_memory_preferences.sql`、`phase10_account_cleanup.sql`、`phase11_artist_profile.sql`、`phase12_play_history.sql`、`phase13_ai_observability.sql`（4 张 Trace 表，只增不改）、`phaseC_media_cleanup.sql`、`phaseD_account_cleanup.sql`、`album_migration.sql`、`migration_lyrics.sql`。**改表结构要同时加迁移脚本**。
- **播放历史**：`tb_play_history`，唯一键 `(user_id, song_id)`（每个用户每首歌一行，重复播放是 UPDATE 不是追加）。`song_id` / `user_id` 都是 `ON DELETE CASCADE`，所以删歌 / 删号时历史自动消失；读查询另外 `INNER JOIN tb_song` 兜底，孤儿行永远不会返回。接口在 `PlayHistoryController`（`/play-history/**`，全部要求登录，且**不接受任何 userId 参数**）。
- MyBatis-Plus 驼峰映射 + `tb_` 前缀；`log-impl` 刻意设为 `NoLoggingImpl` 以免 SQL 参数泄露密码和聊天内容。

### 测试

- `AbstractAgentTest` 是 Agent 测试的共享基座：**真实 MySQL 兼容模式 H2 内存库 + 真实 mapper SQL + 真实业务服务**，刻意不用 mock 覆盖业务层（要验证的正是「确认前不写库」「幂等不重复建歌单」「越权被拒绝」这类数据库层面的事实）。**模型是唯一被替换的部件**（脚本化替身）。
- `agent/eval/AgentEvalReportTest` 跑 `src/test/resources/agent-eval/cases.json` 的离线用例（当前 50 条，测试断言其数量落在 30~50），输出 `target/agent-eval/report.md|json`，断言失败即构建失败（评测进 CI）。**它的模型是脚本替身，无论配没配 Key 都不会请求 DashScope** —— 加 `-Donline=true` 也不会有任何效果。
- `agent/AgentOnlineEvalTest` 才是真实模型评测（10 个场景，复用生产 `LangChain4jConfig` 的真实 Qwen Bean + 真实 `AiServiceImpl`/`MysqlChatMemoryStore` + `PersonalizedSystemPrompt`），输出 `target/agent-online-eval/report.md|json`。需 `AI_EVAL_ONLINE=1`、`DASHSCOPE_API_KEY`、`-Donline=true` 三者齐备；缺任一则整类跳过（不报错）但仍写报告说明原因，因此不会弄挂离线 `mvn verify`。
  - **工具参数只能从 `chat_messages.TOOL_REQUEST` 读**：`AgentEvent` 没有参数字段，用事件只能验证「调了哪个工具」，验证不了「参数填对没有」。解析器是 `agent/eval/OnlineEvalTranscript`（容错：半段工具交换与坏行都跳过）。
  - 断言只基于可观察事实（工具名、参数、数据库状态），不逐字比对最终文本；唯一的文本断言是「不能声称完成了没发生的事」。
- 除 `RedisConnectionTest`、`VibeMusicServerApplicationTests` 这两个真实环境集成测试外，测试不依赖 MySQL / Redis / MinIO / DashScope，可在 CI 中稳定重复执行；本地离线回归用上面的排除参数。

### 敏感配置（务必遵守，见 `SECURITY.md`）

曾发生过 DashScope API Key 与 QQ 邮箱授权码被明文提交的泄露事件。现行规范：

- **任何密钥只允许通过环境变量 / `vibe-music-server/.env` 注入**（`spring.config.import: optional:file:./.env[.properties]`）；`application.yml` 里只允许 `${ENV_NAME:}` 占位符。模板见 `.env.example`（不含真实值）。
- `config/SecretsGuard` 启动期体检：prod 环境缺任一密钥直接启动失败，本地只告警。新增第三方服务时先在 `.env.example` 登记变量名，再登记到 `SecretsGuard.REQUIRED_SECRETS`，最后写配置占位符。
- `scripts/check-secrets.ps1 -Install -Repo <repo>` 安装 pre-commit 钩子拦截明文密钥。误提交即视为泄露，立即吊销重发。

## 用户端架构 (`vibe-music-client/`)

- Vue 3 Composition API + `<script setup>`；Pinia 持久化到 localStorage。
- **自动导入**：unplugin-auto-import 导入 vue/vue-router/pinia API 及 `src/utils/`、`src/stores/`、`src/hooks/` 导出；unplugin-vue-components 自动注册组件。新增工具函数无需手写 import。
- **纯逻辑测试**：`tests/*.test.mjs` 用 `node:test` + `typescript.transpileModule` 直接加载 `.ts`，覆盖 SSE 区块模型、AI Markdown、播放判定、收藏/歌单竞态等，不挂载 Vue 组件；用 `pnpm test` 运行。
- **Axios baseURL 硬编码 `http://localhost:8080`**（`src/utils/http.ts`），**但 AI 相关请求走 `VITE_AI_BASE ?? ''` 同源**（`src/api/agent.ts`、`api/ai.ts`）—— 因为游客会话身份在 Cookie 里，跨端口收发不稳定，同源才能保证连续对话。
- AI 流式必须用**原生 fetch**（axios 不支持 `ReadableStream`）。SSE 事件在 `src/utils/aiConversation.ts` 被组装成**区块模型** `Block[]`（`text` / `tool` / `songs`（分页卡片）/ `confirm`（确认卡片）/ `notice`），Markdown 经 `src/utils/aiMarkdown.ts` 安全渲染。`AiWidget.vue` 是全局浮窗（拖拽、游客模式、刷新后按 taskId 查回确认卡片）。
- 路由（history 模式）：`/landing`、`/login`、`/` 首页、`/library` 曲库、`/artist` + `/artist/:id`、`/album` + `/album/:id`、`/playlist` + `/playlist/:id`、`/my-playlists/:id?`、`/like`、`/play-history`、`/user`。
- ArtPlayer 播放器 + `hooks/useAudioPlayer.ts` 管理播放状态；歌词组件在 `components/Lyrics/`。
- **播放历史**（`utils/playHistory.ts` + `api/playHistory.ts` + `pages/play-history/`）：
  - **有效播放判定在纯函数 `PlaybackTracker` 里**（不依赖 Vue，可直接 `node --test`）：累计「真正在播」≥ `min(5s, 时长×50%)` **且**位置 ≥ `min(5s, 同一阈值)` 才算一次（阈值 2026-10-20 从 30 秒下调到 5 秒：实测「听十几秒就切歌」才是常见行为，30 秒会让功能体感上等于失效）；**开始播放本身不上报**，所以页面加载 / 误点 / 初始化都不会产生记录。
  - 每次播放尝试生成一个 `playId` 幂等键，网络重试复用同一个；切歌或重新点播才换新键。后端据此去重。
  - 上报是 fire-and-forget，失败静默（`X-Silent-Request` 让 `http.ts` 不弹进度条、不弹全局错误）。游客不上报。
  - `onMounted` 注册的 `ended` 监听是 `onEnded`（不是 `nextTrack`），`onUnmounted` 必须移除**同一个引用**，否则会留下悬挂监听。

## 管理端架构 (`vibe-music-admin/`)

- Element Plus 的模板和 TSX 组件由构建插件按需引入；全局保留 loading 指令、程序式消息样式及第三方表格依赖的样式。直接以 `h(ElComponent)` 渲染的组件须在对应模块导入样式。
- 图表页从 `@/plugins/echarts` 导入本地 `useECharts`；引擎不再全局加载，容器替换、主题切换及组件卸载会释放旧实例和 ResizeObserver。
- 基于 vue-pure-admin 模板。Axios 默认直连 `http://localhost:8080`；开发和本机预览均另保留 `/api` 代理到该后端（路径重写移除 `/api`）。
- Vue Router **hash 模式**，路由模块自动从 `src/router/modules/*.ts` 导入（home、user、artist、song、songUpload、album、playlist、feedback、banner、error、remaining）；路由守卫验证 Cookie 中 token + userInfo 的 roles，白名单 `["/login"]`。
- 视图按业务模块划分：`views/{user,song,artist,album,playlist,banner,feedback}/`；上传功能独立在 `views/song-upload/`、`views/album-upload/`（路由 `/song-upload/index`、`/album-upload/index`，对应后端 `SongUploadController`、`AlbumUploadController` 的两段式建库流程）。上传页草稿只认 Redis，刷新后按会话恢复；剩余时间只展示后端返回的 `expiresAt`。
- 歌手表单支持从 QQ 音乐搜索并自动填充资料/头像（`views/artist/form/` + `api/artistProfile.ts`）；歌曲上传页支持按专辑搜索封面（`api/songUpload.ts` + 后端 `AdminSongCoverController`）。两处都只取候选，选中后才落盘。
- 列表页列头排序依赖 `pinyin-pro`（拼音排序）与后端排序白名单字段，表头排序图标位置有专门样式约定。
- 自定义指令：auth、copy、longpress、optimize、perms、ripple。
- Tailwind CSS 暗色模式（class 策略），`preflight: false` 避免与 Element Plus 冲突。

## 文档索引

`vibe-music-server/docs/` 下有分阶段方案与验收记录：`agent-protocol.md`（Agent 协议权威说明）、`agent-personalization.md`、`agent-demo.md`、`agent-deployment.md`、`agent-e2e-verification.md`、`ai-observability.md`（Trace/Span 采集与口径）、`phase1-security.md`、`phase2-*`、`phase3-*`、`phase6-song-multiple-artists.md`、`phase9-conversations-account-agent-fixes.md`、`phase12-play-history.md`、`2026-10-15-project-minio-audit.md`、`plans/`（当前遗留清单 `2026-10-19-backlog-task-list.md`）。根目录另有 `README.md`（含媒体清理管线与架构图）、`agent_ai_plan.md`、`change_files.md`、`future_plan.md`、`SECURITY.md`。

**修改 Agent 相关代码前先读 `docs/agent-protocol.md`** —— 它记录了 SSE 契约、工具返回协议、状态机与幂等设计的完整理由，多数"看似可以简化"的地方都有明确的反例。
