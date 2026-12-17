# Yuuka Browser — Product Context

- **Product**: Yuuka (`com.github.gbandszxc.yuuka`)
- **Platform**: Android (`minSdk 35` / Android 15+, `targetSdk 36`, `compileSdk 37`), Phone & Tablet adaptive layouts.
- **Tech Stack**: Native Kotlin + Jetpack Compose + System Android WebView + `androidx.webkit` + Room + OkHttp.
- **Positioning**: Ultra-lightweight, zero-bloat modern mobile browser inspired by Via / X Browser, prioritizing desktop-parity Tampermonkey Userscript compatibility, refined ColorOS 17 optical liquid-glass × Telegram Android aesthetics, and DeepSeek-Harness-style modular extensibility.

## Core Capabilities

1. **Pure System WebView Core + Self-Service Kernel Management**: Uses Android's built-in WebView without bundling Chromium, displays live WebView version/package/ABI/health/features, and supports inspecting and installing `.apk`/`.apks`/`.apkm`/`.xapk` WebView updates on devices without Google Play.
2. **Desktop-Parity Userscript Engine (Top Priority)**: Document-start injection via `WebViewCompat.addDocumentStartJavaScript`, asynchronous `WebMessageListener` bridge, full `GM_*` & `GM.*` APIs (including asynchronous Blob/URL `GM_download` to `MediaStore.Downloads` without blocking main-thread WAAPI animations), SPA navigation tracking, GreasyFork/raw `.user.js` one-tap install, and live `GM_registerMenuCommand` integration.
3. **Multi-Level Bookmarks & Netscape HTML**: Arbitrary folder hierarchy + Chrome/Firefox/Safari HTML bookmark import and export.
4. **User Profile & WebDAV Sync**: Nickname, bio, avatar, settings, bookmarks, and optional userscripts synced to presets (坚果云, Nextcloud, OwnCloud, Koofr, InfiniCLOUD) or custom WebDAV servers with Keystore-encrypted credentials.
5. **Modular Harness Plugins (Default Disabled)**: AdBlocker, Reader Mode, DevTools Inspector, Media Sniffer, Web Dark Enhancer, Copy/Zoom Unlocker, AppLink Guard — zero overhead when disabled.
6. **Help & FAQ Center**: Centralized user guidance instead of cluttering primary UI screens with explanatory micro-copy.
