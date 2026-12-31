#!/usr/bin/env python3
"""A deterministic OpenAI-compatible stub for the local demo stack."""

import hashlib
import json
import os
import random
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


EMBEDDING_DIMENSIONS = 1024
MODELS = [
    {"id": "local-demo-chat", "object": "model"},
    {"id": "local-demo-embedding", "object": "model"},
]


class Handler(BaseHTTPRequestHandler):
    server_version = "LocalDemoAI/1.0"

    def do_GET(self):
        if self.path == "/healthz":
            self.send_json(200, {"status": "ok"})
        elif self.path == "/v1/models" and self.authorized():
            self.send_json(200, {"object": "list", "data": MODELS})
        else:
            self.send_json(401 if not self.authorized() else 404, {"error": "Not found"})

    def do_POST(self):
        if not self.authorized():
            self.send_json(401, {"error": "Unauthorized"})
            return
        try:
            request = json.loads(self.rfile.read(int(self.headers.get("Content-Length", "0"))))
        except (ValueError, json.JSONDecodeError):
            self.send_json(400, {"error": "Invalid JSON"})
            return

        if self.path == "/v1/chat/completions":
            self.send_json(
                200,
                {
                    "id": "chatcmpl-local-demo",
                    "object": "chat.completion",
                    "choices": [
                        {
                            "index": 0,
                            "message": {
                                "role": "assistant",
                                "content": (
                                    "Lokale Demo-Antwort: Diese Ausgabe stammt aus dem "
                                    "synthetischen company-brain Testsetup."
                                ),
                            },
                            "finish_reason": "stop",
                        }
                    ],
                    "usage": {"prompt_tokens": 1, "completion_tokens": 1, "total_tokens": 2},
                },
            )
        elif self.path == "/v1/embeddings":
            inputs = request.get("input", "")
            if not isinstance(inputs, list):
                inputs = [inputs]
            self.send_json(
                200,
                {
                    "object": "list",
                    "data": [
                        {
                            "object": "embedding",
                            "index": index,
                            "embedding": self.embedding(str(value)),
                        }
                        for index, value in enumerate(inputs)
                    ],
                    "model": "local-demo-embedding",
                    "usage": {"prompt_tokens": len(inputs), "total_tokens": len(inputs)},
                },
            )
        else:
            self.send_json(404, {"error": "Not found"})

    def authorized(self):
        expected = os.environ.get("LOCAL_DEMO_AI_KEY", "local-demo-ai-key")
        return bool(expected) and self.headers.get("Authorization") == f"Bearer {expected}"

    @staticmethod
    def embedding(text):
        seed = int.from_bytes(hashlib.sha256(text.encode("utf-8")).digest()[:8], "big")
        randomizer = random.Random(seed)
        return [randomizer.uniform(-1.0, 1.0) for _ in range(EMBEDDING_DIMENSIONS)]

    def send_json(self, status, value):
        body = json.dumps(value, separators=(",", ":")).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, _format, *_args):
        return


def main():
    ThreadingHTTPServer(("0.0.0.0", 8080), Handler).serve_forever()


if __name__ == "__main__":
    main()
