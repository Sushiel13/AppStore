package com.appbucket.remindercall.core;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads "I have a meeting to join today at 3 pm" into a title, day, time and repeat. */
public final class Parse {
    public String title = "", link = "";
    public LocalDateTime at;
    public int days, lead;
    /** Whether the text named a time. If not, the person picks one. */
    public boolean timed;

    private static final String DAY = "(?:mon|tues|wednes|thurs|fri|satur|sun)day";
    private static final String MONTH = "(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*";
    private static final String[] DAYS = {"mon", "tue", "wed", "thu", "fri", "sat", "sun"};
    private static final String MONTHS = "janfebmaraprmayjunjulaugsepoctnovdec";

    private String s;
    private Matcher m;

    /** Finds a phrase and takes it out of the text. */
    private boolean take(String rx) {
        m = Pattern.compile("(?i)(?<![\\w:.])(?:" + rx + ")(?!\\w)").matcher(s);
        if (!m.find()) return false;
        s = s.substring(0, m.start()) + " | " + s.substring(m.end());
        return true;
    }

    private static int day(String w) {
        for (int i = 0; i < 7; i++) if (w.toLowerCase(Locale.ENGLISH).startsWith(DAYS[i])) return i;
        return -1;
    }

    public static Parse of(String text, LocalDateTime now) {
        Parse p = new Parse();
        p.read(text == null ? "" : text, now);
        return p;
    }

    private void read(String text, LocalDateTime now) {
        s = text;
        Matcher url = Pattern.compile("(?i)https?://\\S+").matcher(s);
        if (url.find()) {
            link = url.group().replaceAll("[).,>\\]]+$", "");
            s = s.substring(0, url.start()) + " " + s.substring(url.end());
        }
        s = s.replaceAll("\\s+", " ").trim();

        if (take("(?:in|after) (\\d{1,3}|an?|half an) ?(minutes?|mins?|hours?|hrs?)")) {
            String n = m.group(1).toLowerCase(Locale.ENGLISH);
            boolean hours = m.group(2).toLowerCase(Locale.ENGLISH).startsWith("h");
            long min = n.startsWith("half") ? 30 : (n.startsWith("a") ? 1 : Long.parseLong(n)) * (hours ? 60 : 1);
            at = now.plusMinutes(min);
            if (at.getSecond() > 0 || at.getNano() > 0) at = at.truncatedTo(ChronoUnit.MINUTES).plusMinutes(1);
            timed = true;
            name();
            return;
        }

        LocalDate date = null;
        if (take("every ?day|daily|everyday")) days = 127;
        else if (take("(?:every |on )?week ?days?|(?:every )?mon(?:day)? to fri(?:day)?")) days = 31;
        else if (take("(?:every |on )?weekends?")) days = 96;
        else if (take("(?:every|on)? ?(" + DAY + "s)(?:(?:,| and|, and) (" + DAY + "s?))*")
                || take("every (" + DAY + "|mon|tue|wed|thu|fri|sat|sun)(?:(?:,| and|, and) (?:" + DAY + "|mon|tue|wed|thu|fri|sat|sun))*")) {
            Matcher d = Pattern.compile("(?i)\\b(mon|tue|wed|thu|fri|sat|sun)").matcher(m.group());
            while (d.find()) days |= 1 << day(d.group());
        }
        LocalDate today = now.toLocalDate();
        boolean tonight = false;
        if (take("(?:the )?day after tomorrow")) date = today.plusDays(2);
        else if (take("tomorrow|tomorow|tommorow|tommorrow|tmrw|tmr")) date = today.plusDays(1);
        else if (take("today")) date = today;
        else if (take("tonight")) { date = today; tonight = true; }
        else if (take("(?:on )?(\\d{1,2})[/-](\\d{1,2})(?:[/-](\\d{4}|\\d{2}))?"))
            date = date(m.group(1), Integer.parseInt(m.group(2)), m.group(3), today);
        else if (take("(?:on )?(?:the )?(\\d{1,2})(?:st|nd|rd|th)? (?:of )?" + MONTH + "(?:,? (\\d{4}))?"))
            date = date(m.group(1), month(m.group(2)), m.group(3), today);
        else if (take("(?:on )?" + MONTH + " (\\d{1,2})(?:st|nd|rd|th)?(?:,? (\\d{4}))?"))
            date = date(m.group(2), month(m.group(1)), m.group(3), today);
        else if (days == 0 && take("(?:on |this |next |coming )?(" + DAY + ")")) {
            int ahead = (day(m.group(1)) + 1 - today.getDayOfWeek().getValue() + 7) % 7;
            date = today.plusDays(ahead);
        }
        boolean sameDayName = date != null && date.equals(today) && m.groupCount() == 1;

        int part = tonight ? 2 : 0; // 1 is morning, 2 is afternoon or later
        if (take("(?:in the |this )?morning")) part = 1;
        else if (take("(?:in the |this )?(?:afternoon|evening)|at night")) part = 2;

        int h = -1, min = 0;
        if (take("(?:at |by |from |@ ?)?(\\d{1,2})(?:[:.](\\d{2}))? ?(a|p)\\.?m\\.?")) {
            h = Integer.parseInt(m.group(1));
            min = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
            boolean pm = m.group(3).equalsIgnoreCase("p");
            if (h >= 1 && h <= 12) h = h % 12 + (pm ? 12 : 0);
        } else if (take("(?:at )?(?:12 )?(noon|midnight)")) {
            boolean noon = m.group(1).equalsIgnoreCase("noon");
            h = noon ? 12 : 0;
            if (!noon && date != null) date = date.plusDays(1); // "tonight at midnight" is the end of today
        } else if (take("(?:at |by |from |@ ?)?(\\d{1,2}):(\\d{2})") || take("(?:at|by|@) ?(\\d{1,2})(?:[.](\\d{2}))?(?: ?o'?clock)?")
                || take("(\\d{1,2})() ?o'?clock")) {
            h = Integer.parseInt(m.group(1));
            String mm = m.group(2);
            min = mm == null || mm.isEmpty() ? 0 : Integer.parseInt(mm);
            if (h >= 1 && h < 12 && !m.group(1).startsWith("0")) h = guess(h, min, part, date, now);
        }
        if (h > 23 || min > 59) h = -1;
        timed = h >= 0;
        if (!timed) {
            LocalDateTime soon = now.truncatedTo(ChronoUnit.HOURS).plusHours(1);
            at = date == null ? soon : date.atTime(date.equals(today) ? soon.getHour() : 9, 0);
        } else {
            at = (date == null ? today : date).atTime(h, min);
            if (!at.isAfter(now)) {
                if (date == null) at = at.plusDays(1);
                else if (sameDayName) at = at.plusDays(7); // "Monday at 9", said on Monday at noon
            }
        }
        name();
    }

    /** "at 5" with no am or pm. Today means the next 5 o'clock. On another day, 1 to 6 means the afternoon. */
    private static int guess(int h, int min, int part, LocalDate date, LocalDateTime now) {
        if (part == 1) return h;
        if (part == 2) return h + 12;
        if (date == null || date.equals(now.toLocalDate())) {
            LocalDate d = now.toLocalDate();
            if (d.atTime(h, min).isAfter(now)) return h;
            if (d.atTime(h + 12, min).isAfter(now)) return h + 12;
        }
        return h <= 6 ? h + 12 : h;
    }

    private static int month(String w) {
        return MONTHS.indexOf(w.toLowerCase(Locale.ENGLISH).substring(0, 3)) / 3 + 1;
    }

    private static LocalDate date(String day, int month, String year, LocalDate today) {
        try {
            int y = year == null ? today.getYear() : Integer.parseInt(year);
            LocalDate d = LocalDate.of(y < 100 ? 2000 + y : y, month, Integer.parseInt(day));
            return year == null && d.isBefore(today) ? d.plusYears(1) : d;
        } catch (java.time.DateTimeException e) {
            return null;
        }
    }

    private void name() {
        String t = s.replaceAll("[ |]*\\|[ |]*", " ").replaceAll("\\s+", " ").trim();
        String before;
        do {
            before = t;
            t = t.replaceFirst("(?i)^(?:hey|hi|please|can you|could you|and|so|that|then)\\b[ ,]*", "")
                 .replaceFirst("(?i)^(?:set|add|create|make) (?:me )?(?:a |an )?(?:reminder|call|alarm)\\b ?(?:to|for|about)?\\b ?", "")
                 .replaceFirst("(?i)^(?:remind|call|ring|wake) me\\b(?: up)? ?(?:to|for|about|that)?\\b ?", "")
                 .replaceFirst("(?i)^(?:i have|i've got|i need|i've|i want|there is|there's)\\b ?(?:to\\b)? ?", "")
                 .replaceFirst("(?i)^(?:a|an|the|my) ", "")
                 .replaceFirst("(?i)[ ,.;:-]+(?:at|on|by|for|from|in|to|every|and|about)?[ ,.;:-]*$", "")
                 .replaceFirst("(?i)^(?:at|on|by|for|from|about)$", "")
                 .replaceFirst("^[ ,.;:-]+", "").trim();
        } while (!t.equals(before));
        if (t.length() > 120) t = t.substring(0, 120).trim();
        title = t.isEmpty() ? "" : t.substring(0, 1).toUpperCase(Locale.ENGLISH) + t.substring(1);
        boolean meeting = Pattern.compile("(?i)\\b(meeting|call|interview|stand-?up|sync|class|appointment|demo|review|webinar|session|discussion|kt)\\b")
                .matcher(title).find() || !link.isEmpty();
        // "in 20 minutes" means exactly then.
        lead = meeting && !relative() ? 5 : 0;
    }

    private boolean relative() { return m != null && m.group().toLowerCase(Locale.ENGLISH).matches("(?:in|after) .*(?:min|hour|hr).*"); }
}
