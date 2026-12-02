import { defineConfig } from "vite";

// The bundle is served by the plugin's embedded web server from the jar (plugin/src/main/resources/web after
// `npm run build` + `./gradlew build`). Relative base so it works under any public-url / reverse-proxy prefix.
export default defineConfig({
  base: "./",
  build: {
    outDir: "dist",
    emptyOutDir: true,
    sourcemap: false,
    target: "es2022",
    assetsInlineLimit: 0,
  },
  server: {
    port: 5173,
    strictPort: true,
    // During development the plugin's web server runs on 127.0.0.1:8085; proxy API and WebSocket calls to it.
    proxy: {
      "/api": "http://127.0.0.1:8085",
      "/ws": { target: "ws://127.0.0.1:8085", ws: true },
      "/pack": "http://127.0.0.1:8085",
    },
  },
});
