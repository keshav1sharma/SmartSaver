import uuid

import httpx
import pytest
from httpx import AsyncClient

from app.config import Settings, get_settings
from app.main import app
from app.security.rate_limit import get_rate_limiter
from app.services.places import OlaMapsPlacesService, get_places_service

OLA_AUTOCOMPLETE_PAYLOAD = {
    "status": "ok",
    "predictions": [
        {
            "place_id": "ola-platform:5000062778819",
            "description": (
                "SR Premium CoLiving, Vipul World, Sector 48, Gurugram, Haryana, 122018, India"
            ),
            "structured_formatting": {
                "main_text": "SR Premium CoLiving",
                "secondary_text": "Vipul World, Sector 48, Gurugram, Haryana, 122018, India",
            },
            "terms": [
                {"offset": 0, "value": "SR Premium CoLiving"},
                {"offset": 21, "value": "Vipul World"},
                {"offset": 34, "value": "Sector 48"},
                {"offset": 45, "value": "Gurugram"},
                {"offset": 55, "value": "Haryana"},
                {"offset": 64, "value": "122018"},
                {"offset": 72, "value": "India"},
            ],
            "geometry": {
                "location": {"lat": 28.4311, "lng": 77.0602},
            },
        },
        {
            "place_id": "ola-platform:5000062778819",
            "description": "Duplicate Entry",
            "structured_formatting": {
                "main_text": "Duplicate",
                "secondary_text": "Sector 48",
            },
        },
    ],
}

OLA_DETAILS_PAYLOAD = {
    "status": "ok",
    "result": {
        "place_id": "ola-platform:no-geom-1",
        "name": "Sohna Road",
        "formatted_address": "Sohna Road, Sector 48, Gurugram, Haryana 122018, India",
        "geometry": {"location": {"lat": 28.419, "lng": 77.038}},
        "address_components": [
            {"types": ["locality"], "long_name": "Gurugram", "short_name": "Gurugram"},
            {"types": ["postal_code"], "long_name": "122018", "short_name": "122018"},
        ],
    },
}


@pytest.fixture(autouse=True)
def _reset_limiters() -> None:
    get_rate_limiter().reset()


@pytest.mark.asyncio
async def test_autocomplete_unavailable_when_key_missing(client: AsyncClient) -> None:
    settings = Settings(ola_maps_api_key=None)
    app.dependency_overrides[get_settings] = lambda: settings
    try:
        resp = await client.get("/v1/places/autocomplete", params={"q": "SR Premium"})
        assert resp.status_code == 200
        body = resp.json()
        assert body["source"] == "unavailable"
        assert body["predictions"] == []

        details_resp = await client.get("/v1/places/details", params={"place_id": "ola:1"})
        assert details_resp.status_code == 503
    finally:
        app.dependency_overrides.pop(get_settings, None)


@pytest.mark.asyncio
async def test_autocomplete_proxies_ola_maps_with_coarse_bias_and_caches(
    client: AsyncClient,
) -> None:
    captured_requests: list[httpx.Request] = []

    def handler(request: httpx.Request) -> httpx.Response:
        captured_requests.append(request)
        return httpx.Response(200, json=OLA_AUTOCOMPLETE_PAYLOAD)

    http_client = httpx.AsyncClient(transport=httpx.MockTransport(handler))
    service = OlaMapsPlacesService(http_client=http_client)
    settings = Settings(ola_maps_api_key="test-ola-server-key")

    app.dependency_overrides[get_settings] = lambda: settings
    app.dependency_overrides[get_places_service] = lambda: service
    corr_id = str(uuid.uuid4())
    try:
        resp = await client.get(
            "/v1/places/autocomplete",
            params={"q": "  SR   Premium ", "lat": 28.431234, "lng": 77.042567},
            headers={"X-Correlation-Id": corr_id},
        )
        assert resp.status_code == 200
        data = resp.json()
        assert data["source"] == "ola_maps"
        assert data["cached"] is False
        assert len(data["predictions"]) == 1

        pred = data["predictions"][0]
        assert pred["place_id"] == "ola-platform:5000062778819"
        assert pred["primary_text"] == "SR Premium CoLiving · 122018"
        assert pred["city"] == "Gurugram"
        assert pred["pincode"] == "122018"
        assert pred["lat"] == 28.4311
        assert pred["lng"] == 77.0602
        assert pred["needs_details_lookup"] is False

        assert len(captured_requests) == 1
        upstream = captured_requests[0]
        assert upstream.url.path == "/places/v1/autocomplete"
        assert upstream.url.params["api_key"] == "test-ola-server-key"
        assert upstream.url.params["input"] == "SR Premium"
        assert upstream.url.params["location"] == "28.43,77.04"
        assert upstream.headers["X-Correlation-Id"] == corr_id
        uuid.UUID(upstream.headers["X-Request-Id"])

        # Repeated normalized query hits cache.
        resp2 = await client.get(
            "/v1/places/autocomplete",
            params={"q": "sr premium", "lat": 28.435, "lng": 77.045},
        )
        assert resp2.status_code == 200
        assert resp2.json()["cached"] is True
        assert len(captured_requests) == 1
    finally:
        await http_client.aclose()
        app.dependency_overrides.pop(get_settings, None)
        app.dependency_overrides.pop(get_places_service, None)


@pytest.mark.asyncio
async def test_autocomplete_rate_limit_triggers_cooldown(client: AsyncClient) -> None:
    calls = 0

    def handler(_request: httpx.Request) -> httpx.Response:
        nonlocal calls
        calls += 1
        return httpx.Response(429, json={"status": "FAILURE"})

    http_client = httpx.AsyncClient(transport=httpx.MockTransport(handler))
    service = OlaMapsPlacesService(http_client=http_client)
    settings = Settings(ola_maps_api_key="test-ola-server-key")

    app.dependency_overrides[get_settings] = lambda: settings
    app.dependency_overrides[get_places_service] = lambda: service
    try:
        r1 = await client.get("/v1/places/autocomplete", params={"q": "Indiranagar"})
        assert r1.status_code == 200
        assert r1.json()["source"] == "unavailable"
        assert calls == 1

        r2 = await client.get("/v1/places/autocomplete", params={"q": "Koramangala"})
        assert r2.status_code == 200
        assert r2.json()["source"] == "unavailable"
        assert calls == 1
    finally:
        await http_client.aclose()
        app.dependency_overrides.pop(get_settings, None)
        app.dependency_overrides.pop(get_places_service, None)


@pytest.mark.asyncio
async def test_place_details_and_short_query_validation(client: AsyncClient) -> None:
    calls = 0

    def handler(request: httpx.Request) -> httpx.Response:
        nonlocal calls
        calls += 1
        if request.url.params.get("place_id") == "ola-platform:missing":
            return httpx.Response(200, json={"status": "zero_results"})
        return httpx.Response(200, json=OLA_DETAILS_PAYLOAD)

    http_client = httpx.AsyncClient(transport=httpx.MockTransport(handler))
    service = OlaMapsPlacesService(http_client=http_client)
    settings = Settings(ola_maps_api_key="test-ola-server-key")

    app.dependency_overrides[get_settings] = lambda: settings
    app.dependency_overrides[get_places_service] = lambda: service
    try:
        short = await client.get("/v1/places/autocomplete", params={"q": "sr"})
        assert short.status_code == 422

        resp = await client.get(
            "/v1/places/details", params={"place_id": "ola-platform:no-geom-1"}
        )
        assert resp.status_code == 200
        body = resp.json()
        assert body["city"] == "Gurugram"
        assert body["pincode"] == "122018"
        assert body["lat"] == 28.419
        assert body["lng"] == 77.038
        assert calls == 1

        # Second call hits details cache.
        resp2 = await client.get(
            "/v1/places/details", params={"place_id": "ola-platform:no-geom-1"}
        )
        assert resp2.status_code == 200
        assert calls == 1

        missing = await client.get(
            "/v1/places/details", params={"place_id": "ola-platform:missing"}
        )
        assert missing.status_code == 404
    finally:
        await http_client.aclose()
        app.dependency_overrides.pop(get_settings, None)
        app.dependency_overrides.pop(get_places_service, None)
