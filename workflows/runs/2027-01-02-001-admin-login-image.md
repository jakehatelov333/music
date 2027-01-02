# MNT-009：管理端登录图片修复

- 来源：用户在 http://localhost:8089/#/login 标注图片缺失，2027-01-02。
- 状态：done（本地生效及验收完成，按已有授权交付任务分支）。
- 工作树基线：从 perf/admin-memory / b097247d838ef1b2c6730505b0d8cd2a87e304e2 创建 fix/admin-login-image。
- 原有未跟踪项：$null、.preview/、管理端三个开发日志；保持原样，不提交。
- 运行基线：后端 8080 / PID 30092、管理端 8089 / PID 37348（preview）、用户端 8090 / PID 34692。

## 复现与原因

当前用户浏览器 img.avatar 的 src 为 [object Object]，complete=true 但 naturalWidth/naturalHeight 均为 0。其请求 /[object%20Object] 被 SPA fallback 返回 HTTP 200 的 HTML，不能作为图片解码。背景 PNG 的 naturalWidth/naturalHeight 为 1920/1080，文件正常。

登录模板直接在 img 上使用相对 SVG 路径；项目启用 vite-svg-loader，默认 SVG 导入为 Vue 组件，因此编译后将组件对象绑定到了 img.src。utils/static.ts 同时导出了未用于该 img 的 avatar 组件。

## 范围与验收

- 仅修正登录头像资源引用，使用显式 ?url 导入并绑定到 img.src，保留 SVG 插画组件和背景。
- 头像在浏览器中完成解码、自然尺寸大于 0，页面实际显示；检查窄屏及宽屏登录页。
- 运行现有管理端类型检查、测试和不清空目录的构建，不新增仅复述实现的测试。
- 用已验证构建更新明确的 8089 管理端实例；保留后端、用户端和依赖服务。
- 按既有授权提交并推送任务分支，核对远端 SHA 与实际 CI 状态。

## 当前修改

- static.ts：avatar 从 ?component 改为 ?url。
- index.vue：通过 :src="avatar" 使用图片 URL，增加替代文本。

## 验证

- check.ps1 -Mode Verify -Target admin -Build 退出 0：tsc、vue-tsc 均通过；26 项现有测试通过，0 失败、0 跳过；Vite 构建通过。全部输出在 out/maintenance/20270102-195335-050d7223/，构建使用独立目录且禁用清空与压缩清理步骤。
- 刷新用户当前登录页后，img.avatar.src 为 /static/svg/avatar-B0-7JsC5.svg，complete=true，naturalWidth/naturalHeight=32/32，音乐标志实际显示；宽屏 1440×1000 的背景和左侧插画亦可见，之后恢复临时视口覆盖。没有读取密码、提交登录或修改业务数据。浏览器错误日志为空。
- 头像 HTTP 200 且 Content-Type 为 image/svg+xml；管理端 /api/banner/getBannerList 返回业务 code=0。验证摘要保存在 out/admin-login-image/20270102/verification.json。

## 本地生效

确认原管理端 PID 37348 的端口、Vite preview 命令及旧构建路径后，仅停止该实例，并复用已通过检查的构建启动 8089。

- 新管理端 PID：36152；运行记录 out/admin-runs/20270102-195512-571423dc/launch.json。
- 构建目录：out/maintenance/20270102-195335-050d7223/admin-build。
- 后端 8080 / PID 30092、用户端 8090 / PID 34692 保持运行。

## GitHub 交付

按已有授权交付 fix/admin-login-image，只暂存本任务两个源码文件和工作流文档。原有未跟踪日志、预览及所有 out 产物不提交。正常运行密钥扫描和 pre-commit 钩子，提交后推送任务分支，以 git ls-remote 核对远端 SHA；实际提交及核对结果写入忽略目录 out/admin-login-image/20270102/github-delivery.json，并在交付回复提供提交链接。

当前 CI push 规则只包含 main/master/develop，本任务分支普通推送不触发 CI；本轮不合并默认分支，不触发付费模型评测。
