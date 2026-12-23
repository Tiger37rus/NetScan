# NetScan 0.0.4 Alpha · build 4

1. Сохранить зашифрованную резервную копию %USERPROFILE%\Desktop\Project\NetScan\Keys\netscan.jks и отдельно пароль. Используется уже созданный ключ Android Studio с alias netscan. Пароль хранилища и ключа должен совпадать.
2. Gradle JVM 21, Sync. Выполнить :app:netScanSetupSigning в Gradle. Локальное окно запрашивает пароль и при подтверждении сохраняет его открытым текстом в %USERPROFILE%\.gradle\netscan-signing.properties. Ограничить доступ своим профилем. Не отправлять этот файл и ключ. В Keys создаётся публичный certificate.sha256. При конфликте сверить с резервной копией. Старый генератор не применять.
3. После успеха повторить Sync. Задаче :app:netScanRelease назначить Ctrl+Shift+Alt+F9 через Assign Shortcut в Gradle. Запустить отдельно. Результат в %USERPROFILE%\Desktop\Project\NetScan\Releases\NetScan-0.0.4-Alpha-build4.apk.
4. Проверить сертификат APK, установку и USB согласно TESTING.md. Для обновлений нужен отдельный стенд согласно server/README.md. Windows, Gradle и аппаратные проверки ожидаются.
