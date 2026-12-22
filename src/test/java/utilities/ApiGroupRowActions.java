package utilities;

import static utilities.ApiRowActions.ORG;
import static utilities.ApiRowActions.SQLI;
import static utilities.ApiRowActions.XSS;
import static utilities.ApiRowActions.assertNoServerLeak;
import static utilities.ApiRowActions.assertPage;
import static utilities.ApiRowActions.assertStatus;
import static utilities.ApiRowActions.ok;
import static utilities.ApiRowActions.q;
import static utilities.ApiRowActions.reg;
import static utilities.ApiRowActions.regAll;
import static utilities.ApiRowActions.scalar;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import org.testng.Assert;

/**
 * Teams / Departments API rows ({@code Teams-TC_*} of {@code api-and-other-testcases.xlsx}); each check is written once
 * for both entities. Rows that create, rename or (de)activate something are GUARDED ({@code -Drun.destructive.tests=true})
 * and only touch throw-away "Auto Team/Dept ..." records, which {@link GroupDb} deletes afterwards.
 *
 * <p>Manual on purpose: rows that need a Manager / IC login, assign real users, or WRITE to another tenant's record.
 */
public final class ApiGroupRowActions {

    private static final AtomicInteger SEQ = new AtomicInteger();

    private final String entity;  // "Team" / "Department" (GroupDb's entity names)
    private final String api;     // teams / departments
    private final String table;
    private final String code;    // TM / DP

    private ApiGroupRowActions(String entity, String api, String table, String code) {
        this.entity = entity;
        this.api = api;
        this.table = table;
        this.code = code;
    }

    private interface Body {
        void run(String name, String id);
    }

    private static String newName(String entity) {
        return "Auto " + ("Team".equals(entity) ? "Team" : "Dept") + " " + (System.currentTimeMillis() % 1_000_000_000L) + SEQ.incrementAndGet();
    }

    private static String json(String name, String description) {
        return "{\"name\":" + q(name) + (description == null ? "" : ",\"description\":" + q(description)) + "}";
    }

    private ApiClient.Resp create(String name, String description) {
        ExecutionGuard.requireDestructiveTestsEnabled();
        Assert.assertFalse(GroupDb.exists(entity, name), "'" + name + "' already exists, so the test must not use it.");
        GroupDb.track(entity, name);
        return ApiClient.auth("POST", "/" + api, json(name, description));
    }

    private String idOf(String name) {
        return scalar("SELECT id FROM " + table + " WHERE organization_id = ? AND name = ? AND deleted_at IS NULL", ORG, name);
    }

    /** Creates a throw-away record called {@code name}, runs the body and always deletes the record. */
    private void with(String name, String description, Body body) {
        try {
            assertStatus(create(name, description), "create " + entity + " '" + name + "'", 200, 201);
            String id = idOf(name);
            Assert.assertFalse(id.isEmpty(), "'" + name + "' was not saved in the database.");
            body.run(name, id);
        } finally {
            GroupDb.delete(entity, name);
        }
    }

    /** The create call must be rejected with 422 and save nothing (cleaned up if it is wrongly accepted). */
    private void rejected(String name, String description, String row) {
        try {
            assertStatus(create(name, description), row, 422);
        } finally {
            GroupDb.delete(entity, name);
        }
    }

    private String anyName() {
        return scalar("SELECT name FROM " + table + " WHERE organization_id = ? AND status = 'ACTIVE' AND deleted_at IS NULL AND name REGEXP '^[A-Za-z ]{5,}$' ORDER BY id LIMIT 1", ORG);
    }

    private JsonArray search(String term) {
        return ok("GET", "/" + api + "/search?name=" + URLEncoder.encode(term, StandardCharsets.UTF_8), null).getAsJsonArray("data");
    }

    private static boolean hasName(JsonArray rows, String name) {
        for (JsonElement e : rows) {
            if (name.equals(e.getAsJsonObject().get("name").getAsString())) {
                return true;
            }
        }
        return false;
    }

    private void assertSearchFinds(String term, String name) {
        JsonArray rows = search(term);
        Assert.assertTrue(hasName(rows, name), "search '" + term + "' does not list '" + name + "'.");
        for (JsonElement e : rows) {
            Assert.assertTrue(e.getAsJsonObject().get("name").getAsString().toLowerCase().contains(term.trim().toLowerCase()), "search '" + term + "' returned " + e);
        }
    }

    private void setStatus(String id, String name, String status) {
        assertStatus(ApiClient.auth("PATCH", "/" + api + "/" + id, "{\"status\":\"" + status + "\"}"), "status " + status, 200);
        Assert.assertEquals(GroupDb.status(entity, name), status, "status in the database.");
    }

    private void register() {
        String crud = "Teams-TC_" + code + "_CRUD_";
        String sf = "Teams-TC_" + code + "_SF_";
        boolean team = "Team".equals(entity);
        String path = "/" + api;

        // ---- create / read / update / status (throw-away records) ---------------------------------------------
        regAll(() -> with(newName(entity), "created by automation", (n, id) ->
                Assert.assertEquals(scalar("SELECT description FROM " + table + " WHERE id = ?", id), "created by automation", "description in the database.")),
                crud + "001", team ? "Teams-TC_ATZ_001" : "Teams-TC_ATZ_002");
        regAll(() -> with(newName(entity), null, (n, id) ->
                Assert.assertEquals(scalar("SELECT description FROM " + table + " WHERE id = ?", id), "", "description should be NULL.")),
                crud + "002", team ? "Teams-TC_REL_TD_001" : "Teams-TC_REL_TD_002");
        reg(crud + "003", () -> with(newName(entity), null, (n, id) -> {
            assertStatus(ApiClient.auth("POST", path, json(n, null)), "duplicate name", 422);
            Assert.assertEquals(scalar("SELECT COUNT(*) FROM " + table + " WHERE organization_id = ? AND name = ?", ORG, n), "1", "records with the duplicate name.");
        }));
        reg(crud + "004", () -> {
            String id = scalar("SELECT id FROM " + table + " WHERE organization_id = ? AND deleted_at IS NULL ORDER BY id LIMIT 1", ORG);
            JsonObject d = ok("GET", path + "/" + id, null).getAsJsonObject("data");
            for (String k : new String[] {"id", "organization_id", "name", "description", "status", team ? "teamMembers" : "departmentMembers"}) {
                Assert.assertTrue(d.has(k), "GET " + path + "/" + id + " has no '" + k + "': " + d.keySet());
            }
        });
        regAll(() -> assertStatus(ApiClient.auth("GET", path + "/99999999", null), "unknown id", 404, 422), crud + "005", team ? "Teams-TC_NEG_007" : "Teams-TC_NEG_008");
        reg(crud + "006", () -> with(newName(entity), "old", (n, id) -> {
            String renamed = newName(entity);
            GroupDb.track(entity, renamed);
            try {
                assertStatus(ApiClient.auth("PUT", path + "/" + id, json(renamed, "new")), "update", 200);
                Assert.assertEquals(scalar("SELECT CONCAT(name, '|', description) FROM " + table + " WHERE id = ?", id), renamed + "|new", "saved values.");
            } finally {
                GroupDb.delete(entity, renamed);
            }
        }));
        reg(crud + "007", () -> with(newName(entity), null, (a, idA) -> with(newName(entity), null, (b, idB) -> {
            assertStatus(ApiClient.auth("PUT", path + "/" + idB, json(a, null)), "rename to another record's name", 422);
            Assert.assertEquals(scalar("SELECT name FROM " + table + " WHERE id = ?", idB), b, "the name must be unchanged.");
        })));
        reg(crud + "008", () -> with(newName(entity), null, (n, id) ->
                assertStatus(ApiClient.auth("PUT", path + "/" + id, json(n, "same name")), "update keeping its own name", 200)));
        reg(crud + "009", () -> with(newName(entity), null, (n, id) -> setStatus(id, n, "INACTIVE")));
        reg(crud + "010", () -> with(newName(entity), null, (n, id) -> {
            setStatus(id, n, "INACTIVE");
            setStatus(id, n, "ACTIVE");
        }));
        regAll(() -> with(newName(entity), null, (n, id) -> {
            assertStatus(ApiClient.auth("PATCH", path + "/" + id, "{\"status\":\"DELETED\"}"), "invalid status", 422);
            Assert.assertEquals(GroupDb.status(entity, n), "ACTIVE", "status must be unchanged.");
        }), crud + "011", team ? "Teams-TC_NEG_009" : "Teams-TC_NEG_010");
        reg(crud + "012", () -> assertStatus(ApiClient.auth("DELETE", path + "/99999999", null), "HTTP DELETE", 405));
        reg(crud + "013", () -> with(newName(entity) + (team ? "_a b" : " R&D - #1"), null, (n, id) -> { }));
        reg(crud + "014", () -> with(newName(entity), null, (n, id) ->
                Assert.assertNotEquals(scalar("SELECT COUNT(*) FROM activity_log WHERE created_at >= NOW() - INTERVAL 1 DAY AND (properties LIKE ? OR description LIKE ?)",
                        "%" + n + "%", "%" + n + "%"), "0", "no activity_log entry mentions '" + n + "'.")));
        regAll(() -> with(newName(entity), null, (n, id) -> {
            Assert.assertTrue(hasName(ok("POST", path + "/list", "{}").getAsJsonArray("data"), n), "the new record is not in the list.");
            assertSearchFinds(n, n);
        }), crud + "015", team ? "Teams-TC_INT_002" : "Teams-TC_INT_001");

        // ---- grid, search, filter, export (read-only) ----------------------------------------------------------
        regAll(() -> {
            JsonObject o = ok("POST", path + "/list", "{}");
            assertPage(o, api);
            Assert.assertEquals(o.getAsJsonObject("meta").get("total").getAsString(),
                    scalar("SELECT COUNT(*) FROM " + table + " WHERE organization_id = ? AND deleted_at IS NULL", ORG), api + ": total vs database.");
        }, sf + "001", team ? "Visdum-TC-TEAM-001" : "Visdum-TC-DEPT-001");
        reg(sf + "002", () -> {
            JsonObject o = ok("POST", path + "/list", "{\"page\":2}");
            JsonObject m = o.getAsJsonObject("meta");
            Assert.assertEquals(m.get("page").getAsInt(), 2, "meta.page");
            Assert.assertEquals(o.getAsJsonArray("data").size(), Math.max(0, Math.min(100, m.get("total").getAsInt() - 100)), "rows on page 2.");
        });
        reg(sf + "003", () -> ApiRowActions.assertSortedLikeDb(api, table, "name", "asc"));
        reg(sf + "004", () -> ApiRowActions.assertSortedLikeDb(api, table, "name", "desc"));
        reg(sf + "005", () -> {
            String n = anyName();
            JsonArray rows = ok("POST", path + "/list", "{\"globalFilter\":" + q(n) + "}").getAsJsonArray("data");
            Assert.assertTrue(hasName(rows, n), "global filter '" + n + "' does not find it.");
            for (JsonElement e : rows) {
                Assert.assertTrue(e.toString().toLowerCase().contains(n.toLowerCase()), "global filter '" + n + "' returned " + e);
            }
        });
        reg(sf + "006", () -> {
            JsonArray rows = ok("POST", path + "/list", "{\"filters\":{\"status\":{\"filterType\":\"set\",\"values\":[\"ACTIVE\"]}}}").getAsJsonArray("data");
            Assert.assertTrue(rows.size() > 0, "status filter: no rows.");
            for (JsonElement e : rows) {
                Assert.assertEquals(e.getAsJsonObject().get("status").getAsString(), "ACTIVE", "status filter returned " + e);
            }
        });
        reg(sf + "007", () -> assertSearchFinds(anyName(), anyName()));
        regAll(() -> assertSearchFinds(anyName().substring(1, 4), anyName()), team
                ? new String[] {sf + "008"} : new String[] {sf + "008", "Login-TC_SRF_016"});
        reg(sf + "009", () -> {
            assertSearchFinds(anyName().toUpperCase(), anyName());
            assertSearchFinds(anyName().toLowerCase(), anyName());
        });
        reg(sf + "010", () -> Assert.assertEquals(search("zzzz-no-such-name").size(), 0, "a search without a match should be empty."));
        reg(sf + "011", () -> ApiRowActions.assertDistinctStatus(path + "/filter", table));
        reg(sf + "012", () -> ApiRowActions.assertExport(path + "/list", team ? "Teams" : "Departments"));

        // ---- validation (nothing is created) -------------------------------------------------------------------
        reg(team ? "Teams-TC_NEG_001" : "Teams-TC_NEG_002", () -> assertStatus(ApiClient.auth("POST", path, "{\"description\":\"no name\"}"), "missing name", 422));
        reg(team ? "Teams-TC_NEG_003" : "Teams-TC_NEG_004", () -> assertStatus(ApiClient.auth("POST", path, "{\"name\":null}"), "null name", 422));
        reg(team ? "Teams-TC_NEG_005" : "Teams-TC_NEG_006", () -> assertStatus(ApiClient.auth("POST", path, "{\"name\":\"\"}"), "empty name", 422));
        reg(team ? "Teams-TC_NEG_012" : "Teams-TC_NEG_013", () -> assertStatus(ApiClient.auth("GET", path, null), "GET on a POST-only route", 405));
        reg(team ? "Teams-TC_BND_010" : "Teams-TC_BND_011", () -> assertStatus(ApiClient.auth("POST", path + "/list", "{\"page\":-1}"), "page -1", 200, 422));

        // ---- boundaries (throw-away records) -------------------------------------------------------------------
        reg(team ? "Teams-TC_BND_001" : "Teams-TC_BND_003", () -> with(pad(newName(entity), 50), null, (n, id) -> { }));
        reg(team ? "Teams-TC_BND_002" : "Teams-TC_BND_004", () -> rejected(pad(newName(entity), 51), null, "51-character name"));

        // ---- access ------------------------------------------------------------------------------------------------
        reg(team ? "Teams-TC_SEC_001" : "Teams-TC_SEC_002", () -> assertStatus(ApiClient.post(path + "/list", null, "{}"), "no Bearer token", 401));
        reg(team ? "Teams-TC_SEC_003" : "Teams-TC_SEC_005", () -> {
            String foreign = scalar("SELECT id FROM " + table + " WHERE organization_id <> ? AND deleted_at IS NULL LIMIT 1", ORG);
            assertStatus(ApiClient.auth("GET", path + "/" + foreign, null), "IDOR: " + entity + " " + foreign + " of another organization", 403, 404, 422);
        });
        reg(team ? "Teams-TC_SEC_009" : "Teams-TC_SEC_010", () -> {
            ApiClient.Resp r = ApiClient.auth("POST", path + "/list", "{\"globalFilter\":" + q(SQLI) + "}");
            assertStatus(r, "SQL injection in globalFilter", 200);
            assertNoServerLeak(r, "SQL injection in globalFilter");
            Assert.assertEquals(r.json().getAsJsonObject().getAsJsonArray("data").size(), 0, "a SQL injection payload must match nothing.");
        });
        reg(team ? "Teams-TC_SEC_011" : "Teams-TC_SEC_012", () -> with(newName(entity), XSS, (n, id) -> {
            ApiClient.Resp r = ApiClient.auth("GET", path + "/" + id, null);
            assertStatus(r, "read back", 200);
            Assert.assertTrue(r.header("content-type").contains("application/json"), "the script must be served as JSON text, not HTML: " + r.header("content-type"));
        }));
        reg(team ? "Teams-TC_REL_TU_008" : "Teams-TC_REL_TU_009", () -> with(newName(entity), null, (n, id) ->
                assertStatus(ApiClient.auth("POST", path + "/bulk-assign-users", "{\"" + (team ? "team_id" : "department_id") + "\":" + id
                        + ",\"selectAll\":false,\"selectedList\":[99999999]}"), "assigning a user that does not exist", 422)));
    }

    private static String pad(String s, int length) {
        return s + "x".repeat(length - s.length());
    }

    public static void registerAll() {
        ApiGroupRowActions team = new ApiGroupRowActions("Team", "teams", "user_teams", "TM");
        ApiGroupRowActions dept = new ApiGroupRowActions("Department", "departments", "user_departments", "DP");
        team.register();
        dept.register();

        reg("Login-TC_SRF_017", () -> team.assertSearchFinds(team.anyName(), team.anyName()));
        reg("Teams-TC_BND_005", () -> team.rejected(newName("Team") + "@#$", null, "special characters in a team name"));
        reg("Teams-TC_BND_007", () -> dept.with(newName("Department") + " \u65e5\u672c \u00e9", null, (n, id) -> { }));
        reg("Teams-TC_BND_008", () -> team.with(newName("Team"), "d".repeat(2000), (n, id) -> { }));
        reg("Teams-TC_BND_009", () -> team.rejected(newName("Team"), "d".repeat(2001), "2001-character description"));
        reg("Teams-TC_BND_012", () -> team.assertSearchFinds("  " + team.anyName() + "  ", team.anyName()));
        reg("Teams-TC_NEG_011", () -> {
            ApiClient.Resp r = ApiClient.auth("POST", "/teams", "{\"name\":");
            assertStatus(r, "corrupted JSON", 400, 422, 500);
            assertNoServerLeak(r, "corrupted JSON");
        });
        reg("Teams-TC_NEG_014", () -> assertStatus(ApiClient.auth("POST", "/teams/no-such-action/x", "{}"), "unknown route", 404));
        reg("Teams-TC_REL_TD_003", () -> {
            String id = scalar("SELECT id FROM user_master WHERE organization_id = ? ORDER BY id LIMIT 1", ORG);
            JsonObject u = ok("GET", "/users/" + id, null).getAsJsonObject("data");
            Assert.assertTrue(u.has("team") && u.has("department"), "a user should have both a team and a department field: " + u.keySet());
        });
        reg("Teams-TC_REL_TD_005", () -> {
            String id = scalar("SELECT id FROM user_master WHERE organization_id = ? AND team_id IS NOT NULL AND department_id IS NOT NULL ORDER BY id LIMIT 1", ORG);
            Assert.assertFalse(id.isEmpty(), "no user with both a team and a department.");
            JsonObject u = ok("GET", "/users/" + id, null).getAsJsonObject("data");
            Assert.assertTrue(u.get("team").toString().contains(scalar("SELECT t.name FROM user_master u JOIN user_teams t ON t.id = u.team_id WHERE u.id = ?", id)), "team vs database: " + u.get("team"));
            Assert.assertFalse(u.get("department").isJsonNull(), "department is null for user " + id);
        });
    }
}
