# Oria

Oria is an experimental Android app for chatting with local models and using approved remote agents. It is a fork of [Pocket LLM](https://github.com/dineshsoudagar/local-llms-on-android) by Dinesh Soudagar; the original copyright and MIT license are retained in [LICENSE](LICENSE). Models and third-party components have their own licenses.

## What works

- Download supported models or import a compatible LiteRT-LM model, then chat locally. Device support and memory requirements vary by model.
- Interrupted model downloads can resume. Partial HTTP responses are checked against the requested byte range; supported files with pinned SHA-256 hashes are verified before installation.
- Attach documents, images and audio; available processing depends on the selected model and build variant.
- Configure OpenAI-compatible provider keys and remote agent profiles. When you approve a task, its text and assigned skills are sent to the selected provider. Keys are encrypted with Android Keystore and excluded from backup; the app does not supply keys.
- Ask multiple remote agents in parallel, or approve local-agent delegation of distinct subtasks to two to four remote agents. Remote agents do not automatically receive history or attachments and cannot use tools.
- Run a supported local agent in normal or bounded Auto mode, and approve file creation or delegation. Auto is limited to eight tool rounds and 24 tool calls per message.
- Add project folders through the Android picker for read-only browsing and local-agent access. Project tools are unavailable while web search is enabled. Access can include sensitive files; remove a project to disconnect it.
- Enable an optional local network server with browser chat and an OpenAI-compatible API. See [LAN documentation](docs/lan/README.md).

Local agent files are stored in `Downloads/PocketLLM` on Android 10 and newer, or app-specific external `Documents/PocketLLM` on Android 7–9. These existing paths and the application ID are retained for compatibility. The local agent is not a shell or a general-purpose autonomous build environment.

**Qwen4 support is experimental and available only in the GitHub ARM64 build.** Oria fetches the pinned MobiInfer v0.5.12 runtime during that build, verifies its SHA-256, and packages only the native libraries needed for text inference; F-Droid and Play builds do not include it. The Qwen4 text bundle is 43 files (about 24.12 GB) and each file is SHA-256 verified. It requires Qualcomm Hexagon HTP, about 8.2 GiB of physical RAM and roughly 7.6 GiB available at startup; the default context is 16K and the native runtime applies its device-specific maximum. The Hexagon-only weights never fall back to CPU or Vulkan. MobiInfer's additional license terms allow personal/non-commercial use only; generated notices are included in the GitHub APK. The runtime has not yet been exercised on the target phone, so do not treat this as a verified final APK. Vision projectors are excluded.

The manually triggered **Qwen4 source check** workflow pins the checksum-list hash and checks one-byte range requests and exact sizes for the text backbone, draft model, expert manifest and all 40 expert layers. It does not download the full weights or run inference. ModelScope's `master` URL is mutable, but the APK's pinned hashes reject any changed file.

## Build and testing

The Android project is in `pocket_llm_src`. With Android SDK, JDK 21 and the required NDK installed, run:

```sh
cd pocket_llm_src
./gradlew testGithubDebugUnitTest assembleGithubDebug
```

GitHub Actions also builds F-Droid and Play debug variants. Debug APKs are for testing, not published store builds. Installing over another build with the same application ID also requires the same signing key; otherwise Android rejects the update.

The legal documents and contact details are **drafts for personal testing**, not publication-ready. Release builds intentionally fail until the operator, contact email and effective date are configured in `pocket_llm_src/app/src/main/res/values/legal_contact.xml`; review the documents and applicable requirements before distribution.

Report issues at [this repository's issue tracker](https://github.com/fazilbenyelles/local-llms-on-android/issues).
