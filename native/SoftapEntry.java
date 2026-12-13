/*
 * The vendor AP store on this unit keeps two networks in /data/misc/wifi/softap.conf: the owner's
 * hotspot (entry 0) and the projection one (entry 1). Version 2 is a big-endian short version,
 * then repeated (ssid length, ssid, psk length, psk, auth) entries. iAP2 reads entry 1 through
 * WifiManager, so extsync updates it after setWifiApConfiguration.
 *
 * The layout is inferred from the unit's file. set() returns false on any other version, a short
 * file, a bad length, or a missing entry, so images with a different body keep the normal
 * WifiManager path.
 */
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;

final class SoftapEntry {
    private SoftapEntry() {}

    static boolean set(File f, int index, String ssid, String psk) throws IOException {
        if (!f.isFile()) return false;
        byte[] b = read(f), ns = ssid.getBytes("UTF-8"), np = psk.getBytes("UTF-8");
        if (ns.length > 64 || np.length > 64) return false;
        int p = 0;
        if (b.length < 2 || (((b[0] & 0xff) << 8) | (b[1] & 0xff)) != 2) return false;
        p = 2;
        ArrayList<int[]> spans = new ArrayList<>();
        while (p < b.length) {
            int start = p, sl, ss, pl, ps;
            if (p + 2 > b.length) return false;
            sl = ((b[p] & 0xff) << 8) | (b[p + 1] & 0xff);
            p += 2;
            if (sl > 64 || p + sl + 2 > b.length) return false;
            ss = p;
            p += sl;
            pl = ((b[p] & 0xff) << 8) | (b[p + 1] & 0xff);
            p += 2;
            if (pl > 64 || p + pl + 1 > b.length) return false;
            ps = p;
            p += pl + 1; // auth
            spans.add(new int[] {start, p, ss, sl, ps, pl});
        }
        if (index < 0 || index >= spans.size()) return false;
        int[] e = spans.get(index);
        if (same(b, e[2], e[3], ns) && same(b, e[4], e[5], np)) return false;
        ByteArrayOutputStream out = new ByteArrayOutputStream(b.length + ns.length + np.length);
        out.write(b, 0, e[0]);
        putShort(out, ns.length);
        out.write(ns);
        putShort(out, np.length);
        out.write(np);
        out.write(1); // WPA2_PSK
        out.write(b, e[1], b.length - e[1]);
        write(f, out.toByteArray(), b);
        return true;
    }

    private static boolean same(byte[] b, int at, int len, byte[] v) {
        if (len != v.length) return false;
        for (int i = 0; i < len; i++) if (b[at + i] != v[i]) return false;
        return true;
    }

    private static void putShort(ByteArrayOutputStream o, int v) {
        o.write((v >> 8) & 0xff);
        o.write(v & 0xff);
    }

    private static byte[] read(File f) throws IOException {
        RandomAccessFile r = new RandomAccessFile(f, "r");
        try {
            byte[] b = new byte[(int) r.length()];
            r.readFully(b);
            return b;
        } finally {
            r.close();
        }
    }

    private static void write(File f, byte[] b, byte[] old) throws IOException {
        File tmp = new File(f.getPath() + ".nemap");
        if (tmp.exists()) tmp.delete();
        tmp.createNewFile();
        tmp.setReadable(false, false);
        tmp.setReadable(true, true);
        tmp.setWritable(false, false);
        tmp.setWritable(true, true);
        tmp.setExecutable(false, false);
        FileOutputStream o = new FileOutputStream(tmp);
        try {
            o.write(b);
            o.getFD().sync();
        } finally {
            o.close();
        }
        if (!tmp.renameTo(f)) {
            if (f.delete() && tmp.renameTo(f)) return;
            tmp.delete();
            try {
                FileOutputStream back = new FileOutputStream(f);
                try { back.write(old); } finally { back.close(); }
            } catch (IOException ignored) { }
            throw new IOException("rename " + f);
        }
    }
}
