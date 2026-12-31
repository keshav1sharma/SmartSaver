# AGENTS.md

Repository rules for humans and automated coding agents working in SmartSaver.

## Non-Negotiable Rules

1. **Never hand-edit generated SDKs.** Do not manually edit anything under `packages/sdk-*`. Regenerate via `make gen-contracts` after updating the backend OpenAPI schema.
2. **Strict credential and data isolation.** Never transmit third-party store cookies, auth tokens, session headers, user delivery addresses, or `CartQuote` payloads to SmartSaver backend endpoints. Store interactions run on-device.
3. **Never commit `/docs/` or reference third-party competitors.** `/docs/` contains local-only notes and must remain gitignored (`git ls-files docs/` must always be empty). Do not mention third-party competitor products, teardown references, or local machine paths in code, comments, docs, commits, or PR descriptions.
4. **Never commit secrets.** Do not commit `.env`, API keys, keystores (`*.jks`, `*.keystore`), or `local.properties`.
5. **Conventional Commits PR workflow.** Every change after the initial `main` bootstrap goes on a dedicated branch `<type>/<pr-id>-<short-slug>` with Conventional Commits 1.0.0 headers (`<type>(<scope>): <imperative lowercase summary>`) and a PR targeting `main`.
6. **Verify before pushing.** Run `make check` (or the relevant targets for your slice) before pushing. Confirm `git ls-files docs/` is empty before every push.

## Allowed Commit Types and Scopes

- Types: `feat`, `fix`, `chore`, `docs`, `refactor`, `test`, `ci`, `perf`, `build`
- Scopes: `repo`, `contracts`, `configs`, `backend`, `matching`, `sdk`, `shared-core`, `connectors`, `android`, `ios`, `extension`, `web`, `infra`, `ci`

## Key Commands

- `make db-up` / `make db-down`: start/stop local PostgreSQL 16
- `make backend-dev`: run FastAPI backend locally
- `make backend-test`: run backend lint, type checks, and tests
- `make verify-configs`: validate provider JSON configs against schema
- `make gen-contracts`: export OpenAPI schema and regenerate Kotlin SDK
- `make mobile-test`: run shared-core unit tests
- `make android-build`: build Android debug APK
- `make check`: run all applicable repository checks

## Local CPU SKU Matcher (ONNX)

- `MATCH_JUDGE_PROVIDER=local_ce` runs a fine-tuned INT8 ONNX cross-encoder on CPU via `onnxruntime` + `tokenizers` with zero PyTorch dependency and `$0` external API cost.
- Install the optional backend extra before enabling: `cd backend && uv sync --extra local-ml`.
- **Never commit `.onnx` or tokenizer weight files to Git.** Store local fine-tuned weights under gitignored `backend/models/<model_name>/` (e.g., `gte_modernbert_149m_v2`, `deberta_v3_xsmall_71m_v2`) for local dev, and publish to HuggingFace Hub (`backend/scripts/upload_models_hf.py`) or object storage for cloud deployment.
- `LOCAL_CE_MODEL` accepts either a local directory path (e.g. `models/gte_modernbert_149m_v2`) or a HuggingFace Hub repo ID (downloaded lazily and cached locally; override cache path via `LOCAL_CE_CACHE_DIR`).
- Key environment knobs: `LOCAL_CE_MODEL`, `LOCAL_CE_ONNX_FILE`, `LOCAL_CE_TOKENIZER_FILE`, `LOCAL_CE_THRESHOLD` (default `0.75`; use `0.85` for stricter precision), `LOCAL_CE_NUM_THREADS` (default `4`), `LOCAL_CE_SYMMETRIC` (default `false`), `LOCAL_CE_INLINE_ENABLED` (default `true` — scores blocked cold candidate pairs inline in batches and persists confirmed links to PostgreSQL in the background), `LOCAL_CE_INLINE_MAX_PAIRS` (default `30`), `LOCAL_CE_BATCH_SIZE` (default `16`), `LOCAL_CE_CACHE_DIR`.

## Android Wireless Debugging (ADB)

When asked to connect to a user's Android device over wireless debugging and install/debug SmartSaver:

1. **Check existing connection & mDNS discovery:**
   ```bash
   adb devices -l
   adb mdns services
   ```
2. **Reconnect if already paired on the host:**
   ```bash
   adb connect <PHONE_IP>:<CONNECT_PORT>
   ```
3. **Pair again if needed:**
   - On the phone: **Settings → Developer options → Wireless debugging → Pair device with pairing code**.
   - On the host (`PAIR_PORT` and `CONNECT_PORT` are different — read `CONNECT_PORT` from the main Wireless debugging screen):
     ```bash
     adb pair <PHONE_IP>:<PAIR_PORT> <6_DIGIT_CODE>
     adb connect <PHONE_IP>:<CONNECT_PORT>
     ```
4. **Build, push, and install the debug APK:**
   ```bash
   ./gradlew :apps:android:assembleDebug
   adb push apps/android/build/outputs/apk/debug/android-debug.apk /data/local/tmp/smartsaver.apk
   adb shell "pm install -r /data/local/tmp/smartsaver.apk"
   ```
   - Note: some devices wait on an on-screen **Install** confirmation dialog during `pm install -r`. Prompt the user to tap **Install** (or inspect UI bounds via `uiautomator dump` and tap with `adb shell input tap <x> <y>`).
5. **Launch & debug:**
   ```bash
   adb shell "am start -n com.smartsaver.android.debug/com.smartsaver.android.MainActivity"
   adb shell "screencap -p /sdcard/screen.png" && adb pull /sdcard/screen.png ./screen.png
   adb shell "uiautomator dump /sdcard/ui.xml && cat /sdcard/ui.xml"
   adb logcat -c && adb logcat -d
   ```
   - When pointing the app at a local backend over Wi-Fi, use `http://<HOST_LAN_IP>:8000` (with the backend started on `--host 0.0.0.0 --port 8000`).

