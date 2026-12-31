#!/usr/bin/env python3
"""A small, private-network-only GitLab REST stub for the local demo stack."""

import json
import os
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, unquote, urlparse


PROJECTS = (
    {
        "id": 94101,
        "path_with_namespace": "demo/knowledge-vault",
        "name": "LumenPay Knowledge Vault",
        "default_branch": "main",
    },
    {
        "id": 94102,
        "path_with_namespace": "demo/lumenpay-checkout",
        "name": "LumenPay Checkout Platform",
        "default_branch": "main",
    },
)

PROPOSAL_BRANCH = "open-brain/demo-admin/lumenpay-webhook-docs"
MERGE_REQUEST_BRANCH = "open-brain/demo-admin/lumenpay-idempotency-24h"
PROPOSAL_DIFF = {
    "old_path": "projects/lumenpay/operations.md",
    "new_path": "projects/lumenpay/operations.md",
    "new_file": False,
    "deleted_file": False,
    "renamed_file": False,
    "diff": "@@ -1,2 +1,5 @@\n+# Signierte Webhooks\n+Signaturen werden mit SHA-256 und einem Zeitfenster von fuenf Minuten geprueft.\n+Wiederholte Events werden ueber ihre Event-ID erkannt.\n",
}


class Handler(BaseHTTPRequestHandler):
    server_version = "LocalDemoGitLab/1.0"

    def do_GET(self):
        parsed = urlparse(self.path)
        path = unquote(parsed.path)
        if path == "/healthz":
            self.send_json(200, {"status": "ok"})
            return

        if not self.authorized():
            self.send_json(401, {"message": "401 Unauthorized"})
            return

        if path == "/api/v4/user":
            self.send_json(
                200,
                {
                    "id": 94100,
                    "username": "demo-admin",
                    "name": "Local Demo Admin",
                    "email": "demo-admin@openbrain.local",
                },
            )
            return

        if path == "/api/v4/personal_access_tokens/self":
            self.send_json(
                200,
                {"scopes": ["read_api", "read_repository"], "active": True, "revoked": False},
            )
            return

        if path == "/api/v4/projects":
            search = parse_qs(parsed.query).get("search", [""])[0].casefold()
            projects = [
                project
                for project in PROJECTS
                if search in project["name"].casefold()
                or search in project["path_with_namespace"].casefold()
            ]
            self.send_json(200, projects, headers={"X-Next-Page": ""})
            return

        project_id = next(
            (project["id"] for project in PROJECTS
             if path.startswith(f"/api/v4/projects/{project['id']}/")
             or path.startswith(f"/api/v4/projects/{project['path_with_namespace']}/")),
            None,
        )
        if project_id == 94101 and path.endswith("/merge_requests"):
            self.send_json(
                200,
                [
                    {
                        "iid": 42,
                        "title": "LumenPay: Idempotenzfrist an Domain-Regel angleichen",
                        "source_branch": MERGE_REQUEST_BRANCH,
                        "draft": False,
                        "web_url": "https://gitlab.example.test/demo/knowledge-vault/-/merge_requests/42",
                        "author": {"username": "demo-admin"},
                        "created_at": "2026-12-18T10:00:00Z",
                    }
                ],
            )
            return

        if project_id == 94101 and path.endswith("/merge_requests/42/changes"):
            self.send_json(200, {"changes": [PROPOSAL_DIFF]})
            return

        if project_id == 94101 and path.endswith("/repository/branches"):
            self.send_json(
                200,
                [
                    {"name": "main"},
                    {"name": MERGE_REQUEST_BRANCH},
                    {
                        "name": PROPOSAL_BRANCH,
                        "web_url": "https://gitlab.example.test/demo/knowledge-vault/-/tree/" + PROPOSAL_BRANCH,
                        "commit": {
                            "author_name": "demo-admin",
                            "created_at": "2026-12-18T12:00:00Z",
                        },
                    },
                ],
            )
            return

        if project_id == 94101 and path.endswith("/repository/compare"):
            self.send_json(200, {"diffs": [PROPOSAL_DIFF]})
            return

        if project_id == 94102 and path.endswith("/repository/branches"):
            self.send_json(200, [{"name": "main"}, {"name": "develop"}])
            return

        if project_id in (94101, 94102) and path.endswith("/repository/tree"):
            files = [
                "README.md",
                "CHANGELOG.md",
                "docs/checkout-flow.md",
                "src/main/java/dev/lumenpay/CheckoutService.java",
            ]
            self.send_json(
                200,
                [
                    {"id": f"demo-{index}", "name": item.rsplit("/", 1)[-1],
                     "path": item, "type": "blob", "mode": "100644"}
                    for index, item in enumerate(files)
                ],
            )
            return

        self.send_json(404, {"message": "Not found"})

    def do_POST(self):
        self.send_json(404, {"message": "Not found"})

    def authorized(self):
        expected = os.environ.get("LOCAL_DEMO_GITLAB_TOKEN", "glpat-local-demo-token")
        return bool(expected) and self.headers.get("PRIVATE-TOKEN") == expected

    def send_json(self, status, value, headers=None):
        body = json.dumps(value).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        for name, header_value in (headers or {}).items():
            self.send_header(name, header_value)
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, _format, *_args):
        return


def main():
    ThreadingHTTPServer(("0.0.0.0", 8080), Handler).serve_forever()


if __name__ == "__main__":
    main()
