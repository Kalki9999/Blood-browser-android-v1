package dev.blood.browser;

import java.io.*;
import java.net.*;
import java.util.regex.*;
import javax.net.ssl.HttpsURLConnection;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Reader {
    static { System.loadLibrary("bridge"); }
    private static native byte[] run(int operation, byte[] input, byte[] argument, byte[] charset);

    static String render(int operation, byte[] input, String argument, String charset) throws IOException {
        byte[] json = run(operation, input, argument.getBytes(UTF_8), charset.getBytes(UTF_8));
        if (json == null) throw new IOException("Reader limit reached. Try Live mode.");
        return new String(json, UTF_8);
    }

    static URI secure(String address) throws IOException {
        try {
            URI u = new URI(address);
            if ("https".equalsIgnoreCase(u.getScheme()) && u.getHost() != null
                    && u.getUserInfo() == null && u.getPort() <= 65535) return u;
        } catch (URISyntaxException ignored) {}
        throw new IOException("Enter a valid HTTPS address without sign-in details.");
    }

    static String address(String input) throws IOException {
        String s = input.trim();
        if (s.isEmpty()) throw new IOException("Enter an address or search term.");
        if (!s.contains("://") && (s.contains(" ") || (!s.contains(".") && !s.contains(":"))))
            return "https://html.duckduckgo.com/html/?q=" + URLEncoder.encode(s, "UTF-8");
        if (!s.contains("://")) s = "https://" + s;
        return secure(s).toASCIIString();
    }

    // The reader makes one bounded request at a time, independent of Live cookies.
    private static final Pattern CHARSET = Pattern.compile("(?i)charset\\s*=\\s*[\"']?([^;\"'\\s]+)");
    static class Result {
        final String url, json;
        Result(String url, String json) { this.url = url; this.json = json; }
    }

    static Result fetch(String address) throws IOException {
        URI uri = secure(address);
        for (int count = 0; count <= 6; count++) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            HttpsURLConnection c = (HttpsURLConnection)uri.toURL().openConnection();
            try {
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(12000);
                c.setReadTimeout(15000);
                c.setUseCaches(false);
                c.setRequestProperty("Accept", "text/html, application/xhtml+xml");
                c.setRequestProperty("User-Agent", "BloodBrowser/0.1 (Android; Reader)");
                int status = c.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String next = c.getHeaderField("Location");
                    if (next == null) throw new IOException("Missing redirect address.");
                    uri = secure(new URL(uri.toURL(), next).toString());
                    continue;
                }
                if (status != 200) throw new IOException("Site returned HTTP " + status + ".");
                String type = c.getContentType();
                if (type == null || !type.matches("(?i)(text/html|application/xhtml\\+xml)(\\s*;.*)?"))
                    throw new IOException("Reader opens HTML pages only.");
                Matcher m = CHARSET.matcher(type);
                try (InputStream in = c.getInputStream()) {
                    return new Result(uri.toASCIIString(), render(0, limited(in), uri.toASCIIString(),
                            m.find() ? m.group(1) : ""));
                }
            } finally { c.disconnect(); }
        }
        throw new IOException("Too many redirects.");
    }

    static byte[] limited(InputStream in) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[16384];
        int n;
        while ((n = in.read(buffer)) != -1) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            if (bytes.size() + n > 2 * 1024 * 1024) throw new IOException("Page exceeds 2 MB.");
            bytes.write(buffer, 0, n);
        }
        return bytes.toByteArray();
    }
}
