"""کنترلر Pure-Pursuit برای فرمان جانبی.

مرجع: Coulter, R. Craig, "Implementation of the Pure Pursuit Path Tracking Algorithm" (1992).
این کنترلر یک نقطه در L متر جلو را نگاه می‌کند و فرمان را طوری محاسبه می‌کند
که یک قوس دایره از موقعیت فعلی به آن نقطه برسد."""

from __future__ import annotations
import math
from dataclasses import dataclass


@dataclass
class PurePursuitParams:
    lookahead_min: float = 1.5     # متر (کمترین فاصله نقطه هدف)
    lookahead_max: float = 4.0     # متر (بیشترین فاصله)
    lookahead_speed_k: float = 0.8 # ضریب افزایش نگاه بر اساس سرعت
    wheel_base: float = 0.0        # برای خودرو مهم است، برای عابر نادیده
    max_steer_deg: float = 35.0


class PurePursuitController:
    def __init__(self, params: PurePursuitParams | None = None):
        self.p = params or PurePursuitParams()

    def lookahead(self, speed_ms: float) -> float:
        la = self.p.lookahead_min + self.p.lookahead_speed_k * abs(speed_ms)
        return max(self.p.lookahead_min, min(self.p.lookahead_max, la))

    def compute(self,
                x: float, y: float, heading: float, speed_ms: float,
                gx: float, gy: float) -> float:
        """زاویه فرمان به درجه برای رسیدن به نقطه هدف (gx, gy)."""
        L = self.lookahead(speed_ms)
        dx = gx - x
        dy = gy - y
        # تبدیل به frame بدن
        # مختصات هدف در دستگاه بدن (x جلو، y چپ)
        cos_h = math.cos(heading)
        sin_h = math.sin(heading)
        dx_b = cos_h * dx + sin_h * dy
        dy_b = -sin_h * dx + cos_h * dy  # مثبت = سمت چپ

        if dx_b <= 0:
            # هدف پشت سر، فرمان را روی آخرین مقدار نگه دار یا به سمت هدف بچرخان
            return math.copysign(self.p.max_steer_deg, dy_b)

        # curvature = 2*y / L^2  (اینجا y در واقع lateral offset)
        alpha = math.atan2(dy_b, dx_b)
        curvature = 2.0 * math.sin(alpha) / L
        # برای عابر، curvature را مستقیم به زاویه انحراف مورد نیاز در چند متر بعد تبدیل می‌کنیم
        # زاویه فرمان معادل (درجه)؛ تقریب خطی برای سرعت پایین
        steer_deg = math.degrees(math.atan(curvature * 1.0))  # ضریب k ثابت
        steer_deg = max(-self.p.max_steer_deg, min(self.p.max_steer_deg, steer_deg))
        return steer_deg
