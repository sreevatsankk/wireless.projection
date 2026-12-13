import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

public final class SoftapEntryTest {
    public static void main(String[] a) throws Exception {
        File dir = new File(a[0]);
        File f = new File(dir, "softap.conf");
        byte[] two = conf("OWNER", "ownerpass", "OLD", "oldpass");
        write(f, two);
        check(SoftapEntry.set(f, 1, "EXT", "extpass12"), "entry 1 set");
        String s = new String(read(f), "ISO-8859-1");
        check(s.contains("OWNER") && s.contains("ownerpass"), "entry 0 kept");
        check(s.contains("EXT") && s.contains("extpass12"), "entry 1 replaced");
        check(!s.contains("OLD") && !s.contains("oldpass"), "old entry 1 gone");
        check(SoftapEntry.matches(f, 1, "EXT", "extpass12"), "entry 1 matches");
        check(!SoftapEntry.set(f, 1, "EXT", "extpass12"), "idempotent");
        check(SoftapEntry.copy(f, 0, 1), "entry 1 copied from entry 0");
        s = new String(read(f), "ISO-8859-1");
        check(s.contains("OWNER") && s.contains("ownerpass") && !s.contains("EXT"), "entry 1 is the hotspot's");
        check(!SoftapEntry.copy(f, 0, 1), "copy is idempotent");

        write(f, one("OWNER", "ownerpass"));
        byte[] before = read(f);
        check(!SoftapEntry.set(f, 1, "EXT", "extpass12"), "one entry is left alone");
        check(java.util.Arrays.equals(before, read(f)), "one entry file is unchanged");

        byte[] old = conf("OWNER", "ownerpass", "OLD", "oldpass");
        old[1] = 1; // version 1, a different body
        write(f, old);
        before = read(f);
        check(!SoftapEntry.set(f, 1, "EXT", "extpass12"), "version 1 is left alone");
        check(java.util.Arrays.equals(before, read(f)), "version 1 file is unchanged");

        write(f, new byte[] {0, 2, 0, 9, 'A'});
        before = read(f);
        check(!SoftapEntry.set(f, 1, "EXT", "extpass12"), "truncated file is left alone");
        check(java.util.Arrays.equals(before, read(f)), "truncated file is unchanged");

        byte[] trailing = conf("OWNER", "ownerpass", "OLD", "oldpass");
        byte[] more = java.util.Arrays.copyOf(trailing, trailing.length + 1);
        write(f, more);
        before = read(f);
        check(!SoftapEntry.set(f, 1, "EXT", "extpass12"), "trailing byte is left alone");
        check(java.util.Arrays.equals(before, read(f)), "trailing byte file is unchanged");

        System.out.println("softap_test: PASS");
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    private static byte[] one(String ssid, String psk) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0);
        o.write(2);
        put(o, ssid);
        put(o, psk);
        o.write(1);
        return o.toByteArray();
    }

    private static byte[] conf(String s0, String p0, String s1, String p1) throws Exception {
        byte[] a = one(s0, p0), b = one(s1, p1);
        byte[] out = new byte[a.length + b.length - 2];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 2, out, a.length, b.length - 2);
        return out;
    }

    private static void put(ByteArrayOutputStream o, String s) throws Exception {
        byte[] b = s.getBytes("UTF-8");
        o.write((b.length >> 8) & 0xff);
        o.write(b.length & 0xff);
        o.write(b);
    }

    private static void write(File f, byte[] b) throws Exception {
        FileOutputStream o = new FileOutputStream(f);
        try { o.write(b); } finally { o.close(); }
    }

    private static byte[] read(File f) throws Exception {
        FileInputStream i = new FileInputStream(f);
        try {
            byte[] b = new byte[(int) f.length()];
            int n = 0;
            while (n < b.length) {
                int r = i.read(b, n, b.length - n);
                if (r < 0) break;
                n += r;
            }
            return b;
        } finally {
            i.close();
        }
    }
}
