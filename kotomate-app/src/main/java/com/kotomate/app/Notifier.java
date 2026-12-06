package com.kotomate.app;

import com.kotomate.core.config.ProfileConfig.SafetyConfig;
import com.kotomate.core.logging.Log;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sends short alerts to the user's phone through a Telegram bot and / or a Discord webhook (plain HTTPS, JDK
 * client only). Alerts go out on a virtual thread; the same kind of alert is sent at most once per
 * {@link #SAME_KIND_GAP_MS}. Nothing is sent unless alerts are on and a channel is filled in.
 */
public final class Notifier {
    static final long SAME_KIND_GAP_MS = 60_000;
    static final String TELEGRAM_API = "https://api.telegram.org/bot";

    /** One HTTP POST; returns the status code (or throws). Replaceable in tests. */
    public interface Transport {
        Response post(String url, String contentType, String body) throws Exception;

        /** Binary POST (multipart photo upload). */
        default Response postBytes(String url, String contentType, byte[] body) throws Exception {
            throw new UnsupportedOperationException("binary upload not supported");
        }
    }

    public record Response(int status, String body) {
    }

    private final Supplier<SafetyConfig> config;
    private final Transport transport;
    private final LongSupplier clock;
    private final boolean async;
    private final Map<String, Long> lastByKind = new ConcurrentHashMap<>();

    public Notifier(Supplier<SafetyConfig> config) {
        this(config, httpTransport(), System::currentTimeMillis, true);
    }

    Notifier(Supplier<SafetyConfig> config, Transport transport, LongSupplier clock, boolean async) {
        this.config = config;
        this.transport = transport;
        this.clock = clock;
        this.async = async;
    }

    /** Sends {@code text} (rate limited per {@code kind}) when alerts are enabled. */
    public void alert(String kind, String text) {
        alert(kind, text, null);
    }

    /**
     * Like {@link #alert(String, String)}, with a screenshot: {@code photo} (JPEG bytes, may return null) is taken on
     * the sending thread. If the photo upload fails the text still goes out.
     */
    public void alert(String kind, String text, Supplier<byte[]> photo) {
        SafetyConfig c = config.get();
        if (c == null || !c.alerts() || (!c.telegramReady() && !c.discordReady())) return;
        long now = clock.getAsLong();
        Long last = lastByKind.get(kind);
        if (last != null && now - last < SAME_KIND_GAP_MS) return;
        lastByKind.put(kind, now);
        Runnable send = () -> deliver(c, "Kotomate: " + text, photo == null ? null : photo.get());
        if (async) Thread.ofVirtual().name("Notifier").start(send);
        else send.run();
    }

    /** Waits between retries when a channel fails (internet down, rate limit): about 4 minutes in all. */
    static final long[] RETRY_MS = {15_000, 30_000, 60_000, 120_000};

    /** Sends to every channel; a failed channel is retried with back-off (async mode only). */
    private void deliver(SafetyConfig c, String text, byte[] photo) {
        boolean tg = c.telegramReady();
        boolean dc = c.discordReady();
        for (int attempt = 0; ; attempt++) {
            if (tg) tg = !ok("Telegram", photo != null ? sendTelegram(c, text, photo) : sendTelegram(c, text));
            if (dc) dc = !ok("Discord", photo != null ? sendDiscord(c, text, photo) : sendDiscord(c, text));
            if ((!tg && !dc) || !async || attempt >= RETRY_MS.length) return;
            try {
                Thread.sleep(RETRY_MS[attempt]);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private static boolean ok(String channel, String result) {
        Log.info("Notifier", channel + ": " + result);
        return "gönderildi".equals(result);
    }

    private String sendTelegram(SafetyConfig c, String text) {
        return result(() -> transport.post(TELEGRAM_API + c.telegramToken() + "/sendMessage",
                "application/x-www-form-urlencoded", "chat_id=" + enc(c.telegramChatId()) + "&text=" + enc(text)));
    }

    /** Photo with caption; falls back to plain text when the upload fails. */
    private String sendTelegram(SafetyConfig c, String text, byte[] jpeg) {
        String boundary = boundary();
        byte[] body = multipart(boundary, new String[][]{{"chat_id", c.telegramChatId()},
                {"caption", text.length() > 1000 ? text.substring(0, 1000) + "…" : text}}, "photo", jpeg);
        String r = result(() -> transport.postBytes(TELEGRAM_API + c.telegramToken() + "/sendPhoto",
                "multipart/form-data; boundary=" + boundary, body));
        return "gönderildi".equals(r) ? r : sendTelegram(c, text);
    }

    private String sendDiscord(SafetyConfig c, String text, byte[] jpeg) {
        String boundary = boundary();
        byte[] body = multipart(boundary, new String[][]{{"payload_json",
                "{\"content\":\"" + jsonEscape(text) + "\"}"}}, "files[0]", jpeg);
        String r = result(() -> transport.postBytes(c.discordWebhook(), "multipart/form-data; boundary=" + boundary,
                body));
        return "gönderildi".equals(r) ? r : sendDiscord(c, text);
    }

    /**
     * Direct reply to the configured Telegram chat (remote commands): not rate limited, sent on the caller's
     * thread, independent of the alert switch.
     */
    public String reply(String text, byte[] jpeg) {
        SafetyConfig c = config.get();
        if (c == null || !c.telegramReady()) return "Telegram ayarlı değil";
        String t = "Kotomate: " + text;
        return jpeg != null ? sendTelegram(c, t, jpeg) : sendTelegram(c, t);
    }

    Transport transport() {
        return transport;
    }

    private static String boundary() {
        return "kotomate" + Long.toHexString(System.nanoTime());
    }

    /** multipart/form-data with text fields and one JPEG file part. */
    static byte[] multipart(String boundary, String[][] fields, String fileField, byte[] jpeg) {
        var out = new java.io.ByteArrayOutputStream(jpeg.length + 512);
        StringBuilder head = new StringBuilder();
        for (String[] f : fields) {
            head.append("--").append(boundary).append("\r\n")
                    .append("Content-Disposition: form-data; name=\"").append(f[0]).append("\"\r\n")
                    .append("Content-Type: text/plain; charset=UTF-8\r\n\r\n")
                    .append(f[1]).append("\r\n");
        }
        head.append("--").append(boundary).append("\r\n")
                .append("Content-Disposition: form-data; name=\"").append(fileField)
                .append("\"; filename=\"ekran.jpg\"\r\n")
                .append("Content-Type: image/jpeg\r\n\r\n");
        out.writeBytes(head.toString().getBytes(StandardCharsets.UTF_8));
        out.writeBytes(jpeg);
        out.writeBytes(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return out.toByteArray();
    }

    private String sendDiscord(SafetyConfig c, String text) {
        return result(() -> transport.post(c.discordWebhook(), "application/json",
                "{\"content\":\"" + jsonEscape(text) + "\"}"));
    }

    /** Test button: sends right away regardless of the alert switch; returns one result line per channel. */
    public List<String> test() {
        SafetyConfig c = config.get();
        if (c == null || (!c.telegramReady() && !c.discordReady())) {
            return List.of("Telegram (token + chat ID) ya da Discord webhook girilmedi.");
        }
        return sendAll(c, "Kotomate: test bildirimi. Bu mesaj geldiyse bildirimler çalışıyor.");
    }

    private List<String> sendAll(SafetyConfig c, String text) {
        List<String> out = new ArrayList<>();
        if (c.telegramReady()) out.add("Telegram: " + sendTelegram(c, text));
        if (c.discordReady()) out.add("Discord: " + sendDiscord(c, text));
        return out;
    }

    /**
     * Looks up the chat ID of the last person who wrote to the bot (Telegram getUpdates). Returns null when the bot
     * has no messages yet or the token is wrong.
     */
    public String findTelegramChatId(String token) {
        if (token == null || token.isBlank()) return null;
        try {
            Response r = transport.post(TELEGRAM_API + token.strip() + "/getUpdates", "application/json", "{}");
            return r.status() / 100 == 2 ? lastChatId(r.body()) : null;
        } catch (Exception e) {
            return null;
        }
    }

    static String lastChatId(String json) {
        if (json == null) return null;
        Matcher m = Pattern.compile("\"chat\"\\s*:\\s*\\{\\s*\"id\"\\s*:\\s*(-?\\d+)").matcher(json);
        String id = null;
        while (m.find()) id = m.group(1);
        return id;
    }

    private interface Call {
        Response run() throws Exception;
    }

    private static String result(Call call) {
        try {
            Response r = call.run();
            return r.status() / 100 == 2 ? "gönderildi" : "hata (HTTP " + r.status() + ")";
        } catch (Exception e) {
            return "gönderilemedi (" + e.getClass().getSimpleName() + ")";
        }
    }

    static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    static String jsonEscape(String s) {
        StringBuilder b = new StringBuilder(s.length() + 8);
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> {
                    if (ch < 0x20) b.append(String.format("\\u%04x", (int) ch));
                    else b.append(ch);
                }
            }
        }
        return b.toString();
    }

    static Transport httpTransport() {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        return new Transport() {
            @Override
            public Response post(String url, String contentType, String body) throws Exception {
                return send(url, contentType, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
            }

            @Override
            public Response postBytes(String url, String contentType, byte[] body) throws Exception {
                return send(url, contentType, HttpRequest.BodyPublishers.ofByteArray(body));
            }

            private Response send(String url, String contentType, HttpRequest.BodyPublisher body) throws Exception {
                HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30))
                        .header("Content-Type", contentType).POST(body).build();
                HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
                return new Response(resp.statusCode(), resp.body());
            }
        };
    }
}
