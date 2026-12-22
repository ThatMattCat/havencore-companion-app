"""Check inventory structure and route references with both checkouts present.

A source check cannot tell whether two controls have equivalent behavior.
Use the review steps in docs/mobile-coverage.md for that part of the audit.
"""
import re
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
AGENT = ROOT.parent / "havencore/services/agent"
INVENTORY = (ROOT / "docs/mobile-coverage.md").read_text()
ROUTES = AGENT / "frontend/src/routes"


def check_pages():
    pages = {"/" + "/".join(p.parent.relative_to(ROUTES).parts) for p in ROUTES.rglob("+page.svelte")}
    mapped = re.findall(r"^### `(/.*?)`", INVENTORY, re.M)
    if not pages or set(mapped) != pages or len(mapped) != len(pages):
        raise SystemExit(f"Check duplicate or missing dashboard headings. Difference {pages ^ set(mapped)}")
    if f"The {len(pages)} dashboard pages" not in INVENTORY.split("## How to read")[0]:
        raise SystemExit("Update the dashboard page total")
    print(f"{len(pages)} dashboard pages")


def normalize(path):
    # Compare route templates by position, independent of the variable name.
    return re.sub(r"\{[^}]+\}", "{}", path.split("?")[0])


def check_contracts():
    server = AGENT / "selene_agent"
    app = (server / "selene_agent.py").read_text()
    registered = set()
    for module in (server / "api").glob("*.py"):
        src = module.read_text()
        prefix = re.search(r'router = APIRouter\(\s*prefix="([^"]+)"', src)
        prefixes = [prefix[1] if prefix else ""]
        if module.name == "phone_setup.py":
            pairing = (module.parent / "pairing.py").read_text()
            base = re.search(r'router = APIRouter\(\s*prefix="([^"]+)"', pairing)[1]
            prefixes = [base + prefix[1]] if 'router.include_router(phone_setup.routes(' in pairing else []
        if module.name == "camera_visits.py":
            # A shared route factory binds the same GETs to two authorization dependencies.
            pairing = (module.parent / "pairing.py").read_text()
            base = re.search(r'router = APIRouter\(\s*prefix="([^"]+)"', pairing)[1]
            prefixes = re.findall(r'dashboard = routes\("([^"]+)"', src)
            for method, path in re.findall(r'@dashboard\.(get|post|delete|patch|put)\(\s*"([^"]*)"', src):
                for mount in prefixes:
                    registered.add((method.upper(), normalize(mount + path)))
            prefixes += [base + suffix for suffix in re.findall(r'camera_visits\.routes\("([^"]+)"', pairing)]
        for method, path in re.findall(r'@(?:ws_)?router\.(get|post|delete|patch|put|websocket)\(\s*"([^"]*)"', src):
            if method == "websocket":
                registered.add(("WS", normalize("/ws" + path)))
            else:
                for mount in prefixes:
                    registered.add((method.upper(), normalize(mount + path)))
    if 'app.mount("/outputs"' in app:
        registered.add(("GET", "/outputs/{}"))
    cited = {(method, normalize(path)) for method, path in re.findall(
        r"`(GET|POST|PATCH|DELETE|PUT|WS) (/[^\x60]+)`", INVENTORY)}
    if missing := cited - registered:
        raise SystemExit(f"Unknown agent method or path {sorted(missing)}")
    print(f"{len(cited)} distinct method and path references")


def check_totals():
    web, settings = INVENTORY.split("## Companion settings and entry paths")
    counts = Counter(re.findall(r"^\| (Yes|Part|Open|Extra|Web) \|", web, re.M))
    companion = len(re.findall(r"^\| Yes \|", settings, re.M))
    for table in INVENTORY.split("\n\n"):
        if table.startswith("|"):
            widths = {line.count("|") for line in table.splitlines()}
            if len(widths) != 1:
                raise SystemExit(f"Uneven columns in {table[:70]}")
    summary = web.split("## How to read")[0]
    phone = counts["Yes"] + counts["Part"] + counts["Open"]
    if (f"{phone + counts['Web']} action groups" not in summary
            or f"{phone} groups" not in summary):
        raise SystemExit(f"Update phone and dashboard totals {counts}")
    if (f"{counts['Web']} dashboard-only" not in summary
            or f"{counts['Extra']} Android extras" not in summary
            or f"{companion} companion settings" not in summary):
        raise SystemExit("Update the dashboard-only, extra or settings totals")
    remaining = settings.split("## Remaining work")[1].split("## Audit evidence")[0]
    rows = re.findall(r"^\| [^|]+ \| (\d+) \| (\d+) \|", remaining, re.M)
    if (sum(int(a) for a, _ in rows) != counts["Part"]
            or sum(int(b) for _, b in rows) != counts["Open"]
            or f"all {counts['Part'] + counts['Open']} rows" not in settings):
        raise SystemExit("Update the remaining work table and row total")
    for key, word in [("Yes", "native"), ("Part", "partial"), ("Open", "open")]:
        if f"{counts[key]} {word}" not in web.split("## How to read")[0]:
            raise SystemExit(f"Update the inventory totals {counts}")
    print(f"{counts['Yes']} native, {counts['Part']} partial, {counts['Open']} open, "
          f"{counts['Web']} dashboard-only, {counts['Extra']} extras, {companion} companion settings")


if __name__ == "__main__":
    check_pages()
    check_contracts()
    check_totals()
