#!/usr/bin/env python3
"""Nạp / cập nhật kho tri thức của trợ lý hỏi đáp theo scripts/knowledge/manifest.json.

    python scripts/sync_knowledge.py check                 # kiểm bộ tài liệu, không cần mạng
    python scripts/sync_knowledge.py build --out <thư mục>  # xuất mọi tài liệu ra file để đọc lại
    python scripts/sync_knowledge.py sync                  # so với máy chủ, CHỈ liệt kê việc sẽ làm
    python scripts/sync_knowledge.py sync --apply          # nạp thật: thêm / thay bản mới / sửa vai trò đọc
    python scripts/sync_knowledge.py sync --apply --eval   # nạp xong chấm luôn bằng eval-cases.json
    python scripts/sync_knowledge.py eval [--replace]      # chạy bộ câu đánh giá (--replace: thay bằng eval-cases.json)

Đăng nhập: hỏi email + mật khẩu admin và mã 2FA ngay trên màn hình (không lưu ở đâu), hoặc đặt ADMIN_TOKEN.
API_BASE_URL đổi máy chủ (mặc định https://api.locker-drone.tech). KNOWLEDGE_ROOT đổi thư mục chứa các repo
anh em (docs, frontend, mobile, legal); nội dung các repo đó đọc từ nhánh origin/main để không nạp bản đang sửa dở.

Chỉ dùng thư viện chuẩn của Python 3.10+.
"""
from __future__ import annotations

import argparse
import getpass
import json
import os
import re
import subprocess
import sys
import time
import unicodedata
import urllib.error
import urllib.parse
import urllib.request
import uuid
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent / "knowledge"))
import generators  # noqa: E402

KNOWLEDGE_DIR = Path(__file__).resolve().parent / "knowledge"
ROOT = Path(os.environ.get("KNOWLEDGE_ROOT") or Path(__file__).resolve().parents[2])
API = os.environ.get("API_BASE_URL", "https://api.locker-drone.tech").rstrip("/")
ROLES = {"ALL", "CUSTOMER", "LOCKER_TECHNICIAN", "DRONE_TECHNICIAN", "ADMIN"}
DELETE_REASON = "Thay bằng bản mới (sync_knowledge.py)"
# Khớp TextChunker.MAX_CHARS: mục dài hơn bị cắt giữa chừng, trích dẫn mất ý.
MAX_SECTION = 2000
INDEX_TIMEOUT = 30 * 60


class ApiError(RuntimeError):
    def __init__(self, status: int, body: str):
        super().__init__(f"HTTP {status}: {body[:300]}")
        self.status = status


# ---------------------------------------------------------------- nguồn

FETCHED: set[str] = set()


def read_repo(repo: str, path: str) -> str:
    """Nội dung file ở nhánh origin/main của repo anh em; không có git thì đọc thẳng file."""
    folder = ROOT / repo
    if repo not in FETCHED:
        FETCHED.add(repo)
        # Mất mạng thì dùng origin/main đã tải lần trước.
        subprocess.run(["git", "-C", str(folder), "fetch", "-q", "origin", "main"], capture_output=True, timeout=120)
    shown = subprocess.run(["git", "-C", str(folder), "show", f"origin/main:{path}"], capture_output=True)
    if shown.returncode == 0:
        return shown.stdout.decode("utf-8")
    if (folder / path).is_file():
        return (folder / path).read_text(encoding="utf-8")
    raise generators.SourceError(f"Không thấy {repo}/{path} (KNOWLEDGE_ROOT={ROOT})")


def manifest() -> list[dict]:
    return json.loads((KNOWLEDGE_DIR / "manifest.json").read_text(encoding="utf-8"))["documents"]


def render(doc: dict, admin_get=None) -> bytes | None:
    """Nội dung tài liệu; None khi cần đăng nhập admin mà chưa có."""
    kind = doc.get("generator")
    if kind == "screens":
        text = generators.screens(read_repo, doc["title"], doc["screens"], doc["intro"])
    elif kind == "prices":
        text = generators.prices(public_settings, doc["title"])
    elif kind == "rules":
        if admin_get is None:
            return None
        text = generators.rules(admin_get, doc["title"])
    elif doc.get("repo"):
        text = read_repo(doc["repo"], doc["file"])
    else:
        text = (KNOWLEDGE_DIR / doc["file"]).read_text(encoding="utf-8")
    return text.replace("\r\n", "\n").encode("utf-8")


def file_name(doc: dict) -> str:
    if doc.get("file"):
        return Path(doc["file"]).name
    plain = unicodedata.normalize("NFD", doc["title"].replace("đ", "d").replace("Đ", "D"))
    plain = "".join(ch for ch in plain if not unicodedata.combining(ch)).lower()
    return re.sub(r"[^a-z0-9]+", "-", plain).strip("-") + ".md"


def fingerprint(content: bytes) -> str:
    """Nội dung để so sánh: bỏ ngày cập nhật (đổi mỗi lần sinh) và khác biệt xuống dòng."""
    text = content.decode("utf-8", errors="replace").replace("\r\n", "\n").strip()
    return re.sub(r"Cập nhật ngày \d{2}/\d{2}/\d{4}", "Cập nhật ngày", text)


# ---------------------------------------------------------------- API

def request(method: str, path: str, token: str | None = None, body=None, headers=None, raw=False, timeout=120):
    data = body
    sent = dict(headers or {})
    if token:
        sent["Authorization"] = f"Bearer {token}"
    if body is not None and not isinstance(body, bytes):
        data = json.dumps(body, ensure_ascii=False).encode("utf-8")
        sent["Content-Type"] = "application/json"
    call = urllib.request.Request(API + path, data=data, method=method, headers=sent)
    try:
        with urllib.request.urlopen(call, timeout=timeout) as response:
            payload = response.read()
    except urllib.error.HTTPError as error:
        raise ApiError(error.code, error.read().decode("utf-8", errors="replace")) from None
    if raw:
        return payload
    return json.loads(payload).get("data")


def retrying(action, attempts=5):
    """Mạng chập chờn / máy chủ đang khởi động lại: thử lại vài lần; lỗi 4xx thì báo ngay."""
    for attempt in range(1, attempts + 1):
        try:
            return action()
        except (ApiError, urllib.error.URLError, TimeoutError, ConnectionError) as error:
            if isinstance(error, ApiError) and error.status < 500 and error.status != 429:
                raise
            if attempt == attempts:
                raise
            time.sleep(5 * attempt)


def public_settings(scope: str) -> dict:
    return retrying(lambda: request("GET", f"/api/settings/{scope}/public"))


def login() -> str:
    token = os.environ.get("ADMIN_TOKEN")
    if token:
        return token
    print(f"Đăng nhập quản trị ở {API} (không lưu mật khẩu).")
    email = input("Email admin: ").strip()
    password = getpass.getpass("Mật khẩu: ")
    first = request("POST", "/api/admin/auth/login", body={"email": email, "password": password})
    code = input("Mã 2FA 6 số trong email: ").strip()
    second = request("POST", "/api/admin/auth/verify-2fa", body={"tempToken": first["tempToken"], "otpCode": code})
    return second["accessToken"]


def multipart(fields: list[tuple[str, str]], name: str, filename: str, content: bytes, mime: str) -> tuple[bytes, str]:
    boundary = uuid.uuid4().hex
    parts = []
    for key, value in fields:
        parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="{key}"\r\n'
                     f"Content-Type: text/plain; charset=UTF-8\r\n\r\n{value}\r\n".encode("utf-8"))
    parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"; filename="{filename}"\r\n'
                 f"Content-Type: {mime}\r\n\r\n".encode("utf-8") + content + b"\r\n")
    parts.append(f"--{boundary}--\r\n".encode("ascii"))
    return b"".join(parts), f"multipart/form-data; boundary={boundary}"


def upload(token: str, doc: dict, content: bytes) -> dict:
    name = file_name(doc)
    mime = "text/html" if name.endswith((".html", ".htm")) else "text/markdown"
    fields = [("title", doc["title"])] + [("allowedRoles", role) for role in doc["roles"]]
    body, content_type = multipart(fields, "file", name, content, mime)
    return request("POST", "/api/admin/knowledge/documents", token, body, {"Content-Type": content_type})


def wait_ready(token: str, doc_id: int) -> dict:
    """Chờ đánh chỉ mục xong. Hạn mức Voyage thấp nên tài liệu dài mất vài phút; lỗi tạm thời thì thử lại 2 lần."""
    retries = 2
    deadline = time.time() + INDEX_TIMEOUT
    while time.time() < deadline:
        state = retrying(lambda: request("GET", f"/api/admin/knowledge/documents/{doc_id}", token))
        if state["status"] == "READY":
            return state
        if state["status"] == "FAILED":
            if retries == 0:
                raise RuntimeError(f"Đánh chỉ mục lỗi: {state.get('error')}")
            retries -= 1
            print(f"    đánh chỉ mục lỗi ({state.get('error')}), chờ 70 giây rồi thử lại…", flush=True)
            time.sleep(70)
            request("POST", f"/api/admin/knowledge/documents/{doc_id}/reindex", token)
        time.sleep(8)
    raise RuntimeError("Chờ đánh chỉ mục quá lâu")


# ---------------------------------------------------------------- lệnh

def sections(text: str) -> list[tuple[str, str]]:
    out, heading, body, fenced = [], "", [], False
    for line in text.split("\n"):
        if line.strip().startswith("```"):
            fenced = not fenced
        match = None if fenced else re.match(r"#{1,6}\s+(.+)", line)
        if match:
            out.append((heading, "\n".join(body).strip()))
            heading, body = match.group(1).strip(), []
        else:
            body.append(line)
    out.append((heading, "\n".join(body).strip()))
    return [(h, b) for h, b in out if b]


def check() -> int:
    errors, warnings = [], []
    docs = manifest()
    titles = [doc["title"] for doc in docs]
    for title in {t for t in titles if titles.count(t) > 1}:
        errors.append(f"Tiêu đề trùng: {title}")
    listed = {doc["file"] for doc in docs if doc.get("file") and not doc.get("repo")}
    for path in sorted(KNOWLEDGE_DIR.glob("*.md")):
        if path.name not in listed:
            errors.append(f"{path.name} chưa có trong manifest.json")
    for doc in docs:
        if not doc["roles"] or not set(doc["roles"]) <= ROLES:
            errors.append(f"{doc['title']}: vai trò không hợp lệ {doc['roles']}")
        if doc.get("generator") in ("prices", "rules"):
            continue
        try:
            text = render(doc).decode("utf-8")
        except (generators.SourceError, OSError, KeyError) as error:
            errors.append(f"{doc['title']}: {error}")
            continue
        if doc.get("repo") or file_name(doc).endswith(".html"):
            continue
        first = text.lstrip().split("\n", 1)[0]
        if first != f"# {doc['title']}":
            errors.append(f"{doc['title']}: dòng đầu phải là '# {doc['title']}', đang là '{first}'")
        headings = [h for h, _ in sections(text)]
        for heading, body in sections(text):
            if len(body) > MAX_SECTION:
                warnings.append(f"{doc['title']} › {heading}: {len(body)} ký tự, sẽ bị cắt thành nhiều đoạn")
        for heading in sorted({h for h in headings if headings.count(h) > 1}):
            warnings.append(f"{doc['title']}: hai mục cùng tên '{heading}'")
    try:
        for group in generators.unassigned_groups(read_repo):
            errors.append(f"Nhóm hướng dẫn '{group}' chưa xếp vào tài liệu nào (generators.ADMIN_MODULES / screen_set)")
    except generators.SourceError as error:
        errors.append(str(error))
    questions: set[str] = set()
    for case in json.loads((KNOWLEDGE_DIR / "eval-cases.json").read_text(encoding="utf-8")):
        if case["question"] in questions:
            errors.append(f"Câu đánh giá trùng: {case['question']}")
        questions.add(case["question"])
        expected = case.get("expectedDocumentTitle")
        if case["mustRefuse"] == bool(expected):
            errors.append(f"Câu đánh giá phải có đúng một trong tài liệu mong đợi / phải từ chối: {case['question']}")
        elif expected and expected not in titles:
            errors.append(f"Câu đánh giá '{case['question']}' trỏ tài liệu không có trong manifest: {expected}")
        elif expected:
            readable = set(next(doc["roles"] for doc in docs if doc["title"] == expected))
            if not readable & ({"ALL"} | set(case["roles"])) and "ADMIN" not in case["roles"]:
                errors.append(f"Câu đánh giá '{case['question']}': vai trò {case['roles']} không đọc được '{expected}'")
    for line in warnings:
        print("CẢNH BÁO ", line)
    for line in errors:
        print("LỖI      ", line)
    print(f"{len(docs)} tài liệu, {len(questions)} câu đánh giá: {len(errors)} lỗi, {len(warnings)} cảnh báo.")
    return 1 if errors else 0


def build(out: Path) -> int:
    out.mkdir(parents=True, exist_ok=True)
    for doc in manifest():
        content = render(doc)
        if content is None:
            print(f"BỎ QUA  {doc['title']} (cần đăng nhập admin)")
            continue
        (out / file_name(doc)).write_bytes(content)
        print(f"{len(content.decode('utf-8')):>7} ký tự  {file_name(doc)}  ←  {doc['title']}")
    return 0


def sync(token: str, apply: bool) -> int:
    existing = request("GET", "/api/admin/knowledge/documents", token)
    stored = {}
    for item in existing:
        path = f"/api/admin/knowledge/documents/{item['id']}/file"
        stored[item["id"]] = fingerprint(retrying(lambda path=path: request("GET", path, token, raw=True)))
    by_title: dict[str, list[dict]] = {}
    for item in existing:
        by_title.setdefault(item["title"].casefold(), []).append(item)

    failures, kept, used = [], 0, set()
    for index, doc in enumerate(manifest(), 1):
        label = f"[{index}/{len(manifest())}] {doc['title']}"
        try:
            content = render(doc, lambda path: retrying(lambda: request("GET", path, token)))
        except (generators.SourceError, OSError, KeyError) as error:
            failures.append(f"{doc['title']}: {error}")
            print(f"LỖI      {label}: {error}")
            continue
        same_title = by_title.get(doc["title"].casefold(), [])
        mark = fingerprint(content)
        # Cùng tiêu đề trước; không có thì tài liệu trùng nội dung mang tiêu đề khác (máy chủ chặn nội dung trùng).
        match = next((d for d in same_title if stored[d["id"]] == mark), None) or next(
            (d for d in existing if stored[d["id"]] == mark and d["id"] not in used), None)
        outdated = [d for d in same_title if match is None or d["id"] != match["id"]]
        used.update(d["id"] for d in same_title)
        try:
            if match is not None:
                used.add(match["id"])
                changes = {}
                if match["title"] != doc["title"]:
                    changes["title"] = doc["title"]
                if sorted(match["allowedRoles"]) != sorted(doc["roles"]):
                    changes["allowedRoles"] = doc["roles"]
                if changes:
                    print(f"SỬA      {label}: {', '.join(changes)}")
                    if apply:
                        request("PUT", f"/api/admin/knowledge/documents/{match['id']}", token,
                                {"title": doc["title"], "allowedRoles": doc["roles"]})
                if match["status"] != "READY":
                    print(f"ĐÁNH LẠI {label}: đang {match['status']}")
                    if apply:
                        request("POST", f"/api/admin/knowledge/documents/{match['id']}/reindex", token)
                        wait_ready(token, match["id"])
                if not changes and match["status"] == "READY" and not outdated:
                    kept += 1
            else:
                print(f"{'THAY     ' if outdated else 'THÊM     '}{label} ({len(content) // 1024 + 1} KB)", flush=True)
                if apply:
                    started = time.time()
                    created = upload(token, doc, content)
                    ready = wait_ready(token, created["id"])
                    print(f"    xong: {ready['chunkCount']} đoạn, {time.time() - started:.0f} giây", flush=True)
            # Bản cũ chỉ gỡ khi bản mới đã đánh chỉ mục xong ⇒ lúc nào cũng có tài liệu để trả lời.
            for old in outdated:
                print(f"GỠ CŨ    {label}: bản #{old['id']}")
                if apply:
                    remove(token, old["id"])
        except (ApiError, RuntimeError, urllib.error.URLError, TimeoutError, ConnectionError) as error:
            failures.append(f"{doc['title']}: {error}")
            print(f"LỖI      {label}: {error}", flush=True)
    print(f"GIỮ NGUYÊN {kept} tài liệu.")
    for item in existing:
        if item["id"] not in used:
            print(f"NGOÀI MANIFEST (không đụng): #{item['id']} {item['title']}")
    if not apply:
        print("\nMới chỉ liệt kê. Chạy lại với --apply để nạp thật (kho lớn có thể mất 30–60 phút vì hạn mức Voyage).")
    for line in failures:
        print("CHƯA XONG:", line)
    return 1 if failures else 0


def remove(token: str, doc_id: int) -> None:
    query = urllib.parse.urlencode({"reason": DELETE_REASON})
    request("DELETE", f"/api/admin/knowledge/documents/{doc_id}?{query}", token)


def evaluate(token: str, replace: bool, report_path: Path) -> int:
    if replace:
        for case in request("GET", "/api/admin/knowledge/eval-cases", token):
            request("DELETE", f"/api/admin/knowledge/eval-cases/{case['id']}", token)
        cases = json.loads((KNOWLEDGE_DIR / "eval-cases.json").read_text(encoding="utf-8"))
        request("POST", "/api/admin/knowledge/eval-cases", token, cases)
        print(f"Đã thay bộ đánh giá: {len(cases)} câu.")
    report = request("POST", "/api/admin/knowledge/eval", token, timeout=300)
    report_path.write_text(json.dumps(report, ensure_ascii=False, indent=1), encoding="utf-8")
    print(f"Đạt {report['passed']}/{report['total']} (trúng tài liệu {report['retrievalHits']}/{report['retrievalCases']}, "
          f"từ chối đúng {report['refusalCorrect']}/{report['refusalCases']}) ở ngưỡng {report['minScore']:.0%}.")
    for result in report["results"]:
        if not result["passed"]:
            print(f"  TRƯỢT {result['topScore']:.3f}  {result['question']}  → {result['retrievedTitles']}")
    print(f"Báo cáo đầy đủ: {report_path}")
    return 0


def main() -> int:
    for stream in (sys.stdout, sys.stderr):
        stream.reconfigure(encoding="utf-8", errors="replace")
    parser = argparse.ArgumentParser(description="Nạp kho tri thức của trợ lý hỏi đáp Lock.R")
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("check", help="kiểm bộ tài liệu và câu đánh giá")
    builder = commands.add_parser("build", help="xuất mọi tài liệu ra thư mục")
    builder.add_argument("--out", type=Path, required=True)
    syncer = commands.add_parser("sync", help="so với máy chủ; --apply để nạp thật")
    syncer.add_argument("--apply", action="store_true")
    syncer.add_argument("--eval", action="store_true", help="nạp xong thì thay bộ câu đánh giá và chấm luôn (cùng phiên đăng nhập)")
    syncer.add_argument("--report", type=Path, default=Path("knowledge-eval.json"))
    evaluator = commands.add_parser("eval", help="chạy bộ câu đánh giá trên máy chủ")
    evaluator.add_argument("--replace", action="store_true", help="thay bộ câu trên máy chủ bằng eval-cases.json")
    evaluator.add_argument("--report", type=Path, default=Path("knowledge-eval.json"))
    args = parser.parse_args()
    try:
        if args.command == "check":
            return check()
        if args.command == "build":
            return build(args.out)
        if args.command == "sync":
            if check():
                print("Sửa các lỗi trên rồi chạy lại.")
                return 1
            token = login()
            code = sync(token, args.apply)
            if args.apply and args.eval and code == 0:
                code = evaluate(token, True, args.report)
            return code
        return evaluate(login(), args.replace, args.report)
    except ApiError as error:
        hint = {401: "Đăng nhập sai hoặc phiên đã hết hạn.", 403: "Tài khoản không có quyền quản trị.",
                503: "Dịch vụ đang bận hoặc hết hạn mức nhúng, thử lại sau ít phút."}.get(error.status, "")
        print(f"LỖI: {hint} {error}".replace("  ", " "))
        return 1
    except urllib.error.URLError as error:
        print(f"LỖI: không kết nối được {API} ({error.reason})")
        return 1


if __name__ == "__main__":
    sys.exit(main())
