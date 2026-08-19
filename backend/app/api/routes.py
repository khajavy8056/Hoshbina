"""API اصلی بکند"""
from fastapi import APIRouter, Depends, HTTPException, UploadFile, File, Form, WebSocket, WebSocketDisconnect
from pydantic import BaseModel, Field
from typing import List, Optional, Dict, Any
from datetime import datetime

router = APIRouter(prefix="/api/v1")


# ---------- Schemas ----------
class RouteCreate(BaseModel):
    name: str
    description: str = ""
    owner_id: Optional[str] = None
    route_data: List[Dict[str, Any]] = []
    length_meters: float = 0.0


class RouteOut(BaseModel):
    id: str
    name: str
    description: str
    length_meters: float
    created_at: datetime
    thumbnail: Optional[str] = None

    class Config:
        from_attributes = True


class LiveLocation(BaseModel):
    lat: float
    lng: float
    heading: float = 0.0
    route_id: Optional[str] = None
    sos: bool = False


# ---------- Mock stores (در فاز واقعی از SQLAlchemy استفاده شود) ----------
_routes: Dict[str, Dict[str, Any]] = {}
_live: Dict[str, LiveLocation] = {}


# ---------- Endpoints ----------
@router.get("/health")
def health():
    return {"status": "ok", "service": "hoshbina-backend"}


@router.post("/routes", response_model=RouteOut)
def create_route(payload: RouteCreate):
    import uuid
    rid = str(uuid.uuid4())
    _routes[rid] = {
        "id": rid,
        "name": payload.name,
        "description": payload.description,
        "length_meters": payload.length_meters,
        "created_at": datetime.utcnow(),
        "route_data": payload.route_data,
        "thumbnail": None,
    }
    return RouteOut(**_routes[rid])


@router.get("/routes", response_model=List[RouteOut])
def list_routes():
    return [RouteOut(**r) for r in _routes.values()]


@router.get("/routes/{route_id}", response_model=RouteOut)
def get_route(route_id: str):
    if route_id not in _routes:
        raise HTTPException(404, "route not found")
    return RouteOut(**_routes[route_id])


@router.delete("/routes/{route_id}")
def delete_route(route_id: str):
    _routes.pop(route_id, None)
    return {"ok": True}


@router.post("/routes/{route_id}/upload-video")
async def upload_route_video(
    route_id: str,
    video: UploadFile = File(...),
    metadata: str = Form("{}"),
):
    """آپلود ویدیوی ضبط مسیر از سمت همراه (برای پردازش سرور و استخراج keyframes دقیق‌تر)"""
    # در MVP: فقط فایل را ذخیره می‌کنیم. در فاز بعد:
    #  - VPR descriptor برای هر keyframe
    #  - تشخیص موانع ثابت (تیر، جدول)
    #  - هماهنگی با GPS
    import os, aiofiles
    from ..core.config import settings
    os.makedirs(settings.UPLOAD_DIR, exist_ok=True)
    out_path = os.path.join(settings.UPLOAD_DIR, f"{route_id}_{video.filename}")
    async with aiofiles.open(out_path, "wb") as f:
        await f.write(await video.read())
    return {"ok": True, "saved": out_path}


@router.post("/live/{user_id}/location")
def post_location(user_id: str, loc: LiveLocation):
    _live[user_id] = loc
    # TODO: در صورت SOS، به همه مراقبان اعلان بفرست
    return {"ok": True}


@router.get("/live/{user_id}")
def get_live(user_id: str):
    loc = _live.get(user_id)
    if not loc:
        raise HTTPException(404, "no live data")
    return loc


@router.websocket("/ws/live/{user_id}")
async def ws_live(ws: WebSocket, user_id: str):
    """WebSocket برای ارسال موقعیت زنده به مراقب"""
    await ws.accept()
    try:
        while True:
            data = await ws.receive_json()
            _live[user_id] = LiveLocation(**data)
    except WebSocketDisconnect:
        pass


@router.post("/sos/{user_id}")
def sos(user_id: str, loc: LiveLocation):
    # TODO: اعلان اضطراری به مراقبان + ارسال به لیست مخاطبین
    return {"ok": True, "alert_sent": True, "note": "SOS handling will be implemented with push notifications"}
