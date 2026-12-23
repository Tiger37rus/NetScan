# Совместимость на 23.12.2026

| Устройство | Адаптер | Ethernet Android до установки | NetScan USB build 1 |
|---|---|---|---|
| Xiaomi 11T, Android 14 | UE300C | FAIL, eth0 без несущей | NOT RUN |
| Xiaomi 11T, Android 14 | RTL8153 | FAIL, нет eth0 | NOT RUN |
| Lenovo IdeaTab TB336FU, Android 15 | UE300C | PASS, DHCP | NOT RUN |
| Lenovo IdeaTab TB336FU, Android 15 | RTL8153 | PASS | NOT RUN |
| Xiaomi Mi 5, Android 8 | UE300C | FAIL, без ADB | NOT RUN |
| Xiaomi Mi 5, Android 8 | RTL8153 | NOT RUN | NOT RUN |

Добавлять строки для других телефонов с датой, моделью, ОС/ядром, VID:PID и сборкой. Отдельно указывать обнаружение, разрешение, чтение, claim, release и восстановление. Не сводить отказ claim и отсутствие сети к одному результату. Для кадров и протоколов вести отдельные колонки при реализации. [Подробности](DIAGNOSTICS.md).
