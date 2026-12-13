/*
 * The vendor AP store on this unit keeps two networks in /data/misc/wifi/softap.conf: the owner's
 * hotspot (entry 0) and the projection one (entry 1). Version 2 is a big-endian short version,
 * then repeated (ssid length, ssid, psk length, psk, auth) entries. iAP2 reads entry 1 through
 * WifiManager, so extsync updates it after setWifiApConfiguration.
 *
 * The layout is inferred from the unit's file. set(), copy() and matches() return false on any
 * other version, a short file, a bad length, or a missing entry, so images with a different body
 * keep the normal WifiManager path. The stock WifiApConfigStore of all 14 Gen5W builds checked (2026-12)
 * writes one record instead (writeInt(3), SSID, ConnectivitySSID, auth, PSKs...), which
 * parse() turns down, so there extsync relies on setWifiApConfiguration alone. Writes go through the existing inode so owner, mode and the
 * SELinux label stay as WifiApConfigStore left them.
 */
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;

final class SoftapEntry {
    private SoftapEntry() {}

    /** Replace entry index with ssid/psk. Auth follows entry 0, or WPA2 when that is open. */
    static boolean set(File f, int index, String ssid, String psk) throws IOException {
        byte[] b = read(f);
        if (b == null) return false;
        ArrayList<int[]> spans = parse(b);
        if (spans == null || index < 0 || index >= spans.size()) return false;
        byte[] ns = ssid.getBytes("UTF-8"), np = psk.getBytes("UTF-8");
        if (ns.length > 64 || np.length > 64) return false;
        int[] e = spans.get(index);
        if (same(b, e[2], e[3], ns) && same(b, e[4], e[5], np)) return false;
        int auth = 1;
        if (!spans.isEmpty()) {
            int a = b[spans.get(0)[6]] & 0xff;
            if (a != 0) auth = a;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(b.length + ns.length + np.length);
        out.write(b, 0, e[0]);
        putShort(out, ns.length);
        out.write(ns);
        putShort(out, np.length);
        out.write(np);
        out.write(auth);
        out.write(b, e[1], b.length - e[1]);
        write(f, b, out.toByteArray());
        return true;
    }

    /** Make entry to the same bytes as entry from, as the softap.conf copy fix does. */
    static boolean copy(File f, int from, int to) throws IOException {
        byte[] b = read(f);
        if (b == null) return false;
        ArrayList<int[]> spans = parse(b);
        if (spans == null || from < 0 || to < 0 || from >= spans.size() || to >= spans.size()) return false;
        int[] a = spans.get(from), z = spans.get(to);
        if (a[1] - a[0] == z[1] - z[0] && same(b, a[0], a[1] - a[0], slice(b, z[0], z[1]))) return false;
        ByteArrayOutputStream out = new ByteArrayOutputStream(b.length);
        out.write(b, 0, z[0]);
        out.write(b, a[0], a[1] - a[0]);
        out.write(b, z[1], b.length - z[1]);
        write(f, b, out.toByteArray());
        return true;
    }

    static boolean matches(File f, int index, String ssid, String psk) throws IOException {
        byte[] b = read(f);
        if (b == null) return false;
        ArrayList<int[]> spans = parse(b);
        if (spans == null || index < 0 || index >= spans.size()) return false;
        int[] e = spans.get(index);
        return same(b, e[2], e[3], ssid.getBytes("UTF-8"))
                && same(b, e[4], e[5], psk.getBytes("UTF-8"));
    }

    /** {start, end, ssidStart, ssidLength, pskStart, pskLength, authPos}; null on another layout. */
    private static ArrayList<int[]> parse(byte[] b) {
        if (b.length < 2 || (((b[0] & 0xff) << 8) | (b[1] & 0xff)) != 2) return null;
        int p = 2;
        ArrayList<int[]> out = new ArrayList<>();
        while (p < b.length) {
            int start = p, sl, ss, pl, ps, auth;
            if (p + 2 > b.length) return null;
            sl = ((b[p] & 0xff) << 8) | (b[p + 1] & 0xff);
            p += 2;
            if (sl > 64 || p + sl + 2 > b.length) return null;
            ss = p;
            p += sl;
            pl = ((b[p] & 0xff) << 8) | (b[p + 1] & 0xff);
            p += 2;
            if (pl > 64 || p + pl + 1 > b.length) return null;
            ps = p;
            p += pl;
            auth = p;
            p++;
            out.add(new int[] {start, p, ss, sl, ps, pl, auth});
        }
        return out;
    }

    private static boolean same(byte[] b, int at, int len, byte[] v) {
        if (len != v.length) return false;
        for (int i = 0; i < len; i++) if (b[at + i] != v[i]) return false;
        return true;
    }

    private static byte[] slice(byte[] b, int from, int to) {
        byte[] v = new byte[to - from];
        System.arraycopy(b, from, v, 0, v.length);
        return v;
    }

    private static void putShort(ByteArrayOutputStream o, int v) {
        o.write((v >> 8) & 0xff);
        o.write(v & 0xff);
    }

    private static byte[] read(File f) throws IOException {
        if (!f.isFile()) return null;
        RandomAccessFile r = new RandomAccessFile(f, "r");
        try {
            byte[] b = new byte[(int) r.length()];
            r.readFully(b);
            return b;
        } finally {
            r.close();
        }
    }

    /** In place, so the inode keeps the owner, mode and SELinux label WifiApConfigStore set. */
    private static void write(File f, byte[] old, byte[] b) throws IOException {
        RandomAccessFile r = new RandomAccessFile(f, "rw");
        try {
            r.setLength(0);
            r.write(b);
            r.getFD().sync();
        } catch (IOException x) {
            try {
                r.setLength(0);
                r.write(old);
                r.getFD().sync();
            } catch (IOException ignored) { }
            throw x;
        } finally {
            r.close();
        }
    }
}
