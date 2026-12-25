# Privacy Policy

**Draft for personal testing only. The operator and contact details are not yet configured; review this document before distributing the app.**

**Oria** · Effective date: {{EFFECTIVE_DATE}}

Oria runs AI models on your own phone. It has no user accounts, no ads, no analytics and no server operated by the developer. The developer does not receive your chats, prompts, files, recordings or model outputs.

## 1. Who is responsible

{{DEVELOPER_NAME}}{{POSTAL_ADDRESS}}

Email: {{CONTACT_EMAIL}}

## 2. Data that stays on your phone

Chats, attachments, downloaded models and settings are stored in the app's private storage on your phone:

- chats, prompts and model responses
- attached text files, PDFs, images, photos and audio recordings, and text extracted from them
- downloaded or imported model files
- settings, including the LAN server password

You can delete single chats in the app. Uninstalling the app deletes this private data. The developer cannot access, recover or delete it for you.

With your approval, the agent can create text files in its workspace. On Android 10 and newer these are saved in the shared Downloads/PocketLLM folder, may be visible to other apps and remain after uninstalling. On Android 7–9 they are in the app-specific external Documents/PocketLLM folder and are removed on uninstall. Review file contents before approving them.

Android's own backup feature can include chat history and settings in your device backup (for example your Google account backup), depending on your phone's backup settings. Attachments are excluded from backups.

## 3. Permissions

- **Camera:** only when you take a photo to send to the model or to read text from it.
- **Microphone:** only when you record audio or use dictation. Speech is transcribed on your phone.
- **Notifications:** to show model download progress and that the LAN server is running.
- **Internet:** to download models, to run the LAN server when you start it, and for web search when you turn it on.
- **Foreground service and wake lock:** to keep downloads and the LAN server running while the screen is off.

## 4. Network connections

The app connects to the internet only in these cases:

- **Model downloads:** when you download a built-in model or the speech-to-text model, the file is downloaded from Hugging Face (huggingface.co). Hugging Face receives the usual technical request data, such as your IP address. See the Hugging Face privacy policy: https://huggingface.co/privacy
- **LAN server:** when you start it, other devices on your local network can connect to the phone with the password you set. Requests and responses stay inside your network and are not sent to the developer.
- **Web search (optional, off by default):** when you turn on web search, the model can look things up while answering. The search words the model chooses, which are based on your message, are sent from your phone directly to the search service you picked: Wikipedia (no key needed), or Tavily, Serper or Brave Search with your own API key. The model can also open web pages from the results, and those websites receive the request. Each service receives the usual technical request data, such as your IP address, and handles it under its own privacy policy: Wikipedia https://foundation.wikimedia.org/wiki/Policy:Privacy_policy, Tavily https://tavily.com/privacy, Serper https://serper.dev/privacy, Brave https://search.brave.com/help/privacy-policy. Your API keys are stored only on your phone. Nothing is sent to the developer.
- **Agent skills:** browsing or importing a skill contacts GitHub or the HTTPS source you select. Enabled skill instructions are included in prompts sent to the selected local model.
- **Remote agents and subtasks:** if you configure an OpenAI-compatible provider and approve a task, the task and any assigned skill instructions shown in the approval are sent to that provider. Your conversation and attachments are not automatically sent. Keys are encrypted with Android Keystore and excluded from backup.

Chat, image, document and audio processing happens on your phone and works offline once the models are installed.

## 5. Text recognition

The GitHub and Google Play versions read text from images and scanned PDFs with Google ML Kit, which runs on your phone. Google states that ML Kit sends limited diagnostic data to Google: device information (manufacturer, model, Android version), the app's package name and version, performance metrics, API settings and event types, with a per-installation identifier that is not meant to identify you. Your images and the recognized text are not sent. See https://developers.google.com/ml-kit/android-data-disclosure

The F-Droid version does not include ML Kit. It reads text with the open-source Tesseract engine, which also runs on your phone and sends no data. The first time you use text recognition, it downloads the English language data (about 4 MB) from GitHub (raw.githubusercontent.com). GitHub receives the usual technical request data, such as your IP address. See the GitHub privacy statement: https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement

## 6. Your rights

Under the GDPR you have the right to access, rectification, erasure, restriction, data portability and objection, and the right to lodge a complaint with a data protection supervisory authority. Because the developer does not hold any of your data, most requests can be fulfilled by you directly in the app. Contact {{CONTACT_EMAIL}} with any question.

## 7. Children

The app is not directed at children under 16.

## 8. Changes

If this policy changes, the new version is shown in the app and published with the app's source code.
