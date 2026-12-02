# TuiMPV

<div align="center">

**Video player cho Android với TuiTube — tìm kiếm và phát YouTube ngay trong player, dựa trên mpv + yt-dlp + FFmpeg.**

`mpv engine` · `TuiTube browse` · `yt-dlp embedded` · `arm64-v8a`

</div>

---

## Tính năng

### Trình phát (mpv core)
- Engine **mpv** (libmpv) với bộ giải mã **FFmpeg** đầy đủ — phát mọi định dạng video/audio phổ biến
- Hardware + software decoding, choosing decoder per-session
- Phụ đề: đa track, delay, cân bằng vị trí, style tùy chỉnh, tải phụ đề online
- Audio track đa ngôn ngữ, delay, cân bằng âm thanh
- Tốc độ phát (0.25×–4×), frame stepping, A-B loop, zoom video, aspect ratio
- Playlist, chia đôi màn hình (PiP), phát nền (background playback)
- Gesture: vuốt điều chỉnh độ sáng/âm lượng/seek, double-tap seek
- Giao diện điều khiển tùy biến được (Control Layout Editor — sắp xếp nút theo ý)

### TuiTube (plugin built-in)
- **Tìm kiếm YouTube trực tiếp trong app** — mở mpv từ app drawer là thấy giao diện TuiTube
- Layout 1 cột dành cho điện thoại: danh sách kết quả full-width; chạm vào video là mở **trang chi tiết full-screen** (tiêu đề, kênh, lượt xem, mô tả, video liên quan) — không chia đôi màn hình
- Nút **toggle TuiTube** trên thanh điều khiển player: bật/tắt bất cứ lúc nào
- **Tự động mở khi khởi động từ app drawer**; khi mở bằng cách chọn file video thì *không* tự bật
- Danh mục: Search (có filter sort/type/live), Feed (RSS kênh yêu thích), Yêu thích, Lịch sử — video đã xem tự làm mờ
- Tab kênh: Videos / Live; infinite scroll (continuation)
- Ảnh thumbnail có cache (memory LRU + disk)
- Giao diện **luôn dọc (portrait)** khi overlay mở

### yt-dlp embedded (phát YouTube)
- **CPython 3.13 nhúng** (Chaquopy prebuilt) + **yt-dlp** — không cần root, không cần app ngoài
- mpv `ytdl_hook` tự gọi qua `libytdl.so` (bridge C nhúng libpython, không exec từ app data — an toàn SELinux, tương thích targetSdk 36)
- **FFmpeg đã có sẵn trong libmpv** — không cần cài thêm gì
- Trang cài đặt **yt-dlp**: Cài đặt / Cập nhật / **Stable · Nightly · Master** / Gỡ — như mpvRx
- Hiển thị phiên bản đang cài và phiên bản mới nhất của từng kênh

### Khác
- Streaming mạng: HTTP(S), mạng LAN (SMB/FTP qua Network Streaming), URL trực tiếp
- Quản lý thư viện: thư mục, danh sách phát, đã xem gần đây
- Media info chi tiết (MediaInfo)
- Theme động Material 3, dark/light
- **arm64-v8a only** — tối ưu cho điện thoại 64-bit hiện đại

## Cài đặt

Tải APK mới nhất từ [GitHub Releases](https://github.com/memories169/TuiMPV/releases) hoặc từ tab **Actions** của repo (artifact `TuiMPV-release-arm64-v8a-<sha>`, đã ký release).

Yêu cầu: Android 8.0+ (API 26), arm64-v8a.

## Kiến trúc ngắn

```
app/src/main/java/dev/tuimpv/tuimpv/
├── tuitube/            # TuiTube: InnerTube client/parser, browse controller, UI Compose
│   ├── innertube/      # YouTube InnerTube API (WEB client) + RSS feed
│   ├── ui/             # TuiTubeApp (list + full-screen detail), thumbnail cache
│   └── ytdlp/          # YtdlManager: install/update/nightly/master/uninstall
├── ui/player/          # mpv player: PlayerActivity, controls, sheets, panels
└── ...
app/src/main/cpp/       # libytdl.c — CPython embedding bridge (libytdl.so)
app/src/main/assets/    # ytdl_hook.lua, cacert.pem + runtime (đóng gói lúc build)
```

Runtime yt-dlp (libpython.so, python313.zip, lib-dynload, ytdlp.zip) được Gradle task `prepareYtdlRuntime` tải và đóng gói vào APK khi build — không commit binary vào git.

## Credit

Dự án này đứng trên vai những dự án mã nguồn mở sau:

| Dự án | Giấy phép | Vai trò |
|---|---|---|
| [mpv](https://github.com/mpv-player/mpv) | GPL-2.0+ | Engine phát media |
| [mpv-android](https://github.com/mpv-android/mpv-android) | AGPL-3.0 | Nền tảng Android ban đầu; kỹ thuật targetSdk 28 cho yt-dlp (PR #58) |
| [mpvEx](https://github.com/marlboro-advance/mpvex) | Apache-2.0 | Fork gốc — UI, preferences, browser, player controls |
| [TuiTube](https://github.com/TuiVibe/TuiTube) | GPL-3.0 | Thiết kế plugin TuiTube (InnerTube parser, browse controller, feed) — được port sang Kotlin/Compose |
| [yt-dlp](https://github.com/yt-dlp/yt-dlp) | Unlicense | Trích xuất stream YouTube |
| [mpvRx](https://github.com/ANotOk/mpvRx) | AGPL-3.0 | Tham khảo cơ chế nhúng Python/yt-dlp (`libytdl` + `libpython`, chmod 0600, script-opts trước init) — reimplement từ đầu, không copy code |
| [Chaquopy](https://github.com/chaquo/chaquopy) | MIT | Prebuilt CPython 3.13 cho Android (`com.chaquo.python.target`) |
| [FFmpeg](https://ffmpeg.org) | LGPL/GPL | Decode media (qua libmpv) |
| [mpv_sponsorblock_minimal](https://codeberg.org/jouni/mpv_sponsorblock_minimal) | GPL-3.0 | Plugin bỏ qua phân đoạn tài trợ (SponsorBlock) — bundle sẵn trong scripts |

## Giấy phép

TuiMPV phát hành dưới **GPL-3.0** — xem [LICENSE](LICENSE).

Dự án chứa/nhận ảnh hưởng từ mã GPL (mpv, mpv-android, TuiTube) nên chọn GPL-3.0 là tương thích và bảo đảm tối đa cho người dùng. Các thành phần khác: Apache-2.0 (mpvEx, giữ nguyên NOTICE), MIT (Chaquopy prebuilts), Unlicense (yt-dlp).
