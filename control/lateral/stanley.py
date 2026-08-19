"""کنترلر استنلی (Stanley) — برنده DARPA Grand Challenge 2005.

منابع:
- Hoffmann et al., "Autonomous Automobile Trajectory Tracking for Off-Road Driving"
- Thrun et al., "Stanley: The Robot that Won the DARPA Grand Challenge"

از دو خطا به صورت همزمان استفاده می‌کند:
  1. lateral error (e): فاصله جانبی تا نزدیک‌ترین نقطه مسیر
  2. heading error (θ-θ_p): تفاوت زاویه هدینگ با مسیر

فرمان: δ = ψ + arctan(k * e / v)
"""

from __future__ import annotations
import math
from dataclasses import dataclass


@dataclass
class StanleyParams:
    k_e: float = 2.0            # بهره خطای جانبی
    k_soft: float = 0.5         # نرمی جلوگیری از تقسیم بر صفر
    k_yaw: float = 1.0          # بهره خطای هدینگ
    max_steer_deg: float = 35.0


class StanleyController:
    def __init__(self, params: StanleyParams | None = None):
        self.p = params or StanleyParams()

    def compute(self, lateral_error: float, heading_error: float, speed_ms: float) -> float:
        """زاویه فرمان استنلی به درجه."""
        v = max(speed_ms, 0.3)  # حداقل سرعت
        # علامت خطا را درست نگه می‌داریم: lateral_error باید signed باشد
        # فرض: lateral_error در frame مسیر است.
        heading_term = self.p.k_yaw * heading_error
        lateral_term = math.atan2(self.p.k_e * lateral_error, v + self.p.k_soft)
        steer_rad = heading_term + lateral_term
        steer_deg = math.degrees(steer_rad)
        return max(-self.p.max_steer_deg, min(self.p.max_steer_deg, steer_deg))
