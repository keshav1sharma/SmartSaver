from functools import lru_cache
from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict

_REPO_ROOT = Path(__file__).resolve().parents[2]


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", extra="ignore")

    database_url: str = "postgresql+asyncpg://smartsaver:smartsaver@localhost:5432/smartsaver"
    config_poll_interval_sec: int = 3600
    supported_config_schema_version: int = 1
    providers_config_dir: Path = _REPO_ROOT / "contracts" / "configs" / "providers"

    app_env: str = "dev"
    allow_dev_attestation_bypass: bool = True
    match_daily_usd_cap: float = 5.00
    match_judge_provider: str = "noop"
    match_judge_model: str | None = None
    match_rate_limit_per_min: int = 60
    openai_api_key: str | None = None
    openai_judge_model: str = "gpt-4.1-nano"
    gemini_api_key: str | None = None
    gemini_judge_model: str = "gemini-2.5-flash-lite"
    ola_maps_api_key: str | None = None
    ola_maps_base_url: str = "https://api.olamaps.io"
    play_integrity_package_name: str = "com.smartsaver.android"


@lru_cache
def get_settings() -> Settings:
    return Settings()
