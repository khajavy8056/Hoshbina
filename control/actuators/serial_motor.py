"""پروتکل ارسال فرمان به سخت‌افزار (کیت چرخ‌دار/واکر هوشمند).

پروتکل ساده سریال روی USB/Bluetooth SPP:
    STEER:<angle_deg>;SPEED:<mps>;STOP:<0|1>\n

این کد برای تست با آردوینو/ESP32 و درایور موتور نوشته شده.
روی یک واکر چرخ‌دار (Rollator) با دو موتور دیفرانسیل به کار می‌رود:
- فرمان از طریق اختلاف سرعت چپ/راست (differential drive) اعمال می‌شود.
"""

from __future__ import annotations
import math
from dataclasses import dataclass


@dataclass
class MotorCommand:
    left_mps: float
    right_mps: float
    stop: bool


def steer_to_diff_drive(forward_speed_mps: float, steer_deg: float,
                        wheel_base: float = 0.6,
                        max_speed: float = 1.2) -> MotorCommand:
    """تبدیل سرعت خطی + زاویه فرمان به سرعت چرخ چپ/راست برای دیفرانسیل.
    مدل ساده دوچرخ (bicycle):
      omega = v / R    (R شعاع چرخش)
      delta = arctan(L / R)  → R = L / tan(delta)
    """
    if abs(forward_speed_mps) < 0.05:
        return MotorCommand(0.0, 0.0, True)
    if abs(steer_deg) < 0.5:
        v = max(-max_speed, min(max_speed, forward_speed_mps))
        return MotorCommand(v, v, False)
    L = wheel_base
    delta = math.radians(steer_deg)
    R = L / math.tan(delta) if abs(delta) > 1e-3 else 1e9
    omega = forward_speed_mps / R
    v_left = forward_speed_mps - omega * (L / 2.0)
    v_right = forward_speed_mps + omega * (L / 2.0)
    v_left = max(-max_speed, min(max_speed, v_left))
    v_right = max(-max_speed, min(max_speed, v_right))
    return MotorCommand(v_left, v_right, False)


def format_serial_cmd(cmd: MotorCommand) -> str:
    return f"STEER:0.0;SPEED:{(cmd.left_mps+cmd.right_mps)/2:.2f};" \
           f"LEFT:{cmd.left_mps:.2f};RIGHT:{cmd.right_mps:.2f};STOP:{1 if cmd.stop else 0}\n"
