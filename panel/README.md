# Star panel

Front end of the Star panel (Vue 3 + TypeScript, Vue CLI, Chart.js).

```
npm install          (once)
npm run serve        http://localhost:5173/ (needs the proxy running on 127.0.0.1:8080)
npm run build        panel/dist (Clean and Build copies it to dist/public)
npm run lint
```

`PROXY_URL` and `PANEL_HOST` change where the dev server sends `/api`.
See [Developing the panel](../README.md#developing-the-panel) in the main README.
