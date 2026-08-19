"""مسیر مرجع (Reference Trajectory) و محاسبه خطا."""

from __future__ import annotations
import math
from dataclasses import dataclass
from typing import List, Tuple
import numpy as np


@dataclass
class Waypoint:
    x: float       # متر
    y: float       # متر
    heading: float # رادیان
    speed: float = 1.0  # m/s

    def as_array(self):
        return np.array([self.x, self.y, self.heading])


class Trajectory:
    """چندخطی (polyline) از نقاط راه که مسیر از پیش‌ضبط‌شده یا به‌روز را نشان می‌دهد.
    این Trajectory واحد مرجع برای کنترلرهای جانبی است."""

    def __init__(self, waypoints: List[Waypoint]):
        assert len(waypoints) >= 2, "Trajectory needs at least two points"
        self.points = waypoints
        self._pos = np.array([[p.x, p.y] for p in waypoints])
        self._head = np.array([p.heading for p in waypoints])

    @classmethod
    def from_coords(cls, coords_m: List[Tuple[float, float]], desired_speed: float = 1.0):
        """ساخت از لیست (x,y) - محاسبه خودکار heading."""
        wps: List[Waypoint] = []
        for i, (x, y) in enumerate(coords_m):
            if i == 0:
                dx = coords_m[1][0] - x
                dy = coords_m[1][1] - y
            elif i == len(coords_m) - 1:
                dx = x - coords_m[i-1][0]
                dy = y - coords_m[i-1][1]
            else:
                dx = coords_m[i+1][0] - coords_m[i-1][0]
                dy = coords_m[i+1][1] - coords_m[i-1][1]
            head = math.atan2(dy, dx)
            wps.append(Waypoint(x, y, head, desired_speed))
        return cls(wps)

    def closest_point(self, x: float, y: float) -> Tuple[int, float, float, float]:
        """پیدا کردن نزدیک‌ترین نقطه روی مسیر به موقعیت کاربر.
        خروجی: (index, lateral_error_m, longitudinal_error_m, heading_error_rad)
           lateral_error: مثبت اگر کاربر به سمت راست مسیر است.
        """
        pos = np.array([x, y])
        # جستجو در همه پاره‌خط‌ها
        best_idx = 0
        best_lat = float('inf')
        best_s = 0.0

        # Number of segments:
        for i in range(len(self._pos) - 1):
            a = self._pos[i]
            b = self._pos[i+1]
            ab = b - a
            ab2 = float(ab @ ab)
            if ab2 < 1e-9:
                continue
            t = float(((pos - a) @ ab) / ab2)
            t = max(0.0, min(1.0, t))
            proj = a + t * ab
            diff = pos - proj
            dist = float(np.linalg.norm(diff))
            if abs(dist) < abs(best_lat):
                best_lat = dist
                best_idx = i
                best_s = t
                # علامت خطا: اگر کاربر در سمت راست بردار ab است مثبت
                # cross product
                cross = ab[0] * (pos[1] - a[1]) - ab[1] * (pos[0] - a[0])
                best_lat_signed = math.copysign(dist, cross)

        # heading error: تفاوت بین heading کاربر و heading مسیر در نقطه نزدیک
        seg_head = self._head[best_idx]

        return best_idx, best_lat_signed, best_s, seg_head

    def lookahead_point(self, x: float, y: float, lookahead: float) -> Tuple[float, float, int]:
        """پیدا کردن نقطه هدف به فاصله lookahead متر جلوی کاربر.
        خروجی: (gx, gy, wp_index)"""
        # اول نزدیک‌ترین نقطه
        idx, _, s, _ = self.closest_point(x, y)
        # سپس در طول مسیر جلو برو
        accumulated = 0.0
        start = self._pos[idx] * (1 - s) + self._pos[idx+1] * s
        cx, cy = float(start[0]), float(start[1])
        gi = idx
        # بین idx و انتهای مسیر حرکت کن
        for i in range(idx, len(self._pos) - 1):
            a = self._pos[i] if i != idx else start
            b = self._pos[i+1]
            seg_len = float(np.linalg.norm(b - a))
            if accumulated + seg_len >= lookahead:
                t = (lookahead - accumulated) / max(seg_len, 1e-6)
                gx = float(a[0] + t * (b[0] - a[0]))
                gy = float(a[1] + t * (b[1] - a[1]))
                return gx, gy, i
            accumulated += seg_len
            cx, cy = float(b[0]), float(b[1])
            gi = i
        # اگر به انتها رسیدیم، آخرین نقطه را بده
        gx, gy = float(self._pos[-1][0]), float(self._pos[-1][1])
        return gx, gy, len(self._pos) - 1

    def curvature_at(self, idx: int) -> float:
        """انحنای مسیر در نقطه i (تقریب سه‌نقطه‌ای) بر حسب 1/متر."""
        if idx < 1 or idx >= len(self._pos) - 1:
            return 0.0
        a = self._pos[idx-1]
        b = self._pos[idx]
        c = self._pos[idx+1]
        # curvature = 2*cross / (|ab|*|bc|*|ac|)
        ab = b - a
        bc = c - b
        ac = c - a
        cross = ab[0] * bc[1] - ab[1] * bc[0]
        denom = (np.linalg.norm(ab) * np.linalg.norm(bc) * np.linalg.norm(ac))
        if denom < 1e-6:
            return 0.0
        return float(2 * cross / denom)


def heading_diff(a: float, b: float) -> float:
    """تفاوت زاویه در بازه [-pi, pi]."""
    d = a - b
    while d > math.pi: d -= 2*math.pi
    while d < -math.pi: d += 2*math.pi
    return d
