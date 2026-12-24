package ru.treenota.netscan;

import java.util.ArrayList;
import java.util.List;

final class DataProbe<T> {
    interface Access<T> {
        boolean claim(T target);
        int alternate(int id);
        boolean release(T target);
    }
    private final List<T> targets = new ArrayList<>();
    private final List<Integer> settings = new ArrayList<>();
    private int id = -1;
    private boolean ambiguous;

    void add(T target, int number, int alt, int type, boolean in, boolean out) {
        if (!in || !out || (type != 10 && type != 255)) return;
        if ((id >= 0 && id != number) || settings.contains(alt)) ambiguous = true;
        id = number;
        settings.add(alt);
        targets.add(target);
    }

    String run(Access<T> access, StringBuilder log) {
        if (ambiguous || targets.isEmpty()) return "Не удалось однозначно определить интерфейс данных.";
        T target = targets.get(0);
        log.append("Data IF ").append(id).append(" · force=false · ");
        if (!access.claim(target)) {
            log.append("claim denied");
            return "Android не предоставил прямой доступ к интерфейсу данных.";
        }
        log.append("claim OK");
        int alt;
        boolean released;
        try {
            try { alt = access.alternate(id); }
            catch (RuntimeException error) { alt = -1; }
            log.append(" · GET_INTERFACE ").append(alt);
        } finally {
            try { released = access.release(target); }
            catch (RuntimeException error) { released = false; }
            log.append(released ? " · release OK" : " · release FAIL");
        }
        if (!released) return "Не удалось освободить адаптер. Переподключите его.";
        if (alt < 0) return "Доступ к интерфейсу данных получен. Активный режим неизвестен.";
        if (!settings.contains(alt)) return "Доступ получен. В текущем режиме нет пары каналов приёма и передачи.";
        return "Доступ получен. В активном режиме есть каналы приёма и передачи. Обмен не проверялся.";
    }
}
