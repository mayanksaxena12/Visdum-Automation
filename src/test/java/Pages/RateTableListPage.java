package Pages;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

/**
 * The Rate Tables listing ({@code /plans/rate-table/list}, "Plans &gt; Rate Table &gt; View") of the deployed UAT app
 * (V20-1928). Locators come from the live page, because this screen is not in the local frontend checkout:
 * AG-Grid with a Status set filter (col-id {@code rate_table_status}), row menu button {@code #rateTableAction<n>}
 * opening {@code .vis-action-menu} (Edit / Deactivate or Activate), a View button per row opening the
 * {@code #rootActionDrawer} details drawer, and a {@code .modal.show} confirmation with Cancel / Proceed.
 */
public class RateTableListPage extends AgGridListPage {

    private static final By SEARCH = By.cssSelector("input[placeholder='Search']");
    private static final By HEADING = By.xpath("//*[@id='dc_page_title']");
    private static final By VIEW_TOGGLE = By.id("view_rate_tables_toggle");
    private static final By MENU_ITEMS = By.cssSelector(".vis-action-menu__item");
    private static final By DRAWER = By.id("rootActionDrawer");

    public RateTableListPage(WebDriver driver) {
        super(driver);
    }

    private Object js(String script, Object... args) {
        return ((JavascriptExecutor) driver).executeScript(script, args);
    }

    private static String base() {
        String u = utilities.ConfigReader.get("url");
        return u.endsWith("/") ? u.substring(0, u.length() - 1) : u;
    }

    public WebDriver webDriver() {
        return driver;
    }

    // ------------------------------------------------------------------ navigation

    /** Opens the operational Rate Table page (tabs per table) and waits for its title. */
    public void openOperationalPage() {
        driver.get(base() + "/plans/rate-table");
        firstVisible(HEADING);
        wait.until(d -> d.findElements(VIEW_TOGGLE).size() > 0 || bodyText().contains("No rate table"));
    }

    /** Clicks the "View" button of the operational page (it leads to the listing). */
    public void clickViewButton() {
        click(VIEW_TOGGLE);
    }

    /** Opens the listing directly and waits until the grid has finished its first load. */
    public void openList() {
        driver.get(base() + "/plans/rate-table/list");
        waitForListLoaded();
    }

    public void waitForListLoaded() {
        wait.until(d -> bodyText().contains("Rate Tables") && bodyText().contains("Total Records"));
        waitForGridToSettle();
    }

    public String path() {
        try {
            return new java.net.URI(driver.getCurrentUrl()).getPath();
        } catch (Exception e) {
            return driver.getCurrentUrl();
        }
    }

    public String bodyText() {
        Object o = js("return document.body ? document.body.innerText : ''");
        return o == null ? "" : o.toString();
    }

    // ------------------------------------------------------------------ grid content

    public List<String> headerTexts() {
        List<String> out = new ArrayList<>();
        for (WebElement e : driver.findElements(By.cssSelector(".ag-header-cell"))) {
            if (e.isDisplayed() && !e.getText().isBlank()) {
                out.add(e.getText().trim());
            }
        }
        return out;
    }

    /** "Total Records: N" shown under the grid; -1 if it is not there. */
    public int totalRecords() {
        Matcher m = Pattern.compile("Total Records:\\s*(\\d+)").matcher(bodyText().replace('\u00a0', ' '));
        return m.find() ? Integer.parseInt(m.group(1)) : -1;
    }

    /** Rendered rows as col-id -> text (name is in the first value, status under rate_table_status). */
    @SuppressWarnings("unchecked")
    public List<Map<String, String>> rows() {
        Object o = js("var rows={};document.querySelectorAll('div[role=row][row-index]').forEach(function(r){"
                + "var i=r.getAttribute('row-index');rows[i]=rows[i]||{__index:i};"
                + "r.querySelectorAll('div[role=gridcell]').forEach(function(c){var k=c.getAttribute('col-id')||'?';rows[i][k]=(c.innerText||'').trim();});});"
                + "return Object.values(rows).sort(function(a,b){return a.__index-b.__index;});");
        List<Map<String, String>> out = new ArrayList<>();
        if (o instanceof List) {
            for (Object r : (List<Object>) o) {
                out.add(new LinkedHashMap<>((Map<String, String>) r));
            }
        }
        return out;
    }

    /** Name of a row (col-id "name"). */
    public static String nameOf(Map<String, String> row) {
        String n = row.get("name");
        return n == null ? "" : n.trim();
    }

    public static String statusOf(Map<String, String> row) {
        String s = row.get("rate_table_status");
        return s == null ? "" : s.trim();
    }

    public List<String> visibleStatuses() {
        List<String> out = new ArrayList<>();
        for (Map<String, String> r : rows()) {
            out.add(statusOf(r));
        }
        return out;
    }

    public List<String> visibleNames() {
        List<String> out = new ArrayList<>();
        for (Map<String, String> r : rows()) {
            out.add(nameOf(r));
        }
        return out;
    }

    // ------------------------------------------------------------------ search and Status filter

    public void search(String text) {
        type(SEARCH, text);
        waitForGridToSettle();
    }

    public void clearSearch() {
        clearField(SEARCH);
        waitForGridToSettle();
    }

    private WebElement statusHeader() {
        for (WebElement e : driver.findElements(By.cssSelector(".ag-header-cell"))) {
            if ("Status".equals(e.getText().trim())) {
                return e;
            }
        }
        throw new IllegalStateException("The Status column header was not found.");
    }

    /** True while the Status column carries an active filter (AG-Grid marks the header "filtered"). */
    public boolean isStatusFilterActive() {
        return statusHeader().getAttribute("class").contains("ag-header-cell-filtered");
    }

    /** Opens the Status column filter and sets the ACTIVE / INACTIVE tick boxes, then closes it. */
    public void setStatusFilter(boolean active, boolean inactive) {
        WebElement h = statusHeader();
        js("var h=arguments[0];(h.querySelector('.ag-header-cell-menu-button')||h.querySelector('.ag-filter-icon')).click();", h);
        wait.until(d -> !d.findElements(By.cssSelector(".ag-set-filter-item")).isEmpty());
        setTick("ACTIVE", active);
        setTick("INACTIVE", inactive);
        driver.switchTo().activeElement().sendKeys(org.openqa.selenium.Keys.ESCAPE);
        js("document.body.click();");
        waitForGridToSettle();
        recordStep("Status filter: ACTIVE=" + active + " INACTIVE=" + inactive);
    }

    private void setTick(String label, boolean wanted) {
        js("var label=arguments[0],want=arguments[1];"
                + "var it=Array.from(document.querySelectorAll('.ag-set-filter-item')).find(function(e){return e.innerText.trim()===label;});"
                + "if(!it)return;var box=it.querySelector('input[type=checkbox]');"
                + "if(box.checked!==want)box.click();", label, wanted);
    }

    // ------------------------------------------------------------------ row menu, modal, drawer

    /** Row index of the row whose name is exactly {@code name} (a search for "Rate" also lists "... Commission Rate"). */
    private String indexOf(String name) {
        long end = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < end) {
            for (Map<String, String> row : rows()) {
                if (name.equals(nameOf(row))) {
                    return row.get("__index");
                }
            }
            try {
                Thread.sleep(400); // waiting for the grid to render the searched row
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return rowIndexFor(name);
    }

    /** Opens the three-dot menu of the row with this name and returns the items it shows. */
    public List<String> openRowMenu(String name) {
        String idx = indexOf(name);
        js("document.getElementById('rateTableAction'+arguments[0]).click();", idx);
        wait.until(d -> !d.findElements(MENU_ITEMS).isEmpty());
        List<String> out = new ArrayList<>();
        for (WebElement e : driver.findElements(MENU_ITEMS)) {
            if (e.isDisplayed()) {
                out.add(e.getText().trim());
            }
        }
        recordStep("Row menu of '" + name + "': " + out);
        return out;
    }

    public void clickMenuItem(String label) {
        click(By.xpath("//button[contains(@class,'vis-action-menu__item')][normalize-space()=" + xpathLiteral(label) + "]"));
    }

    public String modalText() {
        wait.until(d -> !d.findElements(By.cssSelector(".modal.show")).isEmpty());
        return driver.findElement(By.cssSelector(".modal.show")).getText();
    }

    public boolean isModalOpen() {
        return !driver.findElements(By.cssSelector(".modal.show")).isEmpty();
    }

    public void clickModalButton(String label) {
        click(By.xpath("//div[contains(@class,'modal') and contains(@class,'show')]//button[normalize-space()=" + xpathLiteral(label) + "]"));
    }

    public void waitModalClosed() {
        wait.until(d -> d.findElements(By.cssSelector(".modal.show")).isEmpty());
    }

    /** Clicks the View button of the row with this name and returns the drawer text. */
    public String viewDetails(String name) {
        String idx = indexOf(name);
        click(By.xpath("//div[@role='row' and @row-index='" + idx + "']//button[normalize-space()='View']"));
        wait.until(d -> d.findElements(DRAWER).size() > 0 && driver.findElement(DRAWER).getText().contains("Rate Table Name")
                && driver.findElement(DRAWER).getText().contains("Plans using this Rate Table"));
        return driver.findElement(DRAWER).getText();
    }

    public List<String> drawerButtons() {
        List<String> out = new ArrayList<>();
        for (WebElement e : driver.findElement(DRAWER).findElements(By.tagName("button"))) {
            if (e.isDisplayed() && !e.getText().isBlank()) {
                out.add(e.getText().trim());
            }
        }
        return out;
    }

    public void closeDrawerWithBack() {
        click(By.xpath("//*[@id='rootActionDrawer']//button[normalize-space()='Back']"));
        wait.until(d -> d.findElements(By.xpath("//*[@id='rootActionDrawer']//*[contains(.,'View Rate Table')]")).stream().noneMatch(WebElement::isDisplayed));
    }

    /** Tab names on the operational page (one per Active table). */
    public List<String> operationalTabs() {
        List<String> out = new ArrayList<>();
        for (WebElement e : driver.findElements(By.cssSelector("button.stream-tab"))) {
            out.add(e.getText().trim());
        }
        return out;
    }
    // ------------------------------------------------------------------ toasts, tabs, back arrow

    /** Waits up to {@code seconds} for a toast and returns its text ("" if none showed). */
    public String waitToast(int seconds) {
        long end = System.currentTimeMillis() + seconds * 1000L;
        while (System.currentTimeMillis() < end) {
            for (WebElement e : driver.findElements(By.cssSelector(".Toastify__toast"))) {
                if (e.isDisplayed() && !e.getText().isBlank()) {
                    return e.getText().trim();
                }
            }
            try {
                Thread.sleep(150); // sampling a toast that disappears by itself
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return "";
            }
        }
        return "";
    }

    /** Double-clicks a button of the open modal (a duplicate-submit check). */
    public void doubleClickModalButton(String label) {
        WebElement b = firstVisible(By.xpath("//div[contains(@class,'modal') and contains(@class,'show')]//button[normalize-space()=" + xpathLiteral(label) + "]"));
        // Two clicks back to back in the same instant (what a fast double-click delivers to the button).
        js("arguments[0].click();arguments[0].click();", b);
        recordStep("Double-clicked '" + label + "'");
    }

    public void selectTab(String name) {
        click(By.xpath("//button[contains(@class,'stream-tab')][normalize-space()=" + xpathLiteral(name) + "]"));
    }

    /** Text of the selected tab on the operational page ("" if none). */
    public String activeTab() {
        for (WebElement e : driver.findElements(By.cssSelector("button.stream-tab.active"))) {
            return e.getText().trim();
        }
        return "";
    }

    /** Waits for the operational page (after the back arrow) without reloading it. */
    public void openOperationalPageNoReload() {
        wait.until(d -> "/plans/rate-table".equals(path()) && !d.findElements(By.cssSelector("button.stream-tab")).isEmpty());
    }

    public boolean hasBackArrow() {
        return !driver.findElements(By.cssSelector("img[alt='backMe']")).isEmpty();
    }

    public void clickBackArrow() {
        click(By.cssSelector("img[alt='backMe']"));
    }

    /** Opens Edit from the row menu and returns once the edit page is showing. */
    public void waitForEditPage() {
        wait.until(d -> d.getCurrentUrl().contains("/rate-table/edit"));
    }
}
