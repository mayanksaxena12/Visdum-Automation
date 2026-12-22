package utilities;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Minimal HTTP client for the Visdum REST API (UAT). The base URL is {@code api.url} from config.properties, default
 * {@code https://uat-visdum-two.visdum.com/api}. The tenant login of config.properties is used only inside this process
 * (never printed); {@link #token()} logs in once and reuses the Sanctum token. NOTE: UAT allows one session per account,
 * so an API login signs the same account out of any browser session.
 */
public final class ApiClient {

    /** Status code, raw body and the lower-cased header block of one response. */
    public static final class Resp {
        public final int status;
        public final String body;
        public final String headers;

        Resp(int status, String body, String headers) {
            this.status = status;
            this.body = body == null ? "" : body;
            this.headers = headers == null ? "" : headers;
        }

        public JsonElement json() {
            return JsonParser.parseString(body);
        }

        /** Value of one response header ("" when absent). */
        public String header(String name) {
            for (String line : headers.split("\n")) {
                if (line.startsWith(name.toLowerCase() + ": ")) {
                    return line.substring(name.length() + 2);
                }
            }
            return "";
        }

        @Override
        public String toString() {
            return "HTTP " + status + " " + (body.length() > 300 ? body.substring(0, 300) + "..." : body);
        }
    }

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
    private static String cachedToken;

    private ApiClient() {
    }

    public static String base() {
        return ConfigReader.get("api.url", "https://uat-visdum-two.visdum.com/api");
    }

    /** Sends a request. {@code token} and {@code jsonBody} may be null; {@code jsonBody} is sent as-is (so it may be invalid JSON). */
    public static Resp call(String method, String path, String token, String jsonBody) {
        return send(method, path, token, jsonBody, null);
    }

    /** Unauthenticated GET that carries an Origin header (CORS check). */
    public static Resp callWithOrigin(String path, String origin) {
        return send("GET", path, null, null, origin);
    }

    private static Resp send(String method, String path, String token, String jsonBody, String origin) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base() + path)).timeout(Duration.ofSeconds(60))
                    .header("Accept", "application/json");
            if (token != null) {
                b.header("Authorization", "Bearer " + token);
            }
            if (origin != null) {
                b.header("Origin", origin);
            }
            if (jsonBody != null) {
                b.header("Content-Type", "application/json");
                b.method(method, HttpRequest.BodyPublishers.ofString(jsonBody));
            } else {
                b.method(method, HttpRequest.BodyPublishers.noBody());
            }
            HttpResponse<String> r = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
            StringBuilder h = new StringBuilder();
            r.headers().map().forEach((k, v) -> h.append(k.toLowerCase()).append(": ").append(String.join(",", v)).append('\n'));
            return new Resp(r.statusCode(), r.body(), h.toString());
        } catch (java.io.IOException e) {
            throw new IllegalStateException("API call failed: " + method + " " + path + ": " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    public static Resp get(String path, String token) {
        return call("GET", path, token, null);
    }

    public static Resp post(String path, String token, String jsonBody) {
        return call("POST", path, token, jsonBody);
    }

    /**
     * Sends a request signed in as the tenant test account. If another login with the same account ended the session
     * (UAT answers 403 "session has expired"), signs in again and repeats the request once.
     */
    public static Resp auth(String method, String path, String jsonBody) {
        Resp r = call(method, path, token(), jsonBody);
        if (r.status == 403 && r.body.contains("session has expired")) {
            synchronized (ApiClient.class) {
                cachedToken = null;
            }
            r = call(method, path, token(), jsonBody);
        }
        return r;
    }

    /** Logs in as the tenant test account once and returns its Sanctum token. */
    public static synchronized String token() {
        if (cachedToken == null) {
            JsonObject body = new JsonObject();
            body.addProperty("email", ConfigReader.get("username"));
            body.addProperty("password", ConfigReader.get("password"));
            Resp r = post("/auth/login", null, body.toString());
            if (r.status != 200) {
                throw new IllegalStateException("API login failed: HTTP " + r.status);
            }
            cachedToken = r.json().getAsJsonObject().getAsJsonObject("data").get("token").getAsString();
        }
        return cachedToken;
    }
}
