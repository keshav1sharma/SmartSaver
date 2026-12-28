from typing import Literal

from pydantic import BaseModel, ConfigDict, Field


class PlaceSuggestion(BaseModel):
    model_config = ConfigDict(extra="forbid")

    place_id: str
    primary_text: str
    secondary_text: str
    formatted_address: str
    city: str
    pincode: str = ""
    lat: float | None = None
    lng: float | None = None
    needs_details_lookup: bool = False


class PlacesAutocompleteResponse(BaseModel):
    model_config = ConfigDict(extra="forbid")

    predictions: list[PlaceSuggestion] = Field(default_factory=list)
    source: Literal["ola_maps", "unavailable"]
    cached: bool = False


class PlaceDetailsResponse(BaseModel):
    model_config = ConfigDict(extra="forbid")

    place_id: str
    label: str
    formatted_address: str
    city: str
    pincode: str = ""
    lat: float
    lng: float
