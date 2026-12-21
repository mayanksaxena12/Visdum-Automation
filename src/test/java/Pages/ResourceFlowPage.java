package Pages;

import java.util.ArrayList;
import java.util.List;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.Keys;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

/**
 * Extra helpers on the Add / Update Resource modal ({@code ResourceSettings.tsx}) used by the workbook rows
 * TC-RES-11..33: the three multi-selects (Roles, Departments, Users), validation messages, the file card
 * and the header Resources dropdown ({@code ResourceDropdown.tsx}).
 */
public class ResourceFlowPage extends ResourceFormModal {

    private static final By SELECTS = By.cssSelector(".modal.show .basic-multi-select");
    private static final By OPTION = By.cssSelector(".select__menu .select__option");
    private static final By SELECT_ALL_BOX = By.cssSelector(".select__menu .custom-select-class input[type='checkbox']");
    private static final By ALERTS = By.cssSelector(".modal.show span[role='alert']");
    private static final By TOASTS = By.cssSelector(".Toastify__toast");
    private static final By FILE_CARD = By.cssSelector(".modal.show .dropzone-wrapper .dragdrop .w-100.border");
    private static final By HEADER_ICON = By.cssSelector("i.bi-question-circle");
    private static final By HEADER_LIST = By.xpath("//h4[normalize-space()='Resources']/parent::div");

    public static final int ROLES = 0;
    public static final int DEPARTMENTS = 1;
    public static final int USERS = 2;

    public ResourceFlowPage(WebDriver driver) {
        super(driver);
    }

    public WebDriver webDriver() {
        return driver;
    }

    private Object js(String script, Object... args) {
        return ((JavascriptExecutor) driver).executeScript(script, args);
    }

    // ------------------------------------------------------------------ multi-selects

    private WebElement select(int index) {
        return wait.until(d -> {
            List<WebElement> all = d.findElements(SELECTS);
            return all.size() > index ? all.get(index) : null;
        });
    }

    /** Opens the menu of select {@code index} (ROLES / DEPARTMENTS / USERS) if it is not open yet. */
    public void openSelect(int index) {
        if (driver.findElements(OPTION).isEmpty()) {
            select(index).findElement(By.cssSelector(".select__control")).click();
        }
        wait.until(d -> !d.findElements(OPTION).isEmpty() || !d.findElements(SELECT_ALL_BOX).isEmpty());
        recordStep("Opened multi-select " + index);
    }

    /** Number of option rows in the currently open menu. */
    public int visibleOptionCount() {
        return driver.findElements(OPTION).size();
    }

    /** Chips (selected values) shown in select {@code index}. */
    public int chipCount(int index) {
        return select(index).findElements(By.cssSelector(".select__multi-value")).size();
    }

    /** Ticks the "Select All" box of the open menu. */
    public void tickSelectAll() {
        WebElement box = wait.until(d -> {
            List<WebElement> e = d.findElements(SELECT_ALL_BOX);
            return e.isEmpty() ? null : e.get(0);
        });
        box.click();
        recordStep("Ticked Select All");
    }

    public boolean isSelectAllChecked() {
        List<WebElement> e = driver.findElements(SELECT_ALL_BOX);
        return !e.isEmpty() && e.get(0).isSelected();
    }

    /** Types into the open select's search input (react-select filter). */
    public void typeInSelect(int index, String text) {
        WebElement input = select(index).findElement(By.cssSelector("input[id^='react-select']"));
        input.sendKeys(text);
        recordStep("Typed '" + text + "' in multi-select " + index);
    }

    /** Closes any open menu by clicking the modal title. */
    public void closeMenus() {
        for (int i = 0; i < 2; i++) {
            if (driver.findElements(OPTION).isEmpty() && driver.findElements(SELECT_ALL_BOX).isEmpty()) {
                return;
            }
            driver.findElement(By.cssSelector(".modal.show .modal-title")).click();
        }
    }

    // ------------------------------------------------------------------ messages

    /** Texts of every visible validation alert inside the modal. */
    public List<String> alertTexts() {
        List<String> out = new ArrayList<>();
        for (WebElement e : driver.findElements(ALERTS)) {
            try {
                if (e.isDisplayed() && !e.getText().isBlank()) {
                    out.add(e.getText().trim());
                }
            } catch (org.openqa.selenium.StaleElementReferenceException ignored) {
            }
        }
        return out;
    }

    /** Waits (up to the default wait) for an alert whose text contains {@code part}. */
    public boolean waitForAlert(String part) {
        try {
            wait.until(d -> alertTexts().stream().anyMatch(t -> t.contains(part)));
            return true;
        } catch (org.openqa.selenium.TimeoutException e) {
            return false;
        }
    }

    /** True if no alert whose text contains {@code part} is showing right now. */
    public boolean alertAbsent(String part) {
        return alertTexts().stream().noneMatch(t -> t.contains(part));
    }

    /** All toast texts currently on screen. */
    public String toasts() {
        StringBuilder sb = new StringBuilder();
        for (WebElement e : driver.findElements(TOASTS)) {
            sb.append(e.getText().trim()).append(" | ");
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ file card

    public boolean hasFileCard() {
        for (WebElement e : driver.findElements(FILE_CARD)) {
            if (e.isDisplayed()) {
                return true;
            }
        }
        return false;
    }

    /** Waits until a file card shows (true) or gives up after the default wait (false). */
    public boolean waitForFileCard() {
        try {
            wait.until(d -> hasFileCard());
            return true;
        } catch (org.openqa.selenium.TimeoutException e) {
            return false;
        }
    }

    /** True if a file card shows within {@code seconds} (used to prove a file was rejected: it never does). */
    public boolean fileCardAppearsWithin(int seconds) {
        try {
            new org.openqa.selenium.support.ui.WebDriverWait(driver, java.time.Duration.ofSeconds(seconds))
                    .until(d -> hasFileCard());
            return true;
        } catch (org.openqa.selenium.TimeoutException e) {
            return false;
        }
    }

    /** HTML of the upload area (for failure messages). */
    public String dropzoneHtml() {
        Object o = js("var e=document.querySelector('.modal.show .dropzone-wrapper');return e?e.outerHTML:'(no dropzone)';");
        return String.valueOf(o);
    }

    /** True if the file card offers a delete / remove control (trash icon). The deployed UI only shows "Replace". */
    public boolean hasRemoveControl() {
        return !driver.findElements(By.cssSelector(
                ".modal.show .dropzone-wrapper .deleteBtnClass, .modal.show .dropzone-wrapper button[title='Delete'], "
                + ".modal.show .dropzone-wrapper i.fa-trash-alt, .modal.show .dropzone-wrapper i.fa-trash")).isEmpty();
    }

    public String fileCardText() {
        return firstVisible(FILE_CARD).getText();
    }

    public String fileIconClass() {
        return firstVisible(FILE_CARD).findElement(By.cssSelector("i[class*='fa-file']")).getAttribute("class");
    }

    // ------------------------------------------------------------------ network

    /** XHR / fetch calls the page has made so far (browser performance entries). */
    public long apiCalls() {
        Object o = js("return performance.getEntriesByType('resource')"
                + ".filter(function(e){return e.initiatorType==='xmlhttprequest'||e.initiatorType==='fetch';}).length;");
        return o instanceof Number ? ((Number) o).longValue() : -1;
    }

    /** True once a call to a "resource" endpoint has completed on this page (the header list is loaded). */
    public boolean resourceListLoaded() {
        Object o = js("return performance.getEntriesByType('resource')"
                + ".some(function(e){return /resource/i.test(e.name)&&(e.initiatorType==='xmlhttprequest'||e.initiatorType==='fetch');});");
        return Boolean.TRUE.equals(o);
    }

    // ------------------------------------------------------------------ header dropdown (Manager / Leader / IC users)

    public boolean headerIconPresent() {
        try {
            return firstVisible(HEADER_ICON).isDisplayed();
        } catch (Exception e) {
            return false;
        }
    }

    /** Opens the header Resources dropdown and returns its text. */
    public String openHeaderResources() {
        firstVisible(HEADER_ICON).click();
        recordStep("Opened the header Resources dropdown");
        return firstVisible(HEADER_LIST).getText();
    }

    /** Presses Escape in the modal's active element (closes a react-select menu). */
    public void escape() {
        driver.switchTo().activeElement().sendKeys(Keys.ESCAPE);
    }
}
