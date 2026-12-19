#!/usr/bin/env python3
"""Write deterministic synthetic wiki pages into the local company-brain demo."""

import hashlib
import json
import os
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen


PROJECT_PATH = "demo/knowledge-vault"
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
)
SNAPSHOT_SHA = hashlib.sha1(
    json.dumps(PAGES, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
).hexdigest()


def env_file_value(name):
    env_path = Path(".env")
    if not env_path.is_file():
        return None
    for line in env_path.read_text(encoding="utf-8").splitlines():
        if line.startswith(name + "="):
            return line.split("=", 1)[1].strip()
    return None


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
    token = os.environ.get("COMPANY_BRAIN_SERVICE_TOKEN") or env_file_value("COMPANY_BRAIN_SERVICE_TOKEN")
    if not token:
        raise SystemExit("Set COMPANY_BRAIN_SERVICE_TOKEN in .env before seeding.")
    base_url = os.environ.get("OPEN_BRAIN_URL", "http://127.0.0.1:18083")
    seed(base_url, token)


if __name__ == "__main__":
    main()
