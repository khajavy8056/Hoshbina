"""نقطه ورود بکند هوش‌بینا"""
from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware
from .core.config import settings
from .api.routes import router
from .api.static_files import router as static_router
import os


def create_app() -> FastAPI:
    app = FastAPI(title=settings.APP_NAME, version="0.1.0-alpha")

    app.add_middleware(
        CORSMiddleware,
        allow_origins=["*"],
        allow_credentials=True,
        allow_methods=["*"],
        allow_headers=["*"],
    )

    os.makedirs(settings.UPLOAD_DIR, exist_ok=True)

    app.include_router(router)
    app.include_router(static_router)

    @app.get("/")
    def root():
        return {
            "app": settings.APP_NAME,
            "version": "0.1.0-alpha",
            "caregiver_panel": "/panel",
            "docs": "/docs"
        }

    return app


app = create_app()


if __name__ == "__main__":
    import uvicorn
    uvicorn.run("backend.app.main:app", host="0.0.0.0", port=8000, reload=True)
