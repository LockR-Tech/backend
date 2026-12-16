#!/usr/bin/env python3
"""Data mẫu cho trang Hộp đen chuyến bay (/admin/flight-logs) — F1-G29.

Tạo 3 chuyến bay mẫu của drone SAMPLE-S550 và gửi qua ĐÚNG API Pi dùng (POST /api/drone-flight-logs, ký HMAC bằng
khoá của drone suy từ DRONE_TELEMETRY_SECRET), nên file .tlog / sự kiện / đường bay nằm trên volume như chuyến thật và
trang chi tiết phát lại được đường bay. File .tlog là byte ngẫu nhiên (không mở được bằng Mission Planner).

Chạy trên VM, trong thư mục backend:

    python3 scripts/sample-data/flight_logs_sample.py                  # khoá lấy từ container order-service
    python3 scripts/sample-data/flight_logs_sample.py --secret '...'   # hoặc đưa khoá trực tiếp

Xoá data mẫu: xem scripts/sample-data/README.md.
"""
import argparse
import gzip
import hashlib
import hmac
import json
import math
import os
import random
import subprocess
import sys
import urllib.error
import urllib.request
import uuid
from datetime import datetime, timedelta, timezone

DRONE = "SAMPLE-S550"
# Trạm mẫu: khu FPT Quận 9 (cùng toạ độ mặc định của hệ thống).
STATION = (10.841100, 106.809700)


def device_key(secret: str, drone: str) -> str:
    return hmac.new(secret.encode(), ("lockr-drone:" + drone).encode(), hashlib.sha256).hexdigest()


def sign(secret: str, drone: str, manifest: str) -> str:
    topic = f"lockr/drones/{drone}/flight-log"
    return hmac.new(device_key(secret, drone).encode(), (topic + "\n" + manifest).encode(),
                    hashlib.sha256).hexdigest()


def offset(origin, north_m, east_m):
    lat = origin[0] + north_m / 111_320.0
    lng = origin[1] + east_m / (111_320.0 * math.cos(math.radians(origin[0])))
    return lat, lng


def iso(dt: datetime) -> str:
    return dt.astimezone(timezone.utc).isoformat().replace("+00:00", "Z")


class Flight:
    """Đường bay 1 điểm/giây + sự kiện, tính tóm tắt như Pi."""

    def __init__(self, armed: datetime, battery: float):
        self.armed = armed
        self.t = 0.0
        self.pos = STATION
        self.alt = 0.0
        self.battery = battery
        self.mode = "GUIDED"
        self.landed = "ON_GROUND"
        self.track = []
        self.events = []
        self.distance = 0.0
        self.max_alt = 0.0
        self.max_speed = 0.0
        self.min_battery = battery
        self.modes = ["GUIDED"]
        self.rng = random.Random(int(armed.timestamp()))

    def at(self, seconds=None):
        return self.armed.timestamp() + (self.t if seconds is None else seconds)

    def event(self, kind, severity, message, data=None):
        item = {"t": round(self.at(), 3), "type": kind, "severity": severity, "message": message}
        if data:
            item["data"] = data
        self.events.append(item)

    def set_mode(self, mode):
        if mode != self.mode:
            self.event("MODE_CHANGED", "INFO", f"Chế độ bay {self.mode} → {mode}", {"from": self.mode, "to": mode})
            self.mode = mode
            if mode not in self.modes:
                self.modes.append(mode)

    def step(self, target=None, climb=0.0, speed=0.0, drain=0.035, jitter=0.0):
        heading = 0.0
        if target is not None and speed > 0:
            dn = (target[0] - self.pos[0]) * 111_320.0
            de = (target[1] - self.pos[1]) * 111_320.0 * math.cos(math.radians(self.pos[0]))
            dist = math.hypot(dn, de)
            move = min(speed, dist)
            if dist > 0:
                heading = (math.degrees(math.atan2(de, dn)) + 360) % 360
                self.pos = offset(self.pos, dn / dist * move, de / dist * move)
                self.distance += move
        if jitter:
            self.pos = offset(self.pos, self.rng.uniform(-jitter, jitter), self.rng.uniform(-jitter, jitter))
        self.alt = max(0.0, self.alt + climb)
        self.battery = max(0.0, self.battery - drain)
        self.min_battery = min(self.min_battery, self.battery)
        self.max_alt = max(self.max_alt, self.alt)
        self.max_speed = max(self.max_speed, speed)
        self.track.append({
            "t": round(self.at(), 3), "lat": round(self.pos[0], 7), "lng": round(self.pos[1], 7),
            "altM": round(self.alt, 1), "headingDeg": round(heading, 1), "speedMs": round(speed, 1),
            "battery": int(self.battery), "mode": self.mode, "landed": self.landed, "armed": True,
        })
        self.t += 1

    def hold(self, seconds, **kwargs):
        for _ in range(int(seconds)):
            self.step(**kwargs)

    def fly_to(self, target, speed=8.0, **kwargs):
        while True:
            dn = (target[0] - self.pos[0]) * 111_320.0
            de = (target[1] - self.pos[1]) * 111_320.0 * math.cos(math.radians(self.pos[0]))
            if math.hypot(dn, de) < 1.0:
                return
            self.step(target=target, speed=speed, **kwargs)

    def takeoff(self, altitude=30.0):
        self.event("ARMED", "INFO", f"Drone arm (chế độ {self.mode})")
        self.landed = "TAKEOFF"
        self.event("LANDED_STATE", "INFO", "Đang cất cánh", {"state": "TAKEOFF"})
        while self.alt < altitude:
            self.step(climb=2.5, drain=0.02)
        self.landed = "IN_AIR"
        self.event("LANDED_STATE", "INFO", "Đang bay", {"state": "IN_AIR"})

    def land(self):
        self.set_mode("LAND")
        self.landed = "LANDING"
        self.event("LANDED_STATE", "INFO", "Đang hạ cánh", {"state": "LANDING"})
        while self.alt > 0:
            self.step(climb=-1.5, drain=0.015)
        self.landed = "ON_GROUND"
        self.event("LANDED_STATE", "INFO", "Đã chạm đất", {"state": "ON_GROUND"})
        self.event("DISARMED", "INFO", "Drone disarm")


def normal_delivery(armed):
    f = Flight(armed, 96)
    f.takeoff()
    f.set_mode("AUTO")
    dest = offset(STATION, 1150, 820)
    f.fly_to(dest, speed=9.0)
    f.hold(25, climb=-0.8)
    f.event("AUTOPILOT_MESSAGE", "INFO", "Thả kiện tại tủ nhận", {"text": "PARCEL_RELEASE"})
    f.hold(15, climb=0.8)
    f.set_mode("RTL")
    f.fly_to(STATION, speed=9.5)
    f.land()
    return f, "DISARMED", "Giao hàng bình thường"


def stall_then_lost(armed):
    """Bay ra rồi đứng yên một chỗ ~12 phút (đúng tình huống F1-G30), pin tụt, cuối cùng mất tín hiệu autopilot."""
    f = Flight(armed, 74)
    f.takeoff()
    f.set_mode("AUTO")
    f.fly_to(offset(STATION, 700, -420), speed=8.5)
    f.event("AUTOPILOT_MESSAGE", "WARNING", "EKF variance — giữ vị trí", {"text": "EKF variance"})
    f.set_mode("LOITER")
    for second in range(12 * 60):
        f.step(jitter=0.6, drain=0.065)
        if int(f.battery) == 30 and not any(e["type"] == "BATTERY_LOW" for e in f.events):
            f.event("BATTERY_LOW", "WARNING", f"Pin còn {int(f.battery)}%", {"percent": int(f.battery), "threshold": 30})
        if second == 300:
            f.event("GPS_LOST", "WARNING", "GPS mất fix 3D (4 vệ tinh)", {"satellites": 4})
        if second == 340:
            f.event("GPS_RESTORED", "INFO", "GPS có lại fix 3D (11 vệ tinh)", {"satellites": 11})
    f.event("AUTOPILOT_LOST", "CRITICAL", "Không nhận được heartbeat từ autopilot hơn 120 giây")
    return f, "AUTOPILOT_LOST", "Đứng yên giữa chuyến rồi mất tín hiệu"


def bench_test(armed):
    f = Flight(armed, 100)
    f.takeoff(altitude=6.0)
    f.set_mode("LOITER")
    f.hold(70, jitter=0.4, drain=0.03)
    f.event("ATTITUDE_EXTREME", "WARNING", "Drone nghiêng 38° khi gió giật", {"tiltDeg": 38})
    f.hold(30, jitter=0.5, drain=0.03)
    f.land()
    return f, "DISARMED", "Bay thử tại trạm"


def build(flight: Flight, end_reason: str, session: str):
    raw = os.urandom(48_000 + len(flight.track) * 40)
    tlog = gzip.compress(raw)
    events = gzip.compress(("\n".join(json.dumps(e, ensure_ascii=False) for e in flight.events) + "\n").encode())
    track = gzip.compress(("\n".join(json.dumps(p, ensure_ascii=False) for p in flight.track) + "\n").encode())
    ended = flight.armed + timedelta(seconds=flight.t + 5)
    disarmed = flight.armed + timedelta(seconds=flight.t) if end_reason == "DISARMED" else None
    airborne = sum(1 for p in flight.track if p["altM"] > 0.5)
    summary = {
        "durationS": round(flight.t + 35, 1),
        "airborneS": float(airborne),
        "distanceM": round(flight.distance, 1),
        "maxRelativeAltM": round(flight.max_alt, 1),
        "maxGroundSpeedMs": round(flight.max_speed, 1),
        "maxClimbMs": 2.5,
        "maxTiltDeg": 38.0 if any(e["type"] == "ATTITUDE_EXTREME" for e in flight.events) else 14.0,
        "batteryStartPercent": int(flight.track[0]["battery"]),
        "batteryEndPercent": int(flight.track[-1]["battery"]),
        "batteryMinPercent": int(flight.min_battery),
        "voltageMinV": round(14.0 + flight.min_battery / 100 * 2.6, 2),
        "currentMaxA": 28.4,
        "minSatellites": 4 if any(e["type"] == "GPS_LOST" for e in flight.events) else 10,
        "startLatitude": flight.track[0]["lat"], "startLongitude": flight.track[0]["lng"],
        "endLatitude": flight.track[-1]["lat"], "endLongitude": flight.track[-1]["lng"],
        "modes": flight.modes,
        "messageCount": len(flight.track) * 37,
        "trackPoints": len(flight.track),
        "eventCount": len(flight.events),
    }
    files = {
        "tlog": {"name": "flight.tlog.gz", "sha256": hashlib.sha256(tlog).hexdigest(), "bytes": len(tlog),
                 "rawBytes": len(raw)},
        "events": {"name": "events.jsonl.gz", "sha256": hashlib.sha256(events).hexdigest(), "bytes": len(events)},
        "track": {"name": "track.jsonl.gz", "sha256": hashlib.sha256(track).hexdigest(), "bytes": len(track)},
    }
    manifest = {
        "schemaVersion": 1, "recorderVersion": 1, "droneId": DRONE, "sessionId": session,
        "startedAt": iso(flight.armed - timedelta(seconds=30)), "armedAt": iso(flight.armed),
        "disarmedAt": iso(disarmed) if disarmed else None, "endedAt": iso(ended), "endReason": end_reason,
        "missionId": None, "summary": summary, "files": files, "signedAt": iso(datetime.now(timezone.utc)),
    }
    return json.dumps(manifest, ensure_ascii=False, separators=(",", ":")), tlog, events, track


def multipart(manifest: str, tlog: bytes, events: bytes, track: bytes):
    boundary = "lockr-sample-" + uuid.uuid4().hex
    parts = []

    def add(name, filename, content_type, body):
        head = f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"'
        if filename:
            head += f'; filename="{filename}"'
        head += f"\r\nContent-Type: {content_type}\r\n\r\n"
        parts.append(head.encode() + body + b"\r\n")

    add("manifest", "manifest.json", "application/json; charset=utf-8", manifest.encode("utf-8"))
    add("tlog", "flight.tlog.gz", "application/gzip", tlog)
    add("events", "events.jsonl.gz", "application/gzip", events)
    add("track", "track.jsonl.gz", "application/gzip", track)
    return b"".join(parts) + f"--{boundary}--\r\n".encode(), boundary


def secret_from_container(name: str) -> str:
    container = subprocess.run(["docker", "ps", "--filter", f"name={name}", "--format", "{{.Names}}"],
                               capture_output=True, text=True, check=True).stdout.split()
    if not container:
        sys.exit(f"Không thấy container nào tên chứa '{name}' — dùng --secret.")
    value = subprocess.run(["docker", "exec", container[0], "printenv", "DRONE_TELEMETRY_SECRET"],
                           capture_output=True, text=True).stdout.strip()
    if not value:
        sys.exit(f"Container {container[0]} chưa đặt DRONE_TELEMETRY_SECRET — hộp đen không nhận chuyến nào.")
    return value


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--url", default="http://localhost:8080/api/drone-flight-logs",
                        help="API gateway — VM chạy cổng 8080 (deploy-from-artifact.sh); máy dev chạy "
                             "docker compose thì dùng http://localhost:18080/api/drone-flight-logs")
    parser.add_argument("--secret", default=os.environ.get("DRONE_TELEMETRY_SECRET"),
                        help="DRONE_TELEMETRY_SECRET; bỏ trống thì đọc từ container order-service")
    parser.add_argument("--container", default="order-service")
    parser.add_argument("--dump", metavar="DIR",
                        help="chỉ ghi manifest/chữ ký/file ra DIR để kiểm tra, không gửi (cần --secret)")
    args = parser.parse_args()
    secret = args.secret or secret_from_container(args.container)

    now = datetime.now(timezone.utc).replace(microsecond=0)
    flights = [
        (normal_delivery, now - timedelta(days=2, hours=3)),
        (stall_then_lost, now - timedelta(days=1, hours=1)),
        (bench_test, now - timedelta(hours=4)),
    ]
    for index, (scenario, armed) in enumerate(flights, start=1):
        flight, end_reason, label = scenario(armed)
        session = f"sample-{armed.strftime('%Y%m%dT%H%M%SZ')}-{index}"
        manifest, tlog, events, track = build(flight, end_reason, session)
        if args.dump:
            folder = os.path.join(args.dump, session)
            os.makedirs(folder, exist_ok=True)
            for name, data in (("manifest.json", manifest.encode("utf-8")), ("tlog.gz", tlog),
                               ("events.jsonl.gz", events), ("track.jsonl.gz", track),
                               ("signature.txt", sign(secret, DRONE, manifest).encode())):
                with open(os.path.join(folder, name), "wb") as out:
                    out.write(data)
            print(f"Đã ghi {label} vào {folder}")
            continue
        body, boundary = multipart(manifest, tlog, events, track)
        request = urllib.request.Request(args.url, data=body, method="POST", headers={
            "Content-Type": f"multipart/form-data; boundary={boundary}",
            "X-Drone-Id": DRONE,
            "X-Drone-Signature": sign(secret, DRONE, manifest),
        })
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                result = json.loads(response.read().decode())
                print(f"[{response.status}] {label}: id={result['data']['id']} "
                      f"({len(flight.track)} điểm, {len(flight.events)} sự kiện)")
        except urllib.error.HTTPError as error:
            sys.exit(f"[{error.code}] {label}: {error.read().decode(errors='replace')}")
    print(f"Xong. Mở /admin/flight-logs và lọc drone {DRONE}.")


if __name__ == "__main__":
    main()
