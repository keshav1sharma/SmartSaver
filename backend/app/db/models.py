import enum
import uuid
from datetime import datetime
from typing import Any

from sqlalchemy import (
    BigInteger,
    Boolean,
    DateTime,
    Enum,
    Float,
    ForeignKey,
    Index,
    Integer,
    String,
    Text,
    UniqueConstraint,
    func,
)
from sqlalchemy.dialects.postgresql import ARRAY, JSONB, UUID
from sqlalchemy.orm import Mapped, mapped_column

from app.db.session import Base


class UnitType(str, enum.Enum):
    g = "g"
    ml = "ml"
    pc = "pc"
    bunch = "bunch"


class MatchSource(str, enum.Enum):
    deterministic = "deterministic"
    llm_judge = "llm_judge"
    manual_verified = "manual_verified"
    quorum_corrected = "quorum_corrected"


class FeedbackStatus(str, enum.Enum):
    pending = "pending"
    promoted = "promoted"
    rejected = "rejected"


class Platform(Base):
    __tablename__ = "platforms"

    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    display_name: Mapped[str] = mapped_column(String(128), nullable=False)
    compiled_allowed_origins: Mapped[list[str]] = mapped_column(
        ARRAY(Text), nullable=False, default=list
    )
    android_packages: Mapped[list[str]] = mapped_column(
        ARRAY(Text), nullable=False, default=list
    )
    ios_url_schemes: Mapped[list[str]] = mapped_column(
        ARRAY(Text), nullable=False, default=list
    )
    is_active: Mapped[bool] = mapped_column(Boolean, nullable=False, default=True)


class ProviderConfig(Base):
    __tablename__ = "provider_configs"
    __table_args__ = (
        UniqueConstraint("platform_id", "publish_seq", name="uq_provider_configs_platform_seq"),
    )

    id: Mapped[uuid.UUID] = mapped_column(
        UUID(as_uuid=True), primary_key=True, default=uuid.uuid4
    )
    platform_id: Mapped[str] = mapped_column(
        String(64), ForeignKey("platforms.id", ondelete="CASCADE"), nullable=False, index=True
    )
    schema_version: Mapped[int] = mapped_column(Integer, nullable=False)
    publish_seq: Mapped[int] = mapped_column(BigInteger, nullable=False)
    min_client_version: Mapped[str] = mapped_column(String(32), nullable=False)
    enabled: Mapped[bool] = mapped_column(Boolean, nullable=False, default=True)
    config_json: Mapped[dict[str, Any]] = mapped_column(JSONB, nullable=False)
    published_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )


class CanonicalProduct(Base):
    __tablename__ = "canonical_products"

    id: Mapped[uuid.UUID] = mapped_column(
        UUID(as_uuid=True), primary_key=True, default=uuid.uuid4
    )
    brand: Mapped[str] = mapped_column(String(128), nullable=False)
    normalized_name: Mapped[str] = mapped_column(String(256), nullable=False)
    category: Mapped[str] = mapped_column(String(128), nullable=False)
    attributes_json: Mapped[dict[str, Any]] = mapped_column(
        JSONB, nullable=False, default=dict
    )


class CanonicalSKU(Base):
    __tablename__ = "canonical_skus"
    __table_args__ = (
        Index("ix_canonical_skus_blocking", "brand", "unit_type", "total_normalized_qty"),
        Index(
            "ix_canonical_skus_display_title_trgm",
            "display_title",
            postgresql_using="gin",
            postgresql_ops={"display_title": "gin_trgm_ops"},
        ),
    )

    id: Mapped[uuid.UUID] = mapped_column(
        UUID(as_uuid=True), primary_key=True, default=uuid.uuid4
    )
    canonical_product_id: Mapped[uuid.UUID] = mapped_column(
        UUID(as_uuid=True),
        ForeignKey("canonical_products.id", ondelete="CASCADE"),
        nullable=False,
    )
    display_title: Mapped[str] = mapped_column(String(512), nullable=False)
    brand: Mapped[str] = mapped_column(String(128), nullable=False)
    unit_type: Mapped[UnitType] = mapped_column(
        Enum(UnitType, name="unit_type_enum"), nullable=False
    )
    qty_min_value: Mapped[int] = mapped_column(Integer, nullable=False)
    qty_max_value: Mapped[int] = mapped_column(Integer, nullable=False)
    pack_count: Mapped[int] = mapped_column(Integer, nullable=False, default=1)
    total_normalized_qty: Mapped[int] = mapped_column(Integer, nullable=False)
    image_url: Mapped[str | None] = mapped_column(String(1024), nullable=True)


class PlatformSKUMapping(Base):
    __tablename__ = "platform_sku_mappings"

    platform_id: Mapped[str] = mapped_column(
        String(64), ForeignKey("platforms.id", ondelete="CASCADE"), primary_key=True
    )
    catalog_id: Mapped[str] = mapped_column(String(128), primary_key=True)
    canonical_sku_id: Mapped[uuid.UUID] = mapped_column(
        UUID(as_uuid=True),
        ForeignKey("canonical_skus.id", ondelete="CASCADE"),
        nullable=False,
        index=True,
    )
    raw_title: Mapped[str] = mapped_column(String(512), nullable=False)
    raw_pack_text: Mapped[str] = mapped_column(String(128), nullable=False)
    match_source: Mapped[MatchSource] = mapped_column(
        Enum(MatchSource, name="match_source_enum"), nullable=False
    )
    confidence_score: Mapped[float] = mapped_column(Float, nullable=False)
    last_seen_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )


class AntiMergePair(Base):
    __tablename__ = "anti_merge_pairs"

    platform_a: Mapped[str] = mapped_column(
        String(64), ForeignKey("platforms.id", ondelete="CASCADE"), primary_key=True
    )
    catalog_id_a: Mapped[str] = mapped_column(String(128), primary_key=True)
    platform_b: Mapped[str] = mapped_column(
        String(64), ForeignKey("platforms.id", ondelete="CASCADE"), primary_key=True
    )
    catalog_id_b: Mapped[str] = mapped_column(String(128), primary_key=True)
    reason: Mapped[str] = mapped_column(String(512), nullable=False)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )


class MatchFeedbackQueue(Base):
    __tablename__ = "match_feedback_queue"

    id: Mapped[uuid.UUID] = mapped_column(
        UUID(as_uuid=True), primary_key=True, default=uuid.uuid4
    )
    source_canonical_sku_id: Mapped[uuid.UUID] = mapped_column(
        UUID(as_uuid=True),
        ForeignKey("canonical_skus.id", ondelete="CASCADE"),
        nullable=False,
    )
    platform_id: Mapped[str] = mapped_column(
        String(64), ForeignKey("platforms.id", ondelete="CASCADE"), nullable=False
    )
    rejected_catalog_id: Mapped[str] = mapped_column(String(128), nullable=False)
    chosen_catalog_id: Mapped[str | None] = mapped_column(String(128), nullable=True)
    attested_device_hashes: Mapped[list[str]] = mapped_column(
        ARRAY(Text), nullable=False, default=list
    )
    attested_report_count: Mapped[int] = mapped_column(Integer, nullable=False, default=1)
    status: Mapped[FeedbackStatus] = mapped_column(
        Enum(FeedbackStatus, name="feedback_status_enum"),
        nullable=False,
        default=FeedbackStatus.pending,
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
