"""
دمو سریع شبیه‌ساز هوش‌بینا — بدون نیاز به دانلود مدل سنگین
=============================================
این نسخه با تشخیص اشیاء ساده رنگ‌پایه (برای دیدن خط لوله) کار می‌کند.
برای دقت واقعی از simulate.py با مدل YOLO استفاده کنید.

    python demo.py --video /path/to/video.mp4
    python demo.py --camera 0
"""

import argparse
import math
import time
from dataclasses import dataclass
from typing import List, Tuple

import cv2
import numpy as np


# --- داده‌ها ---
@dataclass
class Detection:
    label_fa: str
    urgency: int
    warn_m: float
    bbox: Tuple[int, int, int, int]
    distance_m: float
    sector: str


# --- تخمین فاصله ---
CAMERA_FOV_DEG = 70.0
REAL_HEIGHT = {"red_car": 1.5, "person": 1.7, "pole": 2.0, "obstacle": 1.0}


def estimate_distance(pixel_h, img_h, label):
    real_h = REAL_HEIGHT.get(label, 1.2)
    ang = (pixel_h / img_h) * CAMERA_FOV_DEG
    if ang < 1:
        return 50
    return real_h / (2 * math.tan(math.radians(ang / 2)))


def sector_of(cx, w):
    r = cx / w
    if r < 0.33: return "LEFT"
    if r > 0.66: return "RIGHT"
    return "CENTER"


def sec_fa(s): return {"LEFT": "چپ", "CENTER": "جلو", "RIGHT": "راست"}[s]
def dist_fa(m):
    if m < 1.5: return "یک قدم"
    if m < 3: return f"{int(m)} قدم"
    return f"{int(m)} متر"


# --- تشخیص ساده رنگ‌پایه (برای دمو) ---
def detect_demo(frame):
    hsv = cv2.cvtColor(frame, cv2.COLOR_BGR2HSV)
    h, w = frame.shape[:2]
    detections = []

    # قرمز (دو بازه HSV) -> خودرو/مانع بحرانی
    mask_red1 = cv2.inRange(hsv, np.array([0, 100, 100]), np.array([10, 255, 255]))
    mask_red2 = cv2.inRange(hsv, np.array([170, 100, 100]), np.array([180, 255, 255]))
    mask_red = cv2.bitwise_or(mask_red1, mask_red2)
    cnts, _ = cv2.findContours(mask_red, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    for c in cnts:
        x, y, bw, bh = cv2.boundingRect(c)
        if bw * bh < 2000: continue
        # فقط در نیمه پایین تصویر (جایی که موانع واقعی هستند)
        if y + bh//2 < h * 0.35: continue
        d = estimate_distance(bh, h, "red_car")
        detections.append(Detection("خودرو", 4, 8.0, (x, y, x+bw, y+bh), d, sector_of(x+bw//2, w)))

    # اشیاء تیره عمودی (تیر/مانع) — با تشخیص کانتور عمودی در نیمه پایین
    gray = cv2.cvtColor(frame, cv2.COLOR_BGR2GRAY)
    _, dark = cv2.threshold(gray, 50, 255, cv2.THRESH_BINARY_INV)
    # ignore sky (top third)
    dark[:h//3, :] = 0
    cnts, _ = cv2.findContours(dark, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    for c in cnts:
        x, y, bw, bh = cv2.boundingRect(c)
        aspect = bh / max(bw, 1)
        if bw*bh < 1500: continue
        if aspect < 1.5: continue
        d = estimate_distance(bh, h, "pole")
        detections.append(Detection("تیر/ستون", 3, 2.5, (x, y, x+bw, y+bh), d, sector_of(x+bw//2, w)))

    return detections


# --- Policy Engine ---
class Policy:
    def __init__(self):
        self.last = {}

    def generate(self, dets, now):
        out = []
        dangers = sorted([d for d in dets if d.urgency == 4 and d.distance_m < d.warn_m], key=lambda d: d.distance_m)
        if dangers and now - self.last.get("D", 0) > 2.0:
            d = dangers[0]
            self.last["D"] = now
            out.append(("DANGER", f"توقف! {d.label_fa} سمت {sec_fa(d.sector)}، {dist_fa(d.distance_m)}."))
            return out
        warns = sorted([d for d in dets if d.urgency == 3 and d.distance_m < d.warn_m], key=lambda d: d.distance_m)
        if warns and now - self.last.get(("W", warns[0].label_fa), 0) > 3.5:
            w = warns[0]
            self.last[("W", w.label_fa)] = now
            out.append(("WARNING", f"{w.label_fa} سمت {sec_fa(w.sector)}، {dist_fa(w.distance_m)}."))
        if not out and now - self.last.get("I", 0) > 5.0:
            infos = [d for d in dets if d.urgency <= 2 and d.distance_m < d.warn_m]
            if infos:
                i = sorted(infos, key=lambda d: d.distance_m)[0]
                self.last["I"] = now
                out.append(("INFO", f"{i.label_fa} سمت {sec_fa(i.sector)}، {dist_fa(i.distance_m)}."))
        return out


# --- نقشه پرنده ---
class BirdView:
    def __init__(self, size_m=20, res=30):
        self.size_m = size_m; self.res = res
        self.points = []
    def add(self, x, z, color):
        if 0 < z < self.size_m and abs(x) < self.size_m/2:
            self.points.append((x, z, color))
    def render(self):
        s = int(self.size_m * self.res)
        img = np.zeros((s, s, 3), np.uint8)
        cx = s//2
        cv2.line(img, (cx, s), (cx, 0), (0, 100, 0), 1)
        hw = int(0.4 * self.res)
        cv2.rectangle(img, (cx-hw, 0), (cx+hw, s), (0, 80, 0), 1)
        for (x, z, c) in self.points[-200:]:
            px = int(cx + x*self.res); pz = int(s - z*self.res)
            cv2.circle(img, (px, pz), 4, c, -1)
        cv2.putText(img, "20m", (5, 15), cv2.FONT_HERSHEY_SIMPLEX, 0.4, (180,180,180), 1)
        cv2.putText(img, "0m", (5, s-5), cv2.FONT_HERSHEY_SIMPLEX, 0.4, (180,180,180), 1)
        return img


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--video"); ap.add_argument("--camera", type=int, default=0)
    args = ap.parse_args()

    src = args.camera if args.video is None else args.video
    cap = cv2.VideoCapture(src)
    if not cap.isOpened():
        print(f"❌ باز نشد: {src}"); return

    policy = Policy()
    bv = BirdView()

    print("[*] دمو آماده است. q برای خروج.")
    while True:
        ok, frame = cap.read()
        if not ok: break
        h, w = frame.shape[:2]
        dets = detect_demo(frame)
        for d in dets:
            (x1, y1, x2, y2) = d.bbox
            col = (0, 255, 0) if d.urgency <= 2 else (0, 200, 255) if d.urgency == 3 else (0, 0, 255)
            cv2.rectangle(frame, (x1, y1), (x2, y2), col, 2)
            cv2.putText(frame, f"{d.label_fa} {d.distance_m:.1f}m", (x1, max(0, y1-8)),
                        cv2.FONT_HERSHEY_SIMPLEX, 0.5, col, 1)
            # برای نقشه پرنده
            cx_b = (x1+x2)//2
            rel_x = ((cx_b - w/2)/(w/2)) * math.tan(math.radians(35)) * d.distance_m
            bv.add(rel_x, d.distance_m, col)
        alerts = policy.generate(dets, time.time())
        y = 40
        for prio, text in alerts:
            col = (0,0,255) if prio == "DANGER" else (0,200,255) if prio == "WARNING" else (200,200,200)
            cv2.putText(frame, f"[{prio}] {text}", (20, y), cv2.FONT_HERSHEY_SIMPLEX, 0.7, col, 2)
            print(f"  🔊 [{prio}] {text}")
            y += 35

        bv_img = bv.render()
        bv_img = cv2.resize(bv_img, (300, frame.shape[0]))
        combined = np.hstack([frame, bv_img])
        cv2.imshow("Hoshbina Demo", combined)
        if cv2.waitKey(1) & 0xFF == ord('q'):
            break
    cap.release(); cv2.destroyAllWindows()


if __name__ == "__main__":
    main()
