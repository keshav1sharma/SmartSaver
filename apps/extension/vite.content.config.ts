import { resolve } from "node:path";
import { defineConfig } from "vite";

export default defineConfig({
  build: {
    outDir: "dist",
    emptyOutDir: false,
    lib: {
      entry: resolve(__dirname, "src/content/overlay.ts"),
      name: "SmartSaverOverlay",
      formats: ["iife"],
      fileName: () => "content/overlay.js"
    }
  }
});
