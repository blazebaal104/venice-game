# GTACTV / Venice Game — repository instructions

Several AI agents may be modifying this repository concurrently. Preserve their work and keep official game updates cumulative.

## Working with concurrent changes

- Before starting a new task, fetch the remote and inspect the latest `main`. Start new branches from that revision.
- Read the current versions of the files you intend to change. Check recent commits and open pull requests for overlapping work where relevant.
- Keep changes focused on the requested task. Preserve existing behavior, features, optimizations, assets, and unrelated edits from other agents. Avoid replacing current files with older copies.
- If another agent changes a file while you are working, integrate its changes with yours. Resolve conflicts by understanding and retaining the intended behavior of both changes where compatible. If intentions genuinely conflict, explain the tradeoff to the maintainer.
- Before a pull request is merged or a change is published, fetch `main` again, incorporate intervening changes using a merge or rebase on the working branch, review the final diff against current `main`, and rerun relevant tests. Repeat the check if `main` advances during verification.
- Never force-push `main`, reset shared history, silently revert unrelated changes, or overwrite another agent's work to make a merge succeed. Use small, coherent commits and descriptive pull requests.

## Testing and releases

- Run relevant logic and regression tests and verify that the affected code compiles. Keep existing tests and add regression coverage for fixes where practical.
- Follow the maintainer's explicit testing preferences, including when to skip the Android emulator. A successful build alone does not establish visual quality, runtime behavior, or frame rate on a device.
- Official APKs and in-game updates should be built from the integrated `main` branch through the repository's existing release workflow. Do not publish APKs built from stale or unmerged branches as official updates.
- Report the commit or pull request, test outcome, and any known limitations clearly.

## Hard rules learned the hard way (2026-12-18)

- **A task is done only when it is merged into `main` and released.** Work left in an open pull request is not in the game: the in-game updater only ever gets builds of `main`. Never leave a finished PR open and never hand the maintainer an APK built from a branch or PR artifact as "the update" — the next official update will not contain it and it will look deleted.
- `main` is protected: changes go in only through a pull request whose `tests` and `build` checks pass **on a branch that is up to date with `main`**. If GitHub says the branch is behind, merge `origin/main` into it, resolve conflicts keeping both sides' intent, push, and wait for green checks again. No direct pushes, no force-pushes, no admin bypass.
- Release = merge the PR, then run `Build APK` on `main`. The publish step refuses to release anything but the current tip of `main` and lists open PRs that are NOT in the release: if your PR shows there, it is not shipped.
- One system, one agent: before starting, check open PRs (`gh pr list`) for work on the same files/feature. If another agent already rebuilds it, build on their branch or coordinate through the maintainer instead of writing a second implementation.
- When two implementations collide anyway, keep both features working; if only one engine can stay, wire the other's independent improvements into it, keep its files, and write in the PR exactly what was kept, adapted or left unwired.
