"""ترکیب دو کنترلر جانبی بر اساس فاصله به پیچ و سرعت."""

from __future__ import annotations
import math
from .pure_pursuit import PurePursuitController
from .stanley import StanleyController
from ..trajectory import Trajectory


class FusedLateralController:
    def __init__(self, traj: Trajectory):
        self.traj = traj
        self.pp = PurePursuitController()
        self.stanley = StanleyController()
        self.last_steer = 0.0

    def compute(self, x: float, y: float, heading: float, speed_ms: float,
                gx: float, gy: float,
                lateral_error: float, heading_error: float,
                curvature: float) -> float:
        # خام
        steer_pp = self.pp.compute(x, y, heading, speed_ms, gx, gy)
        steer_st = self.stanley.compute(lateral_error, heading_error, speed_ms)

        # وزن‌دهی تطبیقی:
        # - در انحنای بالا (پیچ) → وزن استنلی بیشتر (دقت جانبی مهم‌تر)
        # - در مسیر مستقیم → Pure-Pursuit روان‌تر
        abs_curve = min(abs(curvature), 1.0)
        w_stanley = 0.3 + 0.6 * abs_curve
        w_pp = 1.0 - w_stanley

        fused = w_pp * steer_pp + w_stanley * steer_st

        # فیلتر پایین‌گذر روی فرمان برای نرمی حرکت
        alpha = 0.4  # تازه
        smoothed = alpha * fused + (1 - alpha) * self.last_steer
        self.last_steer = smoothed
        return smoothed

    @staticmethod
    def steer_to_direction_sentence(steer_deg: float, distance_to_event: float | None = None) -> tuple[str, str]:
        """تبدیل زاویه فرمان به جمله طبیعی فارسی + الگوی haptic.
        خروجی: (text, haptic_pattern)
        """
        abs_s = abs(steer_deg)
        if abs_s < 3:
            return ("مستقیم ادامه بده", "NONE")
        if abs_s < 10:
            side = "راست" if steer_deg > 0 else "چپ"
            return (f"کمی به {side}", "SHORT_" + side.upper())
        if abs_s < 22:
            side = "راست" if steer_deg > 0 else "چپ"
            return (f"به {side} متمایل شو", side.upper())
        side = "راست" if steer_deg > 0 else "چپ"
        return (f"به {side} بچرخ", "STRONG_" + side.upper())
