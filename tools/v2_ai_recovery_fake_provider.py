from __future__ import annotations

import argparse
from contextlib import closing
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import sqlite3
import threading
import time


ALLOWED = {"success", "stall", "timeout", "server_5xx", "permanent", "blank"}
REPORT = b"synthetic recovery report"


class State:
    def __init__(self, path: Path) -> None:
        self.path = path
        self.lock = threading.Lock()
        self.release = threading.Event()
        with closing(self.connect()) as db:
            db.execute("PRAGMA journal_mode=WAL")
            db.execute("PRAGMA synchronous=FULL")
            db.execute("PRAGMA busy_timeout=5000")
            db.execute("CREATE TABLE IF NOT EXISTS queue (position INTEGER PRIMARY KEY, outcome TEXT NOT NULL)")
            db.execute("""
                CREATE TABLE IF NOT EXISTS calls (
                    call_no INTEGER PRIMARY KEY AUTOINCREMENT,
                    outcome TEXT NOT NULL,
                    lifecycle TEXT NOT NULL
                )
            """)
            db.commit()

    def connect(self) -> sqlite3.Connection:
        return sqlite3.connect(self.path, timeout=5, isolation_level="IMMEDIATE")

    def configure(self, outcomes: list[str]) -> None:
        if not outcomes or any(value not in ALLOWED for value in outcomes):
            raise ValueError("invalid outcome sequence")
        with self.lock, closing(self.connect()) as db:
            start = db.execute("SELECT COALESCE(max(position), 0) FROM queue").fetchone()[0]
            db.executemany(
                "INSERT INTO queue(position, outcome) VALUES (?, ?)",
                [(start + index + 1, value) for index, value in enumerate(outcomes)],
            )
            db.commit()

    def start_call(self) -> tuple[int, str]:
        with self.lock, closing(self.connect()) as db:
            consumed = db.execute("SELECT count(*) FROM calls").fetchone()[0]
            row = db.execute(
                "SELECT outcome FROM queue ORDER BY position LIMIT 1 OFFSET ?", (consumed,)
            ).fetchone()
            outcome = row[0] if row else "permanent"
            cursor = db.execute(
                "INSERT INTO calls(outcome, lifecycle) VALUES (?, 'ACTIVE') RETURNING call_no",
                (outcome,),
            ).fetchone()[0]
            db.commit()
            return cursor, outcome

    def finish(self, call_no: int, lifecycle: str) -> None:
        with self.lock, closing(self.connect()) as db:
            db.execute("UPDATE calls SET lifecycle=? WHERE call_no=?", (lifecycle, call_no))
            db.commit()

    def snapshot(self) -> dict[str, object]:
        with self.lock, closing(self.connect()) as db:
            rows = db.execute(
                "SELECT call_no, outcome, lifecycle FROM calls ORDER BY call_no"
            ).fetchall()
            queued = db.execute("SELECT count(*) FROM queue").fetchone()[0]
        return {
            "schema_version": 1,
            "queued": queued,
            "started": len(rows),
            "active": sum(row[2] == "ACTIVE" for row in rows),
            "completed": sum(row[2] == "COMPLETED" for row in rows),
            "connection_closed": sum(row[2] == "CONNECTION_CLOSED" for row in rows),
            "calls": [
                {"call_no": row[0], "scenario": row[1], "lifecycle": row[2]}
                for row in rows
            ],
        }

    def checkpoint(self) -> None:
        with self.lock, closing(self.connect()) as db:
            db.execute("PRAGMA wal_checkpoint(TRUNCATE)").fetchall()


class Handler(BaseHTTPRequestHandler):
    state: State

    def log_message(self, format: str, *args: object) -> None:
        return

    def json_body(self) -> object:
        length = int(self.headers.get("Content-Length", "0"))
        if length > 4096:
            raise ValueError("control body too large")
        return json.loads(self.rfile.read(length) or b"{}")

    def send_json(self, status: int, value: object) -> None:
        body = json.dumps(value, sort_keys=True, separators=(",", ":")).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self) -> None:
        if self.path == "/state":
            self.send_json(200, self.state.snapshot())
        else:
            self.send_error(404)

    def do_POST(self) -> None:
        if self.path == "/configure":
            payload = self.json_body()
            self.state.configure(payload["outcomes"])
            self.send_json(200, {"configured": len(payload["outcomes"])})
            return
        if self.path == "/release":
            self.state.release.set()
            self.send_json(200, {"released": True})
            return
        if self.path == "/checkpoint":
            self.state.checkpoint()
            self.send_json(200, {"checkpointed": True})
            return
        if self.path != "/generate":
            self.send_error(404)
            return
        call_no, outcome = self.state.start_call()
        try:
            if outcome == "stall":
                self.state.release.wait(60)
            elif outcome == "timeout":
                time.sleep(3)
            status = {"server_5xx": 503, "permanent": 400}.get(outcome, 200)
            body = b"" if outcome == "blank" else REPORT
            self.send_response(status)
            self.send_header("Content-Type", "text/plain")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            self.state.finish(call_no, "COMPLETED")
        except (BrokenPipeError, ConnectionResetError):
            self.state.finish(call_no, "CONNECTION_CLOSED")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--state", type=Path, required=True)
    parser.add_argument("--port", type=int, default=0)
    args = parser.parse_args()
    args.state.parent.mkdir(parents=True, exist_ok=True)
    Handler.state = State(args.state)
    server = ThreadingHTTPServer(("127.0.0.1", args.port), Handler)
    print(server.server_port, flush=True)
    try:
        server.serve_forever()
    finally:
        server.server_close()
        Handler.state.checkpoint()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
