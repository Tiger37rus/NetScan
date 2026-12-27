# Исследование xHCI · после сборки 63

Дата: 27.12.2026. Исходники на момент исследования: 0.0.63 Alpha, build 63.

## Подтверждённые факты

- Телефон Xiaomi 11T, модель `21081111RG`, Android 14, ядро Linux 4.19.191.
- Контроллер USB: MediaTek `11200000.xhci0`.
- Адаптер TP-Link UE300C, AX88179B, `0B95:1790`, `bcdDevice 0x0200`, чип 6, USB 2.0 High-Speed.
- Открытое дерево Xiaomi: [agate-u-oss](https://github.com/MiCode/Xiaomi_Kernel_OpenSource/tree/agate-u-oss). В `Makefile` указано 4.19.191. Имена agate и amber относятся к одному семейству 11T. Побайтовая сверка с прошивкой телефона не выполнялась.
- В присланном bugreport ядро записало: `xHCI host not responding to stop endpoint command`, затем `assume dead`, `HC died; cleaning up`, `usb 1-1: USB disconnect`. Физического отключения не было.
- Журнал NetScan: принудительный захват 13:52:55; линк, DHCP, ARP и первый ICMP прошли; 13:53:01 Bulk OUT `rc=-1` за 1227 мс; затем остановка передачи и отмена четырёх UsbRequest; 13:53:06 завершения не подтверждены и устройств 0.
- Первая ошибка Bulk OUT возникла до отмены входящих UsbRequest.
- В Linux 4.19 сторож команды Stop Endpoint равен 5 секундам. Если команда не завершилась, ядро объявляет контроллер мёртвым и само отключает устройства. Текст совпадает с bugreport.
- `UsbRequest.cancel()` — это `USBDEVFS_DISCARDURB`. Тайм-аут синхронного `bulkTransfer` тоже снимает URB. Оба пути могут поставить Stop Endpoint.
- На том же Xiaomi RTL8153 и классический AX88179 проходят нагрузку. Тот же AX88179B на Lenovo стабилен. На Xiaomi один раз было 518/518.

## Что не доказано

- Первопричина зависания контроллера.
- Какая именно команда остановки не получила ответ: исходящая точка после тайм-аута Bulk OUT или входящая после отмены UsbRequest. В присланном фрагменте нет `USBSTS` и номера точки.
- Что отмена очереди вызвала первоначальную остановку передачи.
- Что частый `requestWait` или глубина очереди сами убивают xHCI.

## Источники

- [xhci.h 4.19, XHCI_STOP_EP_CMD_TIMEOUT 5](https://opensource.netapp.com/Ember/12.3/usr/src/linux-4.19.37_p8-solidfire/drivers/usb/host/xhci.h)
- [xhci-ring.c 4.19, сторож Stop Endpoint](https://git.yoctoproject.org/linux-yocto/tree/drivers/usb/host/xhci-ring.c?h=v4.19/standard/base)
- [Патч 5.19: таймер команды считать с начала выполнения](https://www.spinics.net/lists/linux-usb/msg251852.html)
- [MediaTek xhci-mtk](https://github.com/torvalds/linux/blob/master/drivers/usb/host/xhci-mtk.c)

Исправления ядра 5.19 и новее без root и без своего ядра на этом телефоне недоступны.
