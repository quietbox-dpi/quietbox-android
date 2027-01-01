# quietbox-android

[English](README.md) · Türkçe · [Русский](README.ru.md)

quietbox'ın Kotlin ve Jetpack Compose ile yazılmış, Rust çekirdekli yerel Android uygulaması.
Cihazın DNS trafiğini şifreli DoH/DoT sunucularına yönlendiren ve giden HTTP/HTTPS bağlantılarına
akış düzeyinde DPI desync uygulayan yerel bir `VpnService` çalıştırır (root gerekmez).

Arayüz Türkçe, İngilizce ve Rusçadır. Sistem dilini izler, başka dillerde İngilizce gösterir;
Android 13 ve sonrasında sistem ayarlarından yalnızca bu uygulama için değiştirilebilir.

## Mimari

- `rust/`: Kotlin'e UniFFI ile açılan yerel Rust kütüphanesi (`libquietbox_android.so`).
  - DPI desync için `core-engine::stream` kullanan, tamamen Rust ile yazılmış kullanıcı alanı TCP/IP TUN köprüsü (`smoltcp`).
  - `dns-resolver` ile sanal DNS'in doğrudan yakalanması (port 53).
  - Her yeni IPv4 hedefinden önce düşük TTL'li çöp paket gönderen UDP NAT aktarıcısı; isteğe bağlı olarak QUIC'i (UDP/443) düşürüp TCP+TLS'e geçişi zorlar.
  - `blockcheck` ile otomatik kurulum taraması (`stream_candidates`).
- `app/`: Kotlin, Jetpack Compose (Material 3), `VpnService`, `TileService` (Hızlı Ayarlar),
  uygulama bazlı tünelleme, Material You + özel vurgu rengi paleti ve
  Her zaman açık VPN / açılışta otomatik başlatma kullanan yerel Android uygulaması.

## Derleme

### Otomatik (GitHub Actions)

Her push ve pull request; Rust kütüphanesini `arm64-v8a`, `armeabi-v7a` ve `x86_64` için derler,
Rust ve Android birim testlerini ve lint'i çalıştırır, optimize edilmiş bir test APK'sı yükler.

### Yerel derleme

Android SDK (API 37), Android NDK (r27+), JDK 17/21, Rust araç zinciri ve `cargo-ndk` gerekir:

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

## Ortak crate'leri güncelleme

CI ve sürümler her zaman en yeni `quietbox-core` ve `quietbox-common`'ı kullanır. Yerelde almak için:

```bash
cd rust
cargo update core-engine quietbox-common
```
