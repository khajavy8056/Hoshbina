"""
شبیه‌ساز هوش‌بینا
================
یک ورک‌استیشن کامندلاین برای:
  1. پردازش ویدیوی یک مسیر (با دوربین یا فایل ضبط‌شده) با مدل YOLOv8n
  2. ساخت نقشه پرنده (Bird's Eye View) از موانع
  3. تولید هشدارهای صوتی با همان Policy Engine موجود در اپ اندروید
  4. خروجی ویدیوی آنوتیت شده + لاگ هشدارها
  5. شبیه‌سازی پیمایش یک مسیر از پیش اسکن‌شده

کاربری ساده:
    python simulate.py --video video/homesidewalk.mp4 --output out/
    python simulate.py --camera 0    # وب‌کم
"""

import argparse
import math
import os
import sys
import time
from dataclasses import dataclass, field
from pathlib import Path
from typing import List, Optional, Tuple

import cv2
import numpy as np
from ultralytics import YOLO


# ======================================================================
# هستی‌شناسی موانع (همسان با اندروید)
# ======================================================================
@dataclass
class ObstacleDef:
    label_fa: str
    urgency: int  # 0 info, 1 low, 2 medium, 3 high, 4 critical
    warn_distance_m: float
    # آیا در فاز شبیه‌سازی فعال است؟
    active: bool = True


# نگاشت از کلاس‌های COCO به تعاریف هوش‌بینا
COCO_MAP = {
    0:  ObstacleDef("عابر",                2, 3.0),
    1:  ObstacleDef("دوچرخه",              2, 3.0),
    2:  ObstacleDef("خودرو",               4, 8.0),
    3:  ObstacleDef("موتورسیکلت",          3, 5.0),
    5:  ObstacleDef("اتوبوس",              4, 12.0),
    7:  ObstacleDef("کامیون",              4, 12.0),
    9:  ObstacleDef("چراغ راهنمایی",       3, 5.0),
    11: ObstacleDef("تابع توقف",           3, 6.0),
    56: ObstacleDef("نیمکت",               1, 2.0),
    57: ObstacleDef("تیر",                 3, 2.0),
}

# تقریب ارتفاع واقعی موانع (برای تخمین فاصله)
REAL_HEIGHT = {
    0: 1.7, 1: 1.1, 2: 1.5, 3: 1.1, 5: 3.0,
    7: 3.0, 9: 0.5, 11: 0.6, 56: 0.9, 57: 2.0
}


# ======================================================================
# داده‌ها
# ======================================================================
@dataclass
class Detection:
    cls_id: int
    cls_def: ObstacleDef
    confidence: float
    bbox: Tuple[int, int, int, int]  # x1,y1,x2,y2 پیکسل
    distance_m: float
    sector: str  # "LEFT", "CENTER", "RIGHT"


@dataclass
class Alert:
    text: str
    priority: str  # DANGER/WARNING/INFO
    ts_ms: int
    vibration: str


# ======================================================================
# تخمین فاصله (apparent size)
# ======================================================================
# FOV دوربین حدود ۷۰ درجه عمودی فرض می‌شود
CAMERA_FOV_VERT_DEG = 70.0


def estimate_distance(pixel_h: int, image_h: int, cls_id: int) -> float:
    real_h = REAL_HEIGHT.get(cls_id, 1.5)
    if pixel_h <= 0:
        return 50.0
    angle_deg = (pixel_h / image_h) * CAMERA_FOV_VERT_DEG
    angle_rad = math.radians(angle_deg)
    d = real_h / (2.0 * math.tan(angle_rad / 2.0))
    return max(0.3, d)


def sector_of(cx: int, image_w: int) -> str:
    r = cx / image_w
    if r < 0.33:
        return "LEFT"
    if r > 0.66:
        return "RIGHT"
    return "CENTER"


def sector_persian(s: str) -> str:
    return {"LEFT": "سمت چپ", "CENTER": "در جلو", "RIGHT": "سمت راست"}[s]


def dist_persian(m: float) -> str:
    if m < 1.5:
        return "یک قدم"
    if m < 3:
        return f"{int(m)} قدم"
    return f"{int(m)} متر"


# ======================================================================
# Policy Engine (نسخه پایتون مشابه کاتلین)
# ======================================================================
class PolicyEngine:
    DANGER_COOLDOWN = 2.0
    WARNING_COOLDOWN = 3.5
    INFO_COOLDOWN = 6.0
    OFFROUTE_COOLDOWN = 5.0

    def __init__(self):
        self.last_alert: dict = {}
        self.last_guidance = 0.0
        self.last_offroute = 0.0

    def generate(self, detections: List[Detection], now_s: float) -> List[Alert]:
        out: List[Alert] = []

        # ۱. خطر کشنده
        dangers = [d for d in detections if d.cls_def.urgency == 4
                   and d.distance_m <= d.cls_def.warn_distance_m]
        dangers.sort(key=lambda d: d.distance_m)
        if dangers and (now_s - self.last_alert.get("DANGER", 0) > self.DANGER_COOLDOWN):
            d = dangers[0]
            self.last_alert["DANGER"] = now_s
            text = f"توقف! {d.cls_def.label_fa} {sector_persian(d.sector)}، {dist_persian(d.distance_m)}."
            out.append(Alert(text, "DANGER", int(now_s * 1000), "CONTINUOUS"))
            return out

        # ۲. هشدار سطح بالا
        warnings = [d for d in detections if d.cls_def.urgency == 3
                    and d.distance_m <= d.cls_def.warn_distance_m]
        warnings.sort(key=lambda d: d.distance_m)
        if warnings and (now_s - self.last_alert.get(("WARN", warnings[0].cls_id), 0) > self.WARNING_COOLDOWN):
            w = warnings[0]
            self.last_alert[("WARN", w.cls_id)] = now_s
            text = f"{w.cls_def.label_fa} {sector_persian(w.sector)}، {dist_persian(w.distance_m)}."
            out.append(Alert(text, "WARNING", int(now_s * 1000), "SHORT"))

        # ۳. اطلاع‌رسانی
        if not out and now_s - self.last_guidance > self.INFO_COOLDOWN:
            infos = [d for d in detections if d.cls_def.urgency <= 2
                     and d.distance_m <= d.cls_def.warn_distance_m]
            if infos:
                infos.sort(key=lambda d: d.distance_m)
                i = infos[0]
                self.last_guidance = now_s
                text = f"{i.cls_def.label_fa} {sector_persian(i.sector)}، {dist_persian(i.distance_m)}."
                out.append(Alert(text, "INFO", int(now_s * 1000), "NONE"))

        return out


# ======================================================================
# موتور گفتار (TTS)
# ======================================================================
class Speaker:
    def __init__(self, enable_audio=True):
        self.engine = None
        self.enable_audio = enable_audio
        if enable_audio:
            try:
                import pyttsx3
                self.engine = pyttsx3.init()
                # تلاش برای صدای فارسی
                voices = self.engine.getProperty("voices")
                fa_voice = next((v for v in voices if "fa" in v.id.lower() or "persian" in v.name.lower()), None)
                if fa_voice:
                    self.engine.setProperty("voice", fa_voice.id)
                self.engine.setProperty("rate", 150)
            except Exception as e:
                print(f"[Speaker] TTS در دسترس نیست: {e}")
                self.engine = None

    def say(self, text: str):
        if self.engine:
            try:
                self.engine.say(text)
                self.engine.iterate()
            except Exception:
                pass
        print(f"🔊 {text}")


# ======================================================================
# Bird's Eye View (نقشه پرنده)
# ======================================================================
class BirdView:
    """یک نقشه دوبعدی از موانع در فضای جلوی دوربین (متر)"""
    def __init__(self, size_m=20.0, resolution=40):
        self.size_m = size_m
        self.resolution = resolution  # pixels per meter
        self.accumulated: List[Tuple[float, float, int]] = []  # x,z,class
        self.reset()

    def reset(self):
        self.accumulated = []

    def add(self, x: float, z: float, cls_id: int):
        """اضافه کردن مانع در مختصات دوربین (x = راست/چپ، z = جلو)"""
        if 0 < z < self.size_m and abs(x) < self.size_m / 2:
            self.accumulated.append((x, z, cls_id))

    def render(self) -> np.ndarray:
        w = int(self.size_m * self.resolution)
        h = w
        canvas = np.zeros((h, w, 3), dtype=np.uint8)
        # خط مسیر وسط
        cx = w // 2
        cv2.line(canvas, (cx, h), (cx, 0), (0, 100, 0), 1)
        # راهروی ایمن ۸۰ سانتی‌متر
        half = int(0.4 * self.resolution)
        cv2.rectangle(canvas, (cx - half, 0), (cx + half, h), (0, 80, 0), 1)
        # موانع
        color_map = {2: (0, 0, 255), 3: (0, 80, 255), 5: (0, 0, 255),
                     7: (0, 0, 255), 0: (0, 255, 255), 9: (255, 180, 0),
                     57: (200, 200, 200)}
        for (x, z, cid) in self.accumulated:
            px = int(cx + x * self.resolution)
            pz = int(h - z * self.resolution)
            color = color_map.get(cid, (128, 128, 128))
            cv2.circle(canvas, (px, pz), 5, color, -1)
        # نوشتن محور
        cv2.putText(canvas, "N=20m", (5, 15), cv2.FONT_HERSHEY_SIMPLEX, 0.4, (200, 200, 200), 1)
        cv2.putText(canvas, "0m", (5, h - 5), cv2.FONT_HERSHEY_SIMPLEX, 0.4, (200, 200, 200), 1)
        return canvas


# ======================================================================
# پردازشگر اصلی ویدیو
# ======================================================================
class HoshbinaSimulator:
    def __init__(self, model_path: str = "yolov8n.pt", audio: bool = True,
                 record: bool = False, out_dir: str = "out"):
        print("[*] بارگذاری مدل YOLOv8n...")
        self.model = YOLO(model_path)
        self.policy = PolicyEngine()
        self.speaker = Speaker(enable_audio=audio)
        self.bird = BirdView()
        self.record = record
        self.out_dir = Path(out_dir)
        if record:
            self.out_dir.mkdir(exist_ok=True, parents=True)
        self.fps = 0
        self.fidx = 0
        self.last_frame_time = None

    def process_frame(self, frame: np.ndarray) -> Tuple[np.ndarray, np.ndarray, List[Alert]]:
        h, w = frame.shape[:2]
        t0 = time.time()

        results = self.model(frame, verbose=False, imgsz=480, conf=0.4, iou=0.5)[0]
        detections: List[Detection] = []
        annotated = frame.copy()

        if results.boxes is not None:
            boxes = results.boxes.xyxy.cpu().numpy()
            confs = results.boxes.conf.cpu().numpy()
            cls = results.boxes.cls.cpu().numpy().astype(int)
            for (x1, y1, x2, y2), c, ci in zip(boxes, confs, cls):
                if ci not in COCO_MAP:
                    continue
                cdef = COCO_MAP[ci]
                x1i, y1i, x2i, y2i = int(x1), int(y1), int(x2), int(y2)
                bbox_h = y2i - y1i
                dist = estimate_distance(bbox_h, h, ci)
                cx = (x1i + x2i) // 2
                sec = sector_of(cx, w)
                det = Detection(ci, cdef, float(c), (x1i, y1i, x2i, y2i), dist, sec)
                detections.append(det)

                # آنوتیشن روی تصویر
                color = (0, 255, 0) if cdef.urgency <= 2 else (0, 180, 255) if cdef.urgency == 3 else (0, 0, 255)
                cv2.rectangle(annotated, (x1i, y1i), (x2i, y2i), color, 2)
                label = f"{cdef.label_fa} {dist:.1f}m"
                cv2.putText(annotated, label, (x1i, max(0, y1i - 8)),
                            cv2.FONT_HERSHEY_SIMPLEX, 0.5, color, 1, cv2.LINE_AA)

                # اضافه به نقشه پرنده
                rel_x = ((cx - w/2) / (w/2)) * math.tan(math.radians(35)) * dist
                self.bird.add(rel_x, dist, ci)

        # اعمال policy
        now = time.time()
        if self.last_frame_time is None:
            self.last_frame_time = now
        alerts = self.policy.generate(detections, now)
        for a in alerts:
            self.speaker.say(a.text)
            cv2.putText(annotated, f"⚠ {a.text}", (20, 40), cv2.FONT_HERSHEY_SIMPLEX,
                        0.9, (0, 0, 255) if a.priority == "DANGER" else (0, 200, 255),
                        2, cv2.LINE_AA)

        dt = time.time() - t0
        self.fps = 0.9 * self.fps + 0.1 * (1.0 / max(dt, 1e-3))
        cv2.putText(annotated, f"FPS: {self.fps:.1f} | dets: {len(detections)}",
                    (10, h - 10), cv2.FONT_HERSHEY_SIMPLEX, 0.5, (180, 180, 180), 1)
        self.fidx += 1
        return annotated, self.bird.render(), alerts


def run(video_src, model_path: str, out_dir: str, record: bool, audio: bool):
    cap = cv2.VideoCapture(video_src if isinstance(video_src, int) else video_src)
    if not cap.isOpened():
        print(f"❌ باز نشد: {video_src}")
        return
    sim = HoshbinaSimulator(model_path=model_path, audio=audio, record=record, out_dir=out_dir)

    writer = None
    if record:
        w = int(cap.get(cv2.CAP_PROP_FRAME_WIDTH))
        h = int(cap.get(cv2.CAP_PROP_FRAME_HEIGHT))
        out_path = Path(out_dir) / (Path(str(video_src)).stem + "_annotated.mp4")
        fourcc = cv2.VideoWriter_fourcc(*"mp4v")
        # عرض خروجی = ویدیو + نقشه پرنده
        writer = cv2.VideoWriter(str(out_path), fourcc, 25.0, (w + 400, h))
        print(f"[*] ضبط خروجی در: {out_path}")

    print("[*] در حال پردازش (فشردن q برای خروج)...")
    try:
        while True:
            ok, frame = cap.read()
            if not ok:
                print("[*] پایان ویدیو / قطع اتصال دوربین.")
                break
            annotated, bv, _ = sim.process_frame(frame)
            # ترکیب فریم و نقشه
            bv_resized = cv2.resize(bv, (400, annotated.shape[0]))
            combined = np.hstack([annotated, bv_resized])
            cv2.imshow("Hoshbina Simulator - q to quit", combined)
            if writer:
                writer.write(combined)
            key = cv2.waitKey(1) & 0xFF
            if key == ord('q'):
                break
    finally:
        cap.release()
        if writer:
            writer.release()
        cv2.destroyAllWindows()


def main():
    ap = argparse.ArgumentParser(description="شبیه‌ساز هوش‌بینا")
    ap.add_argument("--video", type=str, help="مسیر ویدیو")
    ap.add_argument("--camera", type=int, help="اندیس دوربین (مثلاً ۰ برای وب‌کم)")
    ap.add_argument("--model", type=str, default="yolov8n.pt", help="مدل YOLO")
    ap.add_argument("--output", type=str, default="out", help="پوشه خروجی")
    ap.add_argument("--record", action="store_true", help="ضبط ویدیو خروجی")
    ap.add_argument("--no-audio", action="store_true", help="بدون TTS")
    args = ap.parse_args()

    if not args.video and args.camera is None:
        ap.print_help()
        print("\n❌ باید --video یا --camera مشخص کنید.")
        sys.exit(1)
    src = args.camera if args.camera is not None else args.video
    run(src, args.model, args.output, args.record, not args.no_audio)


if __name__ == "__main__":
    main()
