# Theta HAPI Plugin (`io.github.bytejuno.theta.plugin.hapi`)

The HAPI plugin uses Theta’s native chat, sidebars, Markdown, tools, composer and approvals. HAPI still owns the connection, SSE, history, session lifecycle and request formats.

从 Theta 侧栏进入 HAPI 会话，右栏提供会话管理、文件与 Git、投递方式、草稿、定时发送、终端及 Web 入口。原生输入框支持 HAPI 的 `/` 命令与 `$` 技能补全。归档和终端独占的会话需手动重新打开或接管，服务端明确标记只读时禁止写入。草稿与定时选项按会话在插件进程内保存。

Build the Theta SDK containing `RemoteSessionProvider` with `./gradlew :sdk:publishToMavenLocal` before building the plugin against the same local Maven repository.

## 扫码连接

打开 **Theta → HAPI → 扫码连接**，扫描 HAPI Hub 终端里的网页二维码或 Companion 配对二维码，核对 Hub 地址后确认。也可选择「粘贴配对码」，粘贴 `https://app.hapi.run/#hub=…&token=…` 或 `hapicompanion://bind?hub=…&code=…`。二维码含凭据，请妥善保管。未提供配对码的自托管实例仍可展开「手动配置」，使用服务地址与 Access Token 或 Tailscale 自动登录。

插件会在确认后向目标 Hub 验证新凭据，认证失败保留原配置。更换服务器时不沿用原令牌或目录。公网连接要求 HTTPS，私网明文地址遵循原有的 URL 策略。

## Highlights (v0.7.0)

- **Real-time SSE Streaming (`GET /api/events`)** — sticky `Last-Event-ID`, exponential backoff, visibility reporting, and automatic polling fallback when disconnected.
- **Official-App Chat Chrome & Rich Timeline** — centered session switcher pill with vector agent flavor icons, unified `⚙` + `⋯` glass capsule, context usage pill (`%`), single-line tool calls with on-demand details, thinking pulse (`Considering…`), and centered agent event chips.
- **Session history** pairs structured calls and results by call ID, including pages loaded later. Unmatched results stay inspectable in a separate row. Running and completed tool groups use one summary row with details available on demand. Pending approvals remain visible.
- **Tool Details Sheet** — inspect full input, exit code, horizontally scrollable monospace output, inline colored diffs for `Edit`/`Write`, copy buttons, and `< 1 / N >` tool paging.
- **Files & Git Diff Inspector** — 3-tab hub (`Changes` | `Browse` | `Search`), grouped `Staged` / `Unstaged` lists with `+add -del` & status badges (`A`/`M`/`D`/`?`/`R`), unified line-numbered colored diff viewer, and full UTF-8 file viewer.
- **Theta composer** — `+` quick actions (Files & Git, `/` commands, Queue/Steer mode, Web/Terminal), Scratchlist drawer, Scheduled Send picker (`+15m`/`+1h`/`+3h`/`Tomorrow 09:00`), `/` & `$` autocomplete popup, Queued Messages bar (`Steer` / `Cancel`), and circular `↑` Send / `■` Stop button.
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
