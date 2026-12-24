package ru.treenota.netscan;

final class UsbOutcome {
    static String describe(String details, boolean claim) {
        if (details.contains("release FAIL") || details.contains("release Ошибка"))
            return "Не удалось освободить адаптер. Переподключите его.";
        if (details.contains("Ошибка") || details.contains("FAIL"))
            return "Проверка не завершена. Откройте журнал.";
        if (!claim) return "Сведения об адаптере получены";
        if (details.contains("claim OK · release OK"))
            return "Прямой доступ проверен. Адаптер освобождён.";
        return "Прямой доступ не получен. Подробности в журнале.";
    }
}
