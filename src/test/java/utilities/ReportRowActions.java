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
 * Reports module rows ({@code /reports}), read from {@code reports-testcases.xlsx}
 * (run with {@code -Dexcel.file=src/test/resources/reports-testcases.xlsx}). Row IDs {@code REP-*}.
 *
 * <p>No source QA workbook existed for this module, so the scenarios are authored here. Every automated row is
 * READ-ONLY: the list and view screens are only browsed, and the database is checked with SELECTs on
 * {@code reports} / {@code sys_reports_list_view} (org 94). Creating, editing, deleting, publishing, exporting
 * (download) and the AI report builder all write data or leave the app, so they stay manual.
 *
 * <p>Locators come from the live frontend (ReportsWrapper / ReportsListAggrid): the list grid columns have
 * {@code col-id} = s_no/name/description/role_name/department_name/action (NO status column), the row
 * <b>View</b> control is a {@code div.btn.btn-color-primary} (NOT a {@code <button>}) that opens
 * {@code /reports/view/{id}}, and the View screen has an {@code Export} div-button, a search box
 * {@code #filter-text-box} and the grid {@code #myGrid}.
 */
public final class ReportRowActions {

    private static final int ORG = 94;
    private static final String ROWS_JS =
            "var m={};document.querySelectorAll('div[role=row][row-index]').forEach(function(r){var i=r.getAttribute('row-index');m[i]=m[i]||{};"
                    + "r.querySelectorAll('div[role=gridcell]').forEach(function(c){m[i][c.getAttribute('col-id')]=c.innerText.trim();});});"
                    + "return Object.keys(m).sort(function(a,b){return a-b;}).map(function(k){return m[k];}).filter(function(o){return o.name;});";

    private ReportRowActions() {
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
        d.get((u.endsWith("/") ? u.substring(0, u.length() - 1) : u) + "/reports");
        new WebDriverWait(d, Duration.ofSeconds(30)).until(x -> !rows(x).isEmpty());
    }

    private static WebElement searchBox(WebDriver d) {
        return d.findElement(By.cssSelector("input.form-control.w-250px, input[placeholder='Search'], input[placeholder='Search Here']"));
    }

    private static void reg(String id, TestAction a) {
        TestCaseRegistry.registerId("Report", id, a);
    }

    private static void manual(String id, String reason) {
        TestCaseRegistry.manualId("Report", id, reason);
    }

    public static void registerAll() {
        // --- UI: list screen (read-only) ---------------------------------------------------------
        reg("REP-001", (d, r) -> {
            openList(d);
            @SuppressWarnings("unchecked")
            List<String> headers = (List<String>) js(d,
                    "return Array.from(document.querySelectorAll('div.ag-header-cell[col-id]')).map(function(h){return h.getAttribute('col-id');});");
            for (String colId : new String[] {"name", "description", "role_name", "department_name", "action"}) {
                Assert.assertTrue(headers.contains(colId), "REP-001: the grid should have the column '" + colId + "' (headers: " + headers + ").");
            }
            boolean addBtn = !d.findElements(By.xpath("//*[contains(concat(' ',@class,' '),' btn ') and normalize-space()='Create New Report']")).isEmpty();
            Assert.assertTrue(addBtn, "REP-001: the 'Create New Report' button should be present on the Reports screen.");
        });

        reg("REP-002", (d, r) -> {
            openList(d);
            String expected = scalar("SELECT name FROM reports WHERE organization_id = ? AND deleted_at IS NULL ORDER BY id DESC LIMIT 1", ORG);
            Assert.assertFalse(expected.isBlank(), "REP-002: org " + ORG + " should have at least one report in the database.");
            WebElement box = searchBox(d);
            box.clear();
            box.sendKeys(expected);
            new WebDriverWait(d, Duration.ofSeconds(20)).until(x -> !rows(x).isEmpty());
            boolean shown = rows(d).stream().anyMatch(row -> expected.equalsIgnoreCase(row.getOrDefault("name", "")));
            Assert.assertTrue(shown, "REP-002: the report '" + expected + "' from the database should appear in the grid.");
        });

        reg("REP-003", (d, r) -> {
            openList(d);
            String term = scalar("SELECT name FROM reports WHERE organization_id = ? AND deleted_at IS NULL ORDER BY id DESC LIMIT 1", ORG);
            WebElement box = searchBox(d);
            box.clear();
            box.sendKeys(term);
            new WebDriverWait(d, Duration.ofSeconds(20)).until(x -> {
                List<Map<String, String>> rs = rows(x);
                return !rs.isEmpty() && rs.stream().allMatch(row -> row.toString().toLowerCase().contains(term.toLowerCase()));
            });
            Assert.assertTrue(rows(d).stream().allMatch(row -> row.toString().toLowerCase().contains(term.toLowerCase())),
                    "REP-003: searching '" + term + "' should list only matching reports.");
        });

        reg("REP-004", (d, r) -> {
            openList(d);
            WebElement box = searchBox(d);
            box.clear();
            box.sendKeys("zzzzz-no-such-report-" + System.currentTimeMillis());
            new WebDriverWait(d, Duration.ofSeconds(20)).until(x -> rows(x).isEmpty());
            Assert.assertTrue(rows(d).isEmpty(), "REP-004: a gibberish search should return no reports.");
        });

        reg("REP-005", (d, r) -> {
            openList(d);
            WebElement header = d.findElement(By.cssSelector("div.ag-header-cell[col-id='name'] .ag-header-cell-label, div.ag-header-cell[col-id='name']"));
            header.click();
            new WebDriverWait(d, Duration.ofSeconds(15)).until(x -> !rows(x).isEmpty());
            Assert.assertFalse(rows(d).isEmpty(), "REP-005: sorting by Name should keep the grid populated (no error).");
        });

        reg("REP-006", (d, r) -> {
            openList(d);
            boolean hasView = !d.findElements(By.xpath("//*[contains(concat(' ',@class,' '),' btn ') and normalize-space()='View']")).isEmpty();
            Assert.assertTrue(hasView, "REP-006: a report row should expose a 'View' action control.");
        });

        // --- UI: view screen (read-only) ---------------------------------------------------------
        reg("REP-007", (d, r) -> {
            openList(d);
            List<WebElement> view = d.findElements(By.xpath("//*[contains(concat(' ',@class,' '),' btn ') and normalize-space()='View']"));
            if (view.isEmpty()) {
                throw new org.testng.SkipException("REP-007: no report with a 'View' control is listed.");
            }
            view.get(0).click();
            new WebDriverWait(d, Duration.ofSeconds(25)).until(x -> x.getCurrentUrl().contains("/reports/view/"));
            new WebDriverWait(d, Duration.ofSeconds(25)).until(x -> !x.findElements(By.id("myGrid")).isEmpty());
            Assert.assertFalse(d.findElements(By.id("myGrid")).isEmpty(),
                    "REP-007: opening a report should load the report view grid (#myGrid). URL: " + d.getCurrentUrl());
        });

        reg("REP-008", (d, r) -> {
            openList(d);
            List<WebElement> view = d.findElements(By.xpath("//*[contains(concat(' ',@class,' '),' btn ') and normalize-space()='View']"));
            if (view.isEmpty()) {
                throw new org.testng.SkipException("REP-008: no report with a 'View' control is listed.");
            }
            view.get(0).click();
            new WebDriverWait(d, Duration.ofSeconds(25)).until(x -> x.getCurrentUrl().contains("/reports/view/"));
            new WebDriverWait(d, Duration.ofSeconds(25)).until(x -> !x.findElements(By.id("filter-text-box")).isEmpty());
            Assert.assertFalse(d.findElements(By.id("filter-text-box")).isEmpty(),
                    "REP-008: the report view should have the search box (#filter-text-box).");
            Assert.assertFalse(d.findElements(By.xpath("//*[contains(concat(' ',@class,' '),' btn ') and normalize-space()='Export']")).isEmpty(),
                    "REP-008: the report view should offer an 'Export' control.");
        });

        reg("REP-009", (d, r) -> {
            openList(d);
            List<WebElement> view = d.findElements(By.xpath("//*[contains(concat(' ',@class,' '),' btn ') and normalize-space()='View']"));
            if (view.isEmpty()) {
                throw new org.testng.SkipException("REP-009: no report with a 'View' control is listed.");
            }
            view.get(0).click();
            new WebDriverWait(d, Duration.ofSeconds(25)).until(x -> x.getCurrentUrl().contains("/reports/view/"));
            d.navigate().back();
            new WebDriverWait(d, Duration.ofSeconds(25)).until(x -> x.getCurrentUrl().endsWith("/reports") && !rows(x).isEmpty());
            Assert.assertTrue(d.getCurrentUrl().endsWith("/reports"),
                    "REP-009: going back from the report view should return to the Reports list.");
        });

        // --- Database validation (read-only SELECTs) ---------------------------------------------
        reg("REP-DB-001", (d, r) -> {
            String n = scalar("SELECT COUNT(*) FROM reports WHERE organization_id = ? AND deleted_at IS NULL", ORG);
            Assert.assertTrue(Integer.parseInt(n) >= 1,
                    "REP-DB-001: org " + ORG + " should have at least one non-deleted report (found " + n + ").");
        });

        reg("REP-DB-002", (d, r) -> {
            String table = scalar("SELECT COUNT(*) FROM reports WHERE organization_id = ? AND deleted_at IS NULL", ORG);
            String view = scalar("SELECT COUNT(*) FROM sys_reports_list_view WHERE organization_id = ? AND deleted_at IS NULL", ORG);
            Assert.assertEquals(view, table,
                    "REP-DB-002: the reports list view should expose exactly the non-deleted reports of the org (view=" + view + ", table=" + table + ").");
        });

        reg("REP-DB-003", (d, r) -> {
            String statuses = scalar("SELECT GROUP_CONCAT(DISTINCT status) FROM reports WHERE organization_id = ?", ORG);
            for (String s : statuses.split(",")) {
                if (s.isBlank()) {
                    continue;
                }
                Assert.assertTrue(s.trim().equalsIgnoreCase("ACTIVE") || s.trim().equalsIgnoreCase("DRAFT"),
                        "REP-DB-003: unexpected report status '" + s + "' (allowed: ACTIVE, DRAFT).");
            }
        });

        reg("REP-DB-004", (d, r) -> {
            String crossPlan = scalar("SELECT COUNT(*) FROM reports r JOIN plan_master pm ON pm.id = r.plan_id "
                    + "WHERE r.organization_id = ? AND pm.organization_id <> r.organization_id", ORG);
            Assert.assertEquals(crossPlan, "0",
                    "REP-DB-004: a report must not reference a plan from another organization (tenant leak).");
            String crossDept = scalar("SELECT COUNT(*) FROM reports r JOIN user_departments ud ON ud.id = r.department_id "
                    + "WHERE r.organization_id = ? AND ud.organization_id <> r.organization_id", ORG);
            Assert.assertEquals(crossDept, "0",
                    "REP-DB-004: a report must not reference a department from another organization (tenant leak).");
        });

        // --- Guarded / manual: anything that writes, downloads or leaves the app ------------------
        manual("REP-CRE-001", "creating a report (POST /report) writes the 'reports' table; needs the create-report wizard with throw-away data");
        manual("REP-EDIT-001", "editing a report rewrites its config (POST /report); mutates shared UAT data");
        manual("REP-DEL-001", "Delete report hard-deletes it (DELETE /report/{id}); destructive on shared UAT data");
        manual("REP-PUB-001", "Publish Report pushes to Google Sheets (POST /report/{id}/publish); external side effect");
        manual("REP-EXP-001", "Export/Download produces a file (GET /report/report-details/{id}/export); a download needs explicit permission");
        manual("REP-AI-001", "Create Report with AI opens a report-builder session (report_builder_sessions); conversational, not deterministic");
    }
}
