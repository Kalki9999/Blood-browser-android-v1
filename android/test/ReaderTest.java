package dev.blood.browser;

import java.io.*;
import static java.nio.charset.StandardCharsets.UTF_8;

public final class ReaderTest {
    public static void main(String[] args) throws Exception {
        assert Reader.address("example.org").equals("https://example.org");
        assert Reader.address("red fox").endsWith("q=red+fox");
        for (String target : new String[]{"http://example.org", "javascript:alert(1)", "file:///x",
                                         "https://real.example@other.example", "https://x:99999"}) {
            try {
                Reader.secure(target);
                throw new AssertionError(target);
            } catch (IOException expected) {}
        }
        try {
            Reader.limited(new ByteArrayInputStream(new byte[2097153]));
            throw new AssertionError("input limit");
        } catch (IOException expected) {}
        String html = "<title>Résumé</title><body><h1>🍵 Tea</h1><script>private()</script><a href='/shop'>Buy</a>";
        for (int i = 0; i < 10; i++) {
            String json = Reader.render(0, html.getBytes(UTF_8), "https://test.org/?utm_medium=x", "utf-8");
            assert json.contains("Résumé") && json.contains("🍵 Tea") && !json.contains("private()") : json;
            assert json.contains("https://test.org/shop") && !json.contains("utm_medium") : json;
            String delta = Reader.render(1, "first\nold".getBytes(UTF_8), "new\nfirst", "");
            assert delta.equals("{\"added\":[\"new\"],\"removed\":[\"old\"]}") : delta;
        }
        if (args.length > 0) {
            Reader.Result result = Reader.fetch(args[0]);
            System.out.println(result.url + " " + result.json.substring(0, Math.min(180, result.json.length())));
        }
        System.out.println("Reader checks passed");
    }
}
