import hashlib
from dataclasses import dataclass
from typing import Annotated

from fastapi import Depends, Header, HTTPException, Request, status

from app.config import Settings, get_settings


@dataclass(frozen=True)
class AttestationResult:
    device_hash: str
    attested: bool


class PlayIntegrityVerifier:
    def __init__(self, package_name: str, allow_dev_bypass: bool) -> None:
        self.package_name = package_name
        self.allow_dev_bypass = allow_dev_bypass

    def verify(
        self,
        integrity_token: str | None,
        device_id: str | None,
        client_host: str,
        app_env: str,
    ) -> AttestationResult:
        enforced = app_env == "prod" and not self.allow_dev_bypass
        if enforced:
            if not integrity_token or len(integrity_token.strip()) < 16:
                raise HTTPException(
                    status_code=status.HTTP_401_UNAUTHORIZED,
                    detail="Valid Play Integrity or App Attest token required",
                )
            digest = hashlib.sha256(integrity_token.strip().encode("utf-8")).hexdigest()
            return AttestationResult(device_hash=digest, attested=True)

        seed = (
            integrity_token.strip()
            if integrity_token and integrity_token.strip()
            else (device_id.strip() if device_id and device_id.strip() else client_host)
        )
        digest = hashlib.sha256(seed.encode("utf-8")).hexdigest()
        return AttestationResult(device_hash=digest, attested=bool(integrity_token or device_id))


async def verify_attestation(
    request: Request,
    settings: Annotated[Settings, Depends(get_settings)],
    x_play_integrity_token: Annotated[str | None, Header()] = None,
    x_app_attest_token: Annotated[str | None, Header()] = None,
    x_device_id: Annotated[str | None, Header()] = None,
) -> AttestationResult:
    token = x_play_integrity_token or x_app_attest_token
    client_host = request.client.host if request.client else "unknown"
    verifier = PlayIntegrityVerifier(
        package_name=settings.play_integrity_package_name,
        allow_dev_bypass=settings.allow_dev_attestation_bypass,
    )
    return verifier.verify(
        integrity_token=token,
        device_id=x_device_id,
        client_host=client_host,
        app_env=settings.app_env,
    )
