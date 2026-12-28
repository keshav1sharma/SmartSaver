import re
import time
import uuid
from collections import OrderedDict
from typing import Any

import httpx

from app.schemas.places import (
    PlaceDetailsResponse,
    PlacesAutocompleteResponse,
    PlaceSuggestion,
)

_PINCODE_RE = re.compile(r"^\d{6}$")
_EMBEDDED_PINCODE_RE = re.compile(r"\b([1-9]\d{5})\b")
_WHITESPACE_RE = re.compile(r"\s+")

_MAX_CACHE_ENTRIES = 500
_CACHE_TTL_SECONDS = 600.0
_RATE_LIMIT_COOLDOWN_SECONDS = 60.0
_AUTH_FAILURE_COOLDOWN_SECONDS = 300.0
_REQUEST_TIMEOUT_SECONDS = 6.0


def _normalize_query(query: str) -> str:
    return _WHITESPACE_RE.sub(" ", query.strip())


def _extract_pincode(text: str) -> str:
    match = _EMBEDDED_PINCODE_RE.search(text)
    return match.group(1) if match else ""


def _extract_city(obj: dict[str, Any], secondary_text: str) -> str:
    terms_raw = obj.get("terms")
    if isinstance(terms_raw, list):
        terms = [
            value.strip()
            for item in terms_raw
            if isinstance(item, dict)
            and isinstance(value := item.get("value"), str)
            and value.strip()
            and value.strip().lower() != "india"
            and not _PINCODE_RE.match(value.strip())
        ]
        if len(terms) >= 2:
            return terms[-2]

    parts = [
        part.strip()
        for part in secondary_text.split(",")
        if part.strip()
        and part.strip().lower() != "india"
        and not _PINCODE_RE.match(part.strip())
    ]
    if len(parts) >= 2:
        return parts[-2]
    if parts:
        return parts[0]
    return "India"


def _extract_address_component(components: Any, target_type: str) -> str:
    if not isinstance(components, list):
        return ""
    for item in components:
        if not isinstance(item, dict):
            continue
        types = item.get("types")
        if isinstance(types, list) and target_type in types:
            long_name = item.get("long_name")
            if isinstance(long_name, str) and long_name.strip():
                return long_name.strip()
            short_name = item.get("short_name")
            if isinstance(short_name, str) and short_name.strip():
                return short_name.strip()
    return ""


def _parse_lat_lng(geometry: Any) -> tuple[float, float] | None:
    if not isinstance(geometry, dict):
        return None
    location = geometry.get("location")
    if not isinstance(location, dict):
        return None
    lat = location.get("lat")
    lng = location.get("lng")
    if (
        isinstance(lat, int | float)
        and not isinstance(lat, bool)
        and isinstance(lng, int | float)
        and not isinstance(lng, bool)
    ):
        return float(lat), float(lng)
    return None


def _parse_prediction(raw: dict[str, Any]) -> PlaceSuggestion | None:
    place_id = raw.get("place_id") or raw.get("reference")
    if not isinstance(place_id, str) or not place_id.strip():
        return None
    place_id = place_id.strip()

    raw_desc = raw.get("description")
    description = raw_desc.strip() if isinstance(raw_desc, str) else ""

    structured = raw.get("structured_formatting")
    main_text = ""
    secondary_text = ""
    if isinstance(structured, dict):
        raw_main = structured.get("main_text")
        raw_secondary = structured.get("secondary_text")
        if isinstance(raw_main, str):
            main_text = raw_main.strip()
        if isinstance(raw_secondary, str):
            secondary_text = raw_secondary.strip()

    if not main_text and description:
        main_text = description.split(",", 1)[0].strip()
    if not main_text:
        return None

    if not secondary_text:
        secondary_text = description.removeprefix(main_text).lstrip(", ").strip() or description

    formatted_address = description or ", ".join(p for p in (main_text, secondary_text) if p)
    pincode = _extract_pincode(description) or _extract_pincode(secondary_text)
    city = _extract_city(raw, secondary_text)
    coords = _parse_lat_lng(raw.get("geometry"))

    primary_text = f"{main_text} · {pincode}" if pincode and pincode not in main_text else main_text
    return PlaceSuggestion(
        place_id=place_id,
        primary_text=primary_text,
        secondary_text=secondary_text,
        formatted_address=formatted_address,
        city=city,
        pincode=pincode,
        lat=coords[0] if coords else None,
        lng=coords[1] if coords else None,
        needs_details_lookup=coords is None,
    )


def _parse_place_details(
    result: dict[str, Any], requested_place_id: str
) -> PlaceDetailsResponse | None:
    coords = _parse_lat_lng(result.get("geometry"))
    if coords is None:
        return None
    formatted = result.get("formatted_address")
    formatted_address = formatted.strip() if isinstance(formatted, str) else ""
    raw_name = result.get("name")
    label = (
        raw_name.strip()
        if isinstance(raw_name, str) and raw_name.strip()
        else (
            formatted_address.split(",", 1)[0].strip()
            if formatted_address
            else requested_place_id
        )
    )
    components = result.get("address_components")
    pincode = _extract_address_component(components, "postal_code") or _extract_pincode(
        formatted_address
    )
    city = (
        _extract_address_component(components, "locality")
        or _extract_address_component(components, "administrative_area_level_2")
        or _extract_address_component(components, "administrative_area_level_1")
        or _extract_city({}, formatted_address)
    )
    raw_id = result.get("place_id")
    place_id = raw_id.strip() if isinstance(raw_id, str) and raw_id.strip() else requested_place_id
    return PlaceDetailsResponse(
        place_id=place_id,
        label=label,
        formatted_address=formatted_address or label,
        city=city,
        pincode=pincode,
        lat=coords[0],
        lng=coords[1],
    )


def _bias_bucket(lat: float | None, lng: float | None) -> str:
    if lat is None or lng is None:
        return "none"
    # Round to ~5 km buckets so minor jitter reuses cache entries.
    return f"{int(lat * 20)},{int(lng * 20)}"


def _validate_uuid_or_new(value: str | None) -> str:
    if value:
        try:
            return str(uuid.UUID(value.strip()))
        except ValueError:
            pass
    return str(uuid.uuid4())


class OlaMapsPlacesService:
    def __init__(
        self,
        *,
        http_client: httpx.AsyncClient | None = None,
        cache_ttl_seconds: float = _CACHE_TTL_SECONDS,
        max_cache_entries: int = _MAX_CACHE_ENTRIES,
    ) -> None:
        self._http_client = http_client
        self._cache_ttl_seconds = cache_ttl_seconds
        self._max_cache_entries = max_cache_entries
        self._autocomplete_cache: OrderedDict[str, tuple[float, list[PlaceSuggestion]]] = (
            OrderedDict()
        )
        self._details_cache: OrderedDict[str, tuple[float, PlaceDetailsResponse]] = OrderedDict()
        self._cooldown_until: float = 0.0

    def reset(self) -> None:
        self._autocomplete_cache.clear()
        self._details_cache.clear()
        self._cooldown_until = 0.0

    def _get_cached_autocomplete(self, key: str, now: float) -> list[PlaceSuggestion] | None:
        entry = self._autocomplete_cache.get(key)
        if entry is None:
            return None
        stored_at, items = entry
        if now - stored_at > self._cache_ttl_seconds:
            del self._autocomplete_cache[key]
            return None
        self._autocomplete_cache.move_to_end(key)
        return items

    def _put_cached_autocomplete(self, key: str, now: float, items: list[PlaceSuggestion]) -> None:
        self._autocomplete_cache[key] = (now, items)
        self._autocomplete_cache.move_to_end(key)
        while len(self._autocomplete_cache) > self._max_cache_entries:
            self._autocomplete_cache.popitem(last=False)

    def _get_cached_details(self, place_id: str, now: float) -> PlaceDetailsResponse | None:
        entry = self._details_cache.get(place_id)
        if entry is None:
            return None
        stored_at, item = entry
        if now - stored_at > self._cache_ttl_seconds:
            del self._details_cache[place_id]
            return None
        self._details_cache.move_to_end(place_id)
        return item

    def _put_cached_details(self, place_id: str, now: float, item: PlaceDetailsResponse) -> None:
        self._details_cache[place_id] = (now, item)
        self._details_cache.move_to_end(place_id)
        while len(self._details_cache) > self._max_cache_entries:
            self._details_cache.popitem(last=False)

    def _handle_upstream_status(self, status_code: int, now: float) -> bool:
        if status_code == 429:
            self._cooldown_until = now + _RATE_LIMIT_COOLDOWN_SECONDS
            return True
        if status_code in (401, 403):
            self._cooldown_until = now + _AUTH_FAILURE_COOLDOWN_SECONDS
            return True
        return not (200 <= status_code < 300)

    async def autocomplete(
        self,
        *,
        query: str,
        api_key: str | None,
        base_url: str,
        lat: float | None = None,
        lng: float | None = None,
        correlation_id: str | None = None,
        now: float | None = None,
    ) -> PlacesAutocompleteResponse:
        normalized = _normalize_query(query)
        if len(normalized) < 3 and not _PINCODE_RE.match(normalized):
            return PlacesAutocompleteResponse(predictions=[], source="ola_maps", cached=False)

        key = (api_key or "").strip()
        if not key:
            return PlacesAutocompleteResponse(predictions=[], source="unavailable", cached=False)

        current = now if now is not None else time.monotonic()
        cache_key = f"{normalized.lower()}|{_bias_bucket(lat, lng)}"
        cached = self._get_cached_autocomplete(cache_key, current)
        if cached is not None:
            return PlacesAutocompleteResponse(predictions=cached, source="ola_maps", cached=True)

        if current < self._cooldown_until:
            return PlacesAutocompleteResponse(predictions=[], source="unavailable", cached=False)

        params: dict[str, str] = {
            "input": normalized,
            "api_key": key,
        }
        if lat is not None and lng is not None:
            # Coarse 2-decimal-place bias (~1.1 km) avoids forwarding exact GPS coordinates.
            params["location"] = f"{round(lat, 2):.2f},{round(lng, 2):.2f}"

        headers = {
            "X-Request-Id": str(uuid.uuid4()),
            "X-Correlation-Id": _validate_uuid_or_new(correlation_id),
        }
        endpoint = f"{base_url.rstrip('/')}/places/v1/autocomplete"

        try:
            payload = await self._get_json(endpoint, params=params, headers=headers, now=current)
        except Exception:
            return PlacesAutocompleteResponse(predictions=[], source="unavailable", cached=False)

        if payload is None:
            return PlacesAutocompleteResponse(predictions=[], source="unavailable", cached=False)

        raw_predictions = payload.get("predictions")
        if not isinstance(raw_predictions, list):
            return PlacesAutocompleteResponse(predictions=[], source="ola_maps", cached=False)

        seen_ids: set[str] = set()
        results: list[PlaceSuggestion] = []
        for entry in raw_predictions:
            if not isinstance(entry, dict):
                continue
            parsed = _parse_prediction(entry)
            if parsed is None or parsed.place_id in seen_ids:
                continue
            seen_ids.add(parsed.place_id)
            results.append(parsed)

        self._put_cached_autocomplete(cache_key, current, results)
        return PlacesAutocompleteResponse(predictions=results, source="ola_maps", cached=False)

    async def place_details(
        self,
        *,
        place_id: str,
        api_key: str | None,
        base_url: str,
        correlation_id: str | None = None,
        now: float | None = None,
    ) -> tuple[PlaceDetailsResponse | None, bool]:
        """Returns (details, upstream_available)."""
        cleaned_id = place_id.strip()
        key = (api_key or "").strip()
        if not key or not cleaned_id:
            return None, False

        current = now if now is not None else time.monotonic()
        cached = self._get_cached_details(cleaned_id, current)
        if cached is not None:
            return cached, True

        if current < self._cooldown_until:
            return None, False

        endpoint = f"{base_url.rstrip('/')}/places/v1/details"
        params = {
            "place_id": cleaned_id,
            "api_key": key,
        }
        headers = {
            "X-Request-Id": str(uuid.uuid4()),
            "X-Correlation-Id": _validate_uuid_or_new(correlation_id),
        }

        try:
            payload = await self._get_json(endpoint, params=params, headers=headers, now=current)
        except Exception:
            return None, False

        if payload is None:
            return None, False

        result = payload.get("result")
        if not isinstance(result, dict):
            return None, True

        parsed = _parse_place_details(result, cleaned_id)
        if parsed is None:
            return None, True

        self._put_cached_details(cleaned_id, current, parsed)
        return parsed, True

    async def _get_json(
        self,
        url: str,
        *,
        params: dict[str, str],
        headers: dict[str, str],
        now: float,
    ) -> dict[str, Any] | None:
        if self._http_client is not None:
            response = await self._http_client.get(
                url,
                params=params,
                headers=headers,
                timeout=_REQUEST_TIMEOUT_SECONDS,
            )
        else:
            async with httpx.AsyncClient(timeout=_REQUEST_TIMEOUT_SECONDS) as client:
                response = await client.get(url, params=params, headers=headers)

        if self._handle_upstream_status(response.status_code, now):
            return None

        data = response.json()
        return data if isinstance(data, dict) else None


_places_service = OlaMapsPlacesService()


def get_places_service() -> OlaMapsPlacesService:
    return _places_service
