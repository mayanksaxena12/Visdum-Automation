package utilities;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.testng.Assert;
import org.testng.SkipException;

/**
 * Earning / Payout rows, read from {@code earning-payout-testcases.xlsx}
 * (run with {@code -Dexcel.file=src/test/resources/earning-payout-testcases.xlsx}; sheet "Earning Payout" ->
 * module {@code EarningPayout}). Row IDs {@code PAY-*}, {@code EARN-*}, {@code EP-DB-*}.
 *
 * <p>The admin Earning ({@code /earnings/:user_id}) and Payout/Statements ({@code /statements}) screens are NOT
 * fixed-column AG-Grid lists: they are user + plan-period SELECTOR screens whose grid columns come from the API
 * at runtime (react-select dropdowns, dynamic accordions, no {@code #filter-text-box}). So the automated UI rows
 * here are deliberately SHELL-LEVEL and tolerant: they confirm the admin Statements screen loads, the user
 * picker is populated, and selecting a user advances without crashing. Everything that needs finalized payout
 * data (per-user earning/payout tables, approvals) or writes/exports stays manual &mdash; org 94 has no finalized
 * payout data (its only computation has payout 0.00), so a deep grid assertion would be meaningless here.
 *
 * <p>Database validation uses the durable, tenant-scoped {@code plan_component_statements} table (SELECT-only).
 * The earning/payout amounts themselves live in per-org dynamic {@code data_{org}_*} tables and are not validated
 * generically. The existing {@code earning-to-payout-testcases.xlsx} change-matrix (invoices / recompute) stays
 * manual.
 */
public final class EarningPayoutRowActions {

    private static final int ORG = 94;

    private EarningPayoutRowActions() {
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

    private static void openStatements(WebDriver d) {
        String u = ConfigReader.get("url");
        d.get((u.endsWith("/") ? u.substring(0, u.length() - 1) : u) + "/statements");
        new WebDriverWait(d, Duration.ofSeconds(30))
                .until(x -> x.findElement(By.tagName("body")).getText().contains("Statements"));
    }

    private static void reg(String id, TestAction a) {
        TestCaseRegistry.registerId("EarningPayout", id, a);
    }

    private static void manual(String id, String reason) {
        TestCaseRegistry.manualId("EarningPayout", id, reason);
    }

    public static void registerAll() {
        // --- UI: admin Statements screen (shell-level, tolerant) ---------------------------------
        reg("PAY-001", (d, r) -> {
            openStatements(d);
            String title = d.findElement(By.id("dc_page_title")).getText();
            Assert.assertTrue(title.contains("Statements"),
                    "PAY-001: the admin payout screen heading (#dc_page_title) should read 'Statements' (was '" + title + "').");
            // The user picker (react-select) is always present, whether or not a user is selected yet.
            boolean picker = !d.findElements(By.cssSelector(".select__control")).isEmpty();
            boolean zeroState = d.findElement(By.tagName("body")).getText().contains("View Commission Statements");
            Assert.assertTrue(picker || zeroState,
                    "PAY-001: the Statements screen should show the user picker or the 'View Commission Statements' zero state.");
        });

        reg("PAY-002", (d, r) -> {
            openStatements(d);
            List<WebElement> controls = d.findElements(By.cssSelector(".select__control"));
            if (controls.isEmpty()) {
                throw new SkipException("PAY-002: no user picker (react-select) rendered on the Statements screen.");
            }
            controls.get(0).click(); // open the user dropdown -> GET /payout/adm/users
            // The picker must be functional: the menu opens, listing either user options or an explicit
            // "no options" notice. Org 94 has no finalized payout payees, so an empty list is a valid state.
            boolean menuOpen = new WebDriverWait(d, Duration.ofSeconds(20)).until(x ->
                    !x.findElements(By.cssSelector(".select__menu, .select__menu-list, .select__control--menu-is-open")).isEmpty());
            Assert.assertTrue(menuOpen,
                    "PAY-002: opening the user picker on the Statements screen should render the react-select menu.");
            boolean hasOptions = !d.findElements(By.cssSelector("[class*='select__option']")).isEmpty();
            boolean noOptionsNotice = !d.findElements(By.cssSelector(".select__menu-notice--no-options")).isEmpty();
            Assert.assertTrue(hasOptions || noOptionsNotice,
                    "PAY-002: the user dropdown should show user options or an explicit 'no options' notice.");
            if (!hasOptions) {
                System.out.println("[INFO] PAY-002: the admin Statements user list is empty for org " + ORG
                        + " (no finalized payout payees) - documented empty state, not a defect.");
            }
        });

        reg("PAY-003", (d, r) -> {
            openStatements(d);
            List<WebElement> controls = d.findElements(By.cssSelector(".select__control"));
            if (controls.isEmpty()) {
                throw new SkipException("PAY-003: no user picker (react-select) rendered on the Statements screen.");
            }
            controls.get(0).click();
            new WebDriverWait(d, Duration.ofSeconds(20)).until(x ->
                    !x.findElements(By.cssSelector(".select__menu, .select__menu-list")).isEmpty());
            List<WebElement> opts = d.findElements(By.cssSelector("[class*='select__option']"));
            if (opts.isEmpty()) {
                throw new SkipException("PAY-003: org " + ORG + " has no payout payees on the admin Statements screen "
                        + "(the user list is empty), so a user cannot be selected to load a payout view.");
            }
            opts.get(0).click(); // pick the first user -> GET /payout/adm/period/{userId}
            // After selecting a user the screen must advance without crashing: it shows a plan-period picker,
            // an interval slider / statement accordion, OR a graceful empty / "not finalized" state.
            boolean advanced = new WebDriverWait(d, Duration.ofSeconds(25)).until(x -> {
                String body = x.findElement(By.tagName("body")).getText();
                boolean stillTitle = body.contains("Statements");
                boolean content = !x.findElements(By.cssSelector(".accordion, #kt_accordion_1, .slider-container, .ag-theme-alpine")).isEmpty()
                        || body.contains("Select Dates") || body.contains("Plan Period")
                        || body.contains("not finalized") || body.contains("No ") || body.contains("not found");
                return stillTitle && content;
            });
            Assert.assertTrue(advanced,
                    "PAY-003: selecting a user on the Statements screen should load their payout view (periods/intervals/grid) or a graceful empty state, without crashing.");
        });

        // --- Database validation (read-only SELECTs on plan_component_statements) ------------------
        reg("EP-DB-001", (d, r) -> {
            String n = scalar("SELECT COUNT(*) FROM plan_component_statements WHERE organization_id = ?", ORG);
            Assert.assertTrue(Integer.parseInt(n) >= 1,
                    "EP-DB-001: org " + ORG + " should have at least one plan component statement (found " + n + ").");
        });

        reg("EP-DB-002", (d, r) -> {
            String crossOrg = scalar("SELECT COUNT(*) FROM plan_component_statements pcs JOIN plan_master pm ON pm.id = pcs.plan_id "
                    + "WHERE pcs.organization_id = ? AND pm.organization_id <> pcs.organization_id", ORG);
            Assert.assertEquals(crossOrg, "0",
                    "EP-DB-002: a statement must not reference a plan from another organization (tenant leak).");
        });

        reg("EP-DB-003", (d, r) -> {
            String orphans = scalar("SELECT COUNT(*) FROM plan_component_statements pcs "
                    + "LEFT JOIN plan_master pm ON pm.id = pcs.plan_id AND pm.organization_id = pcs.organization_id "
                    + "WHERE pcs.organization_id = ? AND pcs.deleted_at IS NULL AND pcs.plan_id IS NOT NULL AND pm.id IS NULL", ORG);
            Assert.assertEquals(orphans, "0",
                    "EP-DB-003: every statement's plan_id should resolve to a plan in the same org (orphans found).");
        });

        reg("EP-DB-004", (d, r) -> {
            String statuses = scalar("SELECT GROUP_CONCAT(DISTINCT status) FROM plan_component_statements WHERE organization_id = ?", ORG);
            for (String s : statuses.split(",")) {
                if (s.isBlank()) {
                    continue;
                }
                String up = s.trim().toUpperCase();
                Assert.assertTrue(up.equals("ACTIVE") || up.equals("INACTIVE") || up.equals("DRAFT"),
                        "EP-DB-004: unexpected statement status '" + s + "' (allowed: ACTIVE, INACTIVE, DRAFT).");
            }
        });

        // --- Guarded / manual: dynamic per-user data, writes, exports, approvals ------------------
        manual("EARN-001", "admin earnings detail (/earnings/:user_id) is a dynamic per-user view with no fixed columns; needs finalized earning data (org 94 has none)");
        manual("PAY-EXP-001", "Export on the Statements screen downloads a base64 xlsx (POST /payout/adm/excel/{userId}); a download needs explicit permission");
        manual("PAY-EMAIL-001", "Email Payee sends real commission-statement e-mail (POST /payout/adm/send-mail)");
        manual("APPR-001", "earning-approval workflow (approval-earnings) advances approvals and notifies approvers");
        manual("PAYROLL-001", "Process Payroll marks transactions paid; irreversible on shared UAT data");
        manual("WD-001", "Withdraw payouts reverses approved earnings; irreversible");
        manual("EP-MATRIX-001", "earning->payout change matrix needs uploaded invoices, PAID/UNPAID/HOLD payouts and recompute runs; see earning-to-payout-testcases.xlsx (35 rows, manual)");
    }
}
