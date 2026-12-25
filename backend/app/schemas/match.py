import uuid
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, field_validator


class RawPlatformItem(BaseModel):
    model_config = ConfigDict(extra="forbid")

    catalog_id: str = Field(min_length=1, max_length=128)
    raw_title: str = Field(min_length=1, max_length=512)
    raw_pack_text: str = Field(default="", max_length=128)
    brand: str | None = Field(default=None, max_length=128)
    image_url: str | None = Field(default=None, max_length=1024)


class MatchClusterRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    query: str = Field(min_length=1, max_length=256)
    results_by_platform: dict[str, list[RawPlatformItem]] = Field(min_length=1)

    @field_validator("results_by_platform")
    @classmethod
    def validate_store_item_limits(
        cls, value: dict[str, list[RawPlatformItem]]
    ) -> dict[str, list[RawPlatformItem]]:
        for platform_id, items in value.items():
            if len(items) > 20:
                raise ValueError(
                    f"Platform '{platform_id}' exceeds maximum of 20 items per request"
                )
        return value


class ClusterOffer(BaseModel):
    model_config = ConfigDict(extra="forbid")

    platform_id: str
    catalog_id: str
    match_type: Literal["exact", "pack_variance"]


class MatchCluster(BaseModel):
    model_config = ConfigDict(extra="forbid")

    canonical_sku_id: uuid.UUID | None = None
    display_title: str
    pack_summary: str
    offers: list[ClusterOffer]


class MatchClusterResponse(BaseModel):
    model_config = ConfigDict(extra="forbid")

    clusters: list[MatchCluster]
    match_freshness: Literal["canonical", "provisional"]


class ResolveInputItem(BaseModel):
    model_config = ConfigDict(extra="forbid")

    platform_id: str = Field(min_length=1, max_length=64)
    catalog_id: str = Field(min_length=1, max_length=128)
    raw_title: str = Field(min_length=1, max_length=512)
    raw_pack_text: str = Field(default="", max_length=128)


class MatchResolveRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    target_platforms: list[str] = Field(min_length=1, max_length=16)
    items: list[ResolveInputItem] = Field(min_length=1, max_length=50)


class ResolvedItemResult(BaseModel):
    model_config = ConfigDict(extra="forbid")

    source_platform_id: str
    source_catalog_id: str
    canonical_sku_id: uuid.UUID | None = None
    resolved_catalog_ids: dict[str, str]
    needs_search_platforms: list[str]
    normalized_search_query: str


class MatchResolveResponse(BaseModel):
    model_config = ConfigDict(extra="forbid")

    items: list[ResolvedItemResult]


class MatchFeedbackRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    source_canonical_sku_id: uuid.UUID
    platform_id: str = Field(min_length=1, max_length=64)
    rejected_catalog_id: str = Field(min_length=1, max_length=128)
    chosen_catalog_id: str | None = Field(default=None, max_length=128)


class MatchFeedbackResponse(BaseModel):
    model_config = ConfigDict(extra="forbid")

    feedback_id: uuid.UUID
    status: Literal["pending", "promoted", "rejected"]
    attested_report_count: int
