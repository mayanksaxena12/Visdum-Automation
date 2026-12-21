package utilities;

import java.io.File;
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
 * Change Quota rows (page "Quota &amp; Variable", {@code /plans/quota-variable}), read from
 * {@code change-quota-testcases.xlsx} (sheet "Change Quota"; run with
 * {@code -Dexcel.file=src/test/resources/change-quota-testcases.xlsx}). Row IDs are the QA workbook's {@code CQ_*}.
 *
 * <p>READ-ONLY rows only: grid, sort, search, view toggle, Financial Year selector, the Upload modal (never submitted) and
 * the Change Quota Stream wizard opening (never saved). Inline edits, uploads, Fetch Quota, schedules, audit and the
 * wizard's Save &amp; Next change quota data and stay manual. Org 94 has no change-quota stream, so Fetch Quota is hidden.
 * Locators come from the live UAT DOM. Where the deployed screen differs from the QA workbook, the row fails on purpose.
 */
public final class ChangeQuotaRowActions {

    private static final String ROWS_JS =
            "var m={};document.querySelectorAll('div[role=row][row-index]').forEach(function(r){var i=r.getAttribute('row-index');m[i]=m[i]||{};"
                    + "r.querySelectorAll('div[role=gridcell]').forEach(function(c){m[i][c.getAttribute('col-id')]=c.innerText.trim();});});"
                    + "return Object.keys(m).sort(function(a,b){return a-b;}).map(function(k){return m[k];}).filter(function(o){return o.participant_name;});";

    private ChangeQuotaRowActions() {
    }

    private static JavascriptExecutor js(WebDriver d) {
        return (JavascriptExecutor) d;
    }

    private static String base() {
        String u = ConfigReader.get("url");
        return u.endsWith("/") ? u.substring(0, u.length() - 1) : u;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, String>> rows(WebDriver d) {
        return (List<Map<String, String>>) js(d).executeScript(ROWS_JS);
    }

    private static void open(WebDriver d) {
        d.get(base() + "/plans/quota-variable");
        new WebDriverWait(d, Duration.ofSeconds(30)).until(x -> !rows(x).isEmpty());
    }

    private static String body(WebDriver d) {
        return d.findElement(By.tagName("body")).getText();
    }

    private static void pause(long ms) {
        try {
            Thread.sleep(ms); // the grid reloads server-side; there is no element to wait on for "same data again"
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void reg(String id, TestAction a) {
        TestCaseRegistry.registerId("ChangeQuota", id, a);
    }

    private static void manual(String id, String reason) {
        TestCaseRegistry.manualId("ChangeQuota", id, reason);
    }

    private static void clickViewToggle(WebDriver d, boolean tile) {
        js(d).executeScript("var g=document.querySelector('.btn-group-sm');var b=g.querySelectorAll('button.btn')[arguments[0]?1:0];b.click();", tile);
        pause(2500);
    }

    public static void registerAll() {
        reg("CQ_NAV_001", (d, r) -> {
            open(d);
            String title = String.valueOf(js(d).executeScript("var t=document.getElementById('dc_page_title');return t?t.innerText:''"));
            String b = body(d);
            Assert.assertTrue(b.contains("Change Quota Stream") && b.contains("Select Financial Year"), "CQ_NAV_001: 'Change Quota Stream' button and Financial Year selector expected.");
            Assert.assertFalse(d.findElements(By.cssSelector(".btn-group-sm button.btn")).isEmpty(), "CQ_NAV_001: the List/Tile view toggle should be rendered.");
            Assert.assertEquals(title, "Change Quota", "CQ_NAV_001: the page title should be 'Change Quota' (the deployed page shows '" + title + "').");
        });

        reg("CQ_NAV_002", (d, r) -> {
            open(d);
            new WebDriverWait(d, Duration.ofSeconds(20)).until(x -> !x.findElements(By.cssSelector("[class*='single-value']")).isEmpty());
            String before = String.valueOf(js(d).executeScript("return document.querySelector('[class*=single-value]').innerText"));
            js(d).executeScript("var v=document.querySelector('[class*=single-value]');var c=v.closest('[class*=control]')||v.parentElement.parentElement;c.dispatchEvent(new MouseEvent('mousedown',{bubbles:true}));");
            new WebDriverWait(d, Duration.ofSeconds(10)).until(x -> !x.findElements(By.cssSelector("[class*='__option']")).isEmpty());
            List<String> options = new ArrayList<>();
            for (WebElement o : d.findElements(By.cssSelector("[class*='__option']"))) {
                options.add(o.getText().trim());
            }
            String other = options.stream().filter(o -> !o.equals(before)).findFirst().orElseThrow();
            js(d).executeScript("Array.from(document.querySelectorAll('[class*=__option]')).find(function(e){return e.innerText.trim()===arguments[0];}).click();".replace("arguments[0]", "'" + other + "'"));
            pause(3000);
            String after = String.valueOf(js(d).executeScript("return document.querySelector('[class*=single-value]').innerText"));
            System.out.println("[INFO] CQ_NAV_002: financial years " + options + "; switched " + before + " -> " + after);
            Assert.assertEquals(after, other, "CQ_NAV_002: the selector should show the chosen Financial Year.");
            Assert.assertTrue(options.size() > 1, "CQ_NAV_002: more than one Financial Year should be offered.");
        });

        reg("CQ_NAV_003", (d, r) -> {
            open(d);
            Assert.assertFalse(d.findElements(By.cssSelector(".ag-root")).isEmpty(), "CQ_NAV_003: the list view starts with the grid.");
            String url = d.getCurrentUrl();
            clickViewToggle(d, true);
            Assert.assertTrue(d.findElements(By.cssSelector(".ag-root")).isEmpty(), "CQ_NAV_003: the tile view should replace the grid.");
            Assert.assertTrue(body(d).contains("Select Plan") && body(d).contains("Select Participant"), "CQ_NAV_003: the tile view should offer Plan and Participant selectors.");
            Assert.assertEquals(d.getCurrentUrl(), url, "CQ_NAV_003: switching views must not reload the page.");
            clickViewToggle(d, false);
            Assert.assertFalse(d.findElements(By.cssSelector(".ag-root")).isEmpty(), "CQ_NAV_003: switching back should show the grid again.");
        });

        reg("CQ_GRID_001", (d, r) -> {
            open(d);
            List<String> want = List.of("Participant", "Plan Name", "Team", "Department", "Component Name", "Start Date", "End Date", "Quota Currency", "Quota", "Variable Currency", "Variable");
            String heads = String.valueOf(js(d).executeScript("return Array.from(document.querySelectorAll('.ag-header-cell')).map(function(h){return h.innerText.trim();}).join('|')"));
            Assert.assertEquals(heads, String.join("|", want), "CQ_GRID_001: the 11 columns in order.");
            List<String> bad = new ArrayList<>();
            for (Map<String, String> row : rows(d)) {
                for (String c : new String[] {"start_date", "end_date"}) {
                    if (!row.getOrDefault(c, "").matches("\\d{4}-\\d{2}-\\d{2}")) {
                        bad.add(c + "=" + row.get(c));
                    }
                }
                for (String c : new String[] {"quota_currency", "variable_currency"}) {
                    if (!row.getOrDefault(c, "").matches("[A-Z]{3}")) {
                        bad.add(c + "=" + row.get(c));
                    }
                }
            }
            Assert.assertTrue(bad.isEmpty(), "CQ_GRID_001: dates must be YYYY-MM-DD and currencies 3-letter codes. Offenders: " + bad);
        });

        reg("CQ_GRID_004", (d, r) -> {
            open(d);
            for (boolean asc : new boolean[] {true, false}) {
                js(d).executeScript("Array.from(document.querySelectorAll('.ag-header-cell')).find(function(h){return h.getAttribute('col-id')==='start_date';}).click();");
                pause(3000);
                List<String> dates = new ArrayList<>();
                for (Map<String, String> row : rows(d)) {
                    dates.add(row.get("start_date"));
                }
                List<String> sorted = new ArrayList<>(dates);
                sorted.sort(asc ? String::compareTo : (x, y) -> y.compareTo(x));
                System.out.println("[INFO] CQ_GRID_004: " + (asc ? "ascending" : "descending") + " click -> " + dates.subList(0, Math.min(6, dates.size())));
                if (asc) {
                    Assert.assertEquals(dates, sorted, "CQ_GRID_004: the first click on 'Start Date' should sort ascending.");
                } else {
                    Assert.assertEquals(dates, sorted, "CQ_GRID_004: the second click on 'Start Date' should sort descending.");
                }
            }
        });

        reg("CQ_GRID_005", (d, r) -> {
            open(d);
            String term = rows(d).get(0).get("participant_name").split(" ")[0];
            WebElement box = d.findElement(By.cssSelector("input.form-control.w-250px"));
            box.clear();
            box.sendKeys(term);
            new WebDriverWait(d, Duration.ofSeconds(20)).until(x -> {
                List<Map<String, String>> rs = rows(x);
                return !rs.isEmpty() && rs.stream().allMatch(row -> row.toString().toLowerCase().contains(term.toLowerCase()));
            });
            Assert.assertFalse(rows(d).isEmpty(), "CQ_GRID_005: searching '" + term + "' should list matching rows.");
        });

        reg("CQ_UPL_001", (d, r) -> {
            open(d);
            js(d).executeScript("Array.from(document.querySelectorAll('button')).find(function(x){return x.innerText.trim()==='Upload Data';}).click();");
            new WebDriverWait(d, Duration.ofSeconds(10)).until(x -> !x.findElements(By.cssSelector(".modal.show")).isEmpty());
            String modal = d.findElement(By.cssSelector(".modal.show")).getText();
            Assert.assertTrue(modal.contains("select file") || modal.toLowerCase().contains("drag"), "CQ_UPL_001: the modal should invite a file. Modal: " + modal.replace('\n', ' '));
            for (String f : new String[] {"CSV", "XLSX", "XLS"}) {
                Assert.assertTrue(modal.contains(f), "CQ_UPL_001: supported type " + f + " expected. Modal: " + modal.replace('\n', ' '));
            }
            Assert.assertFalse(d.findElement(By.xpath("//div[contains(@class,'modal') and contains(@class,'show')]//button[normalize-space()='Submit']")).isEnabled(),
                    "CQ_UPL_001: Submit must stay disabled until a file is chosen.");
            d.findElement(By.xpath("//div[contains(@class,'modal') and contains(@class,'show')]//button[normalize-space()='Cancel']")).click();
        });

        reg("CQ_UPL_002", (d, r) -> {
            open(d);
            js(d).executeScript("Array.from(document.querySelectorAll('button')).find(function(x){return x.innerText.trim()==='Upload Data';}).click();");
            new WebDriverWait(d, Duration.ofSeconds(10)).until(x -> !x.findElements(By.cssSelector(".modal.show")).isEmpty());
            File pdf = new File("src/test/resources/sample-files/sample.pdf");
            Assert.assertTrue(pdf.exists(), "CQ_UPL_002: the sample PDF is missing: " + pdf.getAbsolutePath());
            WebElement input = d.findElement(By.cssSelector(".modal.show input[type='file']"));
            input.sendKeys(pdf.getAbsolutePath());
            pause(1500);
            String modal = d.findElement(By.cssSelector(".modal.show")).getText();
            boolean submitOn = d.findElement(By.xpath("//div[contains(@class,'modal') and contains(@class,'show')]//button[normalize-space()='Submit']")).isEnabled();
            System.out.println("[INFO] CQ_UPL_002: modal after choosing a PDF: " + modal.replace('\n', ' ') + " | Submit enabled: " + submitOn);
            boolean refused = !submitOn || modal.toLowerCase().contains("only") || modal.toLowerCase().contains("invalid") || modal.toLowerCase().contains("supported");
            // Never press Submit; leave the modal.
            d.findElement(By.xpath("//div[contains(@class,'modal') and contains(@class,'show')]//button[normalize-space()='Cancel']")).click();
            Assert.assertTrue(refused && !modal.contains("sample.pdf") || !submitOn,
                    "CQ_UPL_002: a PDF must be rejected (error message or Submit staying disabled). Modal: " + modal.replace('\n', ' '));
        });

        reg("CQ_FETCH_001", (d, r) -> {
            open(d);
            int streams = Integer.parseInt(scalar("SELECT COUNT(*) FROM change_quota_streams WHERE organization_id = 94 AND status = 'ACTIVE'"));
            boolean button = body(d).contains("Fetch Quota");
            Assert.assertEquals(button, streams > 0, "CQ_FETCH_001: 'Fetch Quota' should be visible only when an Active stream exists (Active streams in the database: " + streams + ", button shown: " + button + ").");
        });

        reg("CQ_CQS_NAV_001", (d, r) -> {
            open(d);
            js(d).executeScript("Array.from(document.querySelectorAll('button')).find(function(x){return x.innerText.trim()==='Change Quota Stream';}).click();");
            new WebDriverWait(d, Duration.ofSeconds(15)).until(x -> x.getCurrentUrl().contains("/plans/quota-variable/stream"));
            String b = body(d);
            for (String s : new String[] {"Stream Details", "Column Mapping", "Define Criteria", "Stream Scheduling", "Review & Submit"}) {
                Assert.assertTrue(b.contains(s), "CQ_CQS_NAV_001: the stepper should show '" + s + "'.");
            }
            open(d); // leave without saving
        });

        manual("CQ_AUTH_001", "needs the 'change_quota' permission matrix of several users");
        manual("CQ_AUTH_002", "needs an Individual Contributor / Manager session beside the admin session");
        manual("CQ_GRID_002", "server-side set filter on Participant (filter menu) not mapped yet");
        manual("CQ_GRID_003", "server-side set filter on Plan Name (filter menu) not mapped yet");
        for (String id : new String[] {"CQ_EDIT_001", "CQ_EDIT_002", "CQ_EDIT_003", "CQ_EDIT_004", "CQ_EDIT_005", "CQ_EDIT_006", "CQ_EDIT_007", "CQ_TILE_002", "CQ_TILE_003"}) {
            manual(id, "edits real quota / variable values");
        }
        manual("CQ_TILE_001", "tile-view Plan/Participant filtering not mapped yet");
        manual("CQ_EXP_001", "export download not mapped yet");
        manual("CQ_EXP_002", "export download not mapped yet");
        for (String id : new String[] {"CQ_UPL_003", "CQ_UPL_004", "CQ_UPL_005", "CQ_UPL_006", "CQ_UPL_007"}) {
            manual(id, "uploads a file and changes quota data");
        }
        for (String id : new String[] {"CQ_CQS_NAV_002", "CQ_CQS_S1_001", "CQ_CQS_S1_002", "CQ_CQS_S1_003", "CQ_CQS_S1_004", "CQ_CQS_S2_001", "CQ_CQS_S2_002", "CQ_CQS_S2_003",
                "CQ_CQS_S2_004", "CQ_CQS_S3_001", "CQ_CQS_S3_002", "CQ_CQS_S3_003", "CQ_CQS_S3_004", "CQ_CQS_S3_005", "CQ_CQS_S4_001", "CQ_CQS_S4_002", "CQ_CQS_S4_003",
                "CQ_CQS_S4_004", "CQ_CQS_S5_001", "CQ_CQS_S5_002"}) {
            manual(id, "Change Quota Stream wizard: each step's Save & Next saves the stream configuration");
        }
        for (String id : new String[] {"CQ_FETCH_002", "CQ_FETCH_003", "CQ_FETCH_004"}) {
            manual(id, "organization 94 has no change-quota stream, so Fetch Quota does not exist here");
        }
        manual("CQ_LOCK_001", "needs a concurrent background sync or computation job");
        manual("CQ_SCHED_001", "waits for a scheduled cron trigger");
        manual("CQ_AUDIT_001", "needs a quota change first");
        manual("CQ_SEC_001", "SQL injection payload in the wizard's criteria (Step 3) needs a saved stream");
    }

    private static String scalar(String sql) {
        try (java.sql.Connection c = ForceEndPlanDbHelper.getConnection(); java.sql.PreparedStatement ps = c.prepareStatement(sql);
                java.sql.ResultSet rs = ps.executeQuery()) {
            return rs.next() && rs.getString(1) != null ? rs.getString(1) : "";
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException("Database read failed: " + e.getMessage(), e);
        }
    }
}
