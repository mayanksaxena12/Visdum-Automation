package utilities;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.testng.Assert;

/**
 * Assign Plans listing rows ({@code /plans/assign-plan}), read from {@code assign-plans-testcases.xlsx}
 * (run with {@code -Dexcel.file=src/test/resources/assign-plans-testcases.xlsx}). Row IDs {@code AP-001..}.
 *
 * <p>All rows are READ-ONLY (UI reads plus SELECTs on {@code plan_participants}, org 94). They are the UI/database
 * counterparts of the API scenario TC-ASGN-001 and the overlap rule of TC-INT-011. Assigning, bulk assigning and
 * force-ending change data and stay manual.
 */
public final class AssignPlanRowActions {

    private static final int ORG = 94;
    // Pinned columns sit in separate containers, so cells are grouped by row-index across the whole grid.
    private static final String ROWS_JS =
            "var m={};document.querySelectorAll('div[role=row][row-index]').forEach(function(r){var i=r.getAttribute('row-index');m[i]=m[i]||{};"
                    + "r.querySelectorAll('div[role=gridcell]').forEach(function(c){m[i][c.getAttribute('col-id')]=c.innerText.trim();});});"
                    + "return Object.keys(m).sort(function(a,b){return a-b;}).map(function(k){return m[k];}).filter(function(o){return o.plan_name;});";

    private AssignPlanRowActions() {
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
        d.get((u.endsWith("/") ? u.substring(0, u.length() - 1) : u) + "/plans/assign-plan");
        new WebDriverWait(d, java.time.Duration.ofSeconds(25)).until(x -> !rows(x).isEmpty());
    }

    private static int total(WebDriver d) {
        Object r = js(d, "var m=document.body.innerText.match(/Total Records:\\s*(\\d+)/);return m?m[1]:null");
        return r == null ? -1 : Integer.parseInt(r.toString());
    }

    private static void reg(String id, TestAction a) {
        TestCaseRegistry.registerId("AssignPlan", id, a);
    }

    private static void manual(String id, String reason) {
        TestCaseRegistry.manualId("AssignPlan", id, reason);
    }

    public static void registerAll() {
        reg("AP-001", (d, r) -> {
            openList(d);
            String body = d.findElement(By.tagName("body")).getText();
            for (String h : new String[] {"Plan Name", "Department", "Participants", "Team", "Manager", "Start Date", "End Date", "Assign Date", "Status", "Action"}) {
                Assert.assertTrue(body.contains(h), "AP-001: the grid should have the column '" + h + "'.");
            }
            Assert.assertFalse(d.findElements(By.id("create_assign_plan_toggle")).isEmpty(), "AP-001: the 'Add New Participant' button should be present.");
            Assert.assertTrue(total(d) > 0, "AP-001: Total Records should be above 0.");
        });

        reg("AP-002", (d, r) -> {
            openList(d);
            int ui = total(d);
            String db = scalar("SELECT COUNT(*) FROM plan_participants pp JOIN plan_master pm ON pm.id = pp.plan_id AND pm.deleted_at IS NULL "
                    + "WHERE pp.organization_id = ? AND pp.deleted_at IS NULL AND (pp.is_bulk_draft IS NULL OR pp.is_bulk_draft = 0)", ORG);
            Assert.assertEquals(String.valueOf(ui), db, "AP-002: Total Records should equal the participant assignments in the database (bulk drafts excluded).");
        });

        reg("AP-003", (d, r) -> {
            openList(d);
            List<String> problems = new ArrayList<>();
            for (Map<String, String> row : rows(d)) {
                String who = row.get("plan_name") + " / " + row.get("participant");
                String status = row.getOrDefault("status", "");
                if (!(status.equals("Active") || status.equals("Draft") || status.equals("Inactive") || status.equals("Expired"))) {
                    problems.add(who + ": unexpected status '" + status + "'");
                }
                String s = row.getOrDefault("start_date", "");
                String e = row.getOrDefault("end_date", "");
                if (s.isBlank() || e.isBlank() || s.compareTo(e) > 0) {
                    problems.add(who + ": dates " + s + " .. " + e);
                }
                if (row.getOrDefault("participant", "").isBlank()) {
                    problems.add(who + ": no participant");
                }
            }
            Assert.assertTrue(problems.isEmpty(), "AP-003: every listed assignment needs a participant, a status and start <= end. " + problems);
        });

        reg("AP-004", (d, r) -> {
            openList(d);
            String term = rows(d).get(0).get("plan_name");
            org.openqa.selenium.WebElement box = d.findElement(By.cssSelector("input.form-control.w-250px, input[placeholder='Search'], input[placeholder='Search Here']"));
            box.clear();
            box.sendKeys(term);
            new WebDriverWait(d, java.time.Duration.ofSeconds(20)).until(x -> {
                List<Map<String, String>> rs = rows(x);
                return !rs.isEmpty() && rs.stream().allMatch(row -> row.toString().toLowerCase().contains(term.toLowerCase()));
            });
            int expected = Integer.parseInt(scalar("SELECT COUNT(*) FROM plan_participants pp JOIN plan_master pm ON pm.id = pp.plan_id AND pm.deleted_at IS NULL "
                    + "WHERE pp.organization_id = ? AND pp.deleted_at IS NULL AND (pp.is_bulk_draft IS NULL OR pp.is_bulk_draft = 0) AND pm.name LIKE ?", ORG, "%" + term + "%"));
            Assert.assertTrue(total(d) >= expected || expected == 0, "AP-004: searching '" + term + "' should list at least the " + expected + " assignments of that plan, Total Records: " + total(d));
        });

        reg("AP-005", (d, r) -> {
            openList(d);
            d.findElement(By.id("create_assign_plan_toggle")).click();
            String body = new WebDriverWait(d, java.time.Duration.ofSeconds(10)).until(x -> {
                String t = x.findElement(By.tagName("body")).getText();
                return t.contains("Individual Assign Plan") ? t : null;
            });
            Assert.assertTrue(body.contains("Bulk Assign Plan"), "AP-005: the Add New Participant menu should offer both Individual and Bulk Assign Plan.");
            d.findElement(By.xpath("//*[normalize-space()='Individual Assign Plan'][not(*)]")).click();
            Pages.CreateAssignPlanWizardPage wizard = new Pages.CreateAssignPlanWizardPage(d);
            boolean loaded = wizard.isLoaded();
            System.out.println("[INFO] AP-005: Individual Assign Plan opens " + d.getCurrentUrl());
            Assert.assertTrue(loaded, "AP-005: 'Individual Assign Plan' should open the Assign Plan wizard. URL: " + d.getCurrentUrl());
            openList(d); // leave without saving
        });

        reg("AP-010", (d, r) -> {
            openList(d);
            d.findElement(By.id("create_assign_plan_toggle")).click();
            new WebDriverWait(d, java.time.Duration.ofSeconds(10)).until(x -> x.findElement(By.tagName("body")).getText().contains("Bulk Assign Plan"));
            for (org.openqa.selenium.WebElement e : d.findElements(By.cssSelector("a.add-participant-menu__item"))) {
                if (e.isDisplayed() && e.getText().contains("Bulk Assign Plan")) {
                    new org.openqa.selenium.interactions.Actions(d).moveToElement(e).click().perform();
                    break;
                }
            }
            long end = System.currentTimeMillis() + 15_000;
            while (System.currentTimeMillis() < end && d.getCurrentUrl().endsWith("/plans/assign-plan")) {
                try {
                    Thread.sleep(400); // waiting for the app's navigation
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            String viaMenu = d.getCurrentUrl();
            d.get(ConfigReader.get("url") + "/plans/assign-plan/bulk-add");
            new WebDriverWait(d, java.time.Duration.ofSeconds(20)).until(x -> x.findElement(By.tagName("body")).getText().contains("Select Participants"));
            Assert.assertTrue(viaMenu.contains("/plans/assign-plan/bulk-add"),
                    "AP-010: the 'Bulk Assign Plan' menu item should open the bulk page (the page itself works at /plans/assign-plan/bulk-add), but the URL after clicking it is " + viaMenu);
        });

        reg("AP-006", (d, r) -> {
            String pairs = scalar("SELECT COUNT(*) FROM plan_participants a JOIN plan_participants b ON a.user_id = b.user_id AND a.id < b.id "
                    + "AND a.organization_id = b.organization_id AND a.deleted_at IS NULL AND b.deleted_at IS NULL AND a.status = 'ACTIVE' AND b.status = 'ACTIVE' "
                    + "AND a.start_date <= b.end_date AND b.start_date <= a.end_date WHERE a.organization_id = ?", ORG);
            Assert.assertEquals(pairs, "0", "AP-006: the same user should not hold two overlapping ACTIVE plan assignments (overlapping pairs found).");
        });

        manual("AP-007", "assigning a plan to a participant (TC-ASGN-002) writes plan_participants");
        manual("AP-008", "force ending an assignment (TC-ASGN-003) changes quota data; covered by the Force End Plan suite (testng-force-end.xml)");
        manual("AP-009", "bulk assignment of 50 participants (TC-INT-011) writes plan_participants");
    }
}
