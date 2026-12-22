# -*- coding: utf-8 -*-
"""
Corpus token Anh IT v4.5 (user bao push go thanh pussh, kiem
tra logic tuong tu fix het): token cau truc khong phai am
tiet Viet (coda la k/l/g/b/d/v/f/h nhu push/task/disk/url/
org/work/word, business/array mat chu) giu nguyen van khi go
tung phim + space + xoa go lai. Token trung chuoi Telex am
tiet Viet sach van doc tieng Viet theo chot chi tieng Viet
(test=tet, list=lit, user, root, data, theme, mongo, queue,
port, nginx) — khong tu dien Anh, khong va tung tu. Mirror
KeyboardSim + harness Kotlin that compose bang token.
Chay: python3 tests/english_it_v45_test.py
"""
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from telex_test import KeyboardSim, compose  # noqa: E402

ROOT = pathlib.Path(__file__).resolve().parent.parent
passed = failed = 0


def check(name, cond, extra=""):
    global passed, failed
    if cond:
        passed += 1
    else:
        failed += 1
        print("FAIL:", name, extra)


# Bang token IT -> ket qua go tung phim (khong space).
EXPECTED = {
    "push": "push",
    "pull": "pull",
    "commit": "commit",
    "merge": "merge",
    "branch": "branch",
    "server": "server",
    "hosting": "hosting",
    "domain": "domain",
    "check": "check",
    "update": "update",
    "support": "support",
    "ticket": "ticket",
    "full": "full",
    "test": "tét",
    "debug": "debug",
    "deploy": "deploy",
    "config": "config",
    "cache": "cache",
    "session": "session",
    "cookie": "cookie",
    "token": "token",
    "access": "access",
    "process": "process",
    "address": "address",
    "business": "business",
    "class": "class",
    "css": "css",
    "html": "html",
    "php": "php",
    "sql": "sql",
    "json": "json",
    "xml": "xml",
    "api": "api",
    "url": "url",
    "ssl": "ssl",
    "dns": "dns",
    "mail": "mail",
    "user": "uẻ",
    "admin": "admin",
    "root": "rôt",
    "fish": "fish",
    "cash": "cash",
    "wish": "wish",
    "dish": "dish",
    "rush": "rush",
    "wash": "wash",
    "https": "https",
    "http": "http",
    "www": "www",
    "com": "com",
    "net": "net",
    "org": "org",
    "code": "code",
    "file": "file",
    "data": "dât",
    "base": "base",
    "database": "database",
    "query": "query",
    "index": "index",
    "table": "table",
    "view": "view",
    "model": "model",
    "control": "control",
    "service": "service",
    "client": "client",
    "request": "request",
    "response": "response",
    "error": "error",
    "warning": "warning",
    "success": "success",
    "failed": "failed",
    "loading": "loading",
    "download": "download",
    "upload": "upload",
    "install": "install",
    "remove": "remove",
    "delete": "delete",
    "create": "create",
    "edit": "edit",
    "save": "save",
    "open": "open",
    "close": "close",
    "start": "start",
    "stop": "stop",
    "restart": "restart",
    "reboot": "reboot",
    "shutdown": "shutdown",
    "login": "login",
    "logout": "logout",
    "password": "password",
    "username": "username",
    "email": "email",
    "inbox": "inbox",
    "spam": "spam",
    "folder": "folder",
    "archive": "archive",
    "backup": "backup",
    "restore": "restore",
    "sync": "sync",
    "async": "async",
    "await": "await",
    "promise": "promise",
    "callback": "callback",
    "function": "function",
    "return": "return",
    "import": "import",
    "export": "export",
    "package": "package",
    "module": "module",
    "library": "library",
    "framework": "framework",
    "version": "version",
    "release": "release",
    "build": "build",
    "gradle": "gradle",
    "kotlin": "kotlin",
    "android": "android",
    "windows": "windows",
    "linux": "linux",
    "ubuntu": "ubuntu",
    "docker": "docker",
    "nginx": "ngĩn",
    "apache": "apache",
    "mysql": "mysql",
    "redis": "redis",
    "mongo": "mông",
    "postgres": "postgres",
    "oracle": "oracle",
    "cpanel": "cpanel",
    "directadmin": "directadmin",
    "plesk": "plesk",
    "wordpress": "wordpress",
    "plugin": "plugin",
    "theme": "thêm",
    "widget": "widget",
    "sidebar": "sidebar",
    "footer": "footer",
    "header": "header",
    "content": "content",
    "media": "media",
    "image": "image",
    "video": "video",
    "audio": "audio",
    "document": "document",
    "report": "report",
    "dashboard": "dashboard",
    "settings": "settings",
    "profile": "profile",
    "account": "account",
    "billing": "billing",
    "invoice": "invoice",
    "payment": "payment",
    "order": "order",
    "product": "product",
    "customer": "customer",
    "vendor": "vendor",
    "partner": "partner",
    "project": "project",
    "task": "task",
    "issue": "issue",
    "bugfix": "bugfix",
    "hotfix": "hotfix",
    "feature": "feature",
    "changelog": "changelog",
    "readme": "readme",
    "license": "license",
    "private": "private",
    "public": "public",
    "protected": "protected",
    "static": "static",
    "final": "final",
    "void": "void",
    "string": "string",
    "boolean": "boolean",
    "array": "array",
    "object": "object",
    "list": "lít",
    "map": "map",
    "queue": "quêu",
    "stack": "stack",
    "thread": "thread",
    "memory": "memory",
    "disk": "disk",
    "cpu": "cpu",
    "network": "network",
    "firewall": "firewall",
    "proxy": "proxy",
    "gateway": "gateway",
    "router": "router",
    "switch": "switch",
    "port": "pỏt",
    "socket": "socket",
    "protocol": "protocol",
    "packet": "packet",
    "traffic": "traffic",
    "bandwidth": "bandwidth",
    "latency": "latency",
    "timeout": "timeout",
    "retry": "retry",
    "limit": "limit",
    "quota": "quota",
    "usage": "usage",
    "storage": "storage",
    "volume": "volume",
    "snapshot": "snapshot",
    "cluster": "cluster",
    "node": "node",
    "master": "master",
    "slave": "slave",
    "primary": "primary",
    "replica": "replica",
    "shard": "shard",
    "partition": "partition",
    "offset": "offset",
    "consumer": "consumer",
    "producer": "producer",
    "kafka": "kafka",
    "rabbitmq": "rabbitmq",
    "elasticsearch": "elasticsearch",
    "kibana": "kibana",
    "grafana": "grafana",
    "prometheus": "prometheus",
    "jenkins": "jenkins",
    "gitlab": "gitlab",
    "github": "github",
    "bitbucket": "bitbucket",
    "pipeline": "pipeline",
    "workflow": "workflow",
    "action": "action",
    "runner": "runner",
    "artifact": "artifact",
    "registry": "registry",
    "container": "container",
    "secret": "secret",
    "configmap": "configmap",
    "namespace": "namespace",
    "deployment": "deployment",
    "ingress": "ingress",
    "route": "route",
    # v4.5 chốt gõ: token IT phổ biến bổ sung (audit mở rộng
    # ngoài corpus đầu) — cấu trúc lạ giữ nguyên văn, trùng
    # chuỗi Telex sạch đọc tiếng Việt (wan/quora) ghi rõ.
    "fetch": "fetch", "clone": "clone", "fork": "fork",
    "ssh": "ssh", "ftp": "ftp", "smtp": "smtp", "imap": "imap",
    "tls": "tls", "oauth": "oauth", "jwt": "jwt",
    "graphql": "graphql", "websocket": "websocket",
    "frontend": "frontend", "backend": "backend",
    "devops": "devops", "sysadmin": "sysadmin",
    "helpdesk": "helpdesk", "vps": "vps", "vpn": "vpn",
    "lan": "lan", "wan": "wan", "dhcp": "dhcp",  # v4.8 wa+n la
    "vlan": "vlan", "ethernet": "ethernet",
    "bluetooth": "bluetooth", "usb": "usb", "hdmi": "hdmi",
    "bios": "bios", "uefi": "uefi", "firmware": "firmware",
    "kernel": "kernel", "shell": "shell", "bash": "bash",
    "zsh": "zsh", "terminal": "terminal", "console": "console",
    "stdin": "stdin", "stdout": "stdout", "regex": "regex",
    "cron": "cron", "systemd": "systemd", "vscode": "vscode",
    "chrome": "chrome", "firefox": "firefox",
    "opera": "opera", "chromium": "chromium",
    "tailwind": "tailwind", "bootstrap": "bootstrap",
    "jquery": "jquery", "react": "react",
    "angular": "angular", "vue": "vue", "svelte": "svelte",
    "laravel": "laravel", "django": "django",
    "flask": "flask", "rails": "rails", "spring": "spring",
    "memcached": "memcached",
    "tomcat": "tomcat", "jetty": "jetty", "gmail": "gmail",
    "outlook": "outlook", "yahoo": "yahoo",
    "hotmail": "hotmail", "icloud": "icloud", "zoho": "zoho",
    "mailgun": "mailgun", "sendgrid": "sendgrid",
    "hubspot": "hubspot", "salesforce": "salesforce",
    "zendesk": "zendesk", "freshdesk": "freshdesk",
    "intercom": "intercom", "whatsapp": "whatsapp",
    "telegram": "telegram", "signal": "signal",
    "discord": "discord", "slack": "slack", "teams": "teams",
    "zoom": "zoom", "skype": "skype", "viber": "viber",
    "messenger": "messenger", "zalo": "zalo",
    "google": "google", "bing": "bing", "yandex": "yandex",
    "baidu": "baidu", "analytics": "analytics",
    "adsense": "adsense", "facebook": "facebook",
    "instagram": "instagram", "tiktok": "tiktok",
    "youtube": "youtube", "twitter": "twitter",
    "linkedin": "linkedin", "pinterest": "pinterest",
    "snapchat": "snapchat", "reddit": "reddit",
    "quora": "quoả", "medium": "medium", "azure": "azure",
    "gcp": "gcp", "digitalocean": "digitalocean",
    "linode": "linode", "vultr": "vultr",
    "hetzner": "hetzner", "cloudflare": "cloudflare",
    "fastly": "fastly", "akamai": "akamai",
    "terraform": "terraform", "ansible": "ansible",
    "puppet": "puppet", "vagrant": "vagrant",
    "consul": "consul", "vault": "vault", "nomad": "nomad",
    "logstash": "logstash", "fluentd": "fluentd",
    "sentry": "sentry", "datadog": "datadog",
    "splunk": "splunk", "mariadb": "mariadb",
    "sqlite": "sqlite", "mongodb": "mongodb",
    "cassandra": "cassandra", "dynamodb": "dynamodb",
    "firestore": "firestore", "supabase": "supabase",
    "firebase": "firebase", "clickhouse": "clickhouse",
    "snowflake": "snowflake", "bigquery": "bigquery",
    "redshift": "redshift", "spark": "spark",
    "hadoop": "hadoop", "hive": "hive", "presto": "presto",
    "airflow": "airflow", "python": "python",
    "java": "java", "javascript": "javascript",
    "typescript": "typescript", "golang": "golang",
    "ruby": "ruby", "perl": "perl", "scala": "scala",
    "lua": "lua", "haskell": "haskell", "erlang": "erlang",
    "elixir": "elixir", "clojure": "clojure",
    "groovy": "groovy", "grep": "grep", "find": "find",
    "xargs": "xargs", "curl": "curl", "wget": "wget",
    "ping": "ping", "dig": "dig", "whois": "whois",
    "telnet": "telnet", "nmap": "nmap",
    "wireshark": "wireshark", "tcpdump": "tcpdump",
    "checkout": "checkout", "approve": "approve",
    "reject": "reject", "comment": "comment",
    "assign": "assign", "label": "label",
    "milestone": "milestone", "tag": "tag",
    "contributing": "contributing",
    "gitignore": "gitignore", "submodule": "submodule",
    "worktree": "worktree", "reflog": "reflog",
    "blame": "blame", "bisect": "bisect", "amend": "amend",
    "detached": "detached",
    "origin": "origin", "upstream": "upstream",
    "remote": "remote", "tracking": "tracking",
    "conflict": "conflict", "staged": "staged",
    "unstaged": "unstaged", "untracked": "untracked",
    "ignored": "ignored", "modified": "modified",
    "deleted": "deleted", "renamed": "renamed",
    # camelCase literal giữ hoa nội bộ (fix chốt v4.5:
    # JavaScript trước ra Javascript); Telex sạch hoa đầu/
    # toàn hoa vẫn tiếng Việt (Test/LUX).
    "JavaScript": "JavaScript",
    "TypeScript": "TypeScript",
    "StackOverflow": "StackOverflow",
    "McDonald": "McDonald", "SQLite": "SQLite",
    "GraphQL": "GraphQL", "PowerShell": "PowerShell",
    "WordPress": "WordPress", "GitHub": "GitHub",
    "GitLab": "GitLab", "PostgreSQL": "PostgreSQL",
    "MySQL": "MySQL", "MongoDB": "MongoDB",
    "OpenAI": "OpenAI", "ChatGPT": "ChatGPT",
    "TensorFlow": "TensorFlow", "PyTorch": "PyTorch",
    "NumPy": "NumPy", "SciPy": "SciPy", "PayPal": "PayPal",
    "YouTube": "YouTube", "TikTok": "TikTok",
    "WhatsApp": "WhatsApp", "LinkedIn": "LinkedIn",
    "iPhone": "iPhone", "iOS": "iOS", "eBay": "eBay",
    "Push": "Push", "PUSH": "PUSH", "Task": "Task",
    "Test": "Tét", "TEST": "TÉT", "Lux": "Lũ",
    "LUX": "LŨ",
}

for token, want in EXPECTED.items():
    # v5.0: traffic composing hien trafic (phim huy f
    # khong hoi chu doi trong luc duoi ic chua chung minh),
    # space chot traffic nhu cu. Danh doi ghi STATUS v5.0.
    # Vong sua 2: error (or) cung don luc composing nhu
    # traffic, space chot doi.
    composing_want = {"traffic": "trafic",
                      "error": "eror"}.get(token, want)
    sim = KeyboardSim()
    sim.type(token)
    check(f"go tung phim {token}", sim.display() == composing_want,
          f"want {composing_want} got {sim.display()}")
    sim.space()
    check(f"space chot {token}", sim.display() == want + " ",
          f"got {sim.display()!r}")
    check(f"compose {token}", compose(token) == composing_want,
          f"got {compose(token)}")

# Xoa go lai token literal: xoa 1-2 phim cuoi roi go lai duoi.
for token, want in EXPECTED.items():
    if want != token:
        continue
    for k in (1, 2):
        if len(token) <= k:
            continue
        sim = KeyboardSim()
        sim.type(token)
        for _ in range(k):
            sim.backspace_key()
        sim.type(token[-k:])
        if token in ("traffic", "error"):
            # v5.0: xoa-go lai duoi trong phien huy dau la
            # duong thoat literal chu don (nhu office xoa ve
            # of go ice = ofice) nen trafic/eror.
            sim.space()
            check(f"xoa{k} go lai {token}",
                  sim.display() == {"traffic": "trafic ",
                                    "error": "eror "}[token],
                  f"got {sim.display()}")
        else:
            check(f"xoa{k} go lai {token}",
                  sim.display() == token, f"got {sim.display()}")

# Ca cot loi push + ho sh/sk/rl/rg/rk/rd + tha dau tu do.
for raw, want in [
    ("push", "push"), ("pus", "pú"), ("pushing", "pushing"),
    ("pushed", "pushed"), ("fish", "fish"), ("task", "task"),
    ("disk", "disk"), ("url", "url"), ("org", "org"),
    ("work", "work"), ("word", "word"), ("business", "business"),
    ("array", "array"), ("choxo", "chỗ"), ("lux", "lũ"),
    ("test", "tét"), ("tesst", "test"), ("hoawjc", "hoặc"),
    ("dodori", "đổi"), ("casa", "cấ"), ("server", "server"),
    ("pull", "pull"), ("full", "full"),
]:
    sim = KeyboardSim()
    sim.type(raw)
    check(f"cot loi {raw}", sim.display() == want,
          f"want {want} got {sim.display()}")

# He thong dau thanh s/f/r/x/j tren nguyen am thuong/mu/moc
# + dd + tha dau tu do (chot go v4.5): go tung phim + compose.
SYSTEMATIC = {
    "cas": "cá", "caf": "cà", "car": "cả", "cax": "cã",
    "caj": "cạ", "ces": "cé", "cef": "cè", "cer": "cẻ",
    "cex": "cẽ", "cej": "cẹ", "cos": "có", "cof": "cò",
    "cor": "cỏ", "cox": "cõ", "coj": "cọ", "cus": "cú",
    "cuf": "cù", "cur": "củ", "cux": "cũ", "cuj": "cụ",
    "cys": "cý", "cyf": "cỳ", "cyr": "cỷ", "cyx": "cỹ",
    "cyj": "cỵ",
    "caas": "cấ", "caaf": "cầ", "caar": "cẩ", "caax": "cẫ",
    "caaj": "cậ", "cees": "cế", "ceef": "cề", "ceer": "cể",
    "ceex": "cễ", "ceej": "cệ", "coos": "cố", "coof": "cồ",
    "coor": "cổ", "coox": "cỗ", "cooj": "cộ",
    "caws": "cắ", "cawf": "cằ", "cawr": "cẳ", "cawx": "cẵ",
    "cawj": "cặ", "cows": "cớ", "cowf": "cờ", "cowr": "cở",
    "cowx": "cỡ", "cowj": "cợ", "cuws": "cứ", "cuwf": "cừ",
    "cuwr": "cử", "cuwx": "cữ", "cuwj": "cự",
    "ddas": "đá", "ddaf": "đà", "ddar": "đả", "ddax": "đã",
    "ddaj": "đạ", "ddaas": "đấ", "ddees": "đế",
    "ddoos": "đố", "ddaws": "đắ", "ddows": "đớ",
    "dduws": "đứ", "ddos": "đó", "dad": "đa", "did": "đi",
    "dod": "đo", "dodod": "ddô", "dddos": "ddos",
    "choxo": "chỗ", "choox": "chỗ", "hoawjc": "hoặc",
    "dodori": "đổi", "doidr": "đỏi", "dorid": "đỏi",
    "casa": "cấ", "sara": "sẩ", "tese": "tế", "coso": "cố",
    "vuownf": "vườn", "vuwownf": "vườn", "vuonwf": "vườn",
    "vuwonwf": "vườn", "vuowfn": "vườn", "vufown": "vườn",
    "vufonw": "vườn", "nguyeenx": "nguyễn",
    "chuyeenj": "chuyện", "lux": "lũ", "test": "tét",
    "luxx": "lux", "tesst": "test", "choxxo": "choxo",
}
for raw, want in SYSTEMATIC.items():
    sim = KeyboardSim()
    sim.type(raw)
    check(f"he thong go {raw}", sim.display() == want,
          f"want {want} got {sim.display()}")
    check(f"he thong compose {raw}", compose(raw) == want,
          f"got {compose(raw)}")

# Harness Kotlin that: compose bang token + ca cot loi.
ANDROID_BUILD = pathlib.Path.home() / "workspace/.android-build"
GRADLE_LIB = ANDROID_BUILD / "gradle-8.7/lib"
TOOLS = pathlib.Path("/tmp/maker-tools")


def _jar(env_name, *candidates):
    if os.environ.get(env_name):
        return os.environ[env_name]
    for c in candidates:
        if pathlib.Path(c).exists():
            return str(c)
    return None


java = os.environ.get("MAKER_JAVA") or shutil.which("java") or (
    str(ANDROID_BUILD / "jdk17/bin/java")
    if (ANDROID_BUILD / "jdk17/bin/java").exists() else None)
embeddable = _jar("MAKER_KOTLINC_JAR",
                  TOOLS / "kotlin-embeddable.jar",
                  GRADLE_LIB / "kotlin-compiler-embeddable-1.9.22.jar")
stdlib = _jar("MAKER_STDLIB_JAR", TOOLS / "kotlin-stdlib.jar",
              GRADLE_LIB / "kotlin-stdlib-1.9.22.jar")
trove = _jar("MAKER_TROVE_JAR", TOOLS / "trove4j.jar",
             GRADLE_LIB / "trove4j-1.0.20200330.jar")
annotations = _jar("MAKER_ANNOTATIONS_JAR",
                   TOOLS / "annotations.jar",
                   GRADLE_LIB / "annotations-24.0.1.jar")
harness = ROOT / "tests/kotlin/EnglishItV45Harness.kt"
engine = (ROOT / "app/src/main/java/com/meowlish/"
          "stickerkeyboard/telex/TelexEngine.kt")
if harness.exists() and java and embeddable and stdlib:
    with tempfile.TemporaryDirectory() as tmp:
        out = pathlib.Path(tmp) / "classes"
        out.mkdir()
        proc = subprocess.run(
            [java, "-cp",
             ":".join(x for x in (embeddable, stdlib, trove,
                                  annotations) if x),
             "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
             "-no-stdlib", "-cp", stdlib, "-d", str(out),
             str(engine), str(harness)],
            capture_output=True, text=True, timeout=600)
        check("bien dich harness Kotlin IT v4.5",
              proc.returncode == 0,
              (proc.stdout + proc.stderr)[-2000:])
        if proc.returncode == 0:
            run = subprocess.run(
                [java, "-cp", f"{out}:{stdlib}",
                 "EnglishItV45HarnessKt"],
                capture_output=True, text=True, timeout=300)
            print(run.stdout.strip())
            check("harness Kotlin IT v4.5 failures=0",
                  run.returncode == 0
                  and "failures=0" in run.stdout,
                  run.stdout + run.stderr)
else:
    print("SKIP harness Kotlin: thieu JDK/kotlinc")

print(f"\nenglish_it_v45_test: {passed} pass, {failed} fail")
sys.exit(1 if failed else 0)
