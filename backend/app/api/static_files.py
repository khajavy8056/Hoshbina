from fastapi import APIRouter
from fastapi.responses import HTMLResponse, FileResponse
from fastapi import HTTPException
from pathlib import Path

router = APIRouter()
STATIC_DIR = Path(__file__).resolve().parent.parent.parent / "static"
WEB_DEMO_DIR = STATIC_DIR / "web-demo"


@router.get("/panel", response_class=HTMLResponse)
def panel():
    html = (STATIC_DIR / "index.html").read_text(encoding="utf-8")
    return HTMLResponse(html)


@router.get("/web-demo", response_class=HTMLResponse)
@router.get("/web-demo/", response_class=HTMLResponse)
def web_demo_index():
    f = WEB_DEMO_DIR / "index.html"
    if f.exists():
        return HTMLResponse(f.read_text(encoding="utf-8"))
    raise HTTPException(status_code=404, detail="web-demo not found")


@router.get("/web-demo/{file_path:path}")
def web_demo_files(file_path: str):
    f = WEB_DEMO_DIR / file_path
    if f.exists() and f.is_file():
        return FileResponse(f)
    raise HTTPException(status_code=404, detail=f"file not found: {file_path}")


@router.get("/static/{name}")
def static_files(name: str):
    f = STATIC_DIR / name
    if f.exists():
        return FileResponse(f)
    return HTMLResponse("not found", status_code=404)
