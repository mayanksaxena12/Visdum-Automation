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

/**
 * Computation module rows ({@code /computation/compute}), read from {@code computation-testcases.xlsx}
 * (run with {@code -Dexcel.file=src/test/resources/computation-testcases.xlsx}). Row IDs {@code COMP-*}.
 *
 * <p>No source QA workbook existed for this module, so the scenarios are authored here as the UI/database
 * counterparts of the Data Stream &rarr; Computation pipeline. Every automated row is READ-ONLY: the list and
 * view screens are only browsed, and the database is checked with SELECTs on {@code computations} /
 * {@code data_streams} (org 94). Running a computation, re-computing, deleting, submitting for approval and
 * applying adjustments/overrides all WRITE data or trigger AWS Glue jobs, so they stay manual.
 *
 * <p>Locators come from the live frontend (ComputationWrapper / ComputationView): the list screen has NO
 * tabs, its grid columns have {@code col-id} = name/status/data_streams/start_date/end_date/action, the
 * "Run New Computation" button is {@code #create_assign_plan_toggle}, and a COMPLETED row shows a "View"
 * button while IN-PROGRESS shows "Proceed" and OBSOLETE shows only the kebab.
 */
public final class ComputationRowActions {

    private static final int ORG = 94;
    // Pinned columns sit in separate containers, so cells are grouped by row-index across the whole grid.
    private static final String ROWS_JS =
            "var m={};document.querySelectorAll('div[role=row][row-index]').forEach(function(r){var i=r.getAttribute('row-index');m[i]=m[i]||{};"
                    + "r.querySelectorAll('div[role=gridcell]').forEach(function(c){m[i][c.getAttribute('col-id')]=c.innerText.trim();});});"
                    + "return Object.keys(m).sort(function(a,b){return a-b;}).map(function(k){return m[k];}).filter(function(o){return o.name;});";

    // Valid computation status values (ComputationStatusCell.tsx + ENUM_FORM_ACTION).
    private static final java.util.Set<String> VALID_STATUS = new java.util.HashSet<>(java.util.Arrays.asList(
            "COMPLETED", "IN-PROGRESS", "INPROGRESS", "PENDING-APPROVAL", "OBSOLETE",
            "FAILED", "PROCESSED", "REJECTED", "NEW", "DRAFT"));

    private ComputationRowActions() {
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

    private static void openList(WebDriver d) {
        String u = ConfigReader.get("url");
        d.get((u.endsWith("/") ? u.substring(0, u.length() - 1) : u) + "/computation/compute");
        new WebDriverWait(d, Duration.ofSeconds(30))
                .until(x -> x.findElement(By.tagName("body")).getText().contains("Computation Data"));
    }

    private static WebElement searchBox(WebDriver d) {
        return d.findElement(By.cssSelector("input.form-control.w-250px, input[placeholder='Search'], input[placeholder='Search Here']"));
    }

    private static void reg(String id, TestAction a) {
        TestCaseRegistry.registerId("Computation", id, a);
    }

    private static void manual(String id, String reason) {
        TestCaseRegistry.manualId("Computation", id, reason);
    }

    public static void registerAll() {
        // --- UI: list screen (read-only) ---------------------------------------------------------
        reg("COMP-001", (d, r) -> {
            openList(d);
            new WebDriverWait(d, Duration.ofSeconds(25)).until(x -> !rows(x).isEmpty());
            @SuppressWarnings("unchecked")
            List<String> headers = (List<String>) js(d,
                    "return Array.from(document.querySelectorAll('div.ag-header-cell[col-id]')).map(function(h){return h.getAttribute('col-id');});");
            for (String colId : new String[] {"name", "status", "data_streams", "start_date", "end_date", "action"}) {
                Assert.assertTrue(headers.contains(colId), "COMP-001: the grid should have the column '" + colId + "' (headers: " + headers + ").");
            }
            Assert.assertFalse(d.findElements(By.id("create_assign_plan_toggle")).isEmpty(),
                    "COMP-001: the 'Run New Computation' button should be present on the Computation Data screen.");
        });

        reg("COMP-002", (d, r) -> {
            openList(d);
            new WebDriverWait(d, Duration.ofSeconds(25)).until(x -> !rows(x).isEmpty());
            String expected = scalar("SELECT name FROM computations WHERE organization_id = ? ORDER BY id DESC LIMIT 1", ORG);
            Assert.assertFalse(expected.isBlank(), "COMP-002: org " + ORG + " should have at least one computation in the database.");
            boolean shown = rows(d).stream().anyMatch(row -> expected.equals(row.getOrDefault("name", "")));
            // The grid is paged (server-side); if the latest computation is not on page 1, search for it instead.
            if (!shown) {
                WebElement box = searchBox(d);
                box.clear();
                box.sendKeys(expected);
                new WebDriverWait(d, Duration.ofSeconds(20)).until(x -> !rows(x).isEmpty());
                shown = rows(d).stream().anyMatch(row -> expected.equals(row.getOrDefault("name", "")));
            }
            Assert.assertTrue(shown, "COMP-002: the computation '" + expected + "' from the database should appear in the grid.");
        });

        reg("COMP-003", (d, r) -> {
            openList(d);
            new WebDriverWait(d, Duration.ofSeconds(25)).until(x -> !rows(x).isEmpty());
            String term = scalar("SELECT name FROM computations WHERE organization_id = ? ORDER BY id DESC LIMIT 1", ORG);
            WebElement box = searchBox(d);
            box.clear();
            box.sendKeys(term);
            new WebDriverWait(d, Duration.ofSeconds(20)).until(x -> {
                List<Map<String, String>> rs = rows(x);
                return !rs.isEmpty() && rs.stream().allMatch(row -> row.toString().toLowerCase().contains(term.toLowerCase()));
            });
            Assert.assertTrue(rows(d).stream().allMatch(row -> row.toString().toLowerCase().contains(term.toLowerCase())),
                    "COMP-003: searching '" + term + "' should list only matching computations.");
        });

        reg("COMP-004", (d, r) -> {
            openList(d);
            new WebDriverWait(d, Duration.ofSeconds(25)).until(x -> !rows(x).isEmpty());
            WebElement box = searchBox(d);
            box.clear();
            box.sendKeys("zzzzz-no-such-computation-" + System.currentTimeMillis());
            // The grid should empty out (no matching rows) and must not throw.
            new WebDriverWait(d, Duration.ofSeconds(20)).until(x -> rows(x).isEmpty());
            Assert.assertTrue(rows(d).isEmpty(), "COMP-004: a gibberish search should return no computations.");
        });

        reg("COMP-005", (d, r) -> {
            openList(d);
            new WebDriverWait(d, Duration.ofSeconds(25)).until(x -> !rows(x).isEmpty());
            WebElement header = d.findElement(By.cssSelector("div[col-id='name'] .ag-header-cell-label, div[col-id='name']"));
            header.click(); // sort toggles; a single column with one row must not error
            new WebDriverWait(d, Duration.ofSeconds(15)).until(x -> !rows(x).isEmpty());
            Assert.assertFalse(rows(d).isEmpty(), "COMP-005: sorting by Computation Name should keep the grid populated (no error).");
        });

        reg("COMP-006", (d, r) -> {
            openList(d);
            new WebDriverWait(d, Duration.ofSeconds(25)).until(x -> !rows(x).isEmpty());
            String status = scalar("SELECT status FROM computations WHERE organization_id = ? ORDER BY id DESC LIMIT 1", ORG);
            if (!"COMPLETED".equals(status)) {
                throw new org.testng.SkipException("COMP-006: the latest org-" + ORG + " computation is '" + status
                        + "', not COMPLETED, so the 'View' action button is not the expected control.");
            }
            boolean hasView = !d.findElements(By.xpath("//*[contains(concat(' ',@class,' '),' btn ') and normalize-space()='View']")).isEmpty();
            Assert.assertTrue(hasView, "COMP-006: a COMPLETED computation row should expose a 'View' action button.");
            Assert.assertTrue(d.findElements(By.xpath("//*[contains(concat(' ',@class,' '),' btn ') and normalize-space()='Proceed']")).isEmpty(),
                    "COMP-006: a COMPLETED computation should NOT show 'Proceed' (that is for IN-PROGRESS).");
        });

        // --- UI: view screen (read-only) ---------------------------------------------------------
        reg("COMP-007", (d, r) -> {
            openList(d);
            new WebDriverWait(d, Duration.ofSeconds(25)).until(x -> !rows(x).isEmpty());
            List<WebElement> view = d.findElements(By.xpath("//*[contains(concat(' ',@class,' '),' btn ') and normalize-space()='View']"));
            if (view.isEmpty()) {
                throw new org.testng.SkipException("COMP-007: no COMPLETED computation with a 'View' button is listed.");
            }
            view.get(0).click();
            new WebDriverWait(d, Duration.ofSeconds(25)).until(x -> x.getCurrentUrl().contains("/computation/view/"));
            String body = new WebDriverWait(d, Duration.ofSeconds(20)).until(x -> {
                String t = x.findElement(By.tagName("body")).getText();
                return t.contains("View Computation") ? t : null;
            });
            Assert.assertTrue(body.contains("View Computation"),
                    "COMP-007: opening a computation should land on the 'View Computation' screen. URL: " + d.getCurrentUrl());
        });

        reg("COMP-008", (d, r) -> {
            openList(d);
            new WebDriverWait(d, Duration.ofSeconds(25)).until(x -> !rows(x).isEmpty());
            List<WebElement> view = d.findElements(By.xpath("//*[contains(concat(' ',@class,' '),' btn ') and normalize-space()='View']"));
            if (view.isEmpty()) {
                throw new org.testng.SkipException("COMP-008: no COMPLETED computation with a 'View' button is listed.");
            }
            view.get(0).click();
            new WebDriverWait(d, Duration.ofSeconds(25)).until(x -> x.getCurrentUrl().contains("/computation/view/"));
            String body = new WebDriverWait(d, Duration.ofSeconds(20)).until(x -> {
                String t = x.findElement(By.tagName("body")).getText();
                return t.contains("Add Columns") ? t : null;
            });
            Assert.assertTrue(body.contains("Add Columns"),
                    "COMP-008: the View Computation screen should offer the 'Add Columns' control and a search box.");
            Assert.assertFalse(d.findElements(By.cssSelector("input.form-control.w-250px, input[placeholder='Search']")).isEmpty(),
                    "COMP-008: the View Computation screen should have a search box.");
        });

        reg("COMP-009", (d, r) -> {
            openList(d);
            new WebDriverWait(d, Duration.ofSeconds(25)).until(x -> !rows(x).isEmpty());
            List<WebElement> view = d.findElements(By.xpath("//*[contains(concat(' ',@class,' '),' btn ') and normalize-space()='View']"));
            if (view.isEmpty()) {
                throw new org.testng.SkipException("COMP-009: no COMPLETED computation with a 'View' button is listed.");
            }
            view.get(0).click();
            new WebDriverWait(d, Duration.ofSeconds(25)).until(x -> x.getCurrentUrl().contains("/computation/view/"));
            d.navigate().back();
            new WebDriverWait(d, Duration.ofSeconds(25))
                    .until(x -> x.findElement(By.tagName("body")).getText().contains("Computation Data"));
            Assert.assertTrue(d.findElement(By.tagName("body")).getText().contains("Computation Data"),
                    "COMP-009: going back from View Computation should return to the Computation Data list.");
        });

        // --- Database validation (read-only SELECTs) ---------------------------------------------
        reg("COMP-DB-001", (d, r) -> {
            String n = scalar("SELECT COUNT(*) FROM computations WHERE organization_id = ?", ORG);
            Assert.assertTrue(Integer.parseInt(n) >= 1,
                    "COMP-DB-001: org " + ORG + " should have at least one computation row (found " + n + ").");
        });

        reg("COMP-DB-002", (d, r) -> {
            String statuses = scalar("SELECT GROUP_CONCAT(DISTINCT status) FROM computations WHERE organization_id = ?", ORG);
            for (String s : statuses.split(",")) {
                if (s.isBlank()) {
                    continue;
                }
                Assert.assertTrue(VALID_STATUS.contains(s.trim().toUpperCase()),
                        "COMP-DB-002: unexpected computation status '" + s + "' (allowed: " + VALID_STATUS + ").");
            }
        });

        reg("COMP-DB-003", (d, r) -> {
            String orphans = scalar("SELECT COUNT(*) FROM computations c LEFT JOIN data_streams ds "
                    + "ON ds.id = c.data_stream_id AND ds.organization_id = c.organization_id "
                    + "WHERE c.organization_id = ? AND c.data_stream_id IS NOT NULL AND ds.id IS NULL", ORG);
            Assert.assertEquals(orphans, "0",
                    "COMP-DB-003: every computation's data_stream_id should resolve to a data stream in the same org (orphans found).");
        });

        reg("COMP-DB-004", (d, r) -> {
            String crossOrg = scalar("SELECT COUNT(*) FROM computations c JOIN data_streams ds ON ds.id = c.data_stream_id "
                    + "WHERE c.organization_id = ? AND ds.organization_id <> c.organization_id", ORG);
            Assert.assertEquals(crossOrg, "0",
                    "COMP-DB-004: a computation must not reference a data stream that belongs to another organization (tenant leak).");
        });

        // --- Guarded / manual: anything that writes or triggers Glue -----------------------------
        manual("COMP-RUN-001", "running a new computation writes 'computations' and triggers AWS Glue PySpark jobs; needs an authorized test environment");
        manual("COMP-RECOMP-001", "Re-Compute re-runs the pipeline and rewrites earning/payout drafts; covered read-only by the Recompute suite (v20-1918-recompute-testcases.xlsx)");
        manual("COMP-DEL-001", "Delete computation hard-deletes the run (DELETE /computations/{id}); destructive on shared UAT data");
        manual("COMP-APPR-001", "Submit For Approval advances the earning-approval workflow and notifies approvers");
        manual("COMP-ADJ-001", "Adjustments (/computation/adjustment) write manual adjustment transactions");
        manual("COMP-OVR-001", "Overrides (/computation/override) write override transactions on earnings");
    }
}
