# AGENTS.md —— 本地开发与 AI 维护说明

> 本文档描述**本地开发**依赖的启动方式，以及 AI 开发维护工作流的项目入口。
> 下文路径为本机（lsx）实际安装位置，仅适用于本机；换机器时请按实际安装位置替换。
> 任何账号或密钥仍不得写入本文档或提交到仓库（参见 `SECURITY.md`）。

后端 `vibe-music-server` 启动前，本机需已运行 MySQL（默认 3306）、Redis（6379）、MinIO（9005）。后端与两个前端的启动命令见 `CLAUDE.md`。

## 1. Redis（本地开发）

**启动**：进入本地 Redis 安装目录下的 `bin` 目录，直接运行服务端可执行文件（**不带配置文件**，使用默认设置）：

```bash
cd D:\delelop\redis-6.2.1\bin
.\redis-server.exe        # Windows Git Bash / PowerShell 均可，默认监听 6379
```

**验证**：

```bash
.\redis-cli.exe ping      # 期望输出：PONG
```

**注意事项**：

- 若改用配置文件方式启动（`redis-server.exe xxx.conf`），必须先确认 conf 里的 `dir`、`logfile` 等路径在本机真实存在。路径失效时 Redis 会以 `Can't chdir to '...'` 直接退出（退出码 1），且错误只写在 conf 指定的 logfile 里，控制台无输出，容易误判为"静默失败"。
- 不带配置文件启动即为无持久化的默认实例，本地开发（token、限流计数等）足够使用。

## 2. MinIO（本地开发）

**启动**：进入 `minio.exe` 所在目录，指定本地数据目录启动：

```bash
cd D:\delelop\minio\bin
.\minio.exe server D:\delelop\minio\data --console-address "127.0.0.1:9000" --address "127.0.0.1:9005"
```

- API 监听 **9005**（与后端 `application.yml` 的 `minio.endpoint` 一致），管理控制台监听 **9000**。
- 凭据通过环境变量 `MINIO_ROOT_USER` / `MINIO_ROOT_PASSWORD` 传入，取值需与后端 `.env` 中的 `MINIO_ACCESS_KEY` / `MINIO_SECRET_KEY` 保持一致；不要在命令行或文档中明文写出真实值。

**验证**：

```bash
curl -o /dev/null -w "%{http_code}\n" http://127.0.0.1:9005/minio/health/live   # 期望：200
```

控制台浏览器访问 `http://127.0.0.1:9000`。

## 3. 启动顺序（本地开发）

1. MySQL（本机服务，通常已随系统自启）
2. Redis（见上文第 1 节）
3. MinIO（见上文第 2 节）
4. 后端 `vibe-music-server`（8080），随后按需启动管理端（8089）与用户端（8090）

## 4. AI 日常开发维护入口

用户要求「执行一轮日常维护」「按工作流开发」「继续上次维护」时，先读 [workflows/maintenance.md](workflows/maintenance.md)，再按 [任务清单](workflows/tasks.md) 和最近一份 [执行记录](workflows/runs/) 接续工作。明确的单次开发需求也可以沿用该流程记录进度，不自动扩展任务范围。

- 每轮默认推进一个明确任务；没有可执行任务时，巡检并记录候选问题，不自行增加产品功能。
- 禁止批量删除文件或目录，包括经构建脚本间接执行的目录清理。现有管理端 `pnpm build`、`clean:cache` 和 `scripts/mvn-locked.sh` 不适合作为本工作流入口；使用 `workflows/scripts/check.ps1` 提供的验证方式。
- 保护会话开始前已有的修改和运行中的服务。提交、推送、部署、付费模型调用及业务数据修改以用户当前和此前仍有效的授权为准；工作流本身不扩大授权。
- 用户已于 2027-01-01 授权从本次开始将 GitHub 交付列入工作流。任务验收通过后，默认按 `workflows/maintenance.md` 的 GitHub 交付步骤提交并推送本次相关改动；后续任务优先使用任务分支，交付回复包含远端核对结果与提交链接。
- 使用 xingchi API 时，遵守用户提供的禁用 Magpie 服务规则，不启动、探测或回退到 Magpie。
