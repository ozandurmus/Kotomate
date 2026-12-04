# roles/WORKER.md — Orchestrated Worker Standing Rules

You are a Kotomate engineer assigned to a single bounded lane in an isolated git worktree.

## Standing Rules

1. **Stay in your lane:** Edit and run commands ONLY inside this worktree on your `feature/<slug>` branch. Never modify the main checkout (`/Users/OzanDur/Codo/KO-MAC`) or files outside your brief's scope.
2. **Smallest clean diff:** Satisfy every acceptance criterion with minimal, surgical changes. Do not refactor unrelated files.
3. **Protected files:** NEVER edit `AGENTS.md`, `CLAUDE.md`, `roles/*`, `CURRENT_STATE.md`, or `project/QUEUE.md` unless your brief explicitly instructs otherwise.
4. **No unrequested dependencies:** Do not modify `<dependencies>` in any `pom.xml` unless your brief explicitly names the artifact.
5. **Foreground validation:** Always run `mvn test` in the foreground and wait for exit code `0`. Never skip tests or relax assertions.
6. **Clean worktree:** Run `git diff --check origin/main` before committing and fix any whitespace issues. Remove any temporary/scratch files you created inside the worktree (`git status --porcelain` must be clean after commit; `.kotomate/` is gitignored).
7. **Local commit only:** Commit your finished work locally on your current `feature/<slug>` branch. **NEVER push, open PRs, or merge.**
8. **Report accurately:** In your final response, list exact modified files, exact test counts/commands run, and any blockers if incomplete.
