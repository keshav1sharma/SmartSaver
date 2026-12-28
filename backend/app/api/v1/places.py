from typing import Annotated

from fastapi import APIRouter, Depends, Header, HTTPException, Query, status

from app.config import Settings, get_settings
from app.schemas.places import PlaceDetailsResponse, PlacesAutocompleteResponse
from app.security.rate_limit import rate_limit_dependency
from app.services.places import OlaMapsPlacesService, get_places_service

router = APIRouter(
    prefix="/places",
    tags=["places"],
    dependencies=[Depends(rate_limit_dependency)],
)


@router.get("/autocomplete", response_model=PlacesAutocompleteResponse)
async def places_autocomplete(
    settings: Annotated[Settings, Depends(get_settings)],
    service: Annotated[OlaMapsPlacesService, Depends(get_places_service)],
    q: Annotated[str, Query(min_length=3, max_length=128)],
    lat: Annotated[float | None, Query(ge=-90.0, le=90.0)] = None,
    lng: Annotated[float | None, Query(ge=-180.0, le=180.0)] = None,
    x_correlation_id: Annotated[str | None, Header()] = None,
) -> PlacesAutocompleteResponse:
    return await service.autocomplete(
        query=q,
        api_key=settings.ola_maps_api_key,
        base_url=settings.ola_maps_base_url,
        lat=lat,
        lng=lng,
        correlation_id=x_correlation_id,
    )


@router.get("/details", response_model=PlaceDetailsResponse)
async def place_details(
    settings: Annotated[Settings, Depends(get_settings)],
    service: Annotated[OlaMapsPlacesService, Depends(get_places_service)],
    place_id: Annotated[str, Query(min_length=1, max_length=256)],
    x_correlation_id: Annotated[str | None, Header()] = None,
) -> PlaceDetailsResponse:
    details, available = await service.place_details(
        place_id=place_id,
        api_key=settings.ola_maps_api_key,
        base_url=settings.ola_maps_base_url,
        correlation_id=x_correlation_id,
    )
    if not available:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="Places details service unavailable",
        )
    if details is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Place not found",
        )
    return details
