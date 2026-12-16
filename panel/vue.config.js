const { defineConfig } = require('@vue/cli-service')

// The proxy you run locally (port of proxy.json) and the host of its panel (admin.host).
// *.localhost always points to this machine, so painel.localhost reaches the local proxy.
const PROXY = process.env.PROXY_URL || 'http://127.0.0.1:8080'
const PANEL_HOST = process.env.PANEL_HOST || 'painel.localhost'

module.exports = defineConfig({
  transpileDependencies: true,
  publicPath: '/',
  // npm run build -> panel/dist; Clean and Build copies it to dist/public, next to the jar
  outputDir: 'dist',
  productionSourceMap: false,
  // a local admin panel: the bundle with Chart.js is bigger than webpack's web-site hint
  configureWebpack: { performance: { hints: false } },
  devServer: {
    port: 5173,
    proxy: {
      // ws: the live data of the pages (/api/panel/live) is a WebSocket
      '/api': { target: PROXY, changeOrigin: false, ws: true, headers: { host: PANEL_HOST } }
    }
  },
  chainWebpack: config => {
    config.plugin('html').tap(args => {
      args[0].title = 'Star'
      return args
    })
  }
})
