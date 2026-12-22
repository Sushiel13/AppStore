package com.appbucket.tvremote.core;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Small JSON reader and writer, so the protocol code also runs outside Android. */
final class Json {
    private final String s;
    private int p;

    private Json(String s) { this.s = s; }

    /** Maps, lists, strings, doubles, booleans and null. */
    static Object parse(String text) throws IOException {
        Json j = new Json(text);
        try {
            Object v = j.value(0);
            j.space();
            if (j.p != text.length()) throw new IOException("bad JSON");
            return v;
        } catch (StringIndexOutOfBoundsException | NumberFormatException e) {
            throw new IOException("bad JSON");
        }
    }

    /** {@code obj("a", 1, "b", "x")} */
    static Map<String, Object> obj(Object... pairs) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) m.put((String) pairs[i], pairs[i + 1]);
        return m;
    }

    /** Follows keys into nested objects; null when any is missing. */
    static Object at(Object o, String... path) {
        for (String k : path) {
            if (!(o instanceof Map)) return null;
            o = ((Map<?, ?>) o).get(k);
        }
        return o;
    }

    static String str(Object o, String... path) {
        Object v = at(o, path);
        return v instanceof String ? (String) v : "";
    }

    static int num(Object o, int otherwise, String... path) {
        Object v = at(o, path);
        return v instanceof Double ? ((Double) v).intValue() : otherwise;
    }

    static List<?> list(Object o, String... path) {
        Object v = at(o, path);
        return v instanceof List ? (List<?>) v : new ArrayList<>();
    }

    private void space() {
        while (p < s.length() && " \t\r\n".indexOf(s.charAt(p)) >= 0) p++;
    }

    private boolean take(char c) {
        space();
        if (s.charAt(p) != c) return false;
        p++;
        return true;
    }

    private void need(char c) throws IOException {
        if (!take(c)) throw new IOException("bad JSON");
    }

    private Object value(int depth) throws IOException {
        if (depth > 64) throw new IOException("JSON too deep");
        space();
        char c = s.charAt(p);
        if (c == '{') {
            p++;
            Map<String, Object> m = new LinkedHashMap<>();
            if (take('}')) return m;
            do {
                space();
                String k = string();
                need(':');
                m.put(k, value(depth + 1));
            } while (take(','));
            need('}');
            return m;
        }
        if (c == '[') {
            p++;
            List<Object> l = new ArrayList<>();
            if (take(']')) return l;
            do l.add(value(depth + 1)); while (take(','));
            need(']');
            return l;
        }
        if (c == '"') return string();
        if (s.startsWith("true", p)) { p += 4; return true; }
        if (s.startsWith("false", p)) { p += 5; return false; }
        if (s.startsWith("null", p)) { p += 4; return null; }
        int from = p;
        while (p < s.length() && "+-.eE0123456789".indexOf(s.charAt(p)) >= 0) p++;
        return Double.valueOf(s.substring(from, p));
    }

    private String string() throws IOException {
        if (s.charAt(p++) != '"') throw new IOException("bad JSON");
        StringBuilder b = new StringBuilder();
        while (true) {
            char c = s.charAt(p++);
            if (c == '"') return b.toString();
            if (c != '\\') { b.append(c); continue; }
            c = s.charAt(p++);
            switch (c) {
                case 'n': b.append('\n'); break;
                case 't': b.append('\t'); break;
                case 'r': b.append('\r'); break;
                case 'b': b.append('\b'); break;
                case 'f': b.append('\f'); break;
                case 'u': b.append((char) Integer.parseInt(s.substring(p, p + 4), 16)); p += 4; break;
                default: b.append(c);
            }
        }
    }

    static String write(Object o) {
        StringBuilder b = new StringBuilder();
        write(b, o);
        return b.toString();
    }

    private static void write(StringBuilder b, Object o) {
        if (o instanceof Map) {
            b.append('{');
            String sep = "";
            for (Map.Entry<?, ?> e : ((Map<?, ?>) o).entrySet()) {
                b.append(sep);
                write(b, e.getKey());
                b.append(':');
                write(b, e.getValue());
                sep = ",";
            }
            b.append('}');
        } else if (o instanceof List) {
            b.append('[');
            String sep = "";
            for (Object v : (List<?>) o) {
                b.append(sep);
                write(b, v);
                sep = ",";
            }
            b.append(']');
        } else if (o instanceof String) {
            b.append('"');
            for (char c : ((String) o).toCharArray()) {
                if (c == '"' || c == '\\') b.append('\\').append(c);
                else if (c < 32) b.append(String.format(java.util.Locale.US, "\\u%04x", (int) c));
                else b.append(c);
            }
            b.append('"');
        } else {
            b.append(o); // numbers, booleans, null
        }
    }
}
