import { defineConfig } from "@playwright/test";

// End-to-end tests run the built bundle through `vite preview` in standalone mode (no server).
export default defineConfig({
  testDir: "e2e",
  timeout: 30_000,
  use: { baseURL: "http://127.0.0.1:4173", headless: true },
  webServer: { command: "npm run preview -- --host 127.0.0.1 --port 4173 --strictPort", url: "http://127.0.0.1:4173/", reuseExistingServer: true, timeout: 60_000 },
});
