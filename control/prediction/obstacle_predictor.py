"""پیش‌بینی حرکت موانع متحرک.

هر مانع با یک فیلتر کالمن ساده ردیابی می‌شود و محلش را در T=1 تا T=2 ثانیه
آینده تخمین می‌زنیم. این اطلاعات **داخلی** است و به کاربر گفته نمی‌شود —
صرفاً برای تصمیم‌گیری زودهنگام (کم کردن سرعت یا انحراف ملایم قبل از رسیدن مانع).
"""

from __future__ import annotations
from dataclasses import dataclass, field
from typing import Dict, List
import math


@dataclass
class ObstacleTrack:
    obj_id: int
    x: float = 0.0
    y: float = 0.0
    vx: float = 0.0
    vy: float = 0.0
    age: int = 0
    last_seen: float = 0.0
    hist: List[tuple] = field(default_factory=list)

    def predict(self, t: float) -> tuple[float, float]:
        return self.x + self.vx * t, self.y + self.vy * t


class ObstaclePredictor:
    def __init__(self, time_horizon: float = 2.0, steps: int = 10,
                 max_age: float = 1.0):
        self.horizon = time_horizon
        self.steps = steps
        self.max_age = max_age
        self.tracks: Dict[int, ObstacleTrack] = {}
        self._next_id = 1

    def update(self, detections: list[tuple[float, float, float, float]],
               now: float) -> list[ObstacleTrack]:
        """detections: لیست (x, y, vx, vy) در frame بدن."""
        # تطبیق ساده نزدیک‌ترین همسایه
        updated = set()
        for (dx, dy, dvx, dvy) in detections:
            best_id = None
            best_d = 0.8  # متر آستانه تطبیق
            for tid, tr in self.tracks.items():
                if tid in updated:
                    continue
                d = math.hypot(tr.x - dx, tr.y - dy)
                if d < best_d:
                    best_d = d
                    best_id = tid
            if best_id is not None:
                tr = self.tracks[best_id]
                # فیلتر آلفا-بتا ساده به جای کالمن کامل (برای سبکی روی موبایل)
                alpha = 0.6
                beta = 0.3
                tr.vx = beta * dvx + (1 - beta) * tr.vx
                tr.vy = beta * dvy + (1 - beta) * tr.vy
                tr.x = alpha * dx + (1 - alpha) * tr.x
                tr.y = alpha * dy + (1 - alpha) * tr.y
                tr.last_seen = now
                tr.age += 1
                tr.hist.append((now, tr.x, tr.y))
                if len(tr.hist) > 30:
                    tr.hist.pop(0)
                updated.add(best_id)
            else:
                tid = self._next_id
                self._next_id += 1
                self.tracks[tid] = ObstacleTrack(
                    obj_id=tid, x=dx, y=dy, vx=dvx, vy=dvy, age=1, last_seen=now
                )
                updated.add(tid)

        # حذف tracks قدیمی
        for tid in list(self.tracks.keys()):
            if now - self.tracks[tid].last_seen > self.max_age:
                del self.tracks[tid]
        return list(self.tracks.values())

    def future_positions(self, t: float) -> list[tuple[int, float, float]]:
        return [(tr.obj_id, *tr.predict(t)) for tr in self.tracks.values()
                if tr.age > 2]  # فقط tracks بالغ
