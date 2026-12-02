# AGENTS.md

> Read [DEPLOY.md](DEPLOY.md) **first** — it contains the project structure,
> technical details, and deploy steps you need before touching anything.

## Rules

1. **DEPLOY.md is the source of truth.** Structure, deploy steps, changelog.
2. **After ANY source-code change**, append a short note to DEPLOY.md:
   - Architecture / module changes → update the structure section.
   - Bug fix / new feature → append a `§7.x` changelog entry:
     `symptom → files → gotcha`. Max ~5 lines, as short as possible.
3. **Comments**:
   - Every file keeps its 1-line header comment (kdoc/comment).
   - In-code comments: 1 short line, "why"/gotcha only.
   - Delete comments that restate the code.

## Quick facts

- Package/app: `dev.tuimpv.tuimpv` / **TuiMPV** — single flavour `standard`, **arm64-v8a only**.
- Build & test: **GitHub Actions only** (`.github/workflows/ci.yml`). Do not build locally.
- Release APK signing: repo secrets `ANDROID_SIGNING_KEY_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`; keystore is restored to `app/keystore/` at build time (never committed).
- yt-dlp runtime (libpython.so, python313.zip, lib-dynload, ytdlp.zip) is downloaded & packaged by the Gradle task `prepareYtdlRuntime` at build time — binaries never live in git.
- License: GPL-3.0 (see LICENSE + NOTICE). Keep credits intact in README.
