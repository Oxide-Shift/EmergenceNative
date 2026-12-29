# How a version is made

## Branches

| Branch | What it holds | Who changes it |
| --- | --- | --- |
| `main` | Exactly what players have. Every commit is a released version with a tag, such as `v0.8.0`. | Only a finished release or hotfix is merged in. |
| `develop` | The next version, being put together. | Finished, tested pieces are merged in. |
| `feat/<name>`, `fix/<name>` | One piece of work each. | Whoever is working on it. Deleted after the merge. |
| `release/<version>` | The next version during its last days. | Fixes only, nothing new. |
| `hotfix/<version>` | An emergency fix, started from `main`. | Merged into `main` and `develop`. |

On GitHub you see `main`. We keep `develop` and the branches for single pieces on our side until a version is finished, so please start pull requests from `main`. These rules start with 0.8.0.

A piece of work that does not turn out well is simply not merged. Neither `develop` nor players ever see it.

## Before a piece is merged into `develop`

1. It does one thing, and its description says what a player will notice.
2. It builds, and the checks for the part it touches pass.
3. It has run on a real device if it touches a game, the engine or the graphics driver. The description names the device.
4. Someone other than its author has read it.
5. It has a line under **Unreleased** in `CHANGELOG.md`.

## Version numbers

`0.MINOR.PATCH`, for example `0.8.1`.

- **MINOR** goes up for new features: 0.7 to 0.8. The aim is one every two to three weeks. A version ships when it is ready, not because a date has come.
- **PATCH** goes up for fixes only: 0.8.0 to 0.8.1. At most one planned fix version between two feature versions.
- **1.0** is for when all four games hold up from start to finish on the devices we list as supported.

Every build players receive has its own number, its own release on GitHub and its matching source. No two builds share a number.

## What justifies a hotfix

- A game or the app does not start for many players.
- Saves are lost or damaged.
- A crash that many players hit.
- A security or privacy problem.

Everything else waits for the next planned version.

## Making a release

1. **Freeze.** Start `release/<version>` from `develop`, two to three days ahead. From here only fixes go in.
2. **Test the exact files that will ship:** every game on each test device, the screen-size check, an update from the previous version, and saves compared before and after.
3. **Play it.** The maintainer plays the final build before it goes out.
4. **Write it down.** Move the **Unreleased** lines in `CHANGELOG.md` under the new version and date.
5. **Merge into `main` and tag it.** Merge back into `develop` too.
6. **Publish** the GitHub release and the in-app update from the same files, then compare the public downloads with them.
7. **Watch** reports for two days before starting anything big.

## Release notes

Always in this order, leaving out what is empty:

1. One or two sentences: why someone would want this version.
2. **New**
3. **Improved**
4. **Fixed**
5. **Known problems**
6. **Install**

Every line is a change a player can notice, in plain words. Speeds name the device they were measured on.
