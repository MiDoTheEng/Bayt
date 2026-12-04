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

    static byte[] post(String url, Map<String, String> headers, byte[] body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(30000);
        c.setReadTimeout(240000);
        c.setDoOutput(true);
        c.setRequestMethod("POST");
        for (Map.Entry<String, String> e : headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
        try (OutputStream o = c.getOutputStream()) { o.write(body); }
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
            throw new IOException("HTTP " + code + ": " + msg);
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
