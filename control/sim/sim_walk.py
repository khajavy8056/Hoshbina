"""شبیه‌ساز ساده پیاده‌روی: یک کاربر از نقطه شروع با کنترل‌کننده هوش‌بینا
یک مسیر نمونه را می‌پیماید و چاپ می‌کند چه دستورهایی تولید می‌شود."""

import sys, os, math, time
sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

from trajectory import Trajectory, Waypoint
from controller import HoshbinaController, ObstacleObs
import numpy as np


def make_sample_route():
    # مسیر S شکل ساده (متر)
    pts = []
    for i in range(50):
        x = i * 0.5
        y = 1.5 * math.sin(i * 0.15)
        pts.append((x, y))
    return Trajectory.from_coords(pts, desired_speed=1.0)


def simulate():
    traj = make_sample_route()
    ctrl = HoshbinaController(traj)

    # شروع کاربر کمی خارج از مسیر
    x, y = 0.0, 0.8
    heading = 0.05  # کمی انحراف
    speed = 1.0
    dt = 0.1
    print("شبیه‌سازی پیاده‌روی با هوش‌بینا\n" + "="*60)
    for step in range(200):
        # ساخت چند مانع تصادفی (برای نمایش):
        obstacles = []
        # یک مانع ثابت در ۱۰ متری
        if 9.0 < x < 12.0:
            obstacles.append(ObstacleObs(x=10.0 - x, y=0.3, dist=10.0-x, cls="person"))
        # خودرو عبوری در ۱۶ متر
        if 14.0 < x < 18.0:
            obstacles.append(ObstacleObs(x=16.0-x, y=-0.8, dist=16.0-x,
                                          speed_x=-2.0, cls="car"))

        cmd = ctrl.tick(x, y, heading, speed, obstacles, now=step*dt, send_motor=True)

        # به‌روزرسانی حالت کاربر با مدل ساده
        steer_rad = math.radians(cmd.steering_deg)
        heading += steer_rad * dt * 0.8
        # کنترل سرعت طولی ساده
        target = cmd.target_speed_mps
        if cmd.should_stop:
            target = 0.0
        speed += (target - speed) * 0.2
        x += speed * math.cos(heading) * dt
        y += speed * math.sin(heading) * dt

        if cmd.voice_hint or cmd.caution_level >= 1:
            lat = cmd.debug["lateral_error"]
            ttc = cmd.debug["ttc"]
            print(f"t={step*dt:4.1f}s  pos=({x:.1f},{y:.1f})  "
                  f"steer={cmd.steering_deg:+6.2f}°  "
                  f"speed={speed:.2f}m/s  "
                  f"lat_err={lat:+.2f}m  "
                  f"caution={cmd.caution_level}  "
                  f"ttc={ttc}  "
                  f"→  «{cmd.voice_hint}»")

        if x > 24.0:
            print("به انتهای مسیر رسیدیم.")
            break
        if cmd.should_stop and speed < 0.05:
            print("توقف کامل (هشدار).")
            break


if __name__ == "__main__":
    simulate()
