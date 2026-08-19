"""
سری تست سریع برای کنترلر پایتون (که در اندروید هم پورت شده) — صحت رفتار پایه را بررسی می‌کند.
اگر این‌ها پاس شوند، نسخه کاتلین هم باید همان رفتار را داشته باشد (چون منطق دقیقاً مشابه است).
"""
import math
import sys
sys.path.insert(0, ".")

from trajectory import Trajectory, Waypoint, heading_diff
from controller import HoshbinaController, ObstacleObs


def test_trajectory_straight():
    """مسیر مستقیم: باید به سمت جلو فرمان بدهد و خطای جانبی صفر باشد."""
    pts = [Waypoint(x=i*1.0, y=0.0) for i in range(20)]
    traj = Trajectory(pts)
    ctrl = HoshbinaController(traj)

    # شروع از نقطه (0,0) رو به جلو
    cmd = ctrl.tick(ego_x=0.0, ego_y=0.0, ego_heading=0.0, speed=0.9, obstacles=[], now=0.0)
    assert abs(cmd.steering_deg) < 5.0, f"steer باید نزدیک صفر باشد، بود {cmd.steering_deg:.2f}"
    assert not cmd.should_stop
    assert cmd.caution_level == 0
    assert "مستقیم" in cmd.voice_hint or cmd.voice_hint == ""
    print("✓ test_trajectory_straight passed (steer=%.2f°)" % cmd.steering_deg)


def test_trajectory_right_curve():
    """انحراف ۱ متر به چپ: باید به راست فرمان بدهد."""
    pts = [Waypoint(x=i*1.0, y=0.0) for i in range(20)]
    traj = Trajectory(pts)
    ctrl = HoshbinaController(traj)

    cmd = ctrl.tick(ego_x=2.0, ego_y=1.0, ego_heading=0.0, speed=0.8, obstacles=[], now=0.0)
    # lateral error مثبت (چپ) → فرمان باید به راست (منفی)
    assert cmd.steering_deg < -2.0, f"expected steer right, got {cmd.steering_deg:.2f}"
    print("✓ test_trajectory_right_curve passed (steer=%.2f° برای تصحیح به راست)" % cmd.steering_deg)


def test_obstacle_stop():
    """مانع در ۱ متری جلو: باید دستور ایست بدهد."""
    pts = [Waypoint(x=i*1.0, y=0.0) for i in range(20)]
    traj = Trajectory(pts)
    ctrl = HoshbinaController(traj)

    obs = ObstacleObs(x=1.0, y=0.0, dist=1.0, cls="person")
    cmd = ctrl.tick(ego_x=0.0, ego_y=0.0, ego_heading=0.0, speed=0.7, obstacles=[obs], now=0.0)
    assert cmd.should_stop, "باید دستور ایست بدهد"
    assert cmd.caution_level == 2
    assert "ایست" in cmd.voice_hint
    print("✓ test_obstacle_stop passed (stop=True, caution=%d)" % cmd.caution_level)


def test_obstacle_caution():
    """مانع در ۲.۵ متری: باید احتیاط بدهد ولی ایست نکند."""
    pts = [Waypoint(x=i*1.0, y=0.0) for i in range(20)]
    traj = Trajectory(pts)
    ctrl = HoshbinaController(traj)

    obs = ObstacleObs(x=2.5, y=0.0, dist=2.5, cls="pole")
    cmd = ctrl.tick(ego_x=0.0, ego_y=0.0, ego_heading=0.0, speed=0.9, obstacles=[obs], now=0.0)
    assert cmd.caution_level >= 1, "باید سطح احتیاط ≥1 باشد"
    assert not cmd.should_stop, "در ۲.۵ متر نباید کاملاً بایستد"
    # سرعت باید کم شده باشد
    assert cmd.target_speed_mps < 0.7, "سرعت باید کاهش یابد، بود %.2f" % cmd.target_speed_mps
    print("✓ test_obstacle_caution passed (caution=%d, speed=%.2f m/s)" % (cmd.caution_level, cmd.target_speed_mps))


def test_s_curve_follows_path():
    """مسیر S شکل: چند تیک شبیه‌سازی، خطای جانبی باید کوچک بماند."""
    pts = []
    for i in range(60):
        x = i * 0.5
        y = 2.0 * math.sin(x / 4.0)
        pts.append(Waypoint(x=x, y=y))
    traj = Trajectory(pts)
    ctrl = HoshbinaController(traj)

    ego_x, ego_y, ego_h, speed = 0.0, 0.0, 0.0, 0.8
    max_err = 0.0
    dt = 0.1
    for step in range(400):
        t = step * dt
        obs = []
        cmd = ctrl.tick(ego_x, ego_y, ego_h, speed, obs, now=t)
        steer_rad = math.radians(cmd.steering_deg)
        speed = cmd.target_speed_mps
        if cmd.should_stop:
            break
        # bicycle model با wheelbase=0.45
        wheelbase = 0.45
        dx = speed * math.cos(ego_h) * dt
        dy = speed * math.sin(ego_h) * dt
        ego_x += dx; ego_y += dy
        ego_h += (speed / wheelbase) * math.tan(steer_rad) * dt

        _, lat_err, _, _ = traj.closest_point(ego_x, ego_y)
        max_err = max(max_err, abs(lat_err))

    assert max_err < 1.5, f"خطای جانبی بزرگ بود: {max_err:.2f}m"
    print("✓ test_s_curve_follows_path passed (max lateral error=%.2f m)" % max_err)


def test_voice_cooldown():
    """نباید در هر فریم حرف بزند (cooldown کار کند)."""
    pts = [Waypoint(x=i*1.0, y=0.0) for i in range(20)]
    traj = Trajectory(pts)
    ctrl = HoshbinaController(traj)
    voices = []
    for i in range(20):
        cmd = ctrl.tick(0, 0, 0, 0.9, [], now=i*0.1)
        if cmd.voice_hint:
            voices.append((i*0.1, cmd.voice_hint))
    # باید حداکثر ۱ پیام اولیه باشد
    assert len(voices) <= 1, f"تعداد پیام‌های صدا زیاد بود: {voices}"
    print("✓ test_voice_cooldown passed (messages: %d)" % len(voices))


if __name__ == "__main__":
    test_trajectory_straight()
    test_trajectory_right_curve()
    test_obstacle_stop()
    test_obstacle_caution()
    test_s_curve_follows_path()
    test_voice_cooldown()
    print("\n✅ همه تست‌های کنترلر پاس شدند!")
