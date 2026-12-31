# Theta HAPI Plugin (`io.github.bytejuno.theta.plugin.hapi`)

Theta API Level 2 code plugin bridging remote **HAPI** coding-agent hubs (Claude Code, Codex, Agy, Gemini, etc.) into Theta with an official-companion-app-parity native Compose experience.

将远程 **HAPI** 编程代理中枢（Claude Code、Codex、Agy、Gemini 等）深度接入 Theta，原生复刻 HAPI 官方 App 的核心交互体验，并自动适配 Theta 的 Miuix / Material 3 主题。

## Highlights (v0.7.0)

- **Real-time SSE Streaming (`GET /api/events`)** — sticky `Last-Event-ID`, exponential backoff, visibility reporting, and automatic polling fallback when disconnected.
- **Official-App Chat Chrome & Rich Timeline** — centered session switcher pill with vector agent flavor icons, unified `⚙` + `⋯` glass capsule, context usage pill (`%`), paired tool call cards, thinking pulse (`Considering…`), and centered agent event chips.
- **Tool Details Sheet** — inspect full input, exit code, horizontally scrollable monospace output, inline colored diffs for `Edit`/`Write`, copy buttons, and `< 1 / N >` tool paging.
- **Files & Git Diff Inspector** — 3-tab hub (`Changes` | `Browse` | `Search`), grouped `Staged` / `Unstaged` lists with `+add -del` & status badges (`A`/`M`/`D`/`?`/`R`), unified line-numbered colored diff viewer, and full UTF-8 file viewer.
- **Composer Cabin** — `+` quick actions (Files & Git, `/` commands, Queue/Steer mode, Web/Terminal), Scratchlist drawer, Scheduled Send picker (`+15m`/`+1h`/`+3h`/`Tomorrow 09:00`), `/` & `$` autocomplete popup, Queued Messages bar (`Steer` / `Cancel`), and circular `↑` Send / `■` Stop button.
- **Interactive Approvals & Questions** — `Allow` / `Allow for session` / `Deny` / `Abort` banners plus structured `AskUserQuestion` / `request_user_input` forms.
- **Session Hub & Config** — official deterministic sorting (`globalPinned > pinned > lastUserMessageAt`), search & filters, runner directory browser, `Simple` vs `Worktree` spawn, dynamic agent availability, permission mode, model catalog, reasoning effort, rename, pin, archive, reopen (following superseded session IDs), and delete.
- **9 AI Agent Tools** callable from Theta chat:
  - `hapi_list_machines`
  - `hapi_list_sessions`
  - `hapi_read_session`
  - `hapi_create_session`
  - `hapi_send_message`
  - `hapi_respond_permission`
  - `hapi_abort_session`
  - `hapi_git_diff` *(new in v0.7.0)*
  - `hapi_manage_session` *(new in v0.7.0)*

## Clean-Room & Platform Adaptation Notes

- Written cleanly from scratch against HAPI's documented client contract under **MITNC-1.0** (no source code copied from AGPL-3.0 upstream).
- **Zero extra runtime dependencies** — uses only `HttpURLConnection`, `java.util.Base64`, Compose `Canvas` icons, Kotlinx Serialization/Coroutines, and `ThetaUi` SDK components.
- Passkeys (`auth.hapi.run`) and Google Play FCM Push Relay require the official `run.hapi.companion` signing identity & Firebase credentials, so authentication uses Theta's encrypted `PluginSecrets` Access Token + optional Tailscale Auto-Login (`/__hapi_device_login`), and live updates use SSE.
- Interactive xterm PTY terminal, voice assistant, and Work Graph remain one tap away via the embedded Web / Terminal view.

## Build & Scan

Publish `theta-sdk` locally from `ByteJuno/Theta`:

```sh
./gradlew :sdk:publishToMavenLocal
```

Test, build, and scan this plugin:

```sh
./gradlew :app:testDebugUnitTest :app:assembleRelease
```

Scan the built APK with Theta's `plugin-scanner` before distributing.

## License

[MIT + NO CLAUDE License (MITNC-1.0)](LICENSE)
