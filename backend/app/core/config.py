"""تنظیمات بکند هوش‌بینا"""
import os
from pydantic_settings import BaseSettings


class Settings(BaseSettings):
    APP_NAME: str = "Hoshbina Backend"
    API_V1: str = "/api/v1"
    DATABASE_URL: str = os.getenv("DATABASE_URL", "sqlite:///./hoshbina.db")
    SECRET_KEY: str = os.getenv("SECRET_KEY", "change-me-in-production")
    ALGORITHM: str = "HS256"
    ACCESS_TOKEN_EXPIRE_MINUTES: int = 60 * 24 * 7  # 1 week
    UPLOAD_DIR: str = os.getenv("UPLOAD_DIR", "./uploads")
    # مدل‌های AI برای تحلیل ویدیویی ضبط مسیر (اختیاری، اگر سرور GPU داشته باشد)
    ENABLE_SERVER_SIDE_VPR: bool = False

    class Config:
        env_file = ".env"


settings = Settings()
