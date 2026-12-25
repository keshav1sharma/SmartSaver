import {
  Configuration,
  ConfigsApi,
  HealthApi,
  MatchApi,
  type ProviderConfigPayload
} from "@smartsaver/sdk-ts";
import {
  buildLocalFallbackComparison,
  sanitizeForMatchCluster,
  type ComparisonResult,
  type ExtensionMessage,
  type ExtensionStatusPayload,
  type ExtractedProduct,
  type PlatformId
} from "../lib/compare";

const DEFAULT_BACKEND_URL = "http://localhost:8000";
const STORAGE_KEY_LAST_COMPARISON = "smartsaver_last_comparison";
const STORAGE_KEY_BACKEND_URL = "smartsaver_backend_url";

async function getBackendBaseUrl(): Promise<string> {
  if (typeof chrome === "undefined" || !chrome.storage?.local) {
    return DEFAULT_BACKEND_URL;
  }
  const stored = await chrome.storage.local.get(STORAGE_KEY_BACKEND_URL);
  const url = stored[STORAGE_KEY_BACKEND_URL];
  if (typeof url === "string" && url.trim().length > 0) {
    return url.trim().replace(/\/$/, "");
  }
  return DEFAULT_BACKEND_URL;
}

function createSdkConfiguration(basePath: string): Configuration {
  return new Configuration({ basePath });
}

export async function checkBackendHealth(basePath?: string): Promise<boolean> {
  try {
    const resolvedBase = basePath ?? (await getBackendBaseUrl());
    const healthApi = new HealthApi(createSdkConfiguration(resolvedBase));
    const response = await healthApi.healthzHealthzGet();
    return response.status === "ok";
  } catch {
    return false;
  }
}

export async function fetchEnabledPlatforms(
  basePath?: string
): Promise<ProviderConfigPayload[]> {
  try {
    const resolvedBase = basePath ?? (await getBackendBaseUrl());
    const configsApi = new ConfigsApi(createSdkConfiguration(resolvedBase));
    const response = await configsApi.listConfigsV1ConfigsGet();
    return response.configs.filter((p) => p.enabled);
  } catch {
    return [];
  }
}

export async function compareProductWithBackend(
  product: ExtractedProduct,
  basePath?: string
): Promise<ComparisonResult> {
  const resolvedBase = basePath ?? (await getBackendBaseUrl());
  const sanitizedRequest = sanitizeForMatchCluster(product);

  try {
    const config = createSdkConfiguration(resolvedBase);
    const matchApi = new MatchApi(config);
    const [clusterResp, enabledConfigs] = await Promise.all([
      matchApi.matchClusterV1MatchClusterPost({
        matchClusterRequest: sanitizedRequest
      }),
      fetchEnabledPlatforms(resolvedBase)
    ]);

    const firstCluster = clusterResp.clusters[0];
    if (!firstCluster) {
      return buildLocalFallbackComparison(product);
    }

    const platformIds = enabledConfigs
      .map((c) => c.platform_id as PlatformId)
      .filter(Boolean);

    const fallback = buildLocalFallbackComparison(
      product,
      platformIds.length > 0 ? platformIds : undefined
    );

    return {
      ...fallback,
      canonicalTitle: firstCluster.display_title || product.rawTitle,
      packSummary: firstCluster.pack_summary || fallback.packSummary,
      source: "backend"
    };
  } catch {
    return buildLocalFallbackComparison(product);
  }
}

async function saveLastComparison(comparison: ComparisonResult): Promise<void> {
  if (typeof chrome !== "undefined" && chrome.storage?.local) {
    await chrome.storage.local.set({
      [STORAGE_KEY_LAST_COMPARISON]: comparison
    });
  }
}

async function getLastComparison(): Promise<ComparisonResult | null> {
  if (typeof chrome === "undefined" || !chrome.storage?.local) {
    return null;
  }
  const stored = await chrome.storage.local.get(STORAGE_KEY_LAST_COMPARISON);
  return (stored[STORAGE_KEY_LAST_COMPARISON] as ComparisonResult) ?? null;
}

if (typeof chrome !== "undefined" && chrome.runtime?.onMessage) {
  chrome.runtime.onMessage.addListener(
    (
      message: ExtensionMessage,
      _sender,
      sendResponse: (response: unknown) => void
    ) => {
      if (message.type === "COMPARE_PRODUCT") {
        void compareProductWithBackend(message.product).then(async (result) => {
          await saveLastComparison(result);
          sendResponse(result);
        });
        return true;
      }

      if (message.type === "GET_STATUS") {
        void Promise.all([checkBackendHealth(), getLastComparison()]).then(
          ([backendOnline, lastComparison]) => {
            const payload: ExtensionStatusPayload = {
              backendOnline,
              activePlatformId: lastComparison?.currentPlatformId ?? null,
              lastComparison
            };
            sendResponse(payload);
          }
        );
        return true;
      }

      return false;
    }
  );
}
