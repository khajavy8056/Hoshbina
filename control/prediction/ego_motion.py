"""پیش‌بینی حرکت خود کاربر (ego) در چند ثانیه آینده."""

from __future__ import annotations
import math
from dataclasses import dataclass
from typing import List, Tuple


@dataclass
class EgoState:
    x: float
    y: float
    heading: float
    speed: float


def predict_ego_path(state: EgoState,
                     steering_rate: float,
                     horizon: float = 2.0,
                     dt: float = 0.2) -> List[Tuple[float, float]]:
    """پیش‌بینی مسیر خودمان با مدل دوچرخ ساده (bicycle) با فرمان ثابت فعلی."""
    path: List[Tuple[float, float]] = []
    x, y, h, v = state.x, state.y, state.heading, max(state.speed, 0.3)
    path.append((x, y))
    # فرمان ثابت
    t = 0.0
    while t < horizon:
        x += v * math.cos(h) * dt
        y += v * math.sin(h) * dt
        h += steering_rate * dt
        path.append((x, y))
        t += dt
    return path
