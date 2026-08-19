"""مدل‌های پایگاه‌داده بکند"""
from sqlalchemy import (
    Column, Integer, String, Float, Boolean,
    DateTime, ForeignKey, Text, LargeBinary, JSON
)
from sqlalchemy.orm import declarative_base, relationship
from datetime import datetime
import uuid


Base = declarative_base()


def uuid_str() -> str:
    return str(uuid.uuid4())


class User(Base):
    """کاربر (فرد نابینا) یا همراه"""
    __tablename__ = "users"

    id = Column(String, primary_key=True, default=uuid_str)
    email = Column(String, unique=True, index=True, nullable=True)
    phone = Column(String, unique=True, index=True, nullable=True)
    hashed_password = Column(String, nullable=True)
    full_name = Column(String)
    is_caregiver = Column(Boolean, default=False)
    is_blind = Column(Boolean, default=False)
    created_at = Column(DateTime, default=datetime.utcnow)

    # رابطه
    care_recipients = relationship(
        "CareRelationship",
        foreign_keys="CareRelationship.caregiver_id",
        back_populates="caregiver"
    )


class CareRelationship(Base):
    """رابطه مراقبتی بین همراه و فرد نابینا"""
    __tablename__ = "care_relationships"
    id = Column(String, primary_key=True, default=uuid_str)
    caregiver_id = Column(String, ForeignKey("users.id"))
    blind_user_id = Column(String, ForeignKey("users.id"))
    can_track_live = Column(Boolean, default=True)
    created_at = Column(DateTime, default=datetime.utcnow)

    caregiver = relationship("User", foreign_keys=[caregiver_id])
    blind_user = relationship("User", foreign_keys=[blind_user_id])


class Route(Base):
    """مسیرهای ضبط‌شده"""
    __tablename__ = "routes"
    id = Column(String, primary_key=True, default=uuid_str)
    owner_id = Column(String, ForeignKey("users.id"))
    name = Column(String, nullable=False)
    description = Column(Text, default="")
    recorded_by = Column(String, ForeignKey("users.id"))
    length_meters = Column(Float, default=0.0)
    created_at = Column(DateTime, default=datetime.utcnow)
    # مسیر به فرمت GeoJSON یا آرایه ساده نقاط
    route_data = Column(JSON)  # [{lat, lng, heading, type, voice, ...}]
    thumbnail = Column(String, nullable=True)  # path to image
    is_shared = Column(Boolean, default=False)


class LiveSession(Base):
    """جلسه هدایت زنده — برای مشاهده موقعیت کاربر توسط همراه"""
    __tablename__ = "live_sessions"
    id = Column(String, primary_key=True, default=uuid_str)
    blind_user_id = Column(String, ForeignKey("users.id"))
    route_id = Column(String, ForeignKey("routes.id"), nullable=True)
    started_at = Column(DateTime, default=datetime.utcnow)
    ended_at = Column(DateTime, nullable=True)
    last_lat = Column(Float)
    last_lng = Column(Float)
    last_heading = Column(Float)
    active = Column(Boolean, default=True)
