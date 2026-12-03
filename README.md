# Modora v0.0.1 (all 8 steps)

Android AI agent app (Java + XML): chat, 34 provider presets with multi-key rotation, SSE streaming,
markdown + path blocks + code viewer, an agent with tools (files, web clone, APK analysis, GitHub build loop,
signing), profile, token usage and artifacts.

## Build with GitHub Actions
Push this folder to a repo (workflow: `.github/workflows/build.yml`) and add secrets
`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`. No secrets = debug-signed APK.

## First run
1. Allow All files access.
2. Settings > AI Providers > + > preset, keys, Fetch models, enable, Save. Pick the model in the chat box.
3. For the agent's GitHub tools: Settings > GitHub > token (scopes: repo, workflow) + owner.
4. Chat. In Build mode the agent can use tools; Plan mode only plans (switch from the + menu).

## Agent tools
files: list_files read_file write_file edit_file delete_path move_path search_files
web: web_fetch web_clone preview_web
apk: apk_info apk_list apk_manifest apk_read_xml apk_resources apk_classes apk_smali apk_search
     apk_extract apk_repack sign_apk install_apk view_image
project: scaffold_project  github: github_push github_build github_download  planning: update_tasks

Workspace folder: /sdcard/Modora (chats: workspaces/chat-N, projects share workspaces/project-name).
Use only on apps and sites you own or are allowed to analyze.
