## What and why

Adds three practical translation paths for readers who cannot rely on Google Translate, plus the settings needed to make a custom LLM endpoint usable.

- **Index-Translate** — Bilibili's free, keyless public endpoint. Streams SSE, keeps the required client User-Agent, chunks long READMEs, and survives the gateway's short non-streaming timeout.
- **Baidu general text translation** — the endpoint Chinese users asked for. AppID + Secret Key, MD5 signature, complete Baidu language-code mapping, explicit unsupported-language errors, and one-request-per-second throttling.
- **OpenAI-compatible** — one provider for Zhipu GLM, OpenAI, and local OpenAI-compatible servers. Base URL is optional (defaults to `https://api.openai.com/v1`), model is required, key is optional for local servers, and it supports a custom prompt template plus `GET /models` discovery.

The translation settings now expose provider chips, credential forms, a model picker, a prompt editor, and an Android-only opt-in for insecure HTTP on trusted LANs.

Closes #1252
Closes #1246
Refs #675
Refs #859
Refs #813

## Issues

| Issue | Relation |
|---|---|
| #1252 — 在 KomiStore 中内置免费翻译接口 | Closed by the built-in Index-Translate provider. |
| #1246 — add local Chinese translation services such as Baidu | Closed by the Baidu provider. |
| #675 — Baidu/Tencent and other Chinese native APIs | Baidu is covered; Tencent is not included, so this PR only references it. |
| #859 — 添加 LLM 翻译 | Covered by the generic OpenAI-compatible provider and prompt template. |
| #813 — 希望增添翻译 AI API 调用 | Covered by the same OpenAI-compatible provider and model list. |

Related but **not** included: #1263 asks for the Microsoft Edge built-in translation route. It is intentionally left out because that route has no official, stable, publicly documented API or credential-issuance path. Relying on an undocumented/private endpoint would be brittle for users and costly to maintain, so this PR adds the supported Index-Translate, Baidu and OpenAI-compatible paths instead.

## What changed

### Providers

| Provider | Auth | Notes |
|---|---|---|
| Index-Translate | None | Free public endpoint; streaming; 2,000-character chunks |
| Baidu general | AppID + Secret Key | MD5 `appid+q+salt+secret`; Baidu language codes; QPS 1 throttle |
| OpenAI-compatible | Base URL + model + optional key | Zhipu, OpenAI, local; prompt template; `/models`; SSE or JSON |

### Settings and reliability

- Provider selection no longer activates a provider with unsaved credentials: tapping a configured chip persists the current form first.
- Model list results are cleared when the URL/key changes; an in-flight request is cancelled and ignored if the endpoint changed.
- The translation cache key includes the provider and the OpenAI base URL/model/prompt fingerprint, so a prompt or provider change is not answered from an old cache entry.
- LLM responses with `finish_reason: length` fail explicitly instead of silently returning half a translation.
- OpenAI-compatible requests use a 180-second request timeout to leave room for streamed generation.
- Android exposes an explicit **Allow insecure HTTP** switch, off by default. It is required for `http://` LAN servers; the help text warns that it opens cleartext app-wide.
- OpenAI-compatible LAN hosts are registered with the Android 17 local-network permission flow.
- Index-Translate now discloses that README text goes to Bilibili's public endpoint.
- Prompt text keeps user-authored indentation and trailing newlines.

### Notes for the reviewer

- Baidu here is the **general** translation API (AppID + Secret Key). The newer Baidu LLM API that uses an API Key is a separate product and is not part of this PR.
- Edge is not included for the reason above: there is no formal, stable way to obtain that interface. This is a deliberate scope decision, not an oversight.
- The Android cleartext change is the most security-sensitive part: it is global at the OS level, gated in the app by the default-off switch. The Desktop app is unaffected.
- The `max_tokens` request field is intentionally not sent because gateway support varies; truncation is detected through `finish_reason` instead.
- Only English and Simplified Chinese strings were added. The other 12 locales still fall back to English, to be filled in a follow-up.

## How it was tested

- [x] Ran `./gradlew spotlessApply`, `spotlessCheck`, `detekt`, and the relevant `jvmTest` tasks; all passed.
- [x] Built `:androidApp:assembleDebug` and `:androidApp:assembleRelease` on the clean PR branch.
- [x] Tried it on an Android 16 tablet with the Godot README:
  - Index-Translate returned Chinese.
  - Baidu returned Chinese after the QPS throttle fix.
  - A custom OpenAI-compatible endpoint (`mimo-v2.6-flash`) returned Chinese with no `null` artifacts.
- [ ] Screenshots or a recording are attached (UI-only checkbox; the settings screens were verified on device but not uploaded here).

Not tested: Android 17 hardware for the `ACCESS_LOCAL_NETWORK` prompt and the insecure-HTTP switch. The permission flow and the cleartext configuration compile, but that OS path still needs a device running Android 17.
