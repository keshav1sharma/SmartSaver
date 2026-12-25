from fastapi import APIRouter

from app.api.v1.configs import router as configs_router

v1_router = APIRouter()
v1_router.include_router(configs_router)
