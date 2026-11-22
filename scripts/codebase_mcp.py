#!/usr/bin/env python3
"""Read-only, bounded MCP tools for searching one local source tree."""

from __future__ import annotations

import json
import os
import subprocess
import sys
from pathlib import Path
from typing import Any


ROOT = Path(sys.argv[1]).resolve()
RG = os.environ.get("RG_PATH", "rg")
MAX_RESULTS = 100
MAX_OUTPUT = 24_000
MAX_READ_BYTES = 128_000


def within_root(value: str) -> Path:
    path = (ROOT / value).resolve()
    if path != ROOT and ROOT not in path.parents:
        raise ValueError("Path is outside the configured workspace")
    return path


def run_rg(args: list[str]) -> str:
    result = subprocess.run(
        [RG, "--encoding", "utf-8", *args], cwd=ROOT, capture_output=True, text=True, encoding="utf-8",
        errors="replace", timeout=20, check=False,
    )
    if result.returncode not in (0, 1):
        raise RuntimeError(result.stderr.strip() or f"rg exited with {result.returncode}")
    return result.stdout[:MAX_OUTPUT]


TOOLS = [
    {
        "name": "search_code",
        "description": "Search workspace text with ripgrep. Output is capped at 100 matches and 24 KB. Respects .gitignore.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "query": {"type": "string", "description": "Literal text or regular expression"},
                "glob": {"type": "string", "description": "Optional ripgrep glob, for example *.java"},
                "regex": {"type": "boolean", "default": False},
                "case_sensitive": {"type": "boolean", "default": False},
                "max_matches": {"type": "integer", "minimum": 1, "maximum": MAX_RESULTS, "default": 50},
            },
            "required": ["query"],
        },
    },
    {
        "name": "list_files",
        "description": "List workspace files using ripgrep; optional glob narrows the paths. Capped at 500 paths.",
        "inputSchema": {
            "type": "object",
            "properties": {"glob": {"type": "string"}},
        },
    },
    {
        "name": "read_file",
        "description": "Read a UTF-8 text file inside the configured workspace, capped at 128 KB.",
        "inputSchema": {
            "type": "object",
            "properties": {"path": {"type": "string"}},
            "required": ["path"],
        },
    },
]


def call_tool(name: str, args: dict[str, Any]) -> str:
    if name == "search_code":
        query = str(args["query"])
        if not query:
            raise ValueError("query cannot be empty")
        limit = max(1, min(int(args.get("max_matches", 50)), MAX_RESULTS))
        rg_args = ["--line-number", "--no-heading", "--color", "never", "--max-count", str(limit)]
        if not args.get("regex", False):
            rg_args.append("--fixed-strings")
        if not args.get("case_sensitive", False):
            rg_args.append("--ignore-case")
        if args.get("glob"):
            rg_args.extend(["--glob", str(args["glob"])])
        rg_args.extend(["--", query, "."])
        output = run_rg(rg_args)
        matches = output.splitlines()[:limit]
        return "\n".join(matches) if matches else "No matches."
    if name == "list_files":
        rg_args = ["--files", "--hidden", "--glob", "!.git/**"]
        if args.get("glob"):
            rg_args.extend(["--glob", str(args["glob"])])
        output = run_rg(rg_args)
        return "\n".join(output.splitlines()[:500]) or "No files found."
    if name == "read_file":
        path = within_root(str(args["path"]))
        if not path.is_file():
            raise ValueError("Path is not a file")
        if path.stat().st_size > MAX_READ_BYTES:
            raise ValueError(f"File exceeds the {MAX_READ_BYTES}-byte read limit")
        with path.open('rb') as stream:
            data = stream.read(MAX_READ_BYTES)
        return data.decode("utf-8", errors="replace")
    raise ValueError(f"Unknown tool: {name}")


def send(message: dict[str, Any]) -> None:
    sys.stdout.write(json.dumps(message, ensure_ascii=False, separators=(",", ":")) + "\n")
    sys.stdout.flush()


def main() -> None:
    for line in sys.stdin:
        try:
            request = json.loads(line)
            method = request.get("method")
            request_id = request.get("id")
            if method == "initialize":
                send({
                    "jsonrpc": "2.0", "id": request_id,
                    "result": {
                        "protocolVersion": request.get("params", {}).get("protocolVersion", "2025-03-26"),
                        "capabilities": {"tools": {}},
                        "serverInfo": {"name": "workspace-code-search", "version": "1.0.0"},
                    },
                })
            elif method == "notifications/initialized":
                continue
            elif method == "tools/list":
                send({"jsonrpc": "2.0", "id": request_id, "result": {"tools": TOOLS}})
            elif method == "tools/call":
                params = request.get("params", {})
                try:
                    content = call_tool(params.get("name", ""), params.get("arguments", {}))
                    send({"jsonrpc": "2.0", "id": request_id, "result": {"content": [{"type": "text", "text": content}]}})
                except Exception as exc:
                    send({"jsonrpc": "2.0", "id": request_id, "result": {"isError": True, "content": [{"type": "text", "text": str(exc)}]}})
            elif request_id is not None:
                send({"jsonrpc": "2.0", "id": request_id, "error": {"code": -32601, "message": f"Unknown method: {method}"}})
        except Exception as exc:
            send({"jsonrpc": "2.0", "id": None, "error": {"code": -32700, "message": str(exc)}})


if __name__ == "__main__":
    main()
