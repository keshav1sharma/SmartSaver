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


@lru_cache
def get_settings() -> Settings:
    return Settings()
