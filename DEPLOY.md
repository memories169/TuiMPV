# DEPLOY.md — TuiMPV

> Source of truth for project structure, deploy steps and changelog.
> Agents: read this before touching anything; update it after any change (see [AGENTS.md](AGENTS.md)).

---

## 1. What this is

TuiMPV = **mpv player cho Android + TuiTube built-in** (tìm kiếm/phát YouTube) với **yt-dlp + FFmpeg nhúng**.
Fork từ [mpvEx](https://github.com/marlboro-advance/mpvex) (Apache-2.0), port [TuiTube](https://github.com/TuiVibe/TuiTube) (GPL-3.0) sang Kotlin/Compose.

- Package: `dev.tuimpv.tuimpv` — app name **TuiMPV**
- Min/target/compile SDK: 26 / 36 / 37 — **arm64-v8a only**, 1 flavour (`standard`)
- License: GPL-3.0 (LICENSE + NOTICE)

## 2. Structure

```
.github/workflows/ci.yml        # Build + test + sign + upload APK (GitHub Actions — duy nhất)
app/build.gradle.kts            # Flavour standard (arm64), splits, signing từ env, prepareYtdlRuntime
app/src/main/cpp/
  libytdl.c                     # Bridge C: dlopen libpython3.13.so → Py_BytesMain (yt-dlp runner)
  Android.mk                    # ndkBuild cho libytdl.so
app/src/main/assets/
  ytdl_hook.lua                 # Script mpv (bản chuẩn upstream) — cài vào filesDir/scripts lúc chạy
  cacert.pem                    # SSL certs cho yt-dlp
  (python313.zip, lib-dynload/, ytdlp.zip — tạo lúc BUILD bởi prepareYtdlRuntime, không commit)
app/src/main/java/dev/tuimpv/tuimpv/
  MainActivity.kt               # Navigator (Navigation3) + TuiTube auto-open khi launch từ app drawer
  tuitube/                      # ← plugin TuiTube
    TuiBrowseController.kt      # Logic browse: search/browse/next/channel/favorites/history/feed, nav-stack
    TuiBrowseState.kt           # State UI (list, detail, filter, continuation…)
    TuiTubePreferences.kt       # Preference keys tuitube_*
    TuiTubeModule.kt            # Factory singleton controller
    innertube/                  # InnerTubeClient (WEB), InnerTubeParser, RssFeed, YouTubeUrlParser, params
    model/ storage/ util/       # Models, favorites/history JSON store, generation counters
    ui/
      TuiTubeUi.kt              # Compose: list full-width + DETAIL FULL-SCREEN thay thế list (không split)
      TuiThumbnailCache.kt      # LRU + disk cache
  ui/player/
    PlayerActivity.kt           # setupMPV + prepareYtdlHook (env + script-opts TRƯỚC init) + toggle overlay
    controls/PlayerSheets.kt    # Sheets.TuiTube → TuiTubeOverlay
    controls/TuiTubeOverlay.kt  # Overlay + ép PORTRAIT (khôi phục hướng khi đóng)
  preferences/PlayerButton.kt   # PlayerButton.TUITUBE (icon OndemandVideo)
  tuitube/ytdlp/
    YtdlManager.kt              # install/update/uninstall; channel Stable|Nightly|Master (GitHub releases)
    YtdlpSettingsSection.kt     # UI cài đặt yt-dlp
  ui/preferences/TuiTubePreferencesScreen.kt  # Màn "TuiTube & yt-dlp" trong Settings
```

## 3. Build & deploy

1. **Build chỉ chạy qua GitHub Actions** — push lên `main` là CI tự chạy:
   compile → unit test → assemble debug/release → upload artifacts `TuiMPV-{debug,release}-arm64-v8a-<sha>` (+ universal).
2. **Ký release**: CI khôi phục keystore từ secret `ANDROID_SIGNING_KEY_BASE64` vào `app/keystore/tuimpv-release.p12`, env `KEYSTORE_FILE/KEYSTORE_PASSWORD/KEY_ALIAS/KEY_PASSWORD` được đọc trong `app/build.gradle.kts` → APK release được ký thật. Không có secret → fallback `release-unsigned`.
3. Không build local; không commit keystore/binary runtime (`app/keystore/` đã gitignore).

## 4. yt-dlp runtime (đóng gói lúc build)

- Gradle task **`prepareYtdlRuntime`** (chạy trước externalNativeBuild):
  - Tải Chaquopy `target-3.13.9-0-arm64-v8a.zip` + `stdlib-pyc.zip` (Maven Central)
  - `libpython3.13.so` → đổi tên `libpython.so` (+ `libssl_python.so`, `libcrypto_python.so`) → `build/ytdl-runtime/jniLibs/arm64-v8a`
  - Gộp stdlib .pyc thành `python313.zip`, trích `lib-dynload/` → `build/ytdl-runtime/assets`
  - Tải yt-dlp zipimport (stable 2026.11.23) → assets `ytdlp.zip`
- `Android.mk` (ndkBuild) biên dịch `libytdl.so` từ `libytdl.c` — được `externalNativeBuildTaskProvider` đảm bảo chạy sau `prepareYtdlRuntime`.
- Lúc chạy: `PlayerActivity.prepareYtdlHook()` cài `yt-dlp`, `python313.zip`, `lib-dynload`, `cacert.pem`, `ytdl_hook.lua` vào `filesDir`, set env (`PYTHONHOME`, `PYTHONPATH`, `YTDL_SCRIPT`, `SSL_CERT_FILE`, PATH/LD_LIBRARY_PATH) và ghi `script-opts/ytdl_hook.conf` (`ytdl_path=<nativeLibDir>/libytdl.so`, `all_formats=yes`…) **trước** `player.initialize()`.
- yt-dlp script luôn chmod **0600** — libytdl dlopen libpython chạy `Py_BytesMain`, không bao giờ exec từ app data (targetSdk 36/SELinux).
- Update/đổi kênh (Stable/Nightly/Master) trong Settings → "TuiTube & yt-dlp" → `YtdlManager` tải script mới về `filesDir/ytdl`, ghi `ytdl_version.txt`.

## 5. TuiTube flow (quan trọng)

- **Auto-open**: chỉ khi `intent.action == null || ACTION_MAIN` (app drawer) và `tuitube_enabled` + `tuitube_auto_open` bật — mở file video thì KHÔNG tự mở.
- **Layout điện thoại**: list 1 cột full-width; chạm video → **trang chi tiết full-screen thay thế list** (Back quay lại list giữ selection/scroll/filter qua `TuiNavEntry`, cap 16).
- **Portrait**: overlay TuiTube luôn ép dọc (MainActivity + TuiTubeOverlay), đóng thì trả hướng cũ.
- **Nút toggle**: `PlayerButton.TUITUBE` → `Sheets.TuiTube` → `TuiTubeOverlay`; thêm nút này vào layout điều khiển (Control Layout Editor) để hiện.
- Phát video: URL watch → `PlayerActivity` (ACTION_VIEW) → mpv `ytdl_hook` tự giải qua libytdl.
- InnerTube client là **WEB** client (ANDROID bị 400) — header Origin/Referer/UA phải giữ nguyên như `InnerTubeClient`.

## 6. Ký hiệu commit/PR

- Commit ngắn, kiểu `feat(tuitube): …` / `fix(player): …` / `refactor: …`.
- CI đỏ thì ưu tiên đọc log Actions (`e: file:…` là lỗi Kotlin) và sửa trước khi thêm tính năng.

## 7. Changelog

### §7.1 — Đổi tên package/app
`app.marlboroadvance.mpvex` → `dev.tuimpv.tuimpv`, app name TuiMPV; theme/DB (`TuiMpvDatabase`, `tuimpv.db`), workflows đổi tên artifacts. Gotcha: Room schema dir `app/schemas/dev.tuimpv.tuimpv.database.TuiMpvDatabase` phải khớp class; AAR `mpv-android` vẫn giữ package `is.xyz.mpv` (không đổi).

### §7.2 — TuiTube UI + auto-open + portrait
List/detail full-screen; auto-open chuyển sang MainActivity (điều kiện ACTION_MAIN); overlay ép portrait ở cả MainActivity lẫn TuiTubeOverlay (khôi phục hướng cũ khi đóng). Gotcha: `TuiTubePreferences` inject qua Koin (`by inject()`), không dùng `GlobalContext` trong composable.

### §7.3 — yt-dlp manager + Settings
`YtdlManager` (install/update/uninstall, Stable|Nightly|Master), `YtdlpSettingsSection` trong màn `TuiTubePreferencesScreen`. Gotcha: script chmod 0600, mọi thao tác trong `Dispatchers.IO`, state qua `StateFlow`.

### §7.4 — arm64-only, GPL-3.0, docs
Bỏ flavours playstore/fdroid, splits chỉ arm64-v8a; LICENSE Apache-2.0 → GPL-3.0 + NOTICE; README/AGENTS.md riêng cho TuiMPV.

### §7.5 — yt-dlp runtime packaging
`prepareYtdlRuntime` (Gradle) tải Chaquopy + yt-dlp lúc build, đóng gói vào jniLibs/assets; `libytdl.c` + `Android.mk` build qua ndkBuild; `prepareYtdlHook()` cài runtime + env + script-opts trước MPV init; ship `ytdl_hook.lua` trong assets. Gotcha: `externalNativeBuildTaskProvider` phải `dependsOn(prepareYtdlRuntime)`; `useLegacyPackaging = true` để lib .so chạy từ APK.

### §7.6 — CI fixes cho runtime packaging (5 vòng)
- Kotlin DSL trong build.gradle.kts: không resolve được FQ `java.util.zip`/`java.net.URL` → thêm `import` ở đầu file, `ZipFile.entries()` dùng `while (hasMoreElements())`; fetch qua `curl` (ProcessBuilder) thay vì `java.net.URL`.
- AGP 9: `addStaticDirectory`/`externalNativeBuildTaskProvider` không tồn tại trên variant → wiring qua `sourceSets["main"].jniLibs/assets.directories.add(...)` + `tasks.matching { mergeStandard/packageStandard }`.
- Gradle 9.6: `by tasks.registering` deprecated → `tasks.register("name")`.
- `foojay-resolver-convention` 1.0.0 không resolve nổi từ plugin portal → **xoá plugin** (CI đã pin JDK qua setup-java).
- `android.os.Os` không public → `android.system.Os.setenv`. Gotcha: mỗi vòng sửa là 1 CI run ~10 phút — gom nhiều fix trong 1 commit khi có thể.

### §7.7 — TuiTube fixes (search, IO, UI, settings)
- **Search ra 0 kết quả**: `walkObject` không xử lý `sectionListRenderer` (container chuẩn của search results) → thêm nhánh trước generic-keys loop.
- **"Network error" khi search**: controller chạy trên `Dispatchers.Main`, `postJson` mạng trên main thread → `NetworkOnMainThreadException`. Fix: `withContext(Dispatchers.IO)` trong `runJob` + 2 detail loaders; store reads nhỏ dùng `runBlocking { withContext(IO) }`.
- **Search bar đè status bar**: root `TuiTubeApp` thêm `windowInsetsPadding(safeDrawing.only(Top+Horizontal))`.
- **Enter không search**: `OutlinedTextField` thêm `KeyboardOptions(imeAction = Search)` + `KeyboardActions(onSearch)`.
- **YtdlManager copy asset sai đường dẫn** (`ytdl/python313.zip` thay vì root assets) → sau Install vẫn thiếu runtime Python. Fix đường dẫn + copy `lib-dynload/*` + `runtimeOk` recheck sau install.
- **Auto-open mặc định TẮT** (`tuitube_auto_open`, false) + toggle trong Settings → TuiTube & yt-dlp.
- **Menu play (FAB) thêm mục 4 "Open YouTube"** (FileSystem + RecentlyPlayed): đọc `CompositionLocal.current` trong `onClick` là lỗi compile (getter @Composable) → `rememberTuiTubeLauncher()` hoist vào composition. Gotcha: mọi `xxx.current` phải nằm trong composable scope.

### §7.8 — Crash khi play + Open YouTube + libytdl exec
- **SIGABRT RenderThread khi play (fdsan)**: libmpv double-close fd trên Android 14/15 → shim `libfdsanfix.so` (constructor hạ `android_fdsan_set_error_level(0)` qua dlsym), `System.loadLibrary("fdsanfix")` trước `player.initialize()`.
- **ytdl "Subprocess failed: init/not found"**: ytdl_hook exec()s `ytdl_path` — shared .so không chạy được; `libytdl` giờ là **PIE executable** (ET_DYN + PT_INTERP) build bằng NDK clang **trong** `prepareYtdlRuntime` vì AGP ndkBuild không đóng gói BUILD_EXECUTABLE. Gotcha: `.so` suffix chỉ để vào nativeLibraryDir.
- **Open YouTube không phản hồi**: `LocalTuiTubeLauncher` provided sau `Navigator()` → không thấy ở screen con; đưa provider ra ngoài + thêm mục vào home-tab FAB. Gotcha: provider phải wrap toàn bộ Navigator.
- Refactor build.gradle.kts một lần làm rơi 2 block (sourceSets dirs + dependsOn) → APK thiếu runtime mà build vẫn xanh. Gotcha: sau mỗi lần sửa build script, verify lại task list trong log CI.

### §7.9 — yt-dlp argv fix, no-donate, infinite scroll
- **Không load được video**: bridge truyền argv thẳng vào `Py_BytesMain` → `--no-warnings` bị CPython từ chối ("unknown option"). Fix: `libytdl.c` chèn `-s <YTDL_SCRIPT>` sau `argv[0]`, phần còn lại thành `sys.argv` của yt-dlp; thêm `PYTHONNOUSERSITE`/`PYTHONDONTWRITEBYTECODE`.
- **About**: xoá section Donate (Ko-fi/PayPal/UPI) + imports icon thừa.
- **Search/browse**: bỏ nút "Tải thêm" — `snapshotFlow` theo dõi item cuối trong `LazyColumn`, chạm gần đáy (còn ≤3 item) là tự `loadNextPage`, footer chỉ còn spinner.

### §7.10 — Bottom nav TuiTube to hơn, dàn đều
- 3 tab Yêu thích/Feed/Lịch sử chuyển từ `TextButton` sang `TuiBottomNavItem` (icon 24dp + label, cột căn giữa): `weight(1f)` + `SpaceEvenly` dàn hết thanh, kích thước chạm to hơn. Gotcha: giữ `labelSmall→labelMedium` cho dễ đọc trên mobile.

### §7.11 — Channel videos + feed infinite scroll
- **Channel không hiện video**: payload browse dùng `richGridRenderer` (grid tab Video) — key này không có trong generic-keys của `walkObject` → không descend. Fix: thêm `"richGridRenderer"` vào list. Gotcha: verify bằng payload thật (browse UCBR8… → 30 video).
- **Feed infinite scroll**: `showFeed` gộp toàn bộ + cache `feedCache`, page 20 item; `continuationToken = "feed:<offset>"`, `loadNextPage` FEED-case lấy tiếp từ cache (không gọi mạng lại).

### §7.14 — Channel từ search results
- **Nhấn channel trong search không load video**: kết quả search KHÔNG có channelRenderer/lockup kiểu CHANNEL — kênh chỉ xuất hiện qua `officialCardViewModel` (artist card) mà walkObject bỏ qua → không có row nào để tap. Fix: `parseOfficialCard` sinh row CHANNEL từ `header.pageHeaderViewModel.title` + onTap browseId (UC...). Gotcha: verify bằng payload thật — 1 CHANNEL + 25 video.

### §7.12 — Back key trong TuiTube
- Back giữa chừng thoát app vì `TuiTubeApp` không chặn back — system back đi thẳng vào Activity. Fix: `BackHandler` trong `TuiTubeApp`: `controller.navigateBack()` pop stack; chỉ khi ở root (navStack rỗng + không detail) mới gọi `onClose()` đóng overlay. Gotcha: `canGoBack()` đã có sẵn, tái sử dụng.

### §7.13 — Bundle mpv_sponsorblock_minimal
- Tích hợp plugin sponsorblock (codeberg jouni, GPL-3.0): asset `sponsorblock_minimal.lua`, cài vào `filesDir/scripts` cạnh `ytdl_hook.lua` trong `prepareYtdlHook()`. Patch Android: resolve `curl` qua `/system/bin/curl` (AOSP ≥API 30) trước khi fallback PATH; nil → skip fetch, không crash. Mặc định chỉ skip `sponsor`, phím `b` bật/tắt. Gotcha: `sha256sum` không có trên Android → giữ chế độ videoID (mặc định).


