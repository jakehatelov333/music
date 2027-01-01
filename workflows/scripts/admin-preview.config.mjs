// 本地日常使用入口：只提供已构建文件，不加载开发插件或源码监听器。
export default {
  envDir: false,
  publicDir: false,
  preview: {
    host: '0.0.0.0',
    strictPort: true,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true,
        rewrite: path => path.replace(/^\/api/, '')
      }
    }
  }
}
