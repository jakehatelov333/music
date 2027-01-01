import type { App } from "vue";
import { ElLoading } from "element-plus/es/components/loading/index";
import "element-plus/theme-chalk/base.css";
import "element-plus/es/components/loading/style/css";
// 程序式 API 没有模板标签，样式需显式保留。
import "element-plus/es/components/message/style/css";
import "element-plus/es/components/message-box/style/css";
import "element-plus/es/components/notification/style/css";

/** 模板和 TSX 组件由构建插件按需引入；保留全局 loading 指令。 */
export function useElementPlus(app: App) {
  app.use(ElLoading);
}
