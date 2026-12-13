"""Sinh tài liệu kho tri thức từ nguồn có thật, để không phải chép tay rồi lệch:

- `screens`: hướng dẫn từng màn hình, từ bộ hướng dẫn F3-G13 (frontend/fe/public/onboarding).
- `prices`:  bảng giá & thời hạn cho khách, từ quy tắc công khai đang chạy (/api/settings/{scope}/public).
- `rules`:   danh mục quy tắc nghiệp vụ cho admin, từ /api/admin/settings/{scope} (cần đăng nhập admin).
"""
from __future__ import annotations

import json
import re
from datetime import date

ONBOARDING = "fe/public/onboarding"

# Thứ tự thẻ/khối thật trên web admin: mỗi nhóm hướng dẫn admin thuộc đúng một tài liệu dưới đây (khớp tiền tố
# đầu tiên). Nhóm mới không khớp ⇒ `check` báo lỗi để người thêm chọn tài liệu cho nó.
ADMIN_MODULES: dict[str, list[str]] = {
    "admin-chung": ["admin-login", "admin-basics", "admin-dashboard", "admin-layout", "admin-preferences",
                    "admin-notifications", "admin-scheduler", "admin-audit-logs", "admin-guide-manual",
                    "admin-processes", "admin-mobile-notice"],
    "admin-don-khach": ["admin-orders", "admin-order-", "admin-storage", "admin-users", "admin-user-",
                        "admin-feedback"],
    "admin-tien": ["admin-payment", "admin-refund", "admin-revenue", "admin-loyalty", "admin-promotions",
                   "admin-services"],
    "admin-tu": ["admin-locker", "admin-cabinet", "admin-stores"],
    "admin-bao-tri": ["admin-technicians", "admin-maintenance"],
    "admin-drone": ["admin-drone", "admin-flight"],
    "admin-cau-hinh": ["admin-settings", "admin-knowledge"],
}


class SourceError(RuntimeError):
    """Thiếu nguồn hoặc nguồn không đúng như mong đợi."""


def admin_module(group_id: str) -> str | None:
    for module, prefixes in ADMIN_MODULES.items():
        if any(group_id.startswith(prefix) for prefix in prefixes):
            return module
    return None


def screen_set(group: dict) -> str | None:
    """Bộ tài liệu của một nhóm hướng dẫn; None = chưa xếp vào đâu."""
    group_id = group["id"]
    # Chỉ dành cho tài khoản admin cho phép thử tủ — không đưa vào tài liệu của mọi khách.
    if group_id == "customer-ble-test":
        return "admin-cau-hinh"
    if group_id.startswith("admin-"):
        return admin_module(group_id)
    if group_id == "kiosk-tech-setup":
        return "ktv-tu"
    if group_id.startswith("kiosk-"):
        return "kiosk"
    if group_id.startswith("customer-"):
        return "khach"
    if group_id.startswith("locker-tech-"):
        return "ktv-tu"
    if group_id.startswith("drone-tech-"):
        return "ktv-drone"
    return None


def load_onboarding(read) -> tuple[list[dict], dict]:
    tours = json.loads(read("frontend", f"{ONBOARDING}/tours.json"))
    texts = json.loads(read("frontend", f"{ONBOARDING}/locales/vi.json"))
    return sorted(tours["groups"], key=lambda group: group["order"]), texts


def unassigned_groups(read) -> list[str]:
    groups, _ = load_onboarding(read)
    return [group["id"] for group in groups if screen_set(group) is None]


def screens(read, title: str, name: str, intro: str) -> str:
    groups, texts = load_onboarding(read)
    lines = [f"# {title}", "", intro, ""]
    seen: set[str] = set()
    count = 0
    for group in groups:
        if screen_set(group) != name:
            continue
        info = texts["groups"][group["id"]]
        heading = clean(info["title"])
        if heading in seen:  # hai mục trùng tên thì trích dẫn không phân biệt được
            heading = f"{heading} ({group['id']})"
        seen.add(heading)
        count += 1
        lines += [f"## {heading}", ""]
        if info.get("summary"):
            lines += [clean(info["summary"]), ""]
        routes = list(dict.fromkeys(step.get("webRoute") for step in group["steps"] if step.get("webRoute")))
        if group["roles"] == ["ADMIN"] and routes:
            lines += ["Trang trên web quản trị: " + ", ".join(routes) + ".", ""]
        for step in group["steps"]:
            text = texts["steps"][step["id"]]
            lines.append(f"- **{clean(text['title'])}**: {clean(text['body'])}")
        lines.append("")
    if not count:
        raise SourceError(f"Không có nhóm hướng dẫn nào thuộc bộ '{name}'")
    return "\n".join(lines).rstrip() + "\n"


def clean(text: str) -> str:
    return re.sub(r"\s+", " ", text).strip()


# ---------------------------------------------------------------- bảng giá

def number(value) -> str:
    return f"{int(value):,}".replace(",", ".")


def money(value) -> str:
    return number(value) + " đ"


def kilograms(grams) -> str:
    grams = int(grams)
    if grams < 1000:
        return f"{grams} g"
    return f"{grams / 1000:g}".replace(".", ",") + " kg"


def duration(minutes) -> str:
    minutes = int(minutes)
    if minutes % 60 == 0 and minutes >= 60:
        return f"{minutes // 60} giờ"
    return f"{minutes} phút"


def hours(value) -> str:
    value = int(value)
    if value >= 48 and value % 24 == 0:
        return f"{value} giờ ({value // 24} ngày)"
    return f"{value} giờ"


def meters(value) -> str:
    value = int(value)
    return f"{value / 1000:g}".replace(".", ",") + " km" if value >= 1000 else f"{value} m"


def rental_price(rate: int, daily: int, total_hours: int) -> int:
    """Chép đúng OrderRules.rentalPrice để ví dụ trong tài liệu khớp số tiền hệ thống thu."""
    daily = min(daily, rate * 24)
    if daily <= 0:
        return rate * total_hours
    return daily * (total_hours // 24) + min(rate * (total_hours % 24), daily)


def drone_price(order: dict, grams: int) -> int:
    """Chép đúng OrderRules.droneDeliveryFee(weight)."""
    step = max(1, int(order["app.order.drone-weight-step-grams"]))
    over = max(0, grams - int(order["app.order.drone-base-weight-grams"]))
    return int(order["app.order.drone-delivery-fee"]) + -(-over // step) * int(order["app.order.drone-weight-step-fee"])


def prices(public, title: str, today: date | None = None) -> str:
    order, locker, payment = public("order"), public("locker"), public("payment")
    loyalty, store = public("loyalty"), public("store")

    def o(key):
        return order[f"app.order.{key}"]

    std, std_day = int(o("rental-rate-standard")), int(o("rental-daily-rate-standard"))
    xl, xl_day = int(o("rental-rate-xl")), int(o("rental-daily-rate-xl"))
    included, longest = int(o("send-pickup-hours-limit")), int(o("send-storage-max-hours"))
    longest = max(longest, included)
    base, base_xl = int(o("send-base-fee")), int(o("send-base-fee-xl"))
    extra = included + 24
    release = int(o("overdue-release-hours"))
    rental_release = bool(o("rental-auto-release-enabled"))
    weights = [int(w) for w in o("drone-weight-options-grams") if int(w) <= int(o("drone-max-payload-weight-grams"))]
    stamp = (today or date.today()).strftime("%d/%m/%Y")
    out: list[str] = [f"# {title}", "",
                      f"Cập nhật ngày {stamp} từ quy tắc đang chạy của hệ thống Lock.R. Quản trị viên có thể đổi bất cứ "
                      "lúc nào; giá trên màn hình xác nhận trước khi thanh toán là giá cuối cùng, và đơn đã tạo giữ "
                      "nguyên giá lúc tạo.", ""]

    def section(heading: str, *rows: str) -> None:
        out.extend([f"## {heading}", ""])
        out.extend(f"- {row}" for row in rows if row)
        out.append("")

    section(
        "Giá gửi hàng qua tủ bao nhiêu",
        f"Phí gửi hàng qua tủ: ô Tiêu chuẩn **{money(base)} mỗi đơn**, ô vali (XL) **{money(base_xl)} mỗi đơn**; "
        f"đã gồm {hours(included)} giữ hàng tính từ lúc bỏ hàng vào ô. Ô drone không nhận đơn gửi.",
        f"Muốn giữ lâu hơn thì trả thêm phần giờ vượt theo giá thuê của loại ô: ô Tiêu chuẩn theo giá ô Tiêu chuẩn, "
        f"ô vali (XL) theo giá ô XL. Ví dụ giữ {hours(extra)}: ô Tiêu chuẩn "
        f"{money(base + rental_price(std, std_day, extra - included))}, ô vali "
        f"{money(base_xl + rental_price(xl, xl_day, extra - included))}." if longest > included else "",
        f"Tổng thời gian giữ hàng tối đa (kể cả gia hạn): {hours(longest)}.",
        "Mức chọn nhanh khi đặt: " + ", ".join(hours(h) for h in o("send-storage-quick-hours")) + ".")
    section(
        "Giá thuê ô tủ theo giờ và theo ngày bao nhiêu",
        f"Ô **Tiêu chuẩn**: {money(std)} mỗi giờ" + (f", {money(std_day)} mỗi ngày (24 giờ)." if std_day else "."),
        f"Ô **XL**: {money(xl)} mỗi giờ" + (f", {money(xl_day)} mỗi ngày (24 giờ)." if xl_day else "."),
        "Giá ngày cũng là mức trần của phần giờ lẻ trong ngày, nên thuê nhiều giờ không đắt hơn thuê trọn ngày."
        if std_day or xl_day else "",
        "Ví dụ ô Tiêu chuẩn: " + "; ".join(
            f"{h} giờ = {money(rental_price(std, std_day, h))}" for h in (2, 8, 24, 30)) + ".",
        "Ví dụ ô XL: " + "; ".join(f"{h} giờ = {money(rental_price(xl, xl_day, h))}" for h in (2, 8, 24, 30)) + ".",
        f"Thuê ít nhất {hours(o('rental-min-hours'))}, nhiều nhất {hours(o('rental-max-hours'))}. "
        f"Mỗi lần gia hạn tối đa {hours(o('extend-max-hours'))}.",
        f"Kích thước ô (tham khảo): Tiêu chuẩn {locker['app.locker.cell-dimensions-standard']}; "
        f"XL {locker['app.locker.cell-dimensions-xl']}.")
    section(
        "Phí quá hạn tính thế nào",
        f"Đơn **gửi hàng** quá hạn lấy: {money(o('pickup-overtime-fee-per-hour'))} cho mỗi giờ trọn vẹn sau hạn, tối đa "
        f"{money(o('pickup-max-overtime-fee'))} và không quá {o('pickup-max-overtime-percent')}% giá đơn.",
        f"Đơn **thuê ô** quá giờ: mỗi giờ đã bắt đầu tính trọn giờ, bằng {o('rental-overtime-rate-percent')}% giá thuê "
        "mỗi giờ của loại ô; không áp mức trần của đơn gửi hàng.",
        f"Trả xong phí quá hạn, bạn có {duration(o('overtime-grace-period-minutes'))} để mở ô lấy đồ mà không bị tính thêm."
        if int(o("overtime-grace-period-minutes")) else "",
        f"Đơn gửi hàng quá hạn lấy {hours(release)} thì đồ có thể được dời về kho lưu giữ, ô được giải phóng."
        if release else "Đồ quá hạn vẫn được giữ trong ô và tiếp tục tính phí quá hạn.",
        "" if not release else
        ("Đơn thuê ô quá hạn cũng được dời về kho theo mốc này." if rental_release
         else "Đơn thuê ô quá hạn không tự dời về kho: đồ vẫn ở trong ô và tiếp tục tính phí tới khi bạn tới lấy."),
        f"Ô đang có sự cố được báo: phí quá giờ dừng trong lúc chờ xử lý; xử lý xong hạn lấy được cộng bù thời gian bị "
        f"kẹt và thêm {hours(o('box-incident-pickup-grace-hours'))}.")
    section(
        "Phí giao hàng bằng drone bao nhiêu",
        f"Phí cơ bản: **{money(o('drone-delivery-fee'))}** cho kiện tới {kilograms(o('drone-base-weight-grams'))}.",
        f"Nặng hơn: thêm {money(o('drone-weight-step-fee'))} cho mỗi nấc {kilograms(o('drone-weight-step-grams'))} "
        "(nấc chưa trọn cũng tính một nấc).",
        "Phí theo mức cân khi đặt: " + "; ".join(f"{kilograms(w)} = {money(drone_price(order, w))}" for w in weights) + ".",
        f"Cân thực tế lệch không quá {kilograms(o('drone-weight-tolerance-grams'))} so với khai báo thì không thu thêm.")
    start, end = int(o("drone-flight-start-hour")), int(o("drone-flight-end-hour"))
    section(
        "Giới hạn kiện và khoảng cách giao bằng drone",
        f"Cân nặng tối đa {kilograms(o('drone-max-payload-weight-grams'))}; kích thước tối đa "
        f"{o('drone-max-parcel-length-cm')} × {o('drone-max-parcel-width-cm')} × {o('drone-max-parcel-height-cm')} cm; "
        f"giá trị khai báo tối đa {money(o('drone-max-declared-value'))}.",
        f"Quãng bay từ {meters(o('drone-min-route-meters'))} đến {meters(o('drone-max-route-meters'))}; điểm lấy hàng "
        f"cách tủ gửi tối đa {meters(o('drone-max-pickup-meters'))}.",
        f"Mỗi người có tối đa {o('drone-max-open-orders-per-user')} đơn drone chưa hoàn tất cùng lúc.",
        "Giờ nhận bay: cả ngày, trừ khi tạm dừng vì thời tiết." if start == 0 and end == 24
        else f"Giờ nhận bay: {start}:00 đến {end}:00, trừ khi tạm dừng vì thời tiết.",
        "Dịch vụ drone đang tạm dừng bay." if o("drone-flights-suspended") else "",
        f"Hạn tới tủ lấy hàng drone: {hours(o('drone-pickup-hours-limit'))} từ lúc drone thả hàng vào ô.")

    def auto(key: str, text: str) -> str:
        value = int(o(key))
        return text.format(duration(value)) if value else ""

    section(
        "Sau bao lâu đơn tự huỷ",
        auto("auto-cancel-unpaid-minutes", "Đơn gửi hàng, thuê ô chưa thanh toán: tự huỷ và nhả ô sau **{}**."),
        auto("drone-unpaid-cancel-minutes", "Đơn drone chưa thanh toán: tự huỷ sau {}."),
        auto("drone-dispatch-timeout-minutes",
             "Đơn drone đã trả tiền mà không có kỹ thuật viên nhận lấy hàng sau {}: kết thúc \"giao không hoàn tất\" và "
             "được hoàn tiền."),
        auto("drone-blocked-timeout-minutes",
             "Đơn drone bị chặn vì sự cố hoặc tạm dừng bay quá {} mà chưa xử lý được: kết thúc và được hoàn tiền."),
        auto("drone-surcharge-timeout-minutes",
             "Phụ thu cân lệch chưa trả sau {}: huỷ đơn, hoàn phần đã trả và trả kiện cho người gửi."))
    reasons = [part.strip() for part in str(payment["app.payment.refund-allowed-reasons"]).split(",") if part.strip()]
    section(
        "Hạn và mức hoàn tiền",
        f"Gửi yêu cầu hoàn tiền trong **{payment['app.payment.refund-max-days']} ngày**; số tiền hoàn tối thiểu "
        f"{money(payment['app.payment.refund-min-amount'])}."
        if payment["app.payment.refund-enabled"] else "Tính năng tự gửi yêu cầu hoàn tiền đang tạm khoá.",
        "Lý do chọn được: " + "; ".join(reasons) + "." if reasons else "")
    per_point = int(loyalty["app.loyalty.vnd-per-point"])
    section(
        "Mức tích điểm, dùng điểm và mốc hạng thành viên",
        f"Tích 1 điểm cho mỗi {money(per_point)} đã trả khi đơn hoàn tất (khoảng {100 / per_point:g}% số tiền).",
        f"Dùng điểm: 1 điểm = {money(loyalty['app.loyalty.redeem-vnd-per-point'])}, tối đa "
        f"{loyalty['app.loyalty.redeem-max-percent']}% số tiền đơn sau mã giảm giá, mỗi lần ít nhất "
        f"{number(loyalty['app.loyalty.redeem-min-points'])} điểm."
        if loyalty["app.loyalty.redeem-enabled"] else "Dùng điểm trả tiền đơn đang tạm tắt.",
        "Mốc hạng theo tổng điểm đã tích: " + ", ".join(
            f"{name} {number(loyalty[f'app.loyalty.tier-{key}-points'])}"
            for key, name in (("silver", "Bạc"), ("gold", "Vàng"), ("platinum", "Bạch kim"))) + " điểm.",
        f"Mỗi đơn dùng tối đa {o('max-vouchers-per-order')} mã giảm giá." if int(o("max-vouchers-per-order"))
        else "Mã giảm giá đang tạm ngưng.")
    section(
        "Giới hạn khác: ảnh báo sự cố, bán kính tìm điểm gửi",
        f"Báo sự cố: mỗi lần gửi tối đa {locker['app.maintenance.report-photos-per-request-reporter']} ảnh.",
        f"Tìm điểm gửi gần bạn: bán kính mặc định {store['app.store.nearby-default-radius-km']} km.")
    return "\n".join(out).rstrip() + "\n"


# ---------------------------------------------------------------- danh mục quy tắc (admin)

SCOPES = [("order", "Đơn hàng & giá"), ("locker", "Tủ & bảo trì"), ("payment", "Thanh toán"), ("iot", "Mở tủ"),
          ("auth", "Xác thực"), ("loyalty", "Điểm thưởng"), ("store", "Địa điểm"), ("assistant", "Trợ lý hỏi đáp")]


def rules(admin, title: str) -> str:
    out = [f"# {title}", "",
           "Mọi quy tắc chỉnh được ở trang Cấu hình nghiệp vụ (/admin/settings) tại thời điểm nạp tài liệu. Giá trị hiện "
           "tại luôn xem trên trang đó.", ""]
    for scope, name in SCOPES:
        by_group: dict[str, list[dict]] = {}
        for setting in admin(f"/api/admin/settings/{scope}"):
            by_group.setdefault(setting["group"], []).append(setting)
        for group, items in by_group.items():
            out += [f"## {name} › {group}", ""]
            out += [rule_line(item) for item in items]
            out.append("")
    return "\n".join(out).rstrip() + "\n"


def rule_line(item: dict) -> str:
    unit = f" {item['unit']}" if item.get("unit") else ""

    def show(value):
        if item["type"] == "BOOLEAN":
            return "bật" if str(value).lower() == "true" else "tắt"
        return (f"{value}{unit}" if str(value) != "" else "để trống").strip()

    # Danh sách id tài khoản/tủ không có ích khi hỏi đáp.
    hidden = re.search(r"(user|locker|store)-ids?$", item["key"]) is not None
    parts = [] if hidden else [f"đang đặt {show(item['value'])}"]
    if not hidden and str(item["value"]) != str(item["defaultValue"]):
        parts.append(f"mặc định {show(item['defaultValue'])}")
    if item.get("min") is not None and item.get("max") is not None:
        parts.append(f"từ {item['min']} đến {item['max']}{unit}")
    if item.get("publicValue"):
        parts.append("app đọc được")
    description = clean(item.get("description") or "")
    return (f"- **{clean(item['label'])}** (`{item['key']}`)" + (f": {description}" if description else "")
            + (f" ({'; '.join(parts)})" if parts else ""))
