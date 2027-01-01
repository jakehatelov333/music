# 管理端性能与本地使用

管理端占用需要分开看：8089 的 Node 服务进程、浏览器 JavaScript 堆，以及 Chrome 的整个进程树。构建文件变小不能直接换算成节省了多少进程内存。

## 本机日常使用

安装管理端依赖并启动后端后，在仓库根目录的 PowerShell 7 执行：

```powershell
& ./workflows/scripts/start-admin.ps1
```

入口在新的 `out/admin-runs/<时间-随机值>/build` 中构建，再以精简 Vite 配置提供预览。默认端口 8089，保留 `/api` 到本机 8080 的代理；不加载开发插件，不监听源码。运行目录保存构建日志、服务日志与 `launch.json`，记录实际 PID 和构建路径。

- 修改源码后需要重新构建、重启。先核对 8089 所属进程，再停止明确的管理端 PID，重新运行入口。
- 已有服务占用端口时，入口会报错并保留该服务，不自动替换。
- 可用 `-Port 18091` 启动独立实例；可用 `-BuildDirectory <完整构建目录>` 复用已验证产物。
- `-Plan` 只展示计划，不创建目录、不启动服务。
- 构建使用新目录、关闭清空与压缩清理步骤；脚本不删除历史产物。需要批量清理时由用户手动处理。
- Node 的 256 MiB 堆上限不是进程总内存上限。首次构建需要更多临时内存，构建进程结束后才进入常驻服务阶段。

这是本机使用入口。正式部署应使用适合部署环境的静态文件服务和反向代理，并独立配置访问地址。

## 开发热更新

保留原有入口，在 `vibe-music-admin` 目录运行 `pnpm dev`。开发服务会保留源码监听、插件、依赖预构建和转换缓存；该模式占用与日常预览模式分别统计。

Element Plus 组件及其样式按模板与 TSX 实际使用引入。第三方 PureTable 内部组件的样式、直接导入后以 `h(ElComponent)` 渲染的组件样式，以及消息等程序式 API 样式需要显式保留。开发配置将 Element Plus 的纯样式入口交给 Vite 直接处理，避免新样式触发整轮依赖预构建。

ECharts 只随图表页加载。本地 `useECharts` 随容器创建图表；数据更新复用实例，容器替换或主题变化时释放旧实例，组件卸载时销毁实例并断开 ResizeObserver。生命周期正确不代表已证明所有长期内存增长都被消除。

## 复测

按 [MNT-007 执行记录](../../workflows/runs/2027-01-01-006-admin-memory.md) 中的场景及结果核对。

```powershell
& ./workflows/scripts/check.ps1 -Mode Verify -Target admin
node ./workflows/scripts/measure-client.mjs <带manifest的构建目录> admin
$env:PLAYWRIGHT_MODULE_PATH='<本机playwright模块目录>'
$env:PROBE_POWERSHELL_PATH=(Get-Process -Id $PID).Path
node ./workflows/scripts/measure-admin.mjs http://localhost:8089 <新的输出目录> <服务PID>
```

资源测量脚本统计入口与页面静态依赖闭包的 JS/CSS 字节及 gzip 大小，排除尚未打开的动态组件和媒体，不是实测传输量或 RAM。

浏览器测量使用独立 Chrome profile、1440×1000 窗口、相同合成登录与十行歌曲数据。API 全部拦截，未知接口使检查失败，不修改真实业务数据、不播放音频、不调用真实 AI。各阶段空闲 2.5 秒，再测 GC 前使用堆、显式 GC 后保留堆，以及本轮 Chrome 进程树。ServicePrivateMiB 字段只统计指定 Node PID，子进程占用另用进程树快照核对。

至少分别运行两轮一致模式的代码前后对照。浏览器整个进程的内存受运行环境影响，不能用登录堆降幅宣称复杂页面或整个浏览器也有相同降幅。开发服务与预览服务的差异属于运行模式差异。
