package Pages;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

/**
 * Read-only view of the Data Streams listing ({@code /data/data-streams}) and the Raw Data page that links to it.
 * Locators come from the live UAT DOM: grid col-ids name, source, stream_type, department_name, last_refreshed,
 * stream_status, action; row menus are {@code #userAction<index>}.
 */
public class DataStreamListPage extends BasePage {

    private static final By MENU_ITEMS = By.cssSelector(".vis-action-menu__item, .menu-item a, .menu-item");
    private static final By DRAWER = By.id("rootActionDrawer");

    public DataStreamListPage(WebDriver driver) {
        super(driver);
    }

    private Object js(String script, Object... args) {
        return ((JavascriptExecutor) driver).executeScript(script, args);
    }

    private static String base() {
        String u = utilities.ConfigReader.get("url");
        return u.endsWith("/") ? u.substring(0, u.length() - 1) : u;
    }

    /** Opens {@code /data/raw-data} and waits for its toolbar buttons. */
    public void openRawData() {
        driver.get(base() + "/data/raw-data");
        wait.until(d -> !d.findElements(By.id("create_data_stream_toggle")).isEmpty());
    }

    /** Text of the toolbar buttons (Create / View) on the current page. */
    public List<String> toolbarButtons() {
        List<String> out = new ArrayList<>();
        for (WebElement e : driver.findElements(By.id("create_data_stream_toggle"))) {
            if (e.isDisplayed()) {
                out.add(e.getText().trim());
            }
        }
        return out;
    }

    public void openList() {
        driver.get(base() + "/data/data-streams");
        waitForRows();
    }

    private void waitForRows() {
        wait.until(d -> Boolean.TRUE.equals(js("return document.querySelectorAll('div[role=row][row-index] div[col-id=name]').length>0")));
        recordStep("Data Streams listing loaded");
    }

    public String bodyText() {
        return driver.findElement(By.tagName("body")).getText();
    }

    public int totalRecords() {
        Object r = js("var m=document.body.innerText.match(/Total Records:\\s*(\\d+)/);return m?m[1]:null");
        return r == null ? -1 : Integer.parseInt(r.toString());
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, String>> rows() {
        return (List<Map<String, String>>) js(
                "return Array.from(document.querySelectorAll('div[role=row][row-index]')).map(function(r){var o={};"
                        + "r.querySelectorAll('div[role=gridcell]').forEach(function(c){o[c.getAttribute('col-id')]=c.innerText.trim();});"
                        + "o.__index=r.getAttribute('row-index');return o;}).filter(function(o){return o.name;});");
    }

    public List<String> visibleStatuses() {
        List<String> out = new ArrayList<>();
        for (Map<String, String> r : rows()) {
            out.add(r.getOrDefault("stream_status", ""));
        }
        return out;
    }

    public void search(String text) {
        WebElement box = firstVisible(By.cssSelector("input.form-control.w-250px, input[placeholder='Search'], input[placeholder='Search Here']"));
        box.clear();
        box.sendKeys(text);
        recordStep("Searched Data Streams for '" + text + "'");
        try {
            Thread.sleep(1500); // the grid filters server-side after the debounce; there is no element to wait on
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Opens the three-dot menu of the first row and returns its items. */
    public List<String> openFirstRowMenu() {
        js("document.getElementById('userAction0').click();");
        try {
            wait.until(d -> menuTexts().stream().anyMatch(t -> t.equals("Edit") || t.equals("Deactivate") || t.equals("Activate")));
        } catch (Exception e) {
            // fall through with whatever is showing
        }
        return menuTexts();
    }

    private List<String> menuTexts() {
        List<String> out = new ArrayList<>();
        for (WebElement e : driver.findElements(MENU_ITEMS)) {
            if (e.isDisplayed() && !e.getText().isBlank()) {
                out.add(e.getText().trim());
            }
        }
        return out;
    }

    public void clickMenuItem(String label) {
        js("var want=arguments[0];var e=Array.from(document.querySelectorAll('.vis-action-menu__item,.menu-item')).find(function(x){return x.innerText.trim()===want;});if(e)e.click();", label);
    }

    public String modalText() {
        wait.until(d -> !d.findElements(By.cssSelector(".modal.show")).isEmpty());
        return driver.findElement(By.cssSelector(".modal.show")).getText();
    }

    public void cancelModal() {
        click(By.xpath("//div[contains(@class,'modal') and contains(@class,'show')]//button[normalize-space()='Cancel']"));
        wait.until(d -> d.findElements(By.cssSelector(".modal.show")).isEmpty());
    }

    /** Clicks View on the first row and returns the details text once the drawer has real content. */
    public String viewFirstRow() {
        js("var c=document.querySelector('div[role=row][row-index=\"0\"] div[col-id=action]');"
                + "var b=Array.from(c.querySelectorAll('*')).find(function(x){return x.children.length===0&&x.innerText&&x.innerText.trim()==='View';});"
                + "(b||c.querySelector('button,a,div')).click();");
        long end = System.currentTimeMillis() + 15_000;
        String text = "";
        while (System.currentTimeMillis() < end) {
            if (!driver.findElements(DRAWER).isEmpty()) {
                text = driver.findElement(DRAWER).getText();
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
        recordStep("Data Streams View drawer: " + text.replace('\n', ' '));
        return text;
    }

    public List<String> drawerButtons() {
        List<String> out = new ArrayList<>();
        for (WebElement e : driver.findElements(By.cssSelector("#rootActionDrawer button"))) {
            if (e.isDisplayed()) {
                out.add(e.getText().trim().isEmpty() ? e.getAttribute("id") : e.getText().trim());
            }
        }
        return out;
    }
}
