package utilities;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.testng.Assert;

/**
 * E-Sign listing rows ({@code /plans/e-sign}), read from {@code esign-testcases.xlsx}
 * (run with {@code -Dexcel.file=src/test/resources/esign-testcases.xlsx}). Row IDs {@code ES-001..}.
 *
 * <p>All rows are READ-ONLY (UI reads plus SELECTs on {@code envelopes}, org 94). Sending or withdrawing an envelope
 * dispatches real DocuSign e-mail, so those scenarios (API TC-ESIGN-001, integration TC-INT-012) stay manual.
 */
public final class EsignRowActions {

    private static final int ORG = 94;
    // Pinned columns sit in separate containers, so cells are grouped by row-index across the whole grid.
    private static final String ROWS_JS =
            "var m={};document.querySelectorAll('div[role=row][row-index]').forEach(function(r){var i=r.getAttribute('row-index');m[i]=m[i]||{};"
                    + "r.querySelectorAll('div[role=gridcell]').forEach(function(c){m[i][c.getAttribute('col-id')]=c.innerText.trim();});});"
                    + "return Object.keys(m).sort(function(a,b){return a-b;}).map(function(k){return m[k];}).filter(function(o){return o.plan_name;});";

    private EsignRowActions() {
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

    @SuppressWarnings("unchecked")
    private static List<Map<String, String>> rows(WebDriver d) {
        return (List<Map<String, String>>) ((JavascriptExecutor) d).executeScript(ROWS_JS);
    }

    private static String base() {
        String u = ConfigReader.get("url");
        return u.endsWith("/") ? u.substring(0, u.length() - 1) : u;
    }

    private static void openList(WebDriver d) {
        d.get(base() + "/plans/e-sign");
        new WebDriverWait(d, Duration.ofSeconds(25)).until(x -> !rows(x).isEmpty());
    }

    private static int total(WebDriver d) {
        Object r = ((JavascriptExecutor) d).executeScript("var m=document.body.innerText.match(/Total Records:\\s*(\\d+)/);return m?m[1]:null");
        return r == null ? -1 : Integer.parseInt(r.toString());
    }

    private static String body(WebDriver d) {
        return d.findElement(By.tagName("body")).getText();
    }

    private static void reg(String id, TestAction a) {
        TestCaseRegistry.registerId("Esign", id, a);
    }

    private static void manual(String id, String reason) {
        TestCaseRegistry.manualId("Esign", id, reason);
    }

    /** Opens a header button (Send / Withdraw Envelope), checks the page left the listing, and returns to the listing. */
    private static void openAndLeave(WebDriver d, String button, String id) {
        openList(d);
        String listUrl = d.getCurrentUrl();
        for (WebElement b : d.findElements(By.xpath("//button[contains(normalize-space(),'" + button + "')]"))) {
            if (b.isDisplayed()) {
                b.click();
                break;
            }
        }
        new WebDriverWait(d, Duration.ofSeconds(15)).until(x -> !x.getCurrentUrl().equals(listUrl));
        System.out.println("[INFO] " + id + ": '" + button + "' opens " + d.getCurrentUrl());
        Assert.assertTrue(d.getCurrentUrl().contains("/plans/e-sign/"), id + ": '" + button + "' should open its own page, got " + d.getCurrentUrl());
        openList(d); // leave without sending anything
    }

    public static void registerAll() {
        reg("ES-001", (d, r) -> {
            openList(d);
            String b = body(d);
            for (String h : new String[] {"Plan Name", "Email", "File Name", "Sent Date", "Team Name", "Completed Date", "Reason", "Status", "Action", "Send Envelope", "Withdraw Envelope"}) {
                Assert.assertTrue(b.contains(h), "ES-001: the page should show '" + h + "'.");
            }
            Assert.assertTrue(b.contains("Initiate E-Sign"), "ES-001: the 'Initiate E-Sign' menu button should be present.");
        });

        reg("ES-002", (d, r) -> {
            openList(d);
            String db = scalar("SELECT COUNT(*) FROM envelopes WHERE organization_id = ? AND deleted_at IS NULL", ORG);
            Assert.assertEquals(String.valueOf(total(d)), db, "ES-002: Total Records should equal the envelopes in the database.");
        });

        reg("ES-003", (d, r) -> {
            openList(d);
            List<String> problems = new ArrayList<>();
            for (Map<String, String> row : rows(d)) {
                String who = row.get("plan_name") + " / " + row.get("email");
                String ui = row.getOrDefault("status", "").toLowerCase();
                String file = row.getOrDefault("file_name", "");
                String sent = row.getOrDefault("sent_date", "");
                String db = scalar("SELECT status FROM envelopes WHERE organization_id = ? AND deleted_at IS NULL AND file_name = ? "
                        + "AND COALESCE(CAST(sent_date AS CHAR), '') = ? ORDER BY id DESC LIMIT 1", ORG, file, sent);
                if (!db.isEmpty() && !db.equalsIgnoreCase(ui)) {
                    problems.add(who + ": UI '" + ui + "' vs DB '" + db + "'");
                }
                if (ui.isBlank() || row.getOrDefault("email", "").isBlank()) {
                    problems.add(who + ": status or e-mail is empty");
                }
            }
            Assert.assertTrue(problems.isEmpty(), "ES-003: every listed envelope should show the status stored in the database. " + problems);
        });

        reg("ES-004", (d, r) -> {
            openList(d);
            String term = rows(d).get(0).get("email");
            WebElement box = d.findElement(By.cssSelector("input.form-control.w-250px, input[placeholder='Search'], input[placeholder='Search Here']"));
            box.clear();
            box.sendKeys(term);
            new WebDriverWait(d, Duration.ofSeconds(20)).until(x -> {
                List<Map<String, String>> rs = rows(x);
                return !rs.isEmpty() && rs.stream().allMatch(row -> row.toString().toLowerCase().contains(term.toLowerCase()));
            });
            String expected = scalar("SELECT COUNT(*) FROM envelopes e JOIN user_master u ON u.id = e.user_id WHERE e.organization_id = ? AND e.deleted_at IS NULL AND u.email = ?", ORG, term);
            System.out.println("[INFO] ES-004: searching '" + term + "' lists " + total(d) + " envelope(s); database has " + expected);
            Assert.assertTrue(total(d) >= 1, "ES-004: searching an e-mail from the grid should still list that envelope.");
        });

        reg("ES-005", (d, r) -> openAndLeave(d, "Send Envelope", "ES-005"));
        reg("ES-006", (d, r) -> openAndLeave(d, "Withdraw Envelope", "ES-006"));

        reg("ES-007", (d, r) -> {
            openList(d);
            Map<String, String> first = rows(d).get(0);
            ((JavascriptExecutor) d).executeScript(
                    "var c=document.querySelector('div[role=row][row-index=\"0\"] div[col-id=action]');"
                            + "var b=Array.from(c.querySelectorAll('*')).find(function(x){return x.children.length===0&&x.innerText&&x.innerText.trim()==='View';});(b||c.querySelector('button,a,div')).click();");
            String text = "";
            long end = System.currentTimeMillis() + 15_000;
            while (System.currentTimeMillis() < end) {
                if (!d.findElements(By.id("rootActionDrawer")).isEmpty()) {
                    text = d.findElement(By.id("rootActionDrawer")).getText();
                    if (!text.isBlank() && !text.contains("Title Here")) {
                        break;
                    }
                }
                try {
                    Thread.sleep(400); // the drawer fills in after its request
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            System.out.println("[INFO] ES-007 drawer: " + text.replace('\n', ' '));
            Assert.assertTrue(text.contains("E-Sign Details"), "ES-007: the View drawer should be titled 'E-Sign Details'. Drawer: " + text.replace('\n', ' '));
            for (String col : new String[] {"file_name", "sent_date"}) {
                String v = first.getOrDefault(col, "");
                Assert.assertTrue(v.isEmpty() || text.contains(v), "ES-007: the drawer should show the row's " + col + " '" + v + "'. Drawer: " + text.replace('\n', ' '));
            }
        });

        reg("ES-008", (d, r) -> {
            String bad = scalar("SELECT COUNT(*) FROM envelopes WHERE organization_id = ? AND deleted_at IS NULL AND ("
                    + "(status = 'completed' AND completed_date IS NULL) OR (completed_date IS NOT NULL AND sent_date IS NOT NULL AND completed_date < sent_date) "
                    + "OR (status = 'voided' AND (reason IS NULL OR reason = '')))", ORG);
            Assert.assertEquals(bad, "0", "ES-008: envelopes with inconsistent dates or status (completed without date, completed before sent, voided without reason).");
        });

        manual("ES-009", "sending an envelope dispatches a real DocuSign e-mail (TC-ESIGN-001, TC-INT-012)");
        manual("ES-010", "withdrawing an envelope voids a real DocuSign envelope");
    }
}
