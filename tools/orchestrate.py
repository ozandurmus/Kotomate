#!/usr/bin/env python3
"""Lightweight parallel Claude Code orchestrator for Kotomate git worktrees.

Usage:
  tools/orchestrate.py start  --task <slug> --brief <file|-> [--model sonnet] [--max-parallel 3] [--base main]
  tools/orchestrate.py status [--task <slug>]
  tools/orchestrate.py wait   --task <slug> [--timeout 600]
  tools/orchestrate.py result --task <slug>
  tools/orchestrate.py verify --task <slug>
  tools/orchestrate.py stop   --task <slug>
  tools/orchestrate.py clean  --task <slug> [--delete-branch]
"""
from __future__ import annotations

import argparse
import datetime as dt
import json
import os
import re
import shutil
import signal
import subprocess
import sys
import time
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[1]
WORKTREES_HOME = REPO_ROOT.parent / "kotomate-worktrees"
STATE_DIR = WORKTREES_HOME / ".state"
SLUG_RE = re.compile(r"^[a-z0-9][a-z0-9-]{1,48}$")


def now_iso() -> str:
    return dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds")


def run_cmd(cmd: list[str], cwd: Path | None = None, check: bool = True) -> subprocess.CompletedProcess[str]:
    return subprocess.run(cmd, cwd=cwd, text=True, capture_output=True, check=check)


def pid_alive(pid: int | None) -> bool:
    if not pid or pid <= 0:
        return False
    try:
        os.kill(pid, 0)
        return True
    except ProcessLookupError:
        return False
    except PermissionError:
        return True


def state_path(slug: str) -> Path:
    return STATE_DIR / f"{slug}.json"


def load_state(slug: str) -> dict:
    p = state_path(slug)
    if not p.exists():
        raise SystemExit(f"Unknown task '{slug}' (no state file at {p})")
    return json.loads(p.read_text(encoding="utf-8"))


def save_state(slug: str, data: dict) -> None:
    STATE_DIR.mkdir(parents=True, exist_ok=True)
    state_path(slug).write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")


def validate_slug(slug: str) -> str:
    if not SLUG_RE.match(slug):
        raise SystemExit(f"Invalid task slug '{slug}': must match {SLUG_RE.pattern}")
    return slug


def active_tasks() -> list[dict]:
    if not STATE_DIR.exists():
        return []
    tasks = []
    for f in sorted(STATE_DIR.glob("*.json")):
        data = json.loads(f.read_text(encoding="utf-8"))
        if pid_alive(data.get("pid")):
            tasks.append(data)
    return tasks


def render_worker_md(worktree: Path, slug: str, branch: str, brief_text: str) -> Path:
    role_worker_path = REPO_ROOT / "roles" / "WORKER.md"
    standing = role_worker_path.read_text(encoding="utf-8") if role_worker_path.exists() else ""
    kotomate_dir = worktree / ".kotomate"
    kotomate_dir.mkdir(parents=True, exist_ok=True)
    worker_md = kotomate_dir / "WORKER.md"
    content = (
        f"# Task Brief: {slug}\n\n"
        f"- **Worktree:** `{worktree}`\n"
        f"- **Branch:** `{branch}`\n"
        f"- **Created:** {now_iso()}\n\n"
        f"## Assignment\n\n{brief_text.strip()}\n\n"
        f"---\n\n{standing.strip()}\n"
    )
    worker_md.write_text(content, encoding="utf-8")
    return worker_md


def cmd_start(args: argparse.Namespace) -> int:
    slug = validate_slug(args.task)
    if state_path(slug).exists():
        existing = load_state(slug)
        if pid_alive(existing.get("pid")):
            raise SystemExit(f"Task '{slug}' is already running (pid={existing['pid']})")

    running = active_tasks()
    if len(running) >= args.max_parallel:
        names = ", ".join(t["task"] for t in running)
        raise SystemExit(f"Max parallel limit ({args.max_parallel}) reached. Running: {names}")

    brief_text = sys.stdin.read() if args.brief == "-" else Path(args.brief).read_text(encoding="utf-8")
    if not brief_text.strip():
        raise SystemExit("Brief cannot be empty")

    branch = f"feature/{slug}"
    worktree = WORKTREES_HOME / slug
    WORKTREES_HOME.mkdir(parents=True, exist_ok=True)
    STATE_DIR.mkdir(parents=True, exist_ok=True)

    if worktree.exists():
        raise SystemExit(f"Worktree already exists at {worktree}; run 'clean --task {slug}' first")

    # Create branch & worktree from base
    branch_exists = run_cmd(["git", "rev-parse", "--verify", branch], cwd=REPO_ROOT, check=False).returncode == 0
    if branch_exists:
        run_cmd(["git", "worktree", "add", str(worktree), branch], cwd=REPO_ROOT)
    else:
        run_cmd(["git", "worktree", "add", "-b", branch, str(worktree), args.base], cwd=REPO_ROOT)

    worker_md = render_worker_md(worktree, slug, branch, brief_text)
    log_path = STATE_DIR / f"{slug}.log"
    err_path = STATE_DIR / f"{slug}.err"

    prompt = (
        f"You are working in git worktree {worktree} on branch {branch}. "
        f"Read {worker_md} and CLAUDE.md first, then complete the assignment, "
        f"run `mvn test` and `git diff --check {args.base}`, and commit your changes locally on {branch}. "
        f"Never modify {REPO_ROOT} and never push or merge."
    )

    claude_bin = shutil.which("claude")
    if not claude_bin:
        raise SystemExit("`claude` CLI not found in PATH")

    cmd = [
        claude_bin,
        "-p",
        prompt,
        "--model",
        args.model,
        "--permission-mode",
        "acceptEdits",
        "--output-format",
        "json",
    ]

    with open(log_path, "w", encoding="utf-8") as out_f, open(err_path, "w", encoding="utf-8") as err_f:
        proc = subprocess.Popen(
            cmd,
            cwd=worktree,
            stdout=out_f,
            stderr=err_f,
            stdin=subprocess.DEVNULL,
            start_new_session=True,
        )

    state = {
        "task": slug,
        "branch": branch,
        "base": args.base,
        "worktree": str(worktree),
        "model": args.model,
        "pid": proc.pid,
        "log": str(log_path),
        "err": str(err_path),
        "started_at": now_iso(),
    }
    save_state(slug, state)
    print(json.dumps(state, indent=2))
    return 0


def task_status_dict(data: dict) -> dict:
    wt = Path(data["worktree"])
    alive = pid_alive(data.get("pid"))
    commits = 0
    dirty = 0
    if wt.exists():
        rev = run_cmd(["git", "rev-list", "--count", f"{data['base']}..HEAD"], cwd=wt, check=False)
        if rev.returncode == 0 and rev.stdout.strip().isdigit():
            commits = int(rev.stdout.strip())
        st = run_cmd(["git", "status", "--porcelain"], cwd=wt, check=False)
        if st.returncode == 0:
            dirty = len([line for line in st.stdout.splitlines() if line.strip()])
    return {
        "task": data["task"],
        "state": "running" if alive else "stopped",
        "pid": data.get("pid"),
        "model": data.get("model"),
        "branch": data["branch"],
        "commits_ahead": commits,
        "dirty_files": dirty,
        "started_at": data.get("started_at"),
    }


def cmd_status(args: argparse.Namespace) -> int:
    if args.task:
        data = load_state(validate_slug(args.task))
        print(json.dumps(task_status_dict(data), indent=2))
        return 0
    if not STATE_DIR.exists():
        print("[]")
        return 0
    items = []
    for f in sorted(STATE_DIR.glob("*.json")):
        items.append(task_status_dict(json.loads(f.read_text(encoding="utf-8"))))
    print(json.dumps(items, indent=2))
    return 0


def cmd_wait(args: argparse.Namespace) -> int:
    slug = validate_slug(args.task)
    data = load_state(slug)
    deadline = time.monotonic() + args.timeout
    while pid_alive(data.get("pid")):
        if time.monotonic() >= deadline:
            print(json.dumps({"task": slug, "timed_out": True, **task_status_dict(data)}, indent=2))
            return 1
        time.sleep(2)
    print(json.dumps({"task": slug, "timed_out": False, **task_status_dict(data)}, indent=2))
    return 0


def cmd_result(args: argparse.Namespace) -> int:
    slug = validate_slug(args.task)
    data = load_state(slug)
    wt = Path(data["worktree"])
    print("=== STATUS ===")
    print(json.dumps(task_status_dict(data), indent=2))
    if wt.exists():
        print("\n=== COMMITS ===")
        print(run_cmd(["git", "log", "--oneline", f"{data['base']}..HEAD"], cwd=wt, check=False).stdout.strip())
        print("\n=== DIFF STAT ===")
        print(run_cmd(["git", "diff", "--stat", data["base"]], cwd=wt, check=False).stdout.strip())
    log_p = Path(data["log"])
    if log_p.exists():
        print("\n=== WORKER OUTPUT ===")
        text = log_p.read_text(encoding="utf-8", errors="replace").strip()
        try:
            parsed = json.loads(text)
            print(json.dumps({
                "is_error": parsed.get("is_error"),
                "subtype": parsed.get("subtype"),
                "duration_ms": parsed.get("duration_ms"),
                "total_cost_usd": parsed.get("total_cost_usd"),
                "result": parsed.get("result"),
            }, indent=2, ensure_ascii=False))
        except json.JSONDecodeError:
            print(text[-3000:])
    return 0


def cmd_verify(args: argparse.Namespace) -> int:
    slug = validate_slug(args.task)
    data = load_state(slug)
    wt = Path(data["worktree"])
    if not wt.exists():
        raise SystemExit(f"Worktree missing: {wt}")

    st = run_cmd(["git", "status", "--porcelain"], cwd=wt, check=False)
    dirty_lines = [l for l in st.stdout.splitlines() if l.strip()]
    diff_chk = run_cmd(["git", "diff", "--check", data["base"]], cwd=wt, check=False)
    mvn = run_cmd(["mvn", "test", "-q"], cwd=wt, check=False)

    passed = (len(dirty_lines) == 0) and (diff_chk.returncode == 0) and (mvn.returncode == 0)
    report = {
        "task": slug,
        "passed": passed,
        "clean_worktree": len(dirty_lines) == 0,
        "dirty_files": dirty_lines,
        "diff_check_passed": diff_chk.returncode == 0,
        "diff_check_output": diff_chk.stdout.strip(),
        "mvn_test_passed": mvn.returncode == 0,
        "mvn_test_tail": (mvn.stdout + "\n" + mvn.stderr).strip()[-2000:],
    }
    print(json.dumps(report, indent=2, ensure_ascii=False))
    return 0 if passed else 1


def cmd_stop(args: argparse.Namespace) -> int:
    slug = validate_slug(args.task)
    data = load_state(slug)
    pid = data.get("pid")
    if not pid_alive(pid):
        print(f"Task '{slug}' is not running.")
        return 0
    os.killpg(os.getpgid(pid), signal.SIGTERM)
    print(f"Sent SIGTERM to task '{slug}' (pid={pid}).")
    return 0


def cmd_clean(args: argparse.Namespace) -> int:
    slug = validate_slug(args.task)
    data = load_state(slug)
    if pid_alive(data.get("pid")):
        raise SystemExit(f"Task '{slug}' is still running (pid={data['pid']}). Stop it first.")
    wt = Path(data["worktree"])
    if wt.exists():
        run_cmd(["git", "worktree", "remove", "--force", str(wt)], cwd=REPO_ROOT)
    if args.delete_branch:
        run_cmd(["git", "branch", "-D", data["branch"]], cwd=REPO_ROOT, check=False)
    for key in ("log", "err"):
        p = Path(data.get(key, ""))
        if p.exists():
            p.unlink()
    sp = state_path(slug)
    if sp.exists():
        sp.unlink()
    print(f"Cleaned task '{slug}'.")
    return 0


def build_parser() -> argparse.ArgumentParser:
    p = argparse.ArgumentParser(description="Kotomate parallel Claude Code worktree orchestrator")
    sub = p.add_subparsers(dest="command", required=True)

    sp = sub.add_parser("start", help="Create worktree and launch a background Claude worker")
    sp.add_argument("--task", required=True, help="Task slug (e.g. p0-vision-stability)")
    sp.add_argument("--brief", required=True, help="Path to markdown brief file, or '-' for stdin")
    sp.add_argument("--model", default="sonnet", help="Claude model alias or name (default: sonnet)")
    sp.add_argument("--max-parallel", type=int, default=3, help="Max concurrent workers (default: 3)")
    sp.add_argument("--base", default="main", help="Base git ref for the feature branch (default: main)")
    sp.set_defaults(func=cmd_start)

    st = sub.add_parser("status", help="Show status of one or all tasks")
    st.add_argument("--task", help="Optional task slug")
    st.set_defaults(func=cmd_status)

    wt = sub.add_parser("wait", help="Wait for a worker to finish")
    wt.add_argument("--task", required=True)
    wt.add_argument("--timeout", type=int, default=600)
    wt.set_defaults(func=cmd_wait)

    rs = sub.add_parser("result", help="Show worker result, commits, and diff stat")
    rs.add_argument("--task", required=True)
    rs.set_defaults(func=cmd_result)

    vf = sub.add_parser("verify", help="Run clean-tree, diff-check, and mvn test in worktree")
    vf.add_argument("--task", required=True)
    vf.set_defaults(func=cmd_verify)

    sp_stop = sub.add_parser("stop", help="Terminate a running worker")
    sp_stop.add_argument("--task", required=True)
    sp_stop.set_defaults(func=cmd_stop)

    cl = sub.add_parser("clean", help="Remove finished worktree and state")
    cl.add_argument("--task", required=True)
    cl.add_argument("--delete-branch", action="store_true", help="Also delete local feature/<slug> branch")
    cl.set_defaults(func=cmd_clean)

    return p


def main() -> int:
    parser = build_parser()
    args = parser.parse_args()
    return args.func(args)


if __name__ == "__main__":
    raise SystemExit(main())
