from typing import Any

from pydantic import BaseModel, ConfigDict


class HealthResponse(BaseModel):
    status: str
    db: str


class ProviderConfigPayload(BaseModel):
    model_config = ConfigDict(extra="forbid")

    schema_version: int
    platform_id: str
    publish_seq: int
    min_client_version: str
    enabled: bool
    allowed_origins: list[str]
    capabilities: dict[str, Any]
    fee_slabs: dict[str, Any]
    knobs: dict[str, Any]
    rate_limits: dict[str, Any]
    auth_signals: dict[str, Any]
    failover: dict[str, Any]
    webview_rules: dict[str, Any]
    deep_links: dict[str, Any]


class ConfigsListResponse(BaseModel):
    configs: list[ProviderConfigPayload]
    poll_interval_sec: int
