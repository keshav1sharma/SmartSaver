#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SPEC_PATH="${REPO_ROOT}/contracts/openapi.yaml"
OUTPUT_DIR="${REPO_ROOT}/packages/sdk-kotlin"

if [ ! -f "${SPEC_PATH}" ]; then
  echo "OpenAPI spec not found at ${SPEC_PATH}" >&2
  exit 1
fi

if [ ! -x "${REPO_ROOT}/node_modules/.bin/openapi-generator-cli" ]; then
  if command -v pnpm >/dev/null 2>&1; then
    (cd "${REPO_ROOT}" && pnpm --config.package-manager-strict=false install --no-frozen-lockfile)
  else
    echo "pnpm is required to install @openapitools/openapi-generator-cli" >&2
    exit 1
  fi
fi

rm -rf "${OUTPUT_DIR}"
mkdir -p "${OUTPUT_DIR}"

"${REPO_ROOT}/node_modules/.bin/openapi-generator-cli" generate \
  -i "${SPEC_PATH}" \
  -g kotlin \
  -o "${OUTPUT_DIR}" \
  --additional-properties=library=multiplatform,dateLibrary=kotlinx-datetime,packageName=com.smartsaver.sdk,omitGradleWrapper=true,omitGradlePluginVersions=true,useSettingsGradle=false \
  --type-mappings=object=JsonObject \
  --import-mappings=JsonObject=kotlinx.serialization.json.JsonObject \
  --global-property=apiTests=false,modelTests=false,apiDocs=false,modelDocs=false \
  --skip-validate-spec

rm -rf \
  "${OUTPUT_DIR}/.openapi-generator" \
  "${OUTPUT_DIR}/.openapi-generator-ignore" \
  "${OUTPUT_DIR}/settings.gradle.kts" \
  "${OUTPUT_DIR}/README.md"

cat > "${OUTPUT_DIR}/build.gradle.kts" <<'EOF'
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

val androidHome: String? = System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT")
val androidCompileSdk: Int = libs.versions.android.compileSdk.get().toInt()
val hasAndroidSdk: Boolean = androidHome != null &&
    file("$androidHome/platforms/android-$androidCompileSdk").isDirectory

if (hasAndroidSdk) {
    apply(plugin = "com.android.library")
}

group = "com.smartsaver"
version = "0.1.0"

kotlin {
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    if (hasAndroidSdk) {
        androidTarget {
            compilerOptions {
                jvmTarget.set(JvmTarget.JVM_17)
            }
        }
    }

    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            api(libs.ktor.client.core)
            api(libs.ktor.client.content.negotiation)
            api(libs.ktor.serialization.kotlinx.json)
            api(libs.kotlinx.serialization.json)
            api(libs.kotlinx.coroutines.core)
            api(libs.kotlinx.datetime)
        }

        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.ktor.client.mock)
        }
    }
}

if (hasAndroidSdk) {
    extensions.configure<com.android.build.gradle.LibraryExtension>("android") {
        namespace = "com.smartsaver.sdk"
        compileSdk = androidCompileSdk
        defaultConfig {
            minSdk = libs.versions.android.minSdk.get().toInt()
        }
        compileOptions {
            sourceCompatibility = JavaVersion.VERSION_17
            targetCompatibility = JavaVersion.VERSION_17
        }
    }
}
EOF

echo "Generated Kotlin Multiplatform SDK at ${OUTPUT_DIR}"
