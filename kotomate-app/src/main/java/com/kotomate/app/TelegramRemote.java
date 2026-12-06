package com.kotomate.app;

import com.kotomate.core.config.ProfileConfig.SafetyConfig;
import com.kotomate.core.logging.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Remote control from the phone: polls the Telegram bot for new messages every {@link #POLL_MS} while commands are
 * switched on, and answers only the configured chat. Messages written before the polling started are skipped, so an
 * old "/devam" never resumes the bot by surprise.
 *
 * <ul>
 *   <li>/durum: status and session summary (with a screenshot)</li>
 *   <li>/duraklat: pause like F12</li>
 *   <li>/devam: resume like F11</li>
 *   <li>/ekran: screenshot only</li>
 * </ul>
 */
public final class TelegramRemote {
    static final long POLL_MS = 4_000;

    /** What the app does for a command; returns the reply. */
    public interface Handler {
        Reply handle(String command);
    }

    public record Reply(String text, byte[] photo) {
    }

    /** One incoming message. */
    record Update(long id, String chatId, String text) {
    }

    private final Supplier<SafetyConfig> safety;
    private final BooleanSupplier enabled;
    private final Notifier notifier;
    private final Handler handler;
    private volatile boolean running;
    private volatile Thread thread;
    /** Next update id to ask for; -1 until the backlog was skipped. */
    private long offset = -1;

    public TelegramRemote(Supplier<SafetyConfig> safety, BooleanSupplier enabled, Notifier notifier, Handler handler) {
        this.safety = safety;
        this.enabled = enabled;
        this.notifier = notifier;
        this.handler = handler;
    }

    public synchronized void start() {
        if (running) return;
        running = true;
        thread = Thread.ofVirtual().name("TelegramRemote").start(this::loop);
    }

    public void stop() {
        running = false;
        Thread t = thread;
        if (t != null) t.interrupt();
    }

    private void loop() {
        while (running) {
            try {
                Thread.sleep(POLL_MS);
                pollOnce();
            } catch (InterruptedException e) {
                return;
            } catch (RuntimeException e) {
                Log.warn("TelegramRemote", "komut okunamadı: " + e.getClass().getSimpleName());
            }
        }
    }

    /** One poll; returns how many commands were handled. Package-visible for tests. */
    synchronized int pollOnce() {
        SafetyConfig c = safety.get();
        if (c == null || !c.telegramReady() || !enabled.getAsBoolean()) {
            offset = -1; // switched off: skip whatever arrives meanwhile when it comes back on
            return 0;
        }
        String body;
        try {
            Notifier.Response r = notifier.transport().post(Notifier.TELEGRAM_API + c.telegramToken() + "/getUpdates",
                    "application/json", "{\"offset\":" + offset + ",\"timeout\":0}");
            if (r.status() / 100 != 2) return 0;
            body = r.body();
        } catch (Exception e) {
            return 0;
        }
        List<Update> updates = parse(body);
        if (updates.isEmpty()) {
            if (offset < 0) offset = 0;
            return 0;
        }
        long last = updates.getLast().id();
        if (offset < 0) {
            offset = last + 1; // backlog: acknowledge, do not run
            return 0;
        }
        offset = last + 1;
        int handled = 0;
        for (Update u : updates) {
            if (!c.telegramChatId().strip().equals(u.chatId())) continue;
            String cmd = command(u.text());
            if (cmd == null) continue;
            Reply reply = handler.handle(cmd);
            if (reply != null) notifier.reply(reply.text(), reply.photo());
            handled++;
        }
        return handled;
    }

    /** "/durum@KotomateBot  " → "durum"; null when the text is not a command. */
    static String command(String text) {
        if (text == null) return null;
        String t = text.strip();
        if (!t.startsWith("/")) return null;
        t = t.substring(1);
        int cut = t.length();
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            if (ch == '@' || Character.isWhitespace(ch)) {
                cut = i;
                break;
            }
        }
        t = t.substring(0, cut).toLowerCase(java.util.Locale.ROOT);
        return t.isEmpty() ? null : t;
    }

    private static final Pattern UPDATE_ID = Pattern.compile("\"update_id\"\\s*:\\s*(\\d+)");
    private static final Pattern CHAT_ID = Pattern.compile("\"chat\"\\s*:\\s*\\{\\s*\"id\"\\s*:\\s*(-?\\d+)");
    private static final Pattern TEXT = Pattern.compile("\"text\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");

    /** Pulls update id, chat id and text out of a getUpdates answer (no JSON library on purpose). */
    static List<Update> parse(String json) {
        List<Update> out = new ArrayList<>();
        if (json == null) return out;
        Matcher m = UPDATE_ID.matcher(json);
        List<int[]> spans = new ArrayList<>();
        List<Long> ids = new ArrayList<>();
        while (m.find()) {
            spans.add(new int[]{m.start(), 0});
            ids.add(Long.parseLong(m.group(1)));
        }
        for (int i = 0; i < spans.size(); i++) {
            int from = spans.get(i)[0];
            int to = i + 1 < spans.size() ? spans.get(i + 1)[0] : json.length();
            String part = json.substring(from, to);
            Matcher c = CHAT_ID.matcher(part);
            Matcher t = TEXT.matcher(part);
            out.add(new Update(ids.get(i), c.find() ? c.group(1) : null, t.find() ? unescape(t.group(1)) : null));
        }
        return out;
    }

    static String unescape(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch != '\\' || i + 1 >= s.length()) {
                b.append(ch);
                continue;
            }
            char n = s.charAt(++i);
            switch (n) {
                case 'n' -> b.append('\n');
                case 't' -> b.append('\t');
                case 'u' -> {
                    if (i + 4 < s.length()) {
                        b.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                        i += 4;
                    }
                }
                default -> b.append(n);
            }
        }
        return b.toString();
    }
}
