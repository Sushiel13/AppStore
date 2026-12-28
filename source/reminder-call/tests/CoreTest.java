import com.appbucket.remindercall.core.*;
import java.time.*;

public class CoreTest {
    static int bad, n;
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 28, 14, 51, 20); // a Monday
    static void eq(String what, Object got, Object want) {
        n++;
        if (!String.valueOf(got).equals(String.valueOf(want))) { bad++; System.out.println("FAIL " + what + ": got <" + got + "> want <" + want + ">"); }
    }
    static void p(String text, String title, String at, int days, int lead) {
        Parse x = Parse.of(text, NOW);
        eq(text, x.title + " | " + x.at + " | " + x.days + " | " + x.lead, title + " | " + at + " | " + days + " | " + lead);
    }
    static Rem rem(String date, int h, int m, int lead, int days) {
        Rem r = new Rem(); r.date = date; r.hour = h; r.minute = m; r.lead = lead; r.days = days; return r;
    }
    public static void main(String[] a) {
        p("Meeting today at 3 pm", "Meeting", "2026-12-28T15:00", 0, 5);
        p("I have a meeting to join today at 3 pm", "Meeting to join", "2026-12-28T15:00", 0, 5);
        p("remind me to call mom tomorrow at 9:30 am", "Call mom", "2026-12-29T09:30", 0, 5);
        p("Call mom at 5", "Call mom", "2026-12-28T17:00", 0, 5);
        p("Take medicine at 9", "Take medicine", "2026-12-28T21:00", 0, 0);
        p("Take medicine every day at 8 am", "Take medicine", "2026-12-29T08:00", 127, 0);
        p("standup weekdays at 10.15 am", "Standup", "2026-12-29T10:15", 31, 5);
        p("Gym every Monday and Thursday at 6:30 pm", "Gym", "2026-12-28T18:30", 9, 0);
        p("Water the plants every sat at 7 am", "Water the plants", "2026-12-29T07:00", 32, 0);
        p("in 20 minutes check the oven", "Check the oven", "2026-12-28T15:12", 0, 0);
        p("Standup in 1 minute", "Standup", "2026-12-28T14:53", 0, 0);
        p("KT session on Friday at 4", "KT session", "2027-01-01T16:00", 0, 5);
        p("Monday 9 am team sync", "Team sync", "2027-01-04T09:00", 0, 5);
        p("Pay rent on 5 Jan at 11 am", "Pay rent", "2027-01-05T11:00", 0, 0);
        p("Interview Jan 5th 2027 2:30pm", "Interview", "2027-01-05T14:30", 0, 5);
        p("Dentist 31/12 at 17:45", "Dentist", "2026-12-31T17:45", 0, 0);
        p("call me at 6 pm", "", "2026-12-28T18:00", 0, 0);
        p("wake me up at 6 am", "", "2026-12-29T06:00", 0, 0);
        p("dinner tonight at 8", "Dinner", "2026-12-28T20:00", 0, 0);
        p("Lunch tomorrow at noon", "Lunch", "2026-12-29T12:00", 0, 0);
        p("Meeting today at 2 pm", "Meeting", "2026-12-28T14:00", 0, 5); // passed; the screen says so
        p("Tea at 2 pm", "Tea", "2026-12-29T14:00", 0, 0);
        p("Pick up 2 cakes tomorrow at 6 in the evening", "Pick up 2 cakes", "2026-12-29T18:00", 0, 0);
        p("Meeting at 12:15 am", "Meeting", "2026-12-29T00:15", 0, 5);
        p("Sunday lunch", "Lunch", "2027-01-03T09:00", 0, 0);
        p("", "", "2026-12-28T15:00", 0, 0);
        p("Pay on 31 Feb at 5 pm", "Pay", "2026-12-28T17:00", 0, 0);
        Parse l = Parse.of("Team meeting 4pm https://meet.google.com/abc-defg-hij.", NOW);
        eq("link", l.link + " " + l.title + " " + l.at, "https://meet.google.com/abc-defg-hij Team meeting 2026-12-28T16:00");
        eq("no time", Parse.of("Buy milk", NOW).timed, false);

        Rem r = rem("2026-12-28", 15, 0, 5, 0);
        LocalDateTime e = Plan.next(r, NOW);
        eq("once", e + " " + Plan.callAt(e, 5, NOW), "2026-12-28T15:00 2026-12-28T14:55");
        eq("lead passed", Plan.callAt(e, 15, NOW), "2026-12-28T15:00");
        r.done = Plan.sec(e);
        eq("no second call for the same event", Plan.next(r, LocalDateTime.of(2026, 12, 28, 14, 55)), null);
        eq("past", Plan.next(rem("2026-12-28", 14, 0, 0, 0), NOW), null);
        r = rem("2026-12-28", 15, 0, 5, 31);
        r.done = Plan.sec(LocalDateTime.of(2026, 12, 28, 15, 0));
        eq("repeat goes to tomorrow after today's call", Plan.next(r, LocalDateTime.of(2026, 12, 28, 14, 55)), "2026-12-29T15:00");
        r.done = 0;
        eq("weekday skips weekend", Plan.next(r, LocalDateTime.of(2027, 1, 1, 15, 0)), "2027-01-04T15:00");
        r = rem("2026-12-28", 14, 55, 0, 1); r.done = Plan.sec(LocalDateTime.of(2026, 12, 28, 14, 55));
        eq("weekly", Plan.next(r, NOW), "2027-01-04T14:55");
        eq("starts later", Plan.next(rem("2027-02-01", 9, 0, 0, 127), NOW), "2027-02-01T09:00");
        r = rem("2026-12-29", 0, 2, 10, 0);
        eq("lead over midnight", Plan.callAt(Plan.next(r, NOW), 10, NOW), "2026-12-28T23:52");
        eq("round trip", Plan.time(Plan.sec(NOW)), NOW);

        eq("say", Say.call("Asha", "Meeting", LocalDateTime.of(2026, 12, 28, 15, 0), LocalDateTime.of(2026, 12, 28, 14, 55, 3)),
                "Hi Asha. This is your reminder call. Meeting, at 3 PM. That's in 5 minutes.");
        eq("say now", Say.call("", "Tea", LocalDateTime.of(2026, 12, 28, 15, 30), LocalDateTime.of(2026, 12, 28, 15, 30, 8)),
                "Hello. This is your reminder call. Tea, at 3:30 PM. That's now.");
        eq("late", Say.gap(LocalDateTime.of(2026, 12, 28, 15, 0), LocalDateTime.of(2026, 12, 28, 15, 10)), "That was 10 minutes ago.");
        System.out.println(bad == 0 ? "ALL PASSED " + n : bad + " of " + n + " failed");
        System.exit(bad == 0 ? 0 : 1);
    }
}
