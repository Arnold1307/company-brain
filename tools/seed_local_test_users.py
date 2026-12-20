#!/usr/bin/env python3
"""Legt zwei synthetische Testkonten in der lokalen company-brain-Demo an.

Ablauf (nur lokal, nur gegen die Demo-Instanz aus docs/local-demo.md):
1. Anmeldung als lokaler Demo-Administrator (LOCAL_DEMO_EMAIL / LOCAL_DEMO_PASSWORD aus .env).
2. Je Testkonto: Einladung über POST /api/admin/users (Rolle USER). Existiert das Konto
   schon, wird über POST /api/admin/users/{id}/reset-link ein neuer Einrichtungslink erzeugt.
3. Der Einrichtungslink wird eingelöst (POST /api/account/activate) mit dem Passwort
   LOCAL_TEST_USER_PASSWORD aus .env. Fehlt der Wert, erzeugt das Skript ein zufälliges
   Passwort und schreibt es nur in die git-ignorierte .env. Es wird nichts ausgegeben.
4. Probe: Anmeldung je Testkonto, ausgegeben werden nur E-Mail und Rolle.

Aufruf (aus company-brain/):
  python tools/seed_local_test_users.py [--base-url http://localhost:18083]

Die Rolle ADMIN wird bewusst nicht vergeben: Testkonten sind normale Nutzer.
Das Skript läuft nach tools/seed_local_demo.py, weil der Demo-Seed verlangt,
dass der Administrator der einzige Benutzer ist.
"""

from __future__ import annotations

import argparse
import json
import secrets
import sys
from http.cookiejar import CookieJar
from pathlib import Path
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import HTTPCookieProcessor, Request, build_opener

ROOT = Path(__file__).resolve().parents[1]
ENV_FILE = ROOT / ".env"

TEST_USERS = [
    {"email": "demo-autor@openbrain.local", "name": "Demo Autor (Test)"},
    {"email": "demo-leser@openbrain.local", "name": "Demo Leser (Test)"},
]
PASSWORD_KEY = "LOCAL_TEST_USER_PASSWORD"


def read_env() -> dict[str, str]:
    values: dict[str, str] = {}
    if ENV_FILE.is_file():
        for line in ENV_FILE.read_text(encoding="utf-8").splitlines():
            if "=" in line and not line.lstrip().startswith("#"):
                key, value = line.split("=", 1)
                values[key.strip()] = value.strip()
    return values


def ensure_password(values: dict[str, str]) -> str:
    """Liefert das Testpasswort. Fehlt es, wird ein zufälliges erzeugt und in .env gespeichert."""
    if values.get(PASSWORD_KEY):
        return values[PASSWORD_KEY]
    password = secrets.token_urlsafe(18)
    text = ENV_FILE.read_text(encoding="utf-8") if ENV_FILE.is_file() else ""
    if text and not text.endswith("\n"):
        text += "\n"
    ENV_FILE.write_text(text + f"{PASSWORD_KEY}={password}\n", encoding="utf-8")
    values[PASSWORD_KEY] = password
    return password


class Client:
    """Kleiner Sitzungs-Client mit CSRF-Header, wie ihn die Web-Oberfläche verwendet."""

    def __init__(self, base_url: str) -> None:
        self.base_url = base_url.rstrip("/")
        self.cookies = CookieJar()
        self.opener = build_opener(HTTPCookieProcessor(self.cookies))

    def _csrf(self) -> str:
        try:
            self.opener.open(self.base_url + "/api/session", timeout=10).read()
        except HTTPError:
            pass
        token = next((c.value for c in self.cookies if c.name == "XSRF-TOKEN"), None)
        if not token:
            raise RuntimeError("Kein CSRF-Cookie erhalten. Läuft die Demo-Instanz?")
        return token

    def request(self, method: str, path: str, body: dict | None = None):
        csrf = self._csrf()
        data = json.dumps(body).encode("utf-8") if body is not None else None
        cookie_header = "; ".join(f"{c.name}={c.value}" for c in self.cookies)
        headers = {"Content-Type": "application/json", "X-XSRF-TOKEN": csrf, "Cookie": cookie_header}
        req = Request(self.base_url + path, data=data, headers=headers, method=method)
        try:
            with self.opener.open(req, timeout=15) as resp:
                raw = resp.read()
                return json.loads(raw) if raw else None
        except HTTPError as err:
            detail = err.read().decode("utf-8", errors="replace")[:300]
            raise RuntimeError(f"{method} {path} -> HTTP {err.code}: {detail}") from None

    def get(self, path: str):
        cookie_header = "; ".join(f"{c.name}={c.value}" for c in self.cookies)
        req = Request(self.base_url + path, headers={"Cookie": cookie_header}, method="GET")
        with self.opener.open(req, timeout=15) as resp:
            return json.loads(resp.read())


def link_token(link: str) -> str:
    return link.split("token=", 1)[1]


def find_user_id(admin: Client, email: str) -> int | None:
    page = admin.get("/api/admin/users?" + urlencode({"page": 0, "size": 200}))
    for item in page["items"]:
        if item["email"] == email:
            return item["id"]
    return None


def provision(admin: Client, email: str, name: str) -> str:
    """Gibt einen Einrichtungslink zurück: über Einladung oder, falls das Konto existiert, über Reset."""
    try:
        invited = admin.request("POST", "/api/admin/users", {"email": email, "name": name, "role": "USER"})
        return invited["link"]
    except RuntimeError as err:
        if "EMAIL_TAKEN" not in str(err) and "409" not in str(err):
            raise
    user_id = find_user_id(admin, email)
    if user_id is None:
        raise RuntimeError(f"Konto {email} existiert laut Fehler, ist aber in der Liste nicht sichtbar.")
    return admin.request("POST", f"/api/admin/users/{user_id}/reset-link")["link"]


def activate(client: Client, link: str, password: str) -> None:
    client.request("POST", "/api/account/activate", {"token": link_token(link), "password": password})


def sign_in_check(base_url: str, email: str, password: str) -> dict:
    client = Client(base_url)
    session = client.request("POST", "/api/session", {"email": email, "password": password})
    return {"email": session["email"], "role": session["role"]}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--base-url", default=None, help="Standard: http://localhost:<OPEN_BRAIN_HTTP_PORT aus .env>")
    args = parser.parse_args()

    values = read_env()
    base_url = args.base_url or f"http://localhost:{values.get('OPEN_BRAIN_HTTP_PORT', '18083')}"
    admin_email = values.get("LOCAL_DEMO_EMAIL")
    admin_password = values.get("LOCAL_DEMO_PASSWORD")
    if not admin_email or not admin_password:
        print("LOCAL_DEMO_EMAIL / LOCAL_DEMO_PASSWORD fehlen in .env.", file=sys.stderr)
        return 1

    password = ensure_password(values)

    admin = Client(base_url)
    admin.request("POST", "/api/session", {"email": admin_email, "password": admin_password})

    for user in TEST_USERS:
        link = provision(admin, user["email"], user["name"])
        activate(Client(base_url), link, password)
        print(f"angelegt/aktiviert: {user['email']}")

    for user in TEST_USERS:
        result = sign_in_check(base_url, user["email"], password)
        print(f"Anmeldung ok: {result['email']} (Rolle {result['role']})")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
