package com.appbucket.remindercall;

import android.content.Context;
import android.content.SharedPreferences;

import com.appbucket.remindercall.core.Rem;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Reminders and settings, kept in the app's private storage. */
final class Store {
    private Store() {}

    static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("reminders", Context.MODE_PRIVATE);
    }

    static String name(Context c) { return prefs(c).getString("name", ""); }

    static boolean loud(Context c) { return prefs(c).getBoolean("loud", true); }

    static synchronized List<Rem> all(Context c) {
        List<Rem> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("list", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(read(a.getJSONObject(i)));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return out;
    }

    static Rem get(Context c, String id) {
        for (Rem r : all(c)) if (r.id.equals(id)) return r;
        return null;
    }

    static synchronized void put(Context c, Rem r) {
        List<Rem> l = all(c);
        l.removeIf(x -> x.id.equals(r.id));
        l.add(r);
        for (int i = 0, past = (int) l.stream().filter(x -> x.planAt == 0).count(); past > 30; ) // Old finished calls.
            if (l.get(i).planAt == 0) { l.remove(i); past--; } else i++;
        save(c, l);
    }

    static synchronized void remove(Context c, String id) {
        List<Rem> l = all(c);
        l.removeIf(x -> x.id.equals(id));
        save(c, l);
    }

    private static void save(Context c, List<Rem> l) {
        JSONArray a = new JSONArray();
        try {
            for (Rem r : l) a.put(write(r));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        prefs(c).edit().putString("list", a.toString()).commit(); // The alarm must never outlive its reminder.
    }

    static Rem read(JSONObject o) {
        Rem r = new Rem();
        r.id = o.optString("id"); r.title = o.optString("title"); r.link = o.optString("link");
        r.date = o.optString("date"); r.last = o.optString("last");
        r.hour = o.optInt("hour"); r.minute = o.optInt("minute"); r.lead = o.optInt("lead"); r.days = o.optInt("days");
        r.done = o.optLong("done"); r.retryAt = o.optLong("retryAt"); r.retryEvent = o.optLong("retryEvent");
        r.tries = o.optInt("tries"); r.planAt = o.optLong("planAt"); r.planEvent = o.optLong("planEvent");
        return r;
    }

    static JSONObject write(Rem r) throws JSONException {
        return new JSONObject().put("id", r.id).put("title", r.title).put("link", r.link).put("date", r.date)
                .put("last", r.last).put("hour", r.hour).put("minute", r.minute).put("lead", r.lead).put("days", r.days)
                .put("done", r.done).put("retryAt", r.retryAt).put("retryEvent", r.retryEvent).put("tries", r.tries)
                .put("planAt", r.planAt).put("planEvent", r.planEvent);
    }
}
