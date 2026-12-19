#!/usr/bin/env python3
"""Write deterministic synthetic wiki pages into the local company-brain demo."""

import hashlib
import json
import os
import subprocess
from pathlib import Path
from http.cookiejar import CookieJar
from urllib.error import HTTPError, URLError
from urllib.request import HTTPCookieProcessor, Request, build_opener, urlopen


PROJECT_PATH = "demo/knowledge-vault"
PROJECT_SOURCE_PATH = "demo/lumenpay-checkout"
PAGES = (
    (
        "drift-check.md",
        "Wissensdrift erkennen",
        "Ada Stein prüft, ob die freigegebene Vault-Spezifikation und das README "
        "des Billing-Beispiels dieselben Grenzwerte nennen. Bei einem Widerspruch "
        "wird ein Finding mit Quelle und Commit-Referenz angelegt.",
        "DEMO-DRIFT-001",
    ),
    (
        "wiki-reference.md",
        "Wiki-Referenzen auflösen",
        "Ben Holtz veröffentlicht eine Markdown-Seite mit einer Spec-Referenz. "
        "Clemens Roth löst die Referenz commit-genau auf und kann einen optionalen "
        "Änderungsvergleich anfordern.",
        "DEMO-WIKI-002",
    ),
    (
        "mcp-read-scope.md",
        "MCP-Zugriff begrenzen",
        "Clemens Roth sucht Wissen über einen lesenden MCP-Aufruf. Die Antwort "
        "enthält ausschließlich Treffer aus seinem AccessScope; Ada Stein kann "
        "den Zugriff als Knowledge Manager nachvollziehen.",
        "DEMO-MCP-003",
    ),
    (
        "lumenpay-checkout.md",
        "LumenPay Checkout",
        "LumenPay ist eine fiktive Checkout-Plattform für Online-Händler. "
        "Sie validiert Beträge in Cent, autorisiert Zahlungen und schreibt "
        "nachvollziehbare Buchungen in ein unveränderliches Ledger.",
        "LUMEN-PAY-API-001",
    ),
    (
        "lumenpay-idempotency.md",
        "Idempotenz bei Zahlungswiederholungen",
        "Die fachliche Idempotenzfrist beträgt 24 Stunden ab dem ersten "
        "erfolgreichen Request. Der aktuelle LIVE-README nennt noch 72 Stunden. "
        "Gleiche Schlüssel mit abweichendem Request-Inhalt werden abgelehnt.",
        "LUMEN-PAY-RELIABILITY-002",
    ),
    (
        "lumenpay-settlement.md",
        "Settlement und Händlerauszahlung",
        "Captures werden am Folgetag zu einer Händlerauszahlung gebündelt. "
        "Korrekturen bleiben als neue Ledger-Buchungen nachvollziehbar; "
        "freigegebene Settlement-Läufe werden nicht überschrieben.",
        "LUMEN-PAY-SETTLEMENT-003",
    ),
)
SNAPSHOT_SHA = hashlib.sha1(
    json.dumps(PAGES, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
).hexdigest()


def env_file_value(name):
    env_path = Path(__file__).resolve().parents[1] / ".env"
    if not env_path.is_file():
        return None
    for line in env_path.read_text(encoding="utf-8").splitlines():
        if line.startswith(name + "="):
            return line.split("=", 1)[1].strip()
    return None


def configure_sources(base_url, email, password):
    cookies = CookieJar()
    opener = build_opener(HTTPCookieProcessor(cookies))
    try:
        opener.open(base_url.rstrip("/") + "/api/session", timeout=10).read()
    except HTTPError:
        pass

    csrf = next((cookie.value for cookie in cookies if cookie.name == "XSRF-TOKEN"), None)
    if not csrf:
        raise RuntimeError("Could not obtain the local demo CSRF token.")

    response = opener.open(
        Request(
            base_url.rstrip("/") + "/api/session",
            data=json.dumps({"email": email, "password": password}).encode("utf-8"),
            headers={
                "Content-Type": "application/json",
                "X-XSRF-TOKEN": csrf,
                "Cookie": f"XSRF-TOKEN={csrf}",
            },
            method="POST",
        ),
        timeout=10,
    )
    session = next(
        (
            cookie.split(";", 1)[0].split("=", 1)[1]
            for cookie in response.headers.get_all("Set-Cookie", [])
            if cookie.startswith("SESSION=")
        ),
        None,
    )
    if not session:
        raise RuntimeError("The local demo sign-in did not create a session.")

    headers = {
        "Content-Type": "application/json",
        "X-XSRF-TOKEN": csrf,
        "Cookie": f"SESSION={session}; XSRF-TOKEN={csrf}",
    }
    payload = {
        "vault": {"path": PROJECT_PATH, "mainBranch": "main", "defaultOwners": ["demo-admin"]},
        "projects": [
            {
                "path": PROJECT_SOURCE_PATH,
                "displayName": "LumenPay Checkout Platform",
                "developBranch": "develop",
                "liveBranch": "main",
                "docs": ["docs/**/*.md"],
                "changelog": "CHANGELOG.md",
                "readme": "README.md",
                "codePaths": ["src/"],
                "owners": ["demo-admin"],
            }
        ],
    }
    try:
        opener.open(
            Request(
                base_url.rstrip("/") + "/api/admin/sources",
                data=json.dumps(payload).encode("utf-8"),
                headers=headers,
                method="PUT",
            ),
            timeout=10,
        ).read()
        opener.open(
            Request(
                base_url.rstrip("/") + "/api/mcp-tokens",
                data=json.dumps({
                    "name": "LumenPay Demo MCP (nur Test)",
                    "mcpUrl": "https://mcp.example.test/mcp",
                    "website": "https://example.test",
                    "authToken": "demo-token-not-valid",
                }).encode("utf-8"),
                headers=headers,
                method="POST",
            ),
            timeout=10,
        ).read()
    except HTTPError as error:
        raise RuntimeError(f"Could not configure demo sources or test MCP token: HTTP {error.code}") from error
    finally:
        try:
            opener.open(
                Request(base_url.rstrip("/") + "/api/session", headers=headers, method="DELETE"),
                timeout=10,
            ).read()
        except HTTPError:
            pass


def seed_database():
    root = Path(__file__).resolve().parents[1]
    sql = (root / "tools" / "seed_local_demo_content.sql").read_text(encoding="utf-8")
    command = [
        "docker", "compose", "--env-file", ".env", "-p", "company-brain-local-demo",
        "--profile", "local-demo", "exec", "-T", "db",
        "psql", "-v", "ON_ERROR_STOP=1", "-U", "openbrain", "-d", "openbrain",
    ]
    result = subprocess.run(command, cwd=root, input=sql, text=True, capture_output=True, check=False)
    if result.returncode:
        detail = result.stderr.strip() or "psql returned a non-zero exit code"
        raise RuntimeError(f"Could not seed the isolated local demo database: {detail}")
    print("Seeded LumenPay domain knowledge and the demo user's product pages.")


def seed(base_url, token):
    for page, title, body, ref in PAGES:
        checksum = hashlib.sha256(body.encode("utf-8")).hexdigest()
        payload = {
            "projectPath": PROJECT_PATH,
            "page": page,
            "sha": SNAPSHOT_SHA,
            "title": title,
            "body": body,
            "spec_ref": {"ref": ref, "version": "1", "checksum": checksum},
        }
        request = Request(
            base_url.rstrip("/") + "/api/local/pages",
            data=json.dumps(payload).encode("utf-8"),
            headers={
                "Content-Type": "application/json",
                "X-Company-Brain-Token": token,
            },
            method="POST",
        )
        try:
            with urlopen(request, timeout=10) as response:
                if response.status != 201:
                    raise RuntimeError(f"Unexpected response for {page}: HTTP {response.status}")
        except HTTPError as error:
            raise RuntimeError(f"Could not seed {page}: HTTP {error.code}") from error
        except URLError as error:
            raise RuntimeError(f"Could not reach {base_url}: {error.reason}") from error
        print(f"Seeded {PROJECT_PATH}/wiki/{page}")


def main():
    root = Path(__file__).resolve().parents[1]
    token = os.environ.get("COMPANY_BRAIN_SERVICE_TOKEN") or env_file_value("COMPANY_BRAIN_SERVICE_TOKEN")
    if not token:
        raise SystemExit("Set COMPANY_BRAIN_SERVICE_TOKEN in .env before seeding.")
    base_url = os.environ.get("OPEN_BRAIN_URL", "http://127.0.0.1:18083")
    email = os.environ.get("LOCAL_DEMO_EMAIL") or env_file_value("LOCAL_DEMO_EMAIL")
    password = os.environ.get("LOCAL_DEMO_PASSWORD") or env_file_value("LOCAL_DEMO_PASSWORD")
    if not email or not password:
        raise SystemExit("Set LOCAL_DEMO_EMAIL and LOCAL_DEMO_PASSWORD in the local .env before seeding.")
    os.chdir(root)
    configure_sources(base_url, email, password)
    seed_database()
    seed(base_url, token)


if __name__ == "__main__":
    main()
