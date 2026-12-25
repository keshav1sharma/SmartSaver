"""initial M1 schema with pg_trgm and 7 core tables

Revision ID: 0001_initial_schema
Revises:
Create Date: 2026-12-25 00:00:00.000000

"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op
from sqlalchemy.dialects import postgresql

revision: str = "0001_initial_schema"
down_revision: str | Sequence[str] | None = None
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    op.execute("CREATE EXTENSION IF NOT EXISTS pg_trgm;")

    op.create_table(
        "platforms",
        sa.Column("id", sa.String(length=64), nullable=False),
        sa.Column("display_name", sa.String(length=128), nullable=False),
        sa.Column("compiled_allowed_origins", postgresql.ARRAY(sa.Text()), nullable=False),
        sa.Column("android_packages", postgresql.ARRAY(sa.Text()), nullable=False),
        sa.Column("ios_url_schemes", postgresql.ARRAY(sa.Text()), nullable=False),
        sa.Column("is_active", sa.Boolean(), nullable=False, server_default=sa.text("true")),
        sa.PrimaryKeyConstraint("id"),
    )

    op.create_table(
        "provider_configs",
        sa.Column("id", postgresql.UUID(as_uuid=True), nullable=False),
        sa.Column("platform_id", sa.String(length=64), nullable=False),
        sa.Column("schema_version", sa.Integer(), nullable=False),
        sa.Column("publish_seq", sa.BigInteger(), nullable=False),
        sa.Column("min_client_version", sa.String(length=32), nullable=False),
        sa.Column("enabled", sa.Boolean(), nullable=False, server_default=sa.text("true")),
        sa.Column("config_json", postgresql.JSONB(astext_type=sa.Text()), nullable=False),
        sa.Column(
            "published_at",
            sa.DateTime(timezone=True),
            nullable=False,
            server_default=sa.text("now()"),
        ),
        sa.ForeignKeyConstraint(["platform_id"], ["platforms.id"], ondelete="CASCADE"),
        sa.PrimaryKeyConstraint("id"),
        sa.UniqueConstraint("platform_id", "publish_seq", name="uq_provider_configs_platform_seq"),
    )
    op.create_index("ix_provider_configs_platform_id", "provider_configs", ["platform_id"])

    op.create_table(
        "canonical_products",
        sa.Column("id", postgresql.UUID(as_uuid=True), nullable=False),
        sa.Column("brand", sa.String(length=128), nullable=False),
        sa.Column("normalized_name", sa.String(length=256), nullable=False),
        sa.Column("category", sa.String(length=128), nullable=False),
        sa.Column("attributes_json", postgresql.JSONB(astext_type=sa.Text()), nullable=False),
        sa.PrimaryKeyConstraint("id"),
    )

    unit_type_enum = postgresql.ENUM(
        "g", "ml", "pc", "bunch", name="unit_type_enum", create_type=False
    )
    unit_type_enum.create(op.get_bind(), checkfirst=True)

    op.create_table(
        "canonical_skus",
        sa.Column("id", postgresql.UUID(as_uuid=True), nullable=False),
        sa.Column("canonical_product_id", postgresql.UUID(as_uuid=True), nullable=False),
        sa.Column("display_title", sa.String(length=512), nullable=False),
        sa.Column("brand", sa.String(length=128), nullable=False),
        sa.Column("unit_type", unit_type_enum, nullable=False),
        sa.Column("qty_min_value", sa.Integer(), nullable=False),
        sa.Column("qty_max_value", sa.Integer(), nullable=False),
        sa.Column("pack_count", sa.Integer(), nullable=False, server_default=sa.text("1")),
        sa.Column("total_normalized_qty", sa.Integer(), nullable=False),
        sa.Column("image_url", sa.String(length=1024), nullable=True),
        sa.ForeignKeyConstraint(
            ["canonical_product_id"], ["canonical_products.id"], ondelete="CASCADE"
        ),
        sa.PrimaryKeyConstraint("id"),
    )
    op.create_index(
        "ix_canonical_skus_blocking",
        "canonical_skus",
        ["brand", "unit_type", "total_normalized_qty"],
    )
    op.create_index(
        "ix_canonical_skus_display_title_trgm",
        "canonical_skus",
        ["display_title"],
        postgresql_using="gin",
        postgresql_ops={"display_title": "gin_trgm_ops"},
    )

    match_source_enum = postgresql.ENUM(
        "deterministic",
        "llm_judge",
        "manual_verified",
        "quorum_corrected",
        name="match_source_enum",
        create_type=False,
    )
    match_source_enum.create(op.get_bind(), checkfirst=True)

    op.create_table(
        "platform_sku_mappings",
        sa.Column("platform_id", sa.String(length=64), nullable=False),
        sa.Column("catalog_id", sa.String(length=128), nullable=False),
        sa.Column("canonical_sku_id", postgresql.UUID(as_uuid=True), nullable=False),
        sa.Column("raw_title", sa.String(length=512), nullable=False),
        sa.Column("raw_pack_text", sa.String(length=128), nullable=False),
        sa.Column("match_source", match_source_enum, nullable=False),
        sa.Column("confidence_score", sa.Float(), nullable=False),
        sa.Column(
            "last_seen_at",
            sa.DateTime(timezone=True),
            nullable=False,
            server_default=sa.text("now()"),
        ),
        sa.ForeignKeyConstraint(["canonical_sku_id"], ["canonical_skus.id"], ondelete="CASCADE"),
        sa.ForeignKeyConstraint(["platform_id"], ["platforms.id"], ondelete="CASCADE"),
        sa.PrimaryKeyConstraint("platform_id", "catalog_id"),
    )
    op.create_index(
        "ix_platform_sku_mappings_canonical_sku_id",
        "platform_sku_mappings",
        ["canonical_sku_id"],
    )

    op.create_table(
        "anti_merge_pairs",
        sa.Column("platform_a", sa.String(length=64), nullable=False),
        sa.Column("catalog_id_a", sa.String(length=128), nullable=False),
        sa.Column("platform_b", sa.String(length=64), nullable=False),
        sa.Column("catalog_id_b", sa.String(length=128), nullable=False),
        sa.Column("reason", sa.String(length=512), nullable=False),
        sa.Column(
            "created_at",
            sa.DateTime(timezone=True),
            nullable=False,
            server_default=sa.text("now()"),
        ),
        sa.ForeignKeyConstraint(["platform_a"], ["platforms.id"], ondelete="CASCADE"),
        sa.ForeignKeyConstraint(["platform_b"], ["platforms.id"], ondelete="CASCADE"),
        sa.PrimaryKeyConstraint("platform_a", "catalog_id_a", "platform_b", "catalog_id_b"),
    )

    feedback_status_enum = postgresql.ENUM(
        "pending", "promoted", "rejected", name="feedback_status_enum", create_type=False
    )
    feedback_status_enum.create(op.get_bind(), checkfirst=True)

    op.create_table(
        "match_feedback_queue",
        sa.Column("id", postgresql.UUID(as_uuid=True), nullable=False),
        sa.Column("source_canonical_sku_id", postgresql.UUID(as_uuid=True), nullable=False),
        sa.Column("platform_id", sa.String(length=64), nullable=False),
        sa.Column("rejected_catalog_id", sa.String(length=128), nullable=False),
        sa.Column("chosen_catalog_id", sa.String(length=128), nullable=True),
        sa.Column("attested_device_hashes", postgresql.ARRAY(sa.Text()), nullable=False),
        sa.Column(
            "attested_report_count", sa.Integer(), nullable=False, server_default=sa.text("1")
        ),
        sa.Column(
            "status",
            feedback_status_enum,
            nullable=False,
            server_default=sa.text("'pending'"),
        ),
        sa.Column(
            "updated_at",
            sa.DateTime(timezone=True),
            nullable=False,
            server_default=sa.text("now()"),
        ),
        sa.ForeignKeyConstraint(["platform_id"], ["platforms.id"], ondelete="CASCADE"),
        sa.ForeignKeyConstraint(
            ["source_canonical_sku_id"], ["canonical_skus.id"], ondelete="CASCADE"
        ),
        sa.PrimaryKeyConstraint("id"),
    )


def downgrade() -> None:
    op.drop_table("match_feedback_queue")
    op.drop_table("anti_merge_pairs")
    op.drop_index("ix_platform_sku_mappings_canonical_sku_id", table_name="platform_sku_mappings")
    op.drop_table("platform_sku_mappings")
    op.drop_index("ix_canonical_skus_display_title_trgm", table_name="canonical_skus")
    op.drop_index("ix_canonical_skus_blocking", table_name="canonical_skus")
    op.drop_table("canonical_skus")
    op.drop_table("canonical_products")
    op.drop_index("ix_provider_configs_platform_id", table_name="provider_configs")
    op.drop_table("provider_configs")
    op.drop_table("platforms")

    postgresql.ENUM(name="feedback_status_enum").drop(op.get_bind(), checkfirst=True)
    postgresql.ENUM(name="match_source_enum").drop(op.get_bind(), checkfirst=True)
    postgresql.ENUM(name="unit_type_enum").drop(op.get_bind(), checkfirst=True)
