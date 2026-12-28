from fastapi import APIRouter

from app.api.v1.configs import router as configs_router
from app.api.v1.match import router as match_router
from app.api.v1.places import router as places_router

v1_router = APIRouter()
v1_router.include_router(configs_router)
v1_router.include_router(match_router)
v1_router.include_router(places_router)
