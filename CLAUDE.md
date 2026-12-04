@AGENTS.md

# CLAUDE.md — Claude Code Worker Entrypoint

If you are running as an orchestrated worker in a Kotomate git worktree:

1. Read `.kotomate/WORKER.md` inside your assigned worktree root **first** (it contains your task brief, file ownership, acceptance criteria, and standing rules).
2. Read `roles/WORKER.md` and only the source/test files named in your brief.
3. Work strictly inside your assigned worktree on your `feature/<slug>` branch. Never modify the main checkout or any other worktree.
4. Implement the smallest clean diff that satisfies every acceptance criterion in your brief.
5. Run `mvn test` in the foreground (never backgrounded) and fix any failures.
6. Run `git diff --check origin/main` and confirm `git status` has no leftover scratch or untracked files.
7. Commit your changes locally on `feature/<slug>` with a clear commit message. **Never run `git push`, `gh pr`, or `git merge`.**
