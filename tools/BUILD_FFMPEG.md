# Сборка программного аудиодекодера FFmpeg

Обычная сборка APK владельцем этот шаг не требует. В репозитории уже лежит готовая библиотека ARM64.

Модуль взят из официального AndroidX Media3 1.4.1 `libraries/decoder_ffmpeg`. Готового AAR у Google нет.

## Что включено

- Media3 1.4.1
- FFmpeg `release/6.0`
- NDK r26b
- ABI только `arm64-v8a`
- Android API 26
- Декодеры: `mp3`, `aac`, `ac3`, `eac3`

`mp3` закрывает MP1, MP2 и MP3. Видеодекодеры FFmpeg не включались.

## Как пересобрать

Нужны Linux или WSL, `make`, CMake 3.22, Git и Android NDK r26b.

1. Клонировать Media3 tag `1.4.1` и взять `libraries/decoder_ffmpeg`.
2. Клонировать FFmpeg `release/6.0` в `libraries/decoder_ffmpeg/src/main/jni/ffmpeg`.
3. Собрать FFmpeg только для `arm64-v8a` с `--disable-everything` и четырьмя `--enable-decoder`.
4. Собрать `libffmpegJNI.so` через `src/main/jni/CMakeLists.txt`.
5. Положить `libffmpegJNI.so` и `libc++_shared.so` в `ffmpeg/src/main/jniLibs/arm64-v8a/`.

Windows без WSL официально не поддерживается. Сторонние готовые AAR не используются.
