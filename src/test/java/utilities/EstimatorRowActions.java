package utilities;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.testng.Assert;
import org.testng.SkipException;

/**
 * Estimator module rows (admin screens), read from {@code estimator-testcases.xlsx}
 * (run with {@code -Dexcel.file=src/test/resources/estimator-testcases.xlsx}; sheet "Estimator" -> module
 * {@code Estimator}). Row IDs {@code EST-*}.
 *
 * <p>The automation logs in as a tenant Admin, so only the admin-reachable screens are automated: the Admin
 * Estimator Data Stream list ({@code /estimator/admin/data-stream}, with "Estimator" and "Drafts" tabs) and the
 * Estimator Raw Data screen ({@code /estimator/admin/raw-data}). The IC-facing estimator (deal-by-deal /
 * sum-of-deal / know-your-deal, CompGPT) is gated to IC/Manager and absent from the Admin sidebar, so it stays
 * manual. Every automated row is READ-ONLY: list screens are only browsed and the database is checked with
 * SELECTs on {@code estimators} / {@code estimator_criterias} / {@code data_streams} (org 94). Creating, editing,
 * deleting, fetching and uploading all write data or trigger syncs, so they stay manual.
 *
 * <p>Locators come from the live frontend (AdminEstimatorWrapper): the list grid columns have {@code col-id} =
 * stream_name/source/last_refreshed/status/action, the "Create Estimator" button is {@code #create_estimator_toggle}
 * (a {@code div.btn}, only shown when records exist), and a row's <b>View</b> control is a
 * {@code div.btn.btn-color-primary} NOT a {@code <button>}.
 */
public final class EstimatorRowActions {

    private static final int ORG = 94;
    private static final String ROWS_JS =
            "var m={};document.querySelectorAll('div[role=row][row-index]').forEach(function(r){var i=r.getAttribute('row-index');m[i]=m[i]||{};"
                    + "r.querySelectorAll('div[role=gridcell]').forEach(function(c){m[i][c.getAttribute('col-id')]=c.innerText.trim();});});"
                    + "return Object.keys(m).sort(function(a,b){return a-b;}).map(function(k){return m[k];}).filter(function(o){return o.stream_name;});";

    private EstimatorRowActions() {
    }

    private static String scalar(String sql, Object... params) {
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

    private static Object js(WebDriver d, String script) {
        return ((JavascriptExecutor) d).executeScript(script);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, String>> rows(WebDriver d) {
        return (List<Map<String, String>>) js(d, ROWS_JS);
    }

    private static boolean gridSettled(WebDriver d) {
        // Either the grid has data rows, or AG-Grid shows its empty overlay.
        return !rows(d).isEmpty()
                || d.findElement(By.tagName("body")).getText().contains("No estimator records found");
    }

    private static void openList(WebDriver d) {
        String u = ConfigReader.get("url");
        d.get((u.endsWith("/") ? u.substring(0, u.length() - 1) : u) + "/estimator/admin/data-stream");
        new WebDriverWait(d, Duration.ofSeconds(30))
                .until(x -> x.findElement(By.tagName("body")).getText().contains("Admin Estimator"));
        new WebDriverWait(d, Duration.ofSeconds(25)).until(EstimatorRowActions::gridSettled);
    }

    private static WebElement searchBox(WebDriver d) {
        return d.findElement(By.cssSelector("input.form-control.w-250px, input[placeholder='Search'], input[placeholder='Search Here']"));
    }

    private static void clickTab(WebDriver d, String label) {
        d.findElement(By.xpath("//a[contains(@class,'nav-link') and normalize-space()='" + label + "']")).click();
    }

    private static void reg(String id, TestAction a) {
        TestCaseRegistry.registerId("Estimator", id, a);
    }

    private static void manual(String id, String reason) {
        TestCaseRegistry.manualId("Estimator", id, reason);
    }

    public static void registerAll() {
        // --- UI: Admin Estimator Data Stream list (read-only) ------------------------------------
        reg("EST-001", (d, r) -> {
            openList(d);
            @SuppressWarnings("unchecked")
            List<String> headers = (List<String>) js(d,
                    "return Array.from(document.querySelectorAll('div.ag-header-cell[col-id]')).map(function(h){return h.getAttribute('col-id');});");
            for (String colId : new String[] {"stream_name", "source", "status", "action"}) {
                Assert.assertTrue(headers.contains(colId), "EST-001: the grid should have the column '" + colId + "' (headers: " + headers + ").");
            }
            String body = d.findElement(By.tagName("body")).getText();
            Assert.assertTrue(body.contains("Estimator") && body.contains("Drafts"),
                    "EST-001: the Admin Estimator screen should show the 'Estimator' and 'Drafts' tabs.");
        });

        reg("EST-002", (d, r) -> {
            openList(d);
            String dbNonDraft = scalar("SELECT COUNT(*) FROM estimators WHERE organization_id = ? AND status IN ('ACTIVE','INACTIVE') AND deleted_at IS NULL", ORG);
            if (Integer.parseInt(dbNonDraft) == 0) {
                throw new SkipException("EST-002: org " + ORG + " has no non-draft estimators to list.");
            }
            Assert.assertFalse(rows(d).isEmpty(),
                    "EST-002: the Estimator tab should list the org's non-draft estimators (DB has " + dbNonDraft + ").");
        });

        reg("EST-003", (d, r) -> {
            openList(d);
            // Use the most distinctive (longest) non-draft stream name to avoid partial-match false positives.
            String term = scalar("SELECT ds.name FROM estimators e JOIN data_streams ds ON ds.id = e.data_stream_id "
                    + "WHERE e.organization_id = ? AND e.status IN ('ACTIVE','INACTIVE') AND e.deleted_at IS NULL "
                    + "ORDER BY CHAR_LENGTH(ds.name) DESC LIMIT 1", ORG);
            if (term.isBlank()) {
                throw new SkipException("EST-003: no non-draft estimator stream name available to search.");
            }
            WebElement box = searchBox(d);
            box.clear();
            box.sendKeys(term);
            new WebDriverWait(d, Duration.ofSeconds(20)).until(x -> {
                List<Map<String, String>> rs = rows(x);
                return !rs.isEmpty() && rs.stream().allMatch(row -> row.toString().toLowerCase().contains(term.toLowerCase()));
            });
            Assert.assertTrue(rows(d).stream().allMatch(row -> row.toString().toLowerCase().contains(term.toLowerCase())),
                    "EST-003: searching '" + term + "' should list only matching estimators.");
        });

        reg("EST-004", (d, r) -> {
            openList(d);
            WebElement box = searchBox(d);
            box.clear();
            box.sendKeys("zzzzz-no-such-estimator-" + System.currentTimeMillis());
            new WebDriverWait(d, Duration.ofSeconds(20)).until(x -> rows(x).isEmpty());
            Assert.assertTrue(rows(d).isEmpty(), "EST-004: a gibberish search should return no estimators.");
        });

        reg("EST-005", (d, r) -> {
            openList(d);
            if (rows(d).isEmpty()) {
                throw new SkipException("EST-005: the Estimator tab is empty, nothing to sort.");
            }
            d.findElement(By.cssSelector("div.ag-header-cell[col-id='stream_name'] .ag-header-cell-label, div.ag-header-cell[col-id='stream_name']")).click();
            new WebDriverWait(d, Duration.ofSeconds(15)).until(x -> !rows(x).isEmpty());
            Assert.assertFalse(rows(d).isEmpty(), "EST-005: sorting by Stream Name should keep the grid populated (no error).");
        });

        reg("EST-006", (d, r) -> {
            openList(d);
            clickTab(d, "Drafts");
            new WebDriverWait(d, Duration.ofSeconds(25)).until(EstimatorRowActions::gridSettled);
            // The Drafts tab must load without error: either draft rows or the empty overlay.
            Assert.assertTrue(gridSettled(d),
                    "EST-006: the Drafts tab should load the draft list (rows or an empty-state overlay) without error.");
        });

        reg("EST-007", (d, r) -> {
            openList(d);
            List<WebElement> view = d.findElements(By.xpath("//*[contains(concat(' ',@class,' '),' btn ') and normalize-space()='View']"));
            if (view.isEmpty()) {
                throw new SkipException("EST-007: no estimator row with a 'View' control is listed.");
            }
            view.get(0).click();
            boolean drawer = new WebDriverWait(d, Duration.ofSeconds(20)).until(x ->
                    !x.findElements(By.xpath("//*[contains(concat(' ',@class,' '),' btn ') and normalize-space()='Back']")).isEmpty()
                            || !x.findElements(By.cssSelector(".drawer.drawer-on, .offcanvas.show, [id*='view_estimator']")).isEmpty());
            Assert.assertTrue(drawer, "EST-007: clicking 'View' should open the estimator detail drawer.");
        });

        // --- UI: Estimator Raw Data screen (read-only) -------------------------------------------
        reg("EST-RD-001", (d, r) -> {
            String u = ConfigReader.get("url");
            d.get((u.endsWith("/") ? u.substring(0, u.length() - 1) : u) + "/estimator/admin/raw-data");
            String body = new WebDriverWait(d, Duration.ofSeconds(30)).until(x -> {
                String t = x.findElement(By.tagName("body")).getText();
                return t.contains("Estimator Raw Data") ? t : null;
            });
            Assert.assertTrue(body.contains("Estimator Raw Data"),
                    "EST-RD-001: the Estimator Raw Data screen should load with its heading.");
            Assert.assertFalse(d.findElements(By.id("dc_page_title")).isEmpty(),
                    "EST-RD-001: the Estimator Raw Data screen should render the page title container.");
        });

        // --- Database validation (read-only SELECTs) ---------------------------------------------
        reg("EST-DB-001", (d, r) -> {
            String n = scalar("SELECT COUNT(*) FROM estimators WHERE organization_id = ? AND deleted_at IS NULL", ORG);
            Assert.assertTrue(Integer.parseInt(n) >= 1,
                    "EST-DB-001: org " + ORG + " should have at least one estimator (found " + n + ").");
        });

        reg("EST-DB-002", (d, r) -> {
            String statuses = scalar("SELECT GROUP_CONCAT(DISTINCT status) FROM estimators WHERE organization_id = ?", ORG);
            for (String s : statuses.split(",")) {
                if (s.isBlank()) {
                    continue;
                }
                String up = s.trim().toUpperCase();
                Assert.assertTrue(up.equals("ACTIVE") || up.equals("INACTIVE") || up.equals("DRAFT"),
                        "EST-DB-002: unexpected estimator status '" + s + "' (allowed: ACTIVE, INACTIVE, DRAFT).");
            }
        });

        reg("EST-DB-003", (d, r) -> {
            String types = scalar("SELECT GROUP_CONCAT(DISTINCT type) FROM estimators WHERE organization_id = ?", ORG);
            for (String t : types.split(",")) {
                if (t.isBlank()) {
                    continue;
                }
                String up = t.trim().toUpperCase();
                Assert.assertTrue(up.equals("PLATFORM") || up.equals("MANUAL"),
                        "EST-DB-003: unexpected estimator type '" + t + "' (allowed: PLATFORM, MANUAL).");
            }
        });

        reg("EST-DB-004", (d, r) -> {
            String crossOrg = scalar("SELECT COUNT(*) FROM estimators e JOIN data_streams ds ON ds.id = e.data_stream_id "
                    + "WHERE e.organization_id = ? AND ds.organization_id <> e.organization_id", ORG);
            Assert.assertEquals(crossOrg, "0",
                    "EST-DB-004: an estimator must not reference a data stream from another organization (tenant leak).");
            String orphan = scalar("SELECT COUNT(*) FROM estimators e LEFT JOIN data_streams ds "
                    + "ON ds.id = e.data_stream_id AND ds.organization_id = e.organization_id "
                    + "WHERE e.organization_id = ? AND e.deleted_at IS NULL AND e.data_stream_id IS NOT NULL AND ds.id IS NULL", ORG);
            Assert.assertEquals(orphan, "0",
                    "EST-DB-004: every estimator's data_stream_id should resolve to a data stream in the same org (orphans found).");
        });

        reg("EST-DB-005", (d, r) -> {
            String orphans = scalar("SELECT COUNT(*) FROM estimator_criterias ec "
                    + "LEFT JOIN estimators e ON e.id = ec.estimator_id AND e.organization_id = ec.organization_id "
                    + "WHERE ec.organization_id = ? AND ec.deleted_at IS NULL AND e.id IS NULL", ORG);
            Assert.assertEquals(orphans, "0",
                    "EST-DB-005: every estimator criteria should belong to an estimator in the same org (orphans found).");
        });

        // --- Guarded / manual: writes, syncs, uploads, IC-only screens ----------------------------
        manual("EST-CRE-001", "creating an estimator writes 'estimators' and its criteria/schedules (POST /estimator/data-stream/store); needs the 4-step wizard with throw-away data");
        manual("EST-EDIT-001", "editing an estimator rewrites its config; mutates shared UAT data");
        manual("EST-DEL-001", "deleting a draft estimator hard-deletes it (DELETE /estimator/data-stream/delete/{id}); destructive");
        manual("EST-RD-FETCH-001", "Fetch New Data syncs the source (GET /estimator/raw-data/data-streams/{id}/fetch); triggers an async pull");
        manual("EST-RD-UPL-001", "Upload Data writes estimator raw data (POST /estimator/raw-data/data-streams/{id}/upload)");
        manual("EST-IC-001", "the IC estimator (deal-by-deal / sum-of-deal / know-your-deal, CompGPT) is gated to IC/Manager and absent from the Admin sidebar; needs an IC login");
    }
}
