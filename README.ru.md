# quietbox-android

[English](README.md) · [Türkçe](README.tr.md) · Русский

Нативное приложение quietbox для Android на Kotlin и Jetpack Compose с ядром на Rust.
Запускает локальный `VpnService` (root не нужен), который направляет DNS устройства на шифрованные
серверы DoH/DoT и применяет DPI desync на уровне потоков к исходящим соединениям HTTP/HTTPS.

Интерфейс на турецком, английском и русском. Он следует языку системы, для остальных языков — английский;
в Android 13 и новее язык можно изменить только для этого приложения в настройках системы.

## Архитектура

- `rust/`: нативная библиотека Rust (`libquietbox_android.so`), доступная из Kotlin через UniFFI.
  - Мост TCP/IP TUN в пространстве пользователя целиком на Rust (`smoltcp`), использующий `core-engine::stream` для DPI desync.
  - Прямой перехват виртуального DNS (порт 53) на основе `dns-resolver`.
  - Ретранслятор UDP NAT, который отправляет мусорные пакеты с низким TTL перед каждым новым адресом IPv4; может отбрасывать QUIC (UDP/443), вынуждая перейти на TCP+TLS.
  - Сканер автоматической настройки на основе `blockcheck` (`stream_candidates`).
- `app/`: нативное приложение Android на Kotlin и Jetpack Compose (Material 3): `VpnService`,
  `TileService` (быстрые настройки), раздельное туннелирование, Material You и своя палитра акцента,
  постоянная VPN и автозапуск при включении.

## Сборка

### Автоматическая (GitHub Actions)

Каждый push и pull request собирает библиотеку Rust для `arm64-v8a`, `armeabi-v7a` и `x86_64`,
запускает модульные тесты Rust и Android и lint, а затем загружает оптимизированный тестовый APK.

### Локальная сборка

Нужны Android SDK (API 37), Android NDK (r27+), JDK 17/21, инструменты Rust и `cargo-ndk`:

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

## Обновление общих крейтов

CI и выпуски всегда используют самые новые `quietbox-core` и `quietbox-common`. Чтобы получить их локально:

```bash
cd rust
cargo update core-engine quietbox-common
```
