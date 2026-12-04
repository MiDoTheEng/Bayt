package app.bayt;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

final class Util {
    private Util() {}

    static String sha1(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] d = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (byte x : d) b.append(String.format("%02x", x & 0xff));
            return b.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode()) + "0000000000000000";
        }
    }

    static float clamp(double v) { return (float) Math.max(0, Math.min(1, v)); }

    static float ease(double v) {   // smooth ease-in-out
        float x = clamp(v);
        return x * x * (3 - 2 * x);
    }
}
