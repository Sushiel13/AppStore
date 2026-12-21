package com.appbucket.tvremote.core;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** The small part of protobuf that the TV protocol needs: varints, bytes and nested messages. */
public final class Pb {
    static final int MAX_MESSAGE = 1 << 20;

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    public Pb num(int field, long value) {
        varint(out, (long) field << 3);
        varint(out, value);
        return this;
    }

    public Pb bytes(int field, byte[] value) {
        varint(out, ((long) field << 3) | 2);
        varint(out, value.length);
        out.write(value, 0, value.length);
        return this;
    }

    public Pb str(int field, String value) {
        return bytes(field, value.getBytes(StandardCharsets.UTF_8));
    }

    public Pb msg(int field, Pb value) {
        return bytes(field, value.done());
    }

    public byte[] done() {
        return out.toByteArray();
    }

    private static void varint(ByteArrayOutputStream o, long v) {
        while ((v & ~0x7FL) != 0) {
            o.write((int) ((v & 0x7F) | 0x80));
            v >>>= 7;
        }
        o.write((int) v);
    }

    /** Writes one message with its length in front. */
    public static void send(OutputStream o, byte[] message) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(message.length + 5);
        varint(b, message.length);
        b.write(message, 0, message.length);
        o.write(b.toByteArray());
        o.flush();
    }

    /** Reads one length-prefixed message. */
    public static Msg receive(InputStream in) throws IOException {
        long len = 0;
        for (int shift = 0; ; shift += 7) {
            int b = in.read();
            if (b < 0) throw new EOFException("closed by TV");
            if (shift > 28) throw new IOException("bad message length");
            len |= (long) (b & 0x7F) << shift;
            if ((b & 0x80) == 0) break;
        }
        if (len > MAX_MESSAGE) throw new IOException("message too long");
        byte[] buf = new byte[(int) len];
        int off = 0;
        while (off < buf.length) {
            int n = in.read(buf, off, buf.length - off);
            if (n < 0) throw new EOFException("closed by TV");
            off += n;
        }
        return new Msg(buf);
    }

    /** A decoded message. Unknown fields are kept and ignored. */
    public static final class Msg {
        private static final class Field {
            int no;
            long num;
            byte[] data;
        }

        private final List<Field> fields = new ArrayList<>();
        private final byte[] src;
        private int pos;

        public Msg(byte[] src) throws IOException {
            this.src = src;
            while (pos < src.length) {
                long tag = readVarint();
                Field f = new Field();
                f.no = (int) (tag >>> 3);
                switch ((int) (tag & 7)) {
                    case 0: f.num = readVarint(); break;
                    case 1: skip(8); break;
                    case 5: skip(4); break;
                    case 2:
                        long n = readVarint();
                        if (n < 0 || n > src.length - pos) throw new IOException("bad field length");
                        f.data = java.util.Arrays.copyOfRange(src, pos, pos + (int) n);
                        pos += (int) n;
                        break;
                    default: throw new IOException("bad wire type");
                }
                fields.add(f);
            }
        }

        private void skip(int n) throws IOException {
            if (n > src.length - pos) throw new IOException("short message");
            pos += n;
        }

        private long readVarint() throws IOException {
            long v = 0;
            for (int shift = 0; shift < 64; shift += 7) {
                if (pos >= src.length) throw new IOException("short varint");
                byte b = src[pos++];
                v |= (long) (b & 0x7F) << shift;
                if ((b & 0x80) == 0) return v;
            }
            throw new IOException("bad varint");
        }

        private Field find(int no) {
            for (int i = fields.size() - 1; i >= 0; i--) if (fields.get(i).no == no) return fields.get(i);
            return null;
        }

        public boolean has(int no) {
            return find(no) != null;
        }

        public int num(int no) {
            Field f = find(no);
            return f == null ? 0 : (int) f.num;
        }

        public byte[] bytes(int no) {
            Field f = find(no);
            return f == null || f.data == null ? new byte[0] : f.data;
        }

        public String str(int no) {
            return new String(bytes(no), StandardCharsets.UTF_8);
        }

        /** The nested message, or an empty one when it is missing. */
        public Msg msg(int no) throws IOException {
            return new Msg(bytes(no));
        }
    }
}
