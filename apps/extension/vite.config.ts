import { copyFileSync, mkdirSync } from "node:fs";
import { resolve } from "node:path";
import { defineConfig, type Plugin } from "vite";

function copyExtensionAssets(): Plugin {
  return {
    name: "copy-extension-assets",
    writeBundle() {
      const distDir = resolve(__dirname, "dist");
      const rulesDir = resolve(distDir, "rules");
      mkdirSync(rulesDir, { recursive: true });
      copyFileSync(
        resolve(__dirname, "manifest.json"),
        resolve(distDir, "manifest.json")
      );
      copyFileSync(
        resolve(__dirname, "rules/dnr_session_headers.json"),
        resolve(rulesDir, "dnr_session_headers.json")
      );
    }
  };
}

export default defineConfig({
  plugins: [copyExtensionAssets()],
  build: {
    outDir: "dist",
    emptyOutDir: true,
    rollupOptions: {
      input: {
        "background/service_worker": resolve(
          __dirname,
          "src/background/service_worker.ts"
        ),
        "popup/popup": resolve(__dirname, "src/popup/popup.html")
      },
      output: {
        entryFileNames: "[name].js",
        chunkFileNames: "chunks/[name]-[hash].js",
        assetFileNames: "assets/[name]-[hash][extname]"
      }
    }
  }
});
