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
        "name": "Demo Knowledge Vault",
        "default_branch": "main",
    },
)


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

        if path == "/api/v4/projects/94101/repository/branches":
            self.send_json(200, [{"name": "main"}])
            return

        if path in (
            "/api/v4/projects/94101/repository/tree",
            "/api/v4/projects/demo/knowledge-vault/repository/tree",
        ):
            self.send_json(200, [])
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
