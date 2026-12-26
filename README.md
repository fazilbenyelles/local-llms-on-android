# Oria

Oria is an experimental Android app for chatting with local models and using approved remote agents. It is a fork of [Pocket LLM](https://github.com/dineshsoudagar/local-llms-on-android) by Dinesh Soudagar; the original copyright and MIT license are retained in [LICENSE](LICENSE). Models and third-party components have their own licenses.

## What works

- Download supported models or import a compatible LiteRT-LM model, then chat locally. Device support and memory requirements vary by model.
- Interrupted model downloads can resume. Partial HTTP responses are checked against the requested byte range and known file size before being appended; this is not a cryptographic integrity check.
- Attach documents, images and audio; available processing depends on the selected model and build variant.
- Configure OpenAI-compatible provider keys and remote agent profiles. When you approve a task, its text and assigned skills are sent to the selected provider. Keys are encrypted with Android Keystore and excluded from backup; the app does not supply keys.
- Ask multiple remote agents in parallel, or approve local-agent delegation of distinct subtasks to two to four remote agents. Remote agents do not automatically receive history or attachments and cannot use tools.
- Run a supported local agent in normal or bounded Auto mode, and approve file creation or delegation. Auto is limited to eight tool rounds and 24 tool calls per message.
- Add project folders through the Android picker for read-only browsing and local-agent access. Project tools are unavailable while web search is enabled. Access can include sensitive files; remove a project to disconnect it.
- Enable an optional local network server with browser chat and an OpenAI-compatible API. See [LAN documentation](docs/lan/README.md).

Local agent files are stored in `Downloads/PocketLLM` on Android 10 and newer, or app-specific external `Documents/PocketLLM` on Android 7–9. These existing paths and the application ID are retained for compatibility. The local agent is not a shell or a general-purpose autonomous build environment.

**Qwen4-35B-A3B is not yet integrated.** The [MobiInfer Android engine](https://github.com/IPADS-SAI/Mobiinfer-Android/tree/v0.5.12) supports a roughly 25 GB Q2_K package with separately stored experts on Snapdragon Hexagon, but Oria does not yet include that engine or its multi-file downloader. MobiInfer's license includes additional terms for commercial use. Device compatibility, native acceleration and performance have not been verified in Oria. Remote providers, web search, model downloads, optional skill imports and model-gated downloads require network access and are subject to their own terms.

The manually triggered **Qwen4 source check** workflow checks the source's checksum list for required entries and compares the draft and expert manifest hashes with MobiInfer v0.5.12 metadata. It verifies the expert manifest contents and checks one-byte range requests for the backbone, draft model and first expert layer. It does not verify the full weights, install or run the model.

## Build and testing

The Android project is in `pocket_llm_src`. With Android SDK, JDK 21 and the required NDK installed, run:

```sh
cd pocket_llm_src
./gradlew testGithubDebugUnitTest assembleGithubDebug
```

GitHub Actions also builds F-Droid and Play debug variants. Debug APKs are for testing, not published store builds. Installing over another build with the same application ID also requires the same signing key; otherwise Android rejects the update.

The legal documents and contact details are **drafts for personal testing**, not publication-ready. Release builds intentionally fail until the operator, contact email and effective date are configured in `pocket_llm_src/app/src/main/res/values/legal_contact.xml`; review the documents and applicable requirements before distribution.

Report issues at [this repository's issue tracker](https://github.com/fazilbenyelles/local-llms-on-android/issues).
