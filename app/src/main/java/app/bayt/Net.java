package app.bayt;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;

final class Net {
    private Net() {}

    static final class HttpError extends IOException {
        final int code;
        HttpError(int code, String msg) { super(msg); this.code = code; }
    }

    static boolean busy(Exception e) {
        if (e instanceof HttpError) {
            int c = ((HttpError) e).code;
            return c == 429 || c == 500 || c == 502 || c == 503 || c == 504;
        }
        // dropped or reset connections (network switch, app paused) are worth another try too
        return e instanceof java.net.SocketTimeoutException || e instanceof java.net.SocketException
            || e instanceof java.io.EOFException || e instanceof javax.net.ssl.SSLException
            || (e != null && !(e instanceof HttpError) && !(e instanceof java.net.UnknownHostException)
                && String.valueOf(e.getMessage()).toLowerCase().matches(".*(reset|abort|closed|unexpected end|broken pipe).*"));
    }

    /** Retries automatically when the server is busy (503 / 429 / 5xx / timeout): waits 2, 5, then 10 seconds. */
    static byte[] get(String url, Map<String, String> headers) throws IOException {
        return post(url, headers, null);
    }

    static byte[] post(String url, Map<String, String> headers, byte[] body) throws IOException {
        long[] waits = {2000, 5000, 10000};
        for (int attempt = 0; ; attempt++) {
            try {
                return postOnce(url, headers, body, 30000, 240000);
            } catch (IOException e) {
                if (!busy(e) || attempt >= waits.length) throw e;
                try { Thread.sleep(waits[attempt]); } catch (InterruptedException ie) { throw e; }
            }
        }
    }

    /** One POST with explicit timeouts and no automatic retries (the caller decides what to do). */
    static byte[] postTimed(String url, Map<String, String> headers, byte[] body, int connectMs, int readMs) throws IOException {
        return postOnce(url, headers, body, connectMs, readMs);
    }

    /** One fast GET, no retries (short timeouts) — for quick checks that must not hold things up. */
    static byte[] quickGet(String url, Map<String, String> headers) throws IOException {
        return postOnce(url, headers, null, 6000, 8000);
    }

    private static byte[] postOnce(String url, Map<String, String> headers, byte[] body, int connectMs, int readMs) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(connectMs);
        c.setReadTimeout(readMs);
        for (Map.Entry<String, String> e : headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestMethod("POST");
            try (OutputStream o = c.getOutputStream()) { o.write(body); }
        } else {
            c.setRequestMethod("GET");
            if (!headers.containsKey("User-Agent")) c.setRequestProperty("User-Agent", "Bayt");
        }
        int code = c.getResponseCode();
        InputStream in = (code >= 200 && code < 300) ? c.getInputStream() : c.getErrorStream();
        byte[] data = in == null ? new byte[0] : readAll(in);
        c.disconnect();
        if (code < 200 || code >= 300) {
            String msg = new String(data, StandardCharsets.UTF_8);
            try {
                JSONObject j = new JSONObject(msg);
                Object err = j.opt("error");
                if (err instanceof JSONObject) msg = ((JSONObject) err).optString("message", msg);
            } catch (Exception ignored) { }
            if (msg.length() > 400) msg = msg.substring(0, 400);
            if (msg.trim().isEmpty()) msg = "(no details)";
            throw new HttpError(code, "HTTP " + code + ": " + msg);
        }
        return data;
    }

    static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[32768];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        in.close();
        return b.toByteArray();
    }
}
