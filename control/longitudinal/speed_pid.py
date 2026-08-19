"""کنترل طولی (سرعت و توقف) با PID.

برای عابر پیاده، سرعت هدف معمولاً بین ۰.۸ تا ۱.۴ متر بر ثانیه (۳-۵ کیلومتر در ساعت)
است. در نزدیکی موانع یا پیچ تند به طور خودکار کم می‌شود."""

from __future__ import annotations
import math
from dataclasses import dataclass, field


@dataclass
class SpeedPIDParams:
    kp: float = 0.4
    ki: float = 0.05
    kd: float = 0.1
    max_speed: float = 1.2          # m/s (عادی)
    min_speed_caution: float = 0.5  # m/s (احتیاط)
    max_accel: float = 0.8          # m/s^2 (نرم)
    max_decel: float = -1.2         # m/s^2 (ایست نرم)
    emergency_decel: float = -3.0   # m/s^2 (توقف فوری)


class SpeedController:
    def __init__(self, p: SpeedPIDParams | None = None):
        self.p = p or SpeedPIDParams()
        self._v = 0.0
        self._err_int = 0.0
        self._prev_err = 0.0
        self._dt = 0.1

    def reset(self):
        self._v = 0.0
        self._err_int = 0.0
        self._prev_err = 0.0

    def target_speed_for_context(self,
                                   curvature: float,
                                   nearest_obstacle_dist: float | None,
                                   nearest_obstacle_speed: float | None,
                                   caution_level: int) -> float:
        """سرعت هدف بر اساس شرایط محیط."""
        target = self.p.max_speed

        # پیچ تند → آرام‌تر
        curve_factor = max(0.4, 1.0 - 2.0 * abs(curvature))
        target *= curve_factor

        # مانع نزدیک → آرام
        if nearest_obstacle_dist is not None:
            if nearest_obstacle_dist < 2.5:
                target *= 0.3
            elif nearest_obstacle_dist < 5.0:
                target *= 0.6
            # مانع در حال نزدیک شدن
            if nearest_obstacle_speed is not None and nearest_obstacle_speed < -0.3:
                target *= 0.5

        if caution_level == 1:
            target = min(target, self.p.min_speed_caution)
        elif caution_level >= 2:
            target = 0.0

        return max(0.0, target)

    def update(self, current_speed: float, target_speed: float,
               dt: float = 0.1, force_stop: bool = False) -> dict:
        """یک گام PID. خروجی: {accel, target_speed, should_stop}."""
        if force_stop:
            self._v = max(0.0, self._v + self.p.emergency_decel * dt)
            return {"accel": self.p.emergency_decel, "target_speed": 0.0, "should_stop": True}

        err = target_speed - current_speed
        self._err_int += err * dt
        # anti-windup
        self._err_int = max(-1.0, min(1.0, self._err_int))
        derr = (err - self._prev_err) / max(dt, 1e-3)
        u = self.p.kp * err + self.p.ki * self._err_int + self.p.kd * derr
        u = max(self.p.max_decel, min(self.p.max_accel, u))
        self._prev_err = err
        self._v = max(0.0, self._v + u * dt)
        should_stop = self._v < 0.05 and target_speed < 0.05
        return {
            "accel": u,
            "target_speed": target_speed,
            "current_speed_est": self._v,
            "should_stop": should_stop,
        }
