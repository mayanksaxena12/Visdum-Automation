package utilities;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.testng.Assert;

/**
 * API / security rows of {@code api-and-other-testcases.xlsx} (sheet "API and Other", module ApiOther) that can be run
 * safely over HTTP on UAT: unauthenticated and malformed requests, validation (422) checks that create nothing,
 * read-only GET/list calls with the tenant test account, and cross-tenant READ attempts. Expected status codes are the
 * ones in the workbook, so a row FAILS when the deployed API answers differently (that is the finding).
 *
 * <p>Never automated here (stay manual): anything that creates, updates, deactivates or deletes data, sends mail/OTP,
 * logs a real account in with a wrong password (lock-out), needs another role / tenant login, or inspects logs/DB side effects.
 */
public final class ApiRowActions {

    private ApiRowActions() {
    }

    static final String SQLI = "' OR '1'='1' --";
    static final String XSS = "<script>alert(1)</script>";

    static void reg(String id, Runnable body) {
        TestCaseRegistry.registerId("ApiOther", id, (d, r) -> body.run());
    }

    static void assertStatus(ApiClient.Resp r, String row, Integer... allowed) {
        Assert.assertTrue(Set.of(allowed).contains(r.status), row + ": expected HTTP " + Set.of(allowed) + " but the API answered " + r);
    }

    static void assertNoServerLeak(ApiClient.Resp r, String row) {
        String b = r.body.toLowerCase();
        for (String bad : new String[] {"sqlstate", "stack trace", "vendor/laravel", "syntax error", "pdoexception"}) {
            Assert.assertFalse(b.contains(bad), row + ": the response leaks internals ('" + bad + "'): " + r);
        }
    }

    private static String login(String email, String password) {
        return "{\"email\":" + q(email) + ",\"password\":" + q(password) + "}";
    }

    static String q(String s) {
        return s == null ? "null" : "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    static String scalar(String sql, Object... params) {
        try (Connection c = ForceEndPlanDbHelper.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getString(1) != null ? rs.getString(1) : "";
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Database read failed: " + e.getMessage(), e);
        }
    }

    /** Registers one body under several row IDs (the same check appears in more than one source workbook). */
    static void regAll(Runnable body, String... ids) {
        for (String id : ids) {
            reg(id, body);
        }
    }

    public static void registerAll() {
        // ---- login validation (no account involved: made-up addresses only) -------------------------------------
        reg("Login-TC_LOG_008", () -> assertStatus(ApiClient.post("/auth/login", null, login("nobody.unknown@example.com", "Abcdef1!x")), "LOG_008", 422));
        reg("Login-TC_LOG_009", () -> assertStatus(ApiClient.post("/auth/login", null, login("not-an-email", "Abcdef1!x")), "LOG_009", 422));
        reg("Login-TC_LOG_010", () -> assertStatus(ApiClient.post("/auth/login", null, "{\"email\":\"nobody.unknown@example.com\"}"), "LOG_010", 422));
        regAll(() -> assertStatus(ApiClient.post("/auth/login", null, "{\"password\":\"Abcdef1!x\"}"), "email omitted", 422),
                "Login-TC_LOG_011", "Visdum-TC-AUTH-003");
        reg("Login-TC_LOG_012", () -> assertStatus(ApiClient.post("/auth/login", null, login("", "")), "LOG_012", 422));
        reg("Login-TC_LOG_013", () -> assertStatus(ApiClient.post("/auth/login", null, login("nobody.unknown@example.com", "Abc1!xy")), "LOG_013 (7-char password)", 422));
        regAll(() -> {
            ApiClient.Resp r = ApiClient.post("/auth/login", null, login(SQLI, "Abcdef1!x"));
            assertStatus(r, "SQL injection in email", 422);
            assertNoServerLeak(r, "SQL injection in email");
        }, "Login-TC_LOG_014", "Visdum-TC-AUTH-004");
        reg("Login-TC_LOG_015", () -> {
            ApiClient.Resp r = ApiClient.post("/auth/login", null, login(XSS, "Abcdef1!x"));
            assertStatus(r, "LOG_015", 422);
            Assert.assertFalse(r.body.contains(XSS), "LOG_015: the XSS payload is reflected unescaped: " + r);
        });

        // ---- OTP / reset validation (made-up users and tokens only; no mail is sent) -----------------------------
        reg("Login-TC_AUT_005", () -> assertStatus(ApiClient.post("/auth/verify/2fa", null, "{\"code\":\"123456\"}"), "AUT_005", 422));
        reg("Login-TC_AUT_007", () -> assertStatus(ApiClient.post("/auth/resend/2fa", null, "{\"user_id\":99999999}"), "AUT_007", 422));
        reg("Login-TC_AUT_009", () -> assertStatus(ApiClient.post("/auth/forget-password", null, "{\"email\":\"nobody.unknown@example.com\"}"), "AUT_009", 422));
        reg("Login-TC_AUT_015", () -> assertStatus(ApiClient.post("/auth/forgot-password/new-password", null,
                "{\"token\":\"00000000-0000-0000-0000-000000000000\",\"password\":\"Abcdef1!xy\",\"confirm_password\":\"Abcdef1!xy\"}"), "AUT_015 (forged reset token)", 422));

        // ---- authentication enforcement -------------------------------------------------------------------------
        regAll(() -> assertStatus(ApiClient.get("/auth/me", null), "no Bearer token", 401),
                "Login-TC_AUT_017", "Login-TC_NEG_001", "Visdum-TC-SEC-001");
        regAll(() -> assertStatus(ApiClient.get("/auth/me", "1|forgedtokenforgedtokenforgedtoken00000000"), "forged Bearer token", 401),
                "Login-TC_NEG_002", "Visdum-TC-SEC-002");
        reg("Login-TC_NEG_004", () -> {
            ApiClient.Resp r = ApiClient.post("/auth/login", null, "{\"email\":\"a@b.com\"");
            Assert.assertTrue(r.status == 400 || r.status == 422 || r.status == 500, "NEG_004: unexpected status " + r);
            assertNoServerLeak(r, "NEG_004");
        });
        reg("Login-TC_NEG_005", () -> assertStatus(ApiClient.auth("GET", "/users", null), "NEG_005 (GET on POST-only /users)", 405));
        reg("Login-TC_NEG_006", () -> assertStatus(ApiClient.auth("POST", "/auth/me", "{}"), "NEG_006 (POST on GET-only /auth/me)", 405));
        reg("Login-TC_NEG_007", () -> assertStatus(ApiClient.get("/this-route-does-not-exist", null), "NEG_007", 404));

        // ---- read-only calls with the tenant test account ---------------------------------------------------------
        reg("Login-TC_AUT_016", () -> {
            JsonObject me = ApiClient.auth("GET", "/auth/me", null).json().getAsJsonObject().getAsJsonObject("data");
            for (String k : new String[] {"id", "name", "email", "role", "organization_id", "permissions"}) {
                Assert.assertTrue(me.has(k), "AUT_016: /auth/me has no '" + k + "'.");
            }
        });
        regAll(() -> {
            ApiClient.Resp r = ApiClient.auth("GET", "/auth/me", null);
            assertStatus(r, "/auth/me", 200);
            Assert.assertFalse(r.body.toLowerCase().contains("\"password\""), "/auth/me must not expose a password field.");
        }, "Login-TC_SEC_010");
        reg("Login-TC_SEC_011", () -> {
            assertStatus(ApiClient.auth("GET", "/auth/me", null), "SEC_011 (signed-in control call)", 200);
            String t = ApiClient.token();
            String secret = t.contains("|") ? t.substring(t.indexOf('|') + 1) : t;
            ApiClient.Resp ok = ApiClient.get("/auth/me", t);
            assertStatus(ok, "SEC_011", 200);
            Assert.assertFalse(ok.body.contains(secret) || ok.headers.contains(secret), "SEC_011: the token is reflected in a response.");
            ApiClient.Resp bad = ApiClient.get("/auth/me", t + "x");
            Assert.assertFalse(bad.body.contains(secret) || bad.headers.contains(secret), "SEC_011: the token is reflected in an error response.");
        });
        reg("Login-TC_SRF_001", () -> {
            ApiClient.Resp r = ApiClient.auth("POST", "/users/list", "{}");
            assertStatus(r, "SRF_001", 200);
            JsonObject o = r.json().getAsJsonObject();
            Assert.assertTrue(o.get("data").isJsonArray() && o.getAsJsonArray("data").size() > 0, "SRF_001: data should be a non-empty array.");
            System.out.println("[INFO] SRF_001 top-level keys: " + o.keySet());
        });
        reg("Login-TC_SRF_011", () -> {
            ApiClient.Resp r = ApiClient.auth("GET", "/users/search?name=QA", null);
            assertStatus(r, "SRF_011", 200);
            for (JsonElement e : r.json().getAsJsonObject().getAsJsonArray("data")) {
                Assert.assertTrue(e.getAsJsonObject().get("name").getAsString().toLowerCase().contains("qa"), "SRF_011: a result does not match 'QA': " + e);
            }
        });
        reg("Login-TC_SRF_012", () -> {
            ApiClient.Resp r = ApiClient.auth("GET", "/users/search?name=zzzz-no-such-user-xyz", null);
            assertStatus(r, "SRF_012", 200);
            Assert.assertEquals(r.json().getAsJsonObject().getAsJsonArray("data").size(), 0, "SRF_012: data should be empty.");
        });
        reg("Login-TC_SRF_013", () -> {
            ApiClient.Resp r = ApiClient.auth("GET", "/users/search?name=", null);
            assertStatus(r, "SRF_013", 200);
            Assert.assertTrue(r.json().getAsJsonObject().getAsJsonArray("data").size() > 0, "SRF_013: an empty name should return the organization's users.");
        });
        regAll(() -> {
            for (String q : new String[] {"/users/search?name=" + java.net.URLEncoder.encode(SQLI, java.nio.charset.StandardCharsets.UTF_8),
                    "/users/search?name=" + java.net.URLEncoder.encode("x' UNION SELECT 1,2,3 --", java.nio.charset.StandardCharsets.UTF_8)}) {
                ApiClient.Resp r = ApiClient.auth("GET", q, null);
                assertStatus(r, "SQL injection in search", 200);
                assertNoServerLeak(r, "SQL injection in search");
                Assert.assertEquals(r.json().getAsJsonObject().getAsJsonArray("data").size(), 0, "A SQL injection payload must match nothing, but " + r);
            }
        }, "Login-TC_SEC_005", "Login-TC_SEC_006");
        reg("Login-TC_NEG_010", () -> {
            ApiClient.Resp r = ApiClient.auth("POST", "/users/list", "{\"page\":\"abc\"}");
            assertStatus(r, "NEG_010 (page='abc')", 200, 422);
        });
        reg("Login-TC_NEG_011", () -> {
            ApiClient.Resp r = ApiClient.auth("POST", "/users/list", "{\"page\":-1}");
            assertStatus(r, "NEG_011 (page=-1)", 200, 422);
        });
        reg("Visdum-TC-BND-001", () -> assertStatus(ApiClient.auth("POST", "/users/list", "{\"per_page\":0}"), "BND-001 (per_page=0)", 422));
        reg("Visdum-TC-BND-002", () -> assertStatus(ApiClient.auth("POST", "/users/list", "{\"per_page\":1000000}"), "BND-002 (per_page=1000000)", 200, 422));
        reg("Login-TC_NEG_008", () -> assertStatus(ApiClient.auth("POST", "/users", "{\"name\":null,\"email\":null,\"password\":null,\"role_id\":null,\"status\":null}"), "NEG_008 (nulls in Create User)", 422));
        reg("Login-TC_NEG_009", () -> assertStatus(ApiClient.auth("POST", "/users", "{\"name\":12345,\"email\":null,\"password\":null,\"role_id\":null,\"status\":null}"), "NEG_009 (integer name)", 422));
        regAll(() -> assertStatus(ApiClient.auth("DELETE", "/users/99999999", null), "HTTP DELETE on a user", 405),
                "Login-TC_USR_018", "Visdum-TC-USR-005");
        reg("Login-TC_USR_011", () -> assertStatus(ApiClient.auth("GET", "/users/99999999", null), "USR_011 (unknown user id)", 404, 422));

        // ---- cross-tenant READ (nothing is changed) -------------------------------------------------------------
        regAll(() -> {
            assertStatus(ApiClient.auth("GET", "/users/" + scalar("SELECT id FROM user_master WHERE organization_id = ? LIMIT 1", ORG), null),
                    "control: a user of the own organization", 200);
            String foreign = scalar("SELECT id FROM user_master WHERE organization_id <> ? LIMIT 1", ORG);
            ApiClient.Resp r = ApiClient.auth("GET", "/users/" + foreign, null);
            assertStatus(r, "IDOR: user " + foreign + " of another organization", 403, 404, 422);
        }, "Login-TC_ATZ_010", "Login-TC_SEC_001", "Visdum-TC-SEC-003");
        reg("Visdum-P0-4a / P0-4b", () -> {
            String foreignOrg = scalar("SELECT organization_id FROM vis_rbac_roles WHERE organization_id IS NOT NULL AND organization_id <> ? LIMIT 1", ORG);
            assertStatus(ApiClient.auth("GET", "/roles/" + ORG + "/list", null), "control: roles of the own organization", 200);
            assertStatus(ApiClient.auth("GET", "/roles/" + foreignOrg + "/list", null), "IDOR: role list of organization " + foreignOrg, 403, 404, 422);
            assertStatus(ApiClient.auth("GET", "/permission-groups/" + foreignOrg + "/departments", null), "IDOR: departments of organization " + foreignOrg, 403, 404, 422, 500);
        });

        // ---- users: grid, filters, profile ----------------------------------------------------------------------
        reg("Login-TC_SRF_002", () -> {
            JsonObject o = ok("POST", "/users/list", "{\"page\":2}");
            JsonObject meta = o.getAsJsonObject("meta");
            Assert.assertEquals(meta.get("page").getAsInt(), 2, "SRF_002: meta.page");
            int expected = Math.max(0, Math.min(meta.get("per_page").getAsInt(), meta.get("total").getAsInt() - meta.get("per_page").getAsInt()));
            Assert.assertEquals(o.getAsJsonArray("data").size(), expected, "SRF_002: rows on page 2.");
        });
        reg("Login-TC_SRF_003", () -> assertSortedLikeDb("users", "user_master", "name", "asc"));
        reg("Login-TC_SRF_004", () -> assertSortedLikeDb("users", "user_master", "email", "desc"));
        reg("Login-TC_SRF_005", () -> {
            JsonArray rows = ok("POST", "/users/list", "{\"globalFilter\":\"QA\"}").getAsJsonArray("data");
            Assert.assertTrue(rows.size() > 0, "SRF_005: organization 94 has users with 'QA' in the name, none came back.");
            for (JsonElement e : rows) {
                Assert.assertTrue(e.toString().toLowerCase().contains("qa"), "SRF_005: a row does not contain 'QA': " + e);
            }
        });
        regAll(() -> {
            JsonObject o = ok("POST", "/users/list", "{\"filters\":{\"status\":{\"filterType\":\"set\",\"values\":[\"ACTIVE\"]}}}");
            Assert.assertTrue(o.getAsJsonArray("data").size() > 0, "status filter: no rows.");
            for (JsonElement e : o.getAsJsonArray("data")) {
                Assert.assertEquals(e.getAsJsonObject().get("status").getAsString(), "ACTIVE", "status filter: a row is not ACTIVE.");
            }
            Assert.assertEquals(o.getAsJsonObject("meta").get("total").getAsString(),
                    scalar("SELECT COUNT(*) FROM user_master WHERE organization_id = ? AND status = 'ACTIVE'", ORG), "status filter: total vs database.");
        }, "Login-TC_SRF_006", "Visdum-TC-USR-001");
        reg("Login-TC_SRF_008", () -> assertExport("/users/list", "Users"));
        reg("Login-TC_SRF_009", () -> assertDistinctStatus("/users/filter", "user_master"));
        regAll(() -> assertNonEmpty(ok("GET", "/roles/search?name=A", null), "roles search"), "Login-TC_SRF_014", "Visdum-TC-RBAC-001");
        reg("Login-TC_SRF_015", () -> assertNonEmpty(ok("GET", "/roles/get-roles-for-users", null), "roles for the user stream"));
        reg("Visdum-TC-RBAC-002", () -> Assert.assertEquals(String.valueOf(ok("GET", "/roles/" + ORG + "/list", null).getAsJsonArray("data").size()),
                scalar("SELECT COUNT(*) FROM vis_rbac_roles WHERE organization_id = ?", ORG), "RBAC-002: number of roles vs database."));
        reg("Login-TC_USR_010", () -> {
            String id = scalar("SELECT id FROM user_master WHERE organization_id = ? AND status = 'ACTIVE' ORDER BY id LIMIT 1", ORG);
            JsonObject u = ok("GET", "/users/" + id, null).getAsJsonObject("data");
            for (String c : new String[] {"name", "email", "status"}) {
                Assert.assertEquals(u.get(c).getAsString(), scalar("SELECT " + c + " FROM user_master WHERE id = ?", id), "USR_010: " + c + " vs database.");
            }
        });
        reg("Login-TC_USR_021", () -> Assert.assertTrue(ok("GET", "/users/" + anyUser() + "/manager-history", null).get("data").isJsonArray(), "USR_021: data should be an array."));
        reg("Login-TC_USR_022", () -> ok("GET", "/usersDetails", null));
        reg("Login-TC_USR_023", () -> ok("GET", "/users/get-all-participants-to-assign-plan", null));
        reg("Login-TC_SEC_009", () -> Assert.assertFalse(ApiClient.auth("GET", "/users/" + anyUser(), null).body.toLowerCase().contains("\"password\""),
                "SEC_009: GET /users/{id} must not expose a password field."));

        // ---- list endpoints of the other modules: answer 200 and agree with the database where the rule is simple ---
        reg("Visdum-TC-STRM-001", () -> assertPage(ok("POST", "/data-streams/list", "{}"), "data streams"));
        reg("Visdum-TC-RAW-001", () -> assertNonEmpty(ok("GET", "/raw-data/data-streams", null), "raw data streams"));
        reg("Visdum-TC-PLAN-001", () -> assertPage(ok("POST", "/plan-master/list", "{}"), "plans"));
        reg("Visdum-TC-ASGN-001", () -> assertPage(ok("POST", "/plan-participant/list", "{}"), "plan assignments"));
        reg("Visdum-TC-COMP-001", () -> Assert.assertTrue(ok("POST", "/computations/list", "{}").has("meta"), "COMP-001: pagination meta is missing."));
        reg("Visdum-TC-REP-001", () -> assertPage(ok("POST", "/report/list", "{}"), "reports"));
        reg("Visdum-TC-INT-001", () -> assertNonEmpty(ok("GET", "/platform-integrations", null), "integrations"));
        reg("Visdum-TC-CURR-001", () -> assertNonEmpty(ok("GET", "/currency/get-all-active-currency", null), "active currencies"));

        // ---- public surface -------------------------------------------------------------------------------------
        reg("Visdum-SEC-02", () -> {
            assertStatus(ApiClient.post("/ai-copilot/fetch-data/users", null, "{}"), "SEC-02 (no key)", 401);
            assertStatus(ApiClient.post("/ai-copilot/fetch-data/users", "wrong-key", "{}"), "SEC-02 (wrong key)", 401);
            assertStatus(ApiClient.post("/ai-copilot/fetch-data/users", "", "{}"), "SEC-02 (empty key)", 401);
        });
        reg("Visdum-SEC-06", () -> {
            ApiClient.Resp r = ApiClient.callWithOrigin("/auth/me", "https://evil.example.com");
            String allow = r.header("access-control-allow-origin");
            Assert.assertFalse("*".equals(allow) || "https://evil.example.com".equals(allow),
                    "SEC-06: an untrusted origin is allowed (Access-Control-Allow-Origin: " + allow + ").");
        });
    }

    // ------------------------------------------------------------------ helpers shared with ApiGroupRowActions

    static final int ORG = 94;

    /** Sends a signed-in request, requires HTTP 200 and returns the JSON object. */
    static JsonObject ok(String method, String path, String body) {
        ApiClient.Resp r = ApiClient.auth(method, path, body);
        assertStatus(r, method + " " + path, 200);
        return r.json().getAsJsonObject();
    }

    private static String anyUser() {
        return scalar("SELECT id FROM user_master WHERE organization_id = ? ORDER BY id LIMIT 1", ORG);
    }

    private static void assertNonEmpty(JsonObject o, String what) {
        JsonElement d = o.get("data");
        Assert.assertTrue(d != null && (d.isJsonArray() ? d.getAsJsonArray().size() > 0 : d.isJsonObject() && d.getAsJsonObject().size() > 0), what + ": data is empty.");
    }

    /** A first page: rows present and as many as meta.total / meta.per_page say. */
    static void assertPage(JsonObject o, String what) {
        JsonObject m = o.getAsJsonObject("meta");
        for (String k : new String[] {"total", "per_page", "page", "last_page"}) {
            Assert.assertTrue(m.has(k), what + ": meta has no '" + k + "'.");
        }
        int rows = o.getAsJsonArray("data").size();
        Assert.assertTrue(rows > 0, what + ": no rows.");
        Assert.assertEquals(rows, Math.min(m.get("total").getAsInt(), m.get("per_page").getAsInt()), what + ": rows vs meta.");
    }

    /** The first page of a sorted list has the same values, in the same order, as the database's own ORDER BY. */
    static void assertSortedLikeDb(String api, String table, String column, String order) {
        JsonArray rows = ok("POST", "/" + api + "/list", "{\"sort\":{\"colId\":\"" + column + "\",\"order\":\"" + order + "\"}}").getAsJsonArray("data");
        Assert.assertTrue(rows.size() > 1, api + ": not enough rows to check the order.");
        List<String> got = new ArrayList<>();
        rows.forEach(e -> got.add(e.getAsJsonObject().get(column).getAsString().trim().toLowerCase()));
        String deleted = "user_master".equals(table) ? "" : " AND deleted_at IS NULL";
        List<String> want = new ArrayList<>();
        try (Connection c = ForceEndPlanDbHelper.getConnection(); PreparedStatement ps = c.prepareStatement(
                "SELECT " + column + " FROM " + table + " WHERE organization_id = ?" + deleted + " ORDER BY " + column + " " + order + " LIMIT " + rows.size())) {
            ps.setInt(1, ORG);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    want.add(rs.getString(1).trim().toLowerCase());
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Database read failed: " + e.getMessage(), e);
        }
        Assert.assertEquals(got, want, api + ": order by " + column + " " + order + " vs database.");
    }

    static void assertExport(String path, String sheet) {
        JsonObject d = ok("POST", path, "{\"isExport\":true}").getAsJsonObject("data");
        Assert.assertEquals(d.get("sheetName").getAsString(), sheet, "export sheet name.");
        Assert.assertTrue(d.get("base64").getAsString().startsWith("UEsDB"), "the export should be an .xlsx (zip) file.");
    }

    static void assertDistinctStatus(String path, String table) {
        List<String> got = new ArrayList<>();
        ok("POST", path, "{\"field\":\"status\"}").getAsJsonArray("data").forEach(e -> got.add(e.getAsString()));
        Assert.assertEquals(got.size(), new HashSet<>(got).size(), path + " should return DISTINCT status values, but returned " + got.size()
                + " values for " + new HashSet<>(got) + ".");
    }
}
