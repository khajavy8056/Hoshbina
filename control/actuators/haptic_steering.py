"""خروجی هدایت به صورت صدا + لرزش تفاضلی.

ایده: به جای اینکه فقط صدا بزنیم «به راست»، دو ویبره موتور داریم:
- موتور سمت چپ و راست (مثل گیم‌پد، یا دو موتور در کمربند یا دو ایرباد)
- با افزایش اختلاف لرزش، کاربر به طور غریزی به سمت مخالف متمایل می‌شود
  (haptic cue)
- صدا فقط در نقاط تصمیم اصلی و هشدارها.
"""

from __future__ import annotations
from dataclasses import dataclass


@dataclass
class HapticCommand:
    left_intensity: float   # 0..1
    right_intensity: float  # 0..1
    pattern: str            # SHORT, CONTINUOUS, CADENCE

    @classmethod
    def neutral(cls):
        return cls(0.0, 0.0, "NONE")


def steering_to_haptic(steer_deg: float, danger_level: int) -> HapticCommand:
    """تبدیل زاویه فرمان به لرزش چپ/راست.
    - هر چقدر steer بزرگتر، طرف مقابل بیشتر می‌لرزد (باید به سمت لرزش برویم؟
      بستگی به قرارداد دارد. در هدایت لمسی معمولاً طرفی که باید به آن بچرخید
      ویبره می‌خورد.)
    """
    s = max(-1.0, min(1.0, steer_deg / 25.0))
    base = 0.2 + 0.6 * abs(s)
    if danger_level >= 2:
        base = 1.0
        pat = "CONTINUOUS"
    elif danger_level == 1:
        pat = "CADENCE"
    else:
        pat = "SHORT" if abs(s) > 0.2 else "NONE"

    if s > 0.15:
        return HapticCommand(0.0, base, pat)  # راست می‌لرزد → برو راست
    elif s < -0.15:
        return HapticCommand(base, 0.0, pat)
    return HapticCommand(0.1, 0.1, pat)  # هر دو ملایم = مستقیم
