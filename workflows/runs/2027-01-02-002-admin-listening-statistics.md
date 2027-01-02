# MNT-010：管理端用户听歌统计

- 来源：用户确认「用户汇总表＋详情抽屉」MVP，要求按工作流开发。
- 状态：done（功能、自动化与隔离交互验收完成；真实账号登录后的整页联调限制见下）。日期：2027-01-02，Asia/Shanghai。
- 基线：fix/admin-login-image / 6c75bbc26a715d103a2476fb7303bff0ac6b0c56；新分支 feat/admin-listening-statistics。
- 原有未跟踪项：$null、.preview/、管理端三个开发日志，全部保留。受跟踪文件开始时干净。
- 服务基线：8080 / PID 30092（独立 JAR）、8089 / PID 36152（preview）、8090 / PID 34692（dev）。

## 范围与验收

1. 用户管理下新增听歌统计页面，服务端分页、用户名/精确 ID 搜索、近 7/30 天（北京时间含今天），按听歌时长、有效播放、最近听歌降序并稳定排序。无听歌记录的用户显示零与空时间。
2. 用户详情抽屉显示账号、选定周期汇总、补零日趋势、常听歌曲和歌手。列表与详情口径一致；合作歌曲完整计入每位歌手，歌手总量不可相加当作用户总量。
3. 复用 tb_listening_session 与用户端查询，不回填旧历史，不改采集、播放、AI 画像或业务数据。常听歌曲沿用用户端按时长排序，并明确标注。最近听歌取周期内累计快照最后接收时间。
4. 新增 /admin/ 下只读接口，实际拦截器链验证游客 401、普通用户 403、管理员可访问；只返回必要用户字段。参数严格校验，排序使用白名单，查询不加载所有用户后在内存分页。
5. 主题、窄屏、空态、失败重试、加载状态、关闭/换用户/换周期迟到响应隔离通过相关测试及浏览器验证。
6. 使用安全验证入口运行管理端类型/测试/构建及后端离线回归；按确认的 PID 更新本地服务后验证接口与页面，提交推送并核对远端 SHA 和 CI 状态。

## 设计与计划

沿用已确认原型和 frontend-design 技能：现有 Element Plus 蓝色主色、主题表面与文字变量、中文无衬线字体，标题与周期左右对齐，主表格优先、抽屉按需展示个人趋势。使用现有管理端导航、表格、分页及抽屉，不增加新的全站概览或写操作。

后端独立管理员控制器/查询服务，复用个人统计日期及明细聚合；无表迁移。前端独立 API、可取消且有版本隔离的加载逻辑和详情组件。先验证真实 SQL/鉴权/异步隔离，再构建与浏览器验收。

## 实际修改

- 新增管理员列表与详情只读接口、显式 VO、查询服务和 Mapper；服务端分页、参数边界、LIKE 字面转义和白名单排序；服务层再次检查管理员角色与身份。无记录用户返回零值，不返回用户实体或联系方式。
- 个人统计提取内部日期窗口与按用户聚合方法，管理端复用；保留原用户端身份检查。歌曲、日趋势和北京时间窗口一致，多歌手单独聚合，不乘大用户总量；不需要迁移，不回填旧历史。
- 用户管理下新增统计路由、API、列表和按需加载详情/ECharts；支持搜索、周期、排序、分页、空/加载/错误/重试，提供每日数据表、主题和窄屏布局。请求取消加请求实例比较，阻止关闭、换用户、换周期和页面销毁后的迟到结果。
- 修正加载期间临时 total=0 可能使分页组件自动回到首页的问题：本次数据完成后才挂载分页器。

## 验证与证据

| 检查 | 结果 | 证据（仓库忽略的本地产物） |
| --- | --- | --- |
| 后端离线回归：check.ps1 -Mode Verify -Target server -JavaHome D:/jdk/jdk-21.0.13+9 | 退出 0；689 项，688 通过、0 失败、0 错误、1 既有条件跳过。新增 12 项通过（9 项真实 SQL/服务，3 项生产拦截器链/接口契约） | out/maintenance/20270102-203439-35e3ebe0/report.md 及 surefire 报告 |
| 管理端：check.ps1 -Mode Verify -Target admin -Build | 退出 0；tsc、vue-tsc、35/35 测试（新增 9 项）、安全独立目录 Vite 构建通过 | out/maintenance/20270102-203628-fbfbb076/report.md |
| 真实 MySQL Mapper 验证 | 退出 0；8 组通过：分页聚合、搜索转义、最近排序、零记录用户、列表详情一致、合作歌手、歌曲/补零趋势、30 天边界；只写连接内临时表，关闭后消失，未改业务数据 | out/admin-listening-statistics/20270102/LocalAdminListeningDatabase.java、mysql-verification.log |
| 隔离浏览器交互 | 真实生产 Vue 组件＋模拟 API、Element Plus 与真实 ECharts：25 用户翻第二页保持页码、7/30 天切换、用户名/ID 搜索、无匹配空态、零记录详情、三种排序选择、每日数据展开、列表 503/详情 403 后重试恢复；暗色列表/详情与 390×844 窄屏检查通过，整页无横向溢出，控制台 error/warn 为空 | out/admin-listening-statistics/20270102/fixture/、fixture-build/、verification.json；浏览器现场目视验证 |
| 本地匿名鉴权与代理 | 新接口两路径在 8080 直连与 8089 /api 代理均 401；两端页面 200；公开 Banner API 在后端及两端代理均 200/code=0 | verification.json |

首轮新增后端测试编译遇到泛型 ThreadLocal 返回值与 AssertJ 的重载歧义，显式转 Object 后重跑完整回归通过。失败证据 out/maintenance/20270102-203232-bcb4b7cc/；不将初轮失败计为通过。一次公共接口冒烟误用 /banner/enabled（401），核对实际路由后改用 /banner/getBannerList，三处通过。

## 本地服务与验收限制

核对 PID 和命令行后，仅替换本轮需更新的后端与管理端，保留用户端 PID 34692。后端使用已通过回归的源码副本离线 package（-DskipTests，无 clean），管理端使用本轮安全构建。

| 服务 | 结果 | 产物/启动记录 |
| --- | --- | --- |
| 后端 8080 | PID 30092 → 33136 | out/maintenance/20270102-203439-35e3ebe0/server-worktree/target/vibe-music-server-0.0.1-SNAPSHOT.jar；out/backend-runs/20270102-204241-f7089d76/launch.json |
| 管理端 8089 | PID 36152 → 36888 | out/maintenance/20270102-203628-fbfbb076/admin-build；out/admin-runs/20270102-204303-0d5adc3c/launch.json |
| 用户端 8090 | PID 34692 保持 | 既有开发服务，页面及公开代理通过 |
| 隔离验收 18189 | 本轮 PID 17240，完成后核对命令行并停止，关闭测试标签页 | 仅模拟 UI 数据，未接入真实接口，未播放音频 |

后端重启后原登录会话失效，真实管理端新页面正确显示「登录已过期，请重新登录」。未读取用户凭据、伪造真实会话或修改业务数据。真实已登录账号的新接口＋整页浏览器联调尚未确认；本轮界面交互、真实 SQL 和生产鉴权链分别验收，不声称完整真实账号端到端验证通过。用户重新登录后可从「用户管理 → 听歌统计」查看实际数据。

## GitHub 交付

- 分支：feat/admin-listening-statistics，只暂存本任务 16 个源码、测试和工作流文档文件；原有未跟踪项继续保留。
- 功能提交：8ed8c3c64cdeef8cef54fba177069581dcbe6345（feat(admin): add user listening statistics）。暂存区 diff 检查、密钥扫描与正常 pre-commit 钩子均退出 0。
- git push -u origin feat/admin-listening-statistics 退出 0；git ls-remote --heads 核对远端与功能提交 SHA 完全一致。首轮自动比对脚本误报不一致，直接读取两个原始 SHA 确认相同后，改用首行前 40 字符重新比对通过（退出 0）。
- gh run list --repo jakehatelov333/music --branch feat/admin-listening-statistics --limit 10 --json databaseId,headSha,status,conclusion,event,url 退出 0，返回空数组：本分支未触发 CI。现有 push 仅包含 main/master/develop；未将未触发记为通过，也未手动运行真实模型评测。
- Git 提示既有 credential-manager 存储辅助程序路径不存在，但本次正常推送和远端读取均成功；未改动 Git 凭据或配置。交付结果另保存在忽略目录 out/admin-listening-statistics/20270102/delivery.json。
- 本交付记录以随后文档提交随分支交付；最终 HEAD 对照结果写入 delivery.json 并在交付回复说明。不合并、不部署。真实账号重新登录后的整页联调限制保留，不因已推送而改记为通过。
