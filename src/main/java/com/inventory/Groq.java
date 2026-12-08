package com.inventory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Groq chat-completions client (OpenAI-compatible API, with tool calling).
 * The API key comes from the GROQ_API_KEY environment variable, or from a
 * local, git-ignored .env file in the working directory. It is never stored in code.
 */
final class Groq {
    static final String URL = "https://api.groq.com/openai/v1/chat/completions";
    static final String DEFAULT_MODEL = "openai/gpt-oss-120b";
    /** Smaller model used when the main one is rate limited. */
    static final String FALLBACK_MODEL = "openai/gpt-oss-20b";
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    private Groq() {}

    /** Reads NAME from the environment, then from .env (KEY=value lines). */
    static String setting(String name) {
        String v = System.getenv(name);
        if (v != null && !v.isBlank()) return v.trim();
        v = System.getProperty(name);
        if (v != null && !v.isBlank()) return v.trim();
        Path env = Path.of(System.getProperty("inventory.env", ".env"));
        if (Files.isRegularFile(env)) {
            try {
                for (String line : Files.readAllLines(env, StandardCharsets.UTF_8)) {
                    String t = line.trim();
                    if (t.startsWith("#") || !t.contains("=")) continue;
                    String k = t.substring(0, t.indexOf('=')).trim();
                    if (k.equals(name)) {
                        String val = t.substring(t.indexOf('=') + 1).trim();
                        if (val.length() > 1 && (val.startsWith("\"") && val.endsWith("\""))) val = val.substring(1, val.length() - 1);
                        return val.isBlank() ? null : val;
                    }
                }
            } catch (Exception ignored) {
                // unreadable .env: behave as if the key is missing
            }
        }
        return null;
    }

    static String key() {
        return setting("GROQ_API_KEY");
    }

    static boolean configured() {
        return key() != null;
    }

    static String model() {
        String m = setting("GROQ_MODEL");
        return m == null ? DEFAULT_MODEL : m;
    }

    /** Chat call with retries: waits on rate limits, then falls back to the smaller model. */
    static Map<String, Object> chat(List<Map<String, Object>> messages, List<Map<String, Object>> tools, double temperature) {
        String model = model();
        for (int attempt = 1; ; attempt++) {
            try {
                return chat(model, messages, tools, temperature);
            } catch (RateLimited e) {
                if (attempt >= 4) throw new AppException("Groq rate limit reached. Wait a few seconds and try again.");
                if (attempt == 2 && !model.equals(FALLBACK_MODEL)) model = FALLBACK_MODEL;
                try {
                    Thread.sleep(Math.min(8000, Math.max(1000, e.waitMs)));
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new AppException("The AI request was interrupted");
                }
            }
        }
    }

    static final class RateLimited extends RuntimeException {
        final long waitMs;

        RateLimited(long waitMs) {
            super("rate limited");
            this.waitMs = waitMs;
        }
    }

    /** One chat-completions call; returns the assistant message (content and/or tool_calls). */
    @SuppressWarnings("unchecked")
    static Map<String, Object> chat(String model, List<Map<String, Object>> messages, List<Map<String, Object>> tools, double temperature) {
        String key = key();
        if (key == null) {
            throw new AppException("The AI assistant needs a Groq API key. Put GROQ_API_KEY=... in the .env file next to run.bat.");
        }
        Map<String, Object> body = Json.map("model", model, "messages", messages, "temperature", temperature);
        if (tools != null && !tools.isEmpty()) {
            body.put("tools", tools);
            body.put("tool_choice", "auto");
        }
        HttpRequest req = HttpRequest.newBuilder(URI.create(URL))
            .timeout(Duration.ofSeconds(90))
            .header("Authorization", "Bearer " + key)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(Json.write(body), StandardCharsets.UTF_8))
            .build();
        HttpResponse<String> res;
        try {
            res = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            throw new AppException("Could not reach Groq: check your internet connection (" + e.getClass().getSimpleName() + ")");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AppException("The AI request was interrupted");
        }
        if (res.statusCode() == 429) {
            long wait = 2000;
            try {
                wait = (long) (Double.parseDouble(res.headers().firstValue("retry-after").orElse("2")) * 1000);
            } catch (NumberFormatException ignored) {
                // keep default
            }
            throw new RateLimited(wait);
        }
        Map<String, Object> json;
        try {
            json = Json.object(res.body());
        } catch (RuntimeException e) {
            throw new AppException("Groq returned an unreadable response (HTTP " + res.statusCode() + ")");
        }
        if (res.statusCode() != 200) {
            Object err = json.get("error");
            String msg = err instanceof Map<?, ?> m ? String.valueOf(m.get("message")) : res.body();
            if (res.statusCode() == 401) msg = "The Groq API key was rejected. Check GROQ_API_KEY in .env.";
            throw new AppException("AI error (HTTP " + res.statusCode() + "): " + msg);
        }
        List<Object> choices = (List<Object>) json.get("choices");
        if (choices == null || choices.isEmpty()) throw new AppException("Groq returned no answer");
        return (Map<String, Object>) ((Map<String, Object>) choices.get(0)).get("message");
    }

    /** Simple prompt -> text helper without tools. */
    static String complete(String system, String user) {
        Map<String, Object> msg = chat(List.of(Json.map("role", "system", "content", system),
            Json.map("role", "user", "content", user)), null, 0.4);
        Object c = msg.get("content");
        return c == null ? "" : c.toString().trim();
    }
}
