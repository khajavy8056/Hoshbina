"""کنترل‌کننده اصلی — تجمیع همه لایه‌ها.

این کلاس در هر دو سمت (اندروید و وب‌دمو) قابل استفاده است (پایتون/ترنسپایل به JS).
در هر تیک (۱۰ بار در ثانیه) صدا زده می‌شود و یک ControlCommand برمی‌گرداند.
"""

from __future__ import annotations
import math
import time
from dataclasses import dataclass, field
from typing import List, Tuple, Optional

from .trajectory import Trajectory, Waypoint, heading_diff
from .lateral.fused_steering import FusedLateralController
from .longitudinal.speed_pid import SpeedController
from .prediction.obstacle_predictor import ObstaclePredictor
from .prediction.ego_motion import EgoState, predict_ego_path
from .safety.collision_check import min_ttc, recommend_evasion
from .actuators.haptic_steering import steering_to_haptic, HapticCommand
from .actuators.serial_motor import steer_to_diff_drive, format_serial_cmd


@dataclass
class ObstacleObs:
    x: float       # متر، جلو مثبت
    y: float       # متر، چپ مثبت (در frame بدن)
    dist: float
    speed_x: float = 0.0  # m/s در همین frame
    speed_y: float = 0.0
    cls: str = "obstacle"


@dataclass
class ControlCommand:
    steering_deg: float
    target_speed_mps: float
    should_stop: bool
    caution_level: int        # 0..2
    voice_hint: str
    haptic: HapticCommand
    motor_serial: Optional[str] = None
    debug: dict = field(default_factory=dict)


class HoshbinaController:
    """کنترل‌کننده سطح بالا که خروجی‌اش را به TTS/لرزش/موتور می‌دهد."""

    def __init__(self, traj: Trajectory):
        self.traj = traj
        self.lat = FusedLateralController(traj)
        self.lon = SpeedController()
        self.predictor = ObstaclePredictor(time_horizon=2.0, steps=10)
        self.last_voice_time = 0.0
        self.voice_cooldown = 1.5  # بین پیام‌های صوتی
        self.last_voice_msg = ""

    def tick(self,
             ego_x: float, ego_y: float, ego_heading: float, speed: float,
             obstacles: List[ObstacleObs],
             now: float | None = None,
             send_motor: bool = False) -> ControlCommand:
        """
        ego_x/ego_y/ego_heading : موقعیت global (متر/رادیان)
        obstacles[i].x/y       : در **دستگاه بدن** (x جلو، y چپ)
        """
        now = now if now is not None else time.time()
        # ۱) خطای جانبی + نقطه هدف (global frame)
        idx, lat_err, s, path_head = self.traj.closest_point(ego_x, ego_y)
        head_err = heading_diff(ego_heading, path_head)
        gx, gy, gi = self.traj.lookahead_point(ego_x, ego_y,
                                               lookahead=self.lat.pp.lookahead(speed))
        # تبدیل هدف به frame بدن
        dx = gx - ego_x
        dy = gy - ego_y
        cos_h = math.cos(ego_heading)
        sin_h = math.sin(ego_heading)
        lx = cos_h * dx + sin_h * dy
        ly = -sin_h * dx + cos_h * dy  # y چپ

        curvature = self.traj.curvature_at(min(gi, len(self.traj.points)-2))

        # ۲) موانع و پیش‌بینی (همگی در local frame)
        obs_list = [(o.x, o.y, o.speed_x, o.speed_y) for o in obstacles]
        tracks = self.predictor.update(obs_list, now)
        ego = EgoState(x=0, y=0, heading=0.0, speed=speed)
        ego_path = predict_ego_path(ego, steering_rate=0.3*self.lat.last_steer)

        # ۳) TTC
        ttc = min_ttc(ego_path, [(t.obj_id, t.x, t.y) for t in tracks])
        nearest_dist = min((o.dist for o in obstacles), default=None)
        nearest_obs_speed = None
        if nearest_dist is not None:
            nearest = min(obstacles, key=lambda o: o.dist)
            nearest_obs_speed = nearest.speed_y  # سرعت نسبی در جهت جلو

        caution = 0
        force_stop = False
        if ttc is not None and ttc < 1.2:
            caution = 2
            force_stop = True
        elif ttc is not None and ttc < 2.5:
            caution = 1
        elif nearest_dist is not None and nearest_dist < 1.5:
            caution = 2
            force_stop = True
        elif nearest_dist is not None and nearest_dist < 3.0:
            caution = 1

        # ۴) کنترل جانبی
        # Pure pursuit با هدف محلی (lx, ly)
        # نقطه (0,0) در local frame هستیم، هدینگ صفر است.
        # fused کنترلر را با x=0,y=0,heading=0 صدا می‌زنیم و gx=gx_local, gy=gy_local
        steer = self.lat.compute(0.0, 0.0, 0.0, speed, lx, ly,
                                  lat_err, head_err, curvature)
        # اصلاح گریز اضطراری
        evasion_dir, evasion_corr = recommend_evasion(ego, ego_path, obs_list, None)
        if caution >= 1 and evasion_dir != "NONE":
            steer = 0.5 * steer + 0.5 * evasion_corr
            steer = max(-35.0, min(35.0, steer))

        # ۵) کنترل طولی
        target_speed = self.lon.target_speed_for_context(curvature,
                                                         nearest_dist,
                                                         nearest_obs_speed,
                                                         caution)
        lon_out = self.lon.update(speed, target_speed, dt=0.1, force_stop=force_stop)

        # ۶) خروجی صدا / هاپتیک
        voice, haptic_pat = self.lat.steer_to_direction_sentence(steer)
        if caution >= 2:
            voice = "ایست"
            haptic_pat = "CONTINUOUS"
        elif caution == 1:
            voice = "احتیاط، " + voice

        # cooldown صدا
        if now - self.last_voice_time < self.voice_cooldown and voice != "ایست":
            voice = ""
        elif voice:
            self.last_voice_time = now
            self.last_voice_msg = voice

        haptic = steering_to_haptic(steer, caution)
        # برای کیت موتور:
        motor_cmd = None
        if send_motor:
            mc = steer_to_diff_drive(lon_out["target_speed"], steer)
            mc.stop = mc.stop or force_stop
            motor_cmd = format_serial_cmd(mc)

        return ControlCommand(
            steering_deg=steer,
            target_speed_mps=lon_out["target_speed"],
            should_stop=force_stop or lon_out["should_stop"],
            caution_level=caution,
            voice_hint=voice,
            haptic=haptic,
            motor_serial=motor_cmd,
            debug={
                "lateral_error": lat_err,
                "heading_error_deg": math.degrees(head_err),
                "curvature": curvature,
                "ttc": ttc,
                "nearest_obstacle_m": nearest_dist,
                "lookahead_xy": (gx, gy),
            }
        )
