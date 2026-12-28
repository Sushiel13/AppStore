package com.appbucket.remindercall.core;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;

/** Works out when to call. */
public final class Plan {
    public static final int REDIALS = 3, REDIAL_MINUTES = 2, SNOOZE_MINUTES = 10;

    private Plan() {}

    public static long sec(LocalDateTime t) { return t.toEpochSecond(ZoneOffset.UTC); }

    public static LocalDateTime time(long sec) { return LocalDateTime.ofEpochSecond(sec, 0, ZoneOffset.UTC); }

    /** The next event that is still ahead and hasn't been called about, or null. */
    public static LocalDateTime next(Rem r, LocalDateTime now) {
        LocalDate first = LocalDate.parse(r.date);
        LocalTime at = LocalTime.of(r.hour, r.minute);
        if (r.days == 0) {
            LocalDateTime e = first.atTime(at);
            return e.isAfter(now) && sec(e) > r.done ? e : null;
        }
        LocalDate d = first.isAfter(now.toLocalDate()) ? first : now.toLocalDate();
        // 8 days, plus one in case today's event was already called about.
        for (int i = 0; i < 9; i++, d = d.plusDays(1)) {
            if ((r.days >> (d.getDayOfWeek().getValue() - 1) & 1) == 0) continue;
            LocalDateTime e = d.atTime(at);
            if (e.isAfter(now) && sec(e) > r.done) return e;
        }
        return null;
    }

    /** Lead time before the event. If that has already passed, call at the event itself. */
    public static LocalDateTime callAt(LocalDateTime event, int lead, LocalDateTime now) {
        LocalDateTime c = event.minusMinutes(lead);
        return c.isAfter(now) ? c : event;
    }
}
