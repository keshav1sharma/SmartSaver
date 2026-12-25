import math
import time
from collections import defaultdict, deque
from typing import Annotated

from fastapi import Depends, HTTPException, Request, status

from app.config import Settings, get_settings


class SlidingWindowRateLimiter:
    def __init__(self, limit: int = 60, window_seconds: float = 60.0) -> None:
        self.limit = limit
        self.window_seconds = window_seconds
        self._buckets: dict[str, deque[float]] = defaultdict(deque)

    def configure(self, limit: int, window_seconds: float = 60.0) -> None:
        self.limit = limit
        self.window_seconds = window_seconds

    def reset(self) -> None:
        self._buckets.clear()

    def check_and_record(self, key: str, now: float | None = None) -> tuple[bool, int]:
        current = now if now is not None else time.monotonic()
        cutoff = current - self.window_seconds
        bucket = self._buckets[key]
        while bucket and bucket[0] <= cutoff:
            bucket.popleft()

        if len(bucket) >= self.limit:
            retry_after = max(1, math.ceil(bucket[0] + self.window_seconds - current))
            return False, retry_after

        bucket.append(current)
        return True, 0


_rate_limiter = SlidingWindowRateLimiter()


def get_rate_limiter() -> SlidingWindowRateLimiter:
    return _rate_limiter


def _extract_client_key(request: Request) -> str:
    if device_hash := request.headers.get("X-Device-Id"):
        return f"dev:{device_hash}"
    if forwarded := request.headers.get("X-Forwarded-For"):
        first_ip = forwarded.split(",")[0].strip()
        if first_ip:
            return f"ip:{first_ip}"
    host = request.client.host if request.client else "unknown"
    return f"ip:{host}"


async def rate_limit_dependency(
    request: Request,
    settings: Annotated[Settings, Depends(get_settings)],
    limiter: Annotated[SlidingWindowRateLimiter, Depends(get_rate_limiter)],
) -> None:
    if limiter.limit != settings.match_rate_limit_per_min:
        limiter.configure(settings.match_rate_limit_per_min)

    key = _extract_client_key(request)
    allowed, retry_after = limiter.check_and_record(key)
    if not allowed:
        raise HTTPException(
            status_code=status.HTTP_429_TOO_MANY_REQUESTS,
            detail="Rate limit exceeded",
            headers={"Retry-After": str(retry_after)},
        )
