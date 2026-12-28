package com.appbucket.remindercall.core;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** The words spoken in a call. */
public final class Say {
    private Say() {}

    public static String clock(LocalDateTime t) {
        return t.format(DateTimeFormatter.ofPattern(t.getMinute() == 0 ? "h a" : "h:mm a", Locale.ENGLISH))
                .toUpperCase(Locale.ENGLISH);
    }

    public static String call(String name, String title, LocalDateTime event, LocalDateTime now) {
        String hi = name == null || name.trim().isEmpty() ? "Hello." : "Hi " + name.trim() + ".";
        return hi + " This is your reminder call. " + title + ", at " + clock(event) + ". " + gap(event, now);
    }

    /** "That's in 5 minutes." */
    public static String gap(LocalDateTime event, LocalDateTime now) {
        long s = Duration.between(now, event).getSeconds();
        long m = Math.round(Math.abs(s) / 60.0);
        if (m == 0) return "That's now.";
        String t = m < 60 ? m + (m == 1 ? " minute" : " minutes")
                : m / 60 + (m / 60 == 1 ? " hour" : " hours") + (m % 60 == 0 ? "" : " " + m % 60 + " minutes");
        return s > 0 ? "That's in " + t + "." : "That was " + t + " ago.";
    }
}
