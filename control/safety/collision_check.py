"""بررسی برخورد در زمان پیش‌بینی و override ایمنی.

اگر هرگونه برخورد در کمتر از ۲ ثانیه آینده پیش‌بینی شود:
- فرمان به سمت ایمن اصلاح می‌شود
- در سطح بحرانی دستور توقف صادر می‌شود
- لرزش قوی و هشدار کوتاه
"""

from __future__ import annotations
import math
from typing import Iterable, Tuple


def min_ttc(ego_path: list[tuple[float, float]],
            obs_futures: list[tuple[int, float, float]]) -> float | None:
    """کمترین زمان برخورد (time-to-collision) به ثانیه در افق پیش‌بینی.
    ego_path[i] موقعیت در زمان i*dt از آینده (با dt ثابت 0.2) است.
    """
    if not ego_path:
        return None
    dt = 0.2
    min_t = None
    # شعاع ایمن برای عابر (بیضی تقریبی)
    safe_r = 0.8  # متر
    for step, (ex, ey) in enumerate(ego_path):
        t = step * dt
        # موقعیت مانع در همین زمان (خطی برای سادگی)
        for (_, ox, oy) in obs_futures:
            d = math.hypot(ex - ox, ey - oy)
            if d < safe_r:
                if min_t is None or t < min_t:
                    min_t = t
    return min_t


def recommend_evasion(ego_state, ego_path, obstacles_frame,
                      trajectory_center) -> Tuple[str, float]:
    """پیشنهاد جهت گریز (چپ/راست و زاویه فرمان).
    خروجی: (جهت "LEFT"|"RIGHT"|"NONE", steer_correction_deg)
    """
    # موانع را در نیم‌فاصله جلویی مقایسه می‌کنیم: کدام سمت بازتر است
    left_blocked = 0.0
    right_blocked = 0.0
    lookahead = 3.0
    for (ox, oy, _, _) in obstacles_frame:
        if oy < 0 or oy > lookahead:  # پشت سر یا خیلی دور
            continue
        d = math.hypot(ox, oy)
        if d > lookahead:
            continue
        if ox < -0.3:
            left_blocked += 1.0 / max(d, 0.5)
        elif ox > 0.3:
            right_blocked += 1.0 / max(d, 0.5)
    if left_blocked < 0.2 and right_blocked < 0.2:
        return "NONE", 0.0
    if left_blocked < right_blocked:
        # به چپ متمایل شو (گرچه برای فرمان ما منفی است)
        return "LEFT", -12.0
    else:
        return "RIGHT", 12.0
