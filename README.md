# quietbox-android

English · [Türkçe](README.tr.md) · [Русский](README.ru.md)

The native Android app for quietbox, written in Kotlin and Jetpack Compose with a Rust core.
It runs a local `VpnService` (no root required) that routes device DNS through encrypted DoH/DoT
servers and applies stream-level DPI desync to outgoing HTTP/HTTPS connections.

The UI is in Turkish, English and Russian. It follows the system language, with English for any other;
on Android 13 and later it can be changed for the app alone in the system settings.

## Architecture

- `rust/`: Rust native library (`libquietbox_android.so`) exposed to Kotlin via UniFFI.
  - Pure-Rust userspace TCP/IP TUN bridge (`smoltcp`) using `core-engine::stream` for DPI desync.
  - Direct virtual DNS interception (port 53) backed by `dns-resolver`.
  - UDP NAT relay that sends low-TTL junk before each new IPv4 destination, with optional QUIC (UDP/443) drop to force TCP+TLS fallback.
  - Auto-setup scanner backed by `blockcheck` (`stream_candidates`).
- `app/`: Native Android app using Kotlin, Jetpack Compose (Material 3), `VpnService`,
  `TileService` (Quick Settings), split tunneling, Material You + custom accent palette, and
  Always-on VPN / boot auto-start.

## Build

### Automated (GitHub Actions)

Every push and pull request builds the Rust library for `arm64-v8a`, `armeabi-v7a`, and `x86_64`,
runs Rust and Android unit tests + lint, and uploads an optimized test APK.

### Local build

Requires Android SDK (API 37), Android NDK (r27+), JDK 17/21, Rust toolchain, and `cargo-ndk`:

```bash
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
cargo install cargo-ndk

cd rust
RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384" \
  cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 -o ../app/src/main/jniLibs build --release

cargo build --lib
cargo run --features bindgen-cli --bin uniffi-bindgen -- \
  generate --library target/debug/libquietbox_android.so \
  --language kotlin --out-dir ../app/src/main/java

cd ..
gradle assemblePreview
```

## Updating shared crates

CI and releases always use the newest `quietbox-core` and `quietbox-common`. To get them locally:

```bash
cd rust
cargo update core-engine quietbox-common
```
