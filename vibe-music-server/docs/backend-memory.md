# 本地后端内存配置与测量

本配置用于本机开发验证、日常体验及个人低并发使用。日常启动在仓库根目录的 PowerShell 7 执行：

```powershell
& ./workflows/scripts/start-backend.ps1 -JavaHome 'D:/jdk/jdk-21.0.13+9'
```

该入口将 `pom.xml`、`src` 复制到新建的 `out/backend-runs/<时间-随机后缀>/server-worktree`，用本地 Maven 缓存离线打包；不运行清理命令，不复制 `.env`。打包使用 `-DskipTests`，测试验收由维护工作流先行完成。启动进程以原 `vibe-music-server` 为工作目录，由应用正常加载其 `.env` 或环境变量。日志、启动参数和 `launch.json`（PID、端口、包路径）保存在同一运行目录。

服务默认端口为 8080，监听地址沿用应用配置。端口已被占用时保留已有服务并报错；先正常停止原后端后再启动。该模式使用可执行 JAR，修改源码后重新运行入口构建新包。原有 `mvn spring-boot:run` 仍用于需要热更新的开发。

## 内存预算

| 项目 | 低内存模式 |
| --- | --- |
| 初始 / 最大 Java 堆 | 32 / 256 MiB |
| GC | 默认 G1；可显式选择 Serial |
| 空闲堆目标 | MinHeapFreeRatio=20 / MaxHeapFreeRatio=40 |
| 内部处理器预算 | ActiveProcessorCount=4，供 JVM 和库计算默认池规模 |
| Tomcat 工作线程 | 最少 2、最多 32 |
| Tomcat 连接 / 等待队列上限 | 256 / 64 |
| 后台运行 | 独立 Java 进程，构建完成后不常驻 Maven |

最大堆只限制 Java 对象堆，进程仍需要元空间、代码缓存、线程和直接内存，因此 256 MiB 不是总内存上限。四核预算不设置操作系统 CPU 亲和性。业务、鉴权、上传限制及后台补偿任务继续由原配置负责。此模式按本地小并发设计，实际更高并发场景应另行验证资源预算。

可选命令：

```powershell
# 查看计划；不创建运行目录，不构建，不启动服务
& ./workflows/scripts/start-backend.ps1 -JavaHome 'D:/jdk/jdk-21.0.13+9' -Plan

# 需要更大工作集时提高堆预算
& ./workflows/scripts/start-backend.ps1 -JavaHome 'D:/jdk/jdk-21.0.13+9' -HeapMiB 512

# 更重视内存时使用 Serial；本机实测偶发请求长尾高于默认 G1
& ./workflows/scripts/start-backend.ps1 -JavaHome 'D:/jdk/jdk-21.0.13+9' -Collector Serial

# 使用已验证且包含 low-memory 配置的包，避免重复构建；路径替换为实际产物
& ./workflows/scripts/start-backend.ps1 -JavaHome 'D:/jdk/jdk-21.0.13+9' -JarPath 'D:/path/to/vibe-music-server.jar'
```

## 可重复的进程测量

对比使用同一个已验证 JAR、同机 JDK 21.0.13 和同一数据库。默认配置与低内存配置均使用可执行 JAR，均关闭 DevTools，且都保留原本本地使用的 `TieredStopAtLevel=1`。不拿长期热更新的旧进程与新启动进程计算降幅。

以下命令使用新的测试端口，返回的 `launch.json` 记录 PID；`-ReadOnlyProbe` 延后业务清理并跳过管理员初始化，仅用于隔离测量，正常启动不带此开关：

```powershell
& ./workflows/scripts/start-backend.ps1 -JavaHome 'D:/jdk/jdk-21.0.13+9' -JarPath 'D:/path/to/verified.jar' -Mode Default -Port 18081 -Diagnostics -ReadOnlyProbe

& ./workflows/scripts/measure-backend.ps1 -JavaHome 'D:/jdk/jdk-21.0.13+9' -ProcessId <PID> -Port 18081 -OutputDirectory 'D:/java_code/music/out/backend-memory/my-run'
```

然后停止这个明确 PID 的测试实例，使用同一个包以 `-Mode LowMemory` 启动，运行同一测量命令。两轮使用相反顺序，所有实例均为新进程。

- 250 ms 采样一次进程工作集、私有内存、线程数和 CPU 时间，分别记录初始空闲、请求期间和结束后空闲。
- 测量脚本在负载前后保存 `jcmd GC.heap_info` 与 NMT summary，测量中不主动调用 GC。
- 每次预热 100 个请求，再以 40 请求/秒发送 1200 个请求；最大同时在途请求 16 个。
- 请求为 3 页曲库（每页 20 首）、全局搜索、Banner 列表。曲库的 POST 是只读分页查询；不获取音频、不上报播放、不调用真实 AI。
- 校验 HTTP 与业务成功码、曲库页数据量，保存各接口响应摘要用于对照一致性；JSON 正文不写入测量报告。
- `-Diagnostics` 对两种模式都启用 NMT 和 GC 日志；采样结果中的 CPU 时间是本进程在该阶段消耗的 CPU 秒数。

原始数据在忽略的 `out/backend-memory/20270101/`；版本控制中的验收结果见 [MNT-006 执行记录](../../workflows/runs/2027-01-01-005-backend-memory.md)。

## 本机实测结果（2027-01-01）

默认与最终 G1 配置各启动两次。下表为各次负载结束后 10 秒采样中位数的均值：

| 指标 | 默认配置 | 低内存配置 |
| --- | ---: | ---: |
| 进程私有内存 | 373.20 MiB | 294.99 MiB（降低约 21%） |
| 进程工作集 | 318.54 MiB | 261.18 MiB（降低约 18%） |
| 线程数 | 75.5 | 52 |
| 各轮正式请求 P95 | 14.24–14.91 ms | 14.13–15.59 ms |

四轮共 4800 个正式读请求全部成功，五组接口响应摘要逐项一致。676 项后端回归通过，另 1 项条件跳过。CPU 时间未显示稳定下降；以上为本地短时读负载结果，上传、AI、长期运行和更高并发仍需按实际使用验证。
