package Pages;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.interactions.Actions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

/**
 * The Teams and Departments screens, which are the same component in the app (pages/teams and
 * pages/department): list grid, Create/Edit drawer, View drawer, row menu, status confirmation modal
 * and the shared "Add Members" modal (teams/components/UserAssignModal.tsx).
 *
 * <p>Facts from the live UAT page that these locators rely on:
 * <ul>
 *   <li>Grid columns (col-id): id "S No." (not sortable, no menu), name, teamMembers (no sort but a
 *       column menu), status, action. Department uses the same col-ids.</li>
 *   <li>The Status column is filtered to ACTIVE by default, so inactive rows are hidden until the
 *       Status set filter includes INACTIVE ({@link #showAllStatuses()}).</li>
 *   <li>Create/Edit/View open in the drawer {@code #rootActionDrawer} (close button {@code _close}).</li>
 *   <li>Toasts are react-toastify; a success toast disappears after 1.5s.</li>
 * </ul>
 */
public class GroupPage extends AgGridListPage {

    /** "Team" or "Department". */
    public final String entity;

    private static final String DRAWER = "//div[@id='rootActionDrawer']";
    private static final String MODAL = "//div[contains(@class,'modal') and contains(@class,'show')]";
    private final By pageSearch = By.xpath("//input[@placeholder='Search'][not(ancestor::div[contains(@class,'modal')])]");

    public GroupPage(WebDriver driver, String entity) {
        super(driver);
        this.entity = entity;
    }

    public static GroupPage teams(WebDriver driver) {
        return new GroupPage(driver, "Team");
    }

    public static GroupPage departments(WebDriver driver) {
        return new GroupPage(driver, "Department");
    }

    public String plural() {
        return entity + "s";
    }

    private Object js(String script, Object... args) {
        return ((JavascriptExecutor) driver).executeScript(script, args);
    }

    // ---------------------------------------------------------------- list page

    public void open() {
        driver.get(utilities.ConfigReader.get("url") + ("Team".equals(entity) ? "/users/teams" : "/users/department"));
        if (!isGridLoaded()) {
            throw new IllegalStateException("The " + plural() + " grid did not load.");
        }
    }

    public void search(String value) {
        type(pageSearch, value);
        waitForSearchResults(value);
    }

    public boolean isSearchBoxVisible() {
        return driver.findElements(pageSearch).stream().anyMatch(WebElement::isDisplayed);
    }

    /** Page title next to the breadcrumb ("Teams" / "Departments"). */
    public boolean isPageTitleVisible() {
        return anyVisible(By.xpath("//span[contains(@class,'text-truncate') and normalize-space()=" + xpathLiteral(plural()) + "]"));
    }

    public String pageSubtitle() {
        List<WebElement> d = driver.findElements(By.cssSelector("span.page-desc"));
        return d.isEmpty() ? "" : d.get(0).getText().trim();
    }

    public boolean isCreateButtonVisible() {
        return anyVisible(createButton());
    }

    private By createButton() {
        return By.xpath("//*[(self::button or contains(@class,'btn')) and normalize-space()='Create New " + entity + "']");
    }

    /** Column header texts in on-screen order (aria-colindex), across pinned and scrolling parts. */
    @SuppressWarnings("unchecked")
    public List<String> headerTexts() {
        return (List<String>) js("return Array.from(document.querySelectorAll('.ag-header-cell'))"
                + ".filter(h => !h.closest('.modal'))"
                + ".sort((a,b) => (+a.getAttribute('aria-colindex')) - (+b.getAttribute('aria-colindex')))"
                + ".map(h => ((h.querySelector('.ag-header-cell-text')||{}).textContent||'').trim());");
    }

    /** True if the column is sortable (AG Grid sets aria-sort only on sortable headers). */
    public boolean isSortable(String colId) {
        return Boolean.TRUE.equals(js("var h=document.querySelector(\".ag-header-cell[col-id='\"+arguments[0]+\"']\");"
                + "return !!h && h.hasAttribute('aria-sort');", colId));
    }

    /** True if the column header has a column-menu (filter) button. */
    public boolean hasMenuButton(String colId) {
        return Boolean.TRUE.equals(js("var h=document.querySelector(\".ag-header-cell[col-id='\"+arguments[0]+\"']\");"
                + "return !!h && !!h.querySelector('.ag-header-cell-menu-button:not(.ag-hidden)');", colId));
    }

    /** Number in the footer "Total Records: N"; -1 if the footer is not shown. */
    public int totalRecords() {
        try {
            String t = new WebDriverWait(driver, Duration.ofSeconds(10)).until(d -> {
                Object v = js("var e=Array.from(document.querySelectorAll('span')).find(s=>!s.closest('.modal')"
                        + " && s.textContent.trim().startsWith('Total Records'));return e?e.parentElement.textContent:null;");
                return v == null ? null : v.toString();
            });
            return Integer.parseInt(t.replaceAll("[^0-9]", ""));
        } catch (TimeoutException | NumberFormatException e) {
            return -1;
        }
    }

    /** Waits until the footer shows {@code expected}; returns the last value seen. */
    public int waitForTotalRecords(int expected) {
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(15)).until(d -> totalRecords() == expected ? expected : null);
        } catch (TimeoutException e) {
            return totalRecords();
        }
    }

    /** Rendered row indexes, ascending. */
    @SuppressWarnings("unchecked")
    public List<Integer> rowIndexes() {
        List<Object> raw = (List<Object>) js("return Array.from(document.querySelectorAll('.ag-center-cols-container .ag-row[row-index]'))"
                + ".filter(r => !r.closest('.modal')).map(r => +r.getAttribute('row-index'));");
        List<Integer> out = new ArrayList<>();
        for (Object o : raw) {
            out.add(((Number) o).intValue());
        }
        out.sort(Integer::compare);
        return out;
    }

    /**
     * Rows the grid holds, not just the ones on screen: the grid only renders visible rows, so scroll to
     * the bottom, read the last row-index (+1), then scroll back to the top.
     */
    public int loadedRowCount() {
        String scroll = "var v=Array.from(document.querySelectorAll('.ag-body-viewport')).find(e=>!e.closest('.modal'));"
                + "if(v){v.scrollTop=arguments[0]?v.scrollHeight:0;}";
        js(scroll, true);
        int last = -1;
        long end = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < end) {
            waitForGridToSettle();
            List<Integer> idx = rowIndexes();
            int max = idx.isEmpty() ? -1 : idx.get(idx.size() - 1);
            if (max == last) {
                break;
            }
            last = max;
            js(scroll, true);
        }
        js(scroll, false);
        waitForGridToSettle();
        return last + 1;
    }

    /** Text of one cell (joined across pinned containers), "" if absent. */
    public String cell(int rowIndex, String colId) {
        Object v = js("var c=Array.from(document.querySelectorAll(\".ag-row[row-index='\"+arguments[0]+\"'] [col-id='\"+arguments[1]+\"']\"))"
                + ".filter(e=>!e.closest('.modal'));return c.length?c[0].innerText:'';", rowIndex, colId);
        return v == null ? "" : v.toString().replaceAll("\\s+", " ").trim();
    }

    /** Row names (col-id "name") in row order. */
    public List<String> names() {
        List<String> out = new ArrayList<>();
        for (int i : rowIndexes()) {
            out.add(cell(i, "name"));
        }
        return out;
    }

    public int indexOfName(String name) {
        for (int i : rowIndexes()) {
            if (cell(i, "name").equalsIgnoreCase(name)) {
                return i;
            }
        }
        return -1;
    }

    // ---- members column (AvatarStack: up to 4 avatars, then "+N"; empty -> "No members added")

    private String membersCell(int rowIndex) {
        return ".ag-row[row-index='" + rowIndex + "'] [col-id='teamMembers']";
    }

    public int avatarCount(int rowIndex) {
        return ((Number) js("var c=document.querySelector(arguments[0]);return c?c.querySelectorAll('.symbol.symbol-30px').length:0;",
                membersCell(rowIndex))).intValue();
    }

    /** The "+N" overflow badge text, "" if none. */
    public String overflowBadge(int rowIndex) {
        Object v = js("var c=document.querySelector(arguments[0]);if(!c)return '';var b=Array.from(c.querySelectorAll('.symbol-label'))"
                + ".find(x=>x.textContent.trim().startsWith('+'));return b?b.textContent.trim():'';", membersCell(rowIndex));
        return v == null ? "" : v.toString();
    }

    public boolean showsNoMembers(int rowIndex) {
        return cell(rowIndex, "teamMembers").contains("No members added");
    }

    /** First rendered row with avatars / with "No members added" / with a "+N" badge; -1 if none. */
    public int firstRowWithMembers() {
        return firstRowWhere(i -> avatarCount(i) > 0);
    }

    public int firstRowWithoutMembers() {
        return firstRowWhere(this::showsNoMembers);
    }

    public int firstRowWithOverflow() {
        return firstRowWhere(i -> !overflowBadge(i).isEmpty());
    }

    /** First rendered row matching {@code test}, waiting up to 5s for the member cells to render; -1 if none. */
    private int firstRowWhere(java.util.function.IntPredicate test) {
        long end = System.currentTimeMillis() + 5_000;
        while (true) {
            int found = rowIndexes().stream().filter(test::test).findFirst().orElse(-1);
            if (found >= 0 || System.currentTimeMillis() > end) {
                return found;
            }
            try {
                new WebDriverWait(driver, Duration.ofMillis(500)).until(d -> false);
            } catch (TimeoutException ignored) {
                // poll again
            }
        }
    }

    /** Hovers the first avatar of the row and returns the tooltip text. */
    public String hoverFirstAvatar(int rowIndex) {
        WebElement avatar = firstVisible(By.cssSelector(membersCell(rowIndex) + " .symbol.symbol-30px"));
        new Actions(driver).moveToElement(avatar).perform();
        recordStep("Hovered the first member avatar");
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(5)).until(d -> {
                List<WebElement> t = d.findElements(By.cssSelector(".tooltip.show, #avatar-stack-tooltip"));
                return t.isEmpty() || t.get(0).getText().isBlank() ? null : t.get(0).getText().trim();
            });
        } catch (TimeoutException e) {
            return "";
        }
    }

    // ---- status and actions columns

    public String statusText(int rowIndex) {
        return cell(rowIndex, "status");
    }

    public String statusBadgeClass(int rowIndex) {
        Object v = js("var b=document.querySelector(\".ag-row[row-index='\"+arguments[0]+\"'] [col-id='status'] .badge\");"
                + "return b?b.className:'';", rowIndex);
        return v == null ? "" : v.toString();
    }

    public boolean hasViewAndMenu(int rowIndex) {
        return cell(rowIndex, "action").contains("View") && !driver.findElements(By.id("userAction" + rowIndex)).isEmpty();
    }

    // ---- row menu (#globalDropMenu, shared .vis-action-menu)

    public void openRowMenu(int rowIndex) {
        click(By.id("userAction" + rowIndex));
        new WebDriverWait(driver, Duration.ofSeconds(8)).until(d -> !menuItems().isEmpty());
    }

    public List<String> menuItems() {
        List<String> out = new ArrayList<>();
        for (WebElement l : driver.findElements(By.cssSelector("#globalDropMenu .vis-action-menu__label, #globalDropMenu span.menu-link"))) {
            if (l.isDisplayed()) {
                out.add(l.getText().trim());
            }
        }
        return out;
    }

    public boolean isMenuItemDanger(String label) {
        return driver.findElements(By.xpath("//*[@id='globalDropMenu']//button[contains(@class,'vis-action-menu__item--danger')]"
                + "[.//span[normalize-space()=" + xpathLiteral(label) + "]]")).size() > 0;
    }

    public void clickMenuItem(String label) {
        click(actionMenuItem(label));
    }

    /** Closes an open row menu or column menu by clicking the page subtitle (Escape does not close them). */
    public void clickAway() {
        List<WebElement> d = driver.findElements(By.cssSelector("span.page-desc"));
        if (!d.isEmpty() && d.get(0).isDisplayed()) {
            d.get(0).click();
        } else {
            driver.findElement(By.tagName("body")).sendKeys(org.openqa.selenium.Keys.ESCAPE);
        }
    }

    /** Index of the row whose name is exactly {@code name} (ignoring case); waits for the grid first. */
    private int exactIndex(String name) {
        waitForGridToSettle();
        int i = indexOfName(name);
        if (i < 0) {
            throw new IllegalStateException("No " + entity.toLowerCase() + " named '" + name + "' is shown in the grid " + names());
        }
        return i;
    }

    /**
     * Row menu action on the row whose name is exactly {@code name} (not a "contains" match, so
     * "sales" never picks "Sales Engineers"). Reopens the menu once if it closed before the click.
     */
    public void rowAction(String name, String action) {
        int i = exactIndex(name);
        for (int attempt = 1; ; attempt++) {
            openRowMenu(i);
            try {
                new WebDriverWait(driver, Duration.ofSeconds(6)).until(ExpectedConditions.visibilityOfElementLocated(actionMenuItem(action)));
                click(actionMenuItem(action));
                return;
            } catch (TimeoutException e) {
                if (attempt >= 2) {
                    throw new IllegalStateException("'" + action + "' is not in the row menu of '" + name + "': " + menuItems());
                }
            }
        }
    }

    /** Clicks "View" on the row whose name is exactly {@code name}. */
    @Override
    public void openView(String name) {
        int i = exactIndex(name);
        click(By.xpath("//div[@id='userAction" + i + "']/ancestor::*[@role='gridcell'][1]//div[normalize-space()='View']"));
    }

    // ---------------------------------------------------------------- drawer: create / edit / view

    public void openCreate() {
        waitForGridToSettle();
        click(createButton());
        firstVisible(By.xpath(DRAWER + "//input[@name='name']"));
    }

    public String drawerText() {
        List<WebElement> d = driver.findElements(By.xpath(DRAWER));
        return d.isEmpty() ? "" : d.get(0).getText().replaceAll("\\s+", " ").trim();
    }

    /** Waits for the drawer to show a heading/text. */
    public boolean drawerShows(String text) {
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(10)).until(d -> drawerText().contains(text));
        } catch (TimeoutException e) {
            return false;
        }
    }

    private final By nameInput = By.xpath(DRAWER + "//input[@name='name']");
    private final By descInput = By.xpath(DRAWER + "//textarea[@name='description']");

    public boolean isFormOpen() {
        return driver.findElements(nameInput).stream().anyMatch(WebElement::isDisplayed);
    }

    /** True once the drawer content is gone (up to 10s for the slide-out). */
    public boolean isDrawerClosed() {
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(10)).until(d ->
                    d.findElements(By.xpath(DRAWER + "//*[@name='name' or normalize-space()='Back']")).stream().noneMatch(WebElement::isDisplayed));
        } catch (TimeoutException e) {
            return false;
        }
    }

    public void typeName(String value) {
        type(nameInput, value);
    }

    public void typeDescription(String value) {
        WebElement t = firstVisible(descInput);
        t.clear();
        // A long text typed key by key is slow; set it in one go and let React see the input.
        if (value.length() > 200) {
            js("var t=arguments[0];var s=Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype,'value').set;"
                    + "s.call(t,arguments[1]);t.dispatchEvent(new Event('input',{bubbles:true}));", t, value);
            t.sendKeys(" ");
            t.sendKeys(org.openqa.selenium.Keys.BACK_SPACE);
        } else {
            t.sendKeys(value);
        }
        recordStep("Entered a " + value.length() + "-character description");
    }

    public String nameValue() {
        return firstVisible(nameInput).getAttribute("value");
    }

    /** Name field value once the Edit drawer has filled it in (up to 10s). */
    public String prefilledName() {
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(10)).until(d -> {
                String v = d.findElement(nameInput).getAttribute("value");
                return v == null || v.isBlank() ? null : v;
            });
        } catch (TimeoutException e) {
            return nameValue();
        }
    }

    public String descriptionValue() {
        return firstVisible(descInput).getAttribute("value");
    }

    public void clearName() {
        WebElement n = firstVisible(nameInput);
        n.sendKeys(org.openqa.selenium.Keys.chord(org.openqa.selenium.Keys.CONTROL, "a"), org.openqa.selenium.Keys.BACK_SPACE);
        recordStep("Cleared the " + entity + " Name");
    }

    /** Moves focus out of the name/description so Formik marks the field touched and validates. */
    public void blurField() {
        firstVisible(By.xpath(DRAWER + "//label[normalize-space()=" + xpathLiteral(entity + " Name") + "]")).click();
    }

    public boolean isNameRequiredMarked() {
        return anyVisible(By.xpath(DRAWER + "//label[normalize-space()=" + xpathLiteral(entity + " Name")
                + " and contains(concat(' ',@class,' '),' required ')]"));
    }

    public boolean isDescriptionOptionalTextarea() {
        return anyVisible(descInput) && driver.findElements(By.xpath(DRAWER + "//label[normalize-space()="
                + xpathLiteral(entity + " Description") + " and contains(concat(' ',@class,' '),' required ')]")).isEmpty();
    }

    /** Clicks the drawer's primary button ("Create" when adding, "Save" when editing). */
    public void submitForm() {
        click(By.xpath(DRAWER + "//button[normalize-space()='Create' or normalize-space()='Save']"));
    }

    /**
     * Leaves the Create/Edit drawer without saving. The app disables Cancel while the form has a
     * validation error (TeamForm.tsx: {@code disabled={... || !formik.isValid ...}}), so in that case
     * the drawer's X is used instead.
     */
    public void cancelForm() {
        By cancel = By.xpath(DRAWER + "//button[normalize-space()='Cancel']");
        List<WebElement> b = driver.findElements(cancel);
        if (!b.isEmpty() && b.get(0).isDisplayed() && !b.get(0).isEnabled()) {
            System.out.println("  [STEP] Cancel is disabled while the form has a validation error; closing with X");
            click(By.id("rootActionDrawer_close"));
            return;
        }
        click(cancel);
    }

    /** True if the drawer's Cancel button is currently enabled. */
    public boolean isCancelEnabled() {
        List<WebElement> b = driver.findElements(By.xpath(DRAWER + "//button[normalize-space()='Cancel']"));
        return !b.isEmpty() && b.get(0).isEnabled();
    }

    /** Inline Formik error under a field ({@code span role=alert}), up to {@code seconds}. */
    public boolean showsFieldError(String message, int seconds) {
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(seconds)).until(d -> d.findElements(
                    By.xpath(DRAWER + "//span[@role='alert' and contains(normalize-space()," + xpathLiteral(message) + ")]"))
                    .stream().anyMatch(WebElement::isDisplayed));
        } catch (TimeoutException e) {
            return false;
        }
    }

    // ---- toasts (react-toastify)

    /** Text of the first toast of this kind ("success" / "error" / null = any) within {@code seconds}; "" if none. */
    public String waitForToast(String kind, int seconds) {
        String css = kind == null ? ".Toastify__toast" : ".Toastify__toast--" + kind + ", .Toastify__toast.toast-" + kind;
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(seconds)).pollingEvery(Duration.ofMillis(150)).until(d -> {
                for (WebElement t : d.findElements(By.cssSelector(css))) {
                    String s = t.getText().replaceAll("\\s+", " ").trim();
                    if (!s.isEmpty()) {
                        return s;
                    }
                }
                return null;
            });
        } catch (TimeoutException e) {
            return "";
        }
    }

    // ---- view drawer

    public boolean isViewOpen() {
        return anyVisible(By.xpath(DRAWER + "//*[normalize-space()='Back']"));
    }

    public String viewName() {
        return text(By.xpath(DRAWER + "//span[normalize-space()=" + xpathLiteral(entity + " Name") + "]/following-sibling::h3[1]")).trim();
    }

    /** Description shown in the View drawer once it has rendered (up to 5s); "" when it has none. */
    public String viewDescription() {
        By p = By.xpath(DRAWER + "//span[normalize-space()=" + xpathLiteral(entity + " Description") + "]/following-sibling::p[1]");
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(5)).until(d -> {
                List<WebElement> e = d.findElements(p);
                return e.isEmpty() || e.get(0).getText().isBlank() ? null : e.get(0).getText().trim();
            });
        } catch (TimeoutException e) {
            return "";
        }
    }

    /** The "<Entity> Members" section label in the View drawer (only rendered when there are members). */
    public boolean hasMembersSection() {
        return driver.findElements(By.xpath(DRAWER + "//span[normalize-space()=" + xpathLiteral(entity + " Members") + "]"))
                .stream().anyMatch(WebElement::isDisplayed);
    }

    /** Member names listed in the View drawer (MembersList.tsx), with whether each row has an avatar. */
    @SuppressWarnings("unchecked")
    public Map<String, Boolean> viewMembers() {
        Map<String, Object> raw = (Map<String, Object>) js("var d=document.getElementById('rootActionDrawer');var out={};"
                + "if(!d)return out;d.querySelectorAll('.border-bottom').forEach(r=>{var n=r.querySelector('.flex-row-fluid .fs-6');"
                + "if(n){out[n.textContent.trim()]=!!r.querySelector('.symbol');}});return out;");
        Map<String, Boolean> out = new LinkedHashMap<>();
        raw.forEach((k, v) -> out.put(k, Boolean.TRUE.equals(v)));
        return out;
    }

    public void clickViewBack() {
        click(By.xpath(DRAWER + "//*[normalize-space()='Back'][self::button or contains(@class,'btn')]"));
    }

    public void clickDrawerX() {
        click(By.id("rootActionDrawer_close"));
    }

    // ---------------------------------------------------------------- status confirmation modal

    public boolean isStatusModalShowing(String question) {
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(8)).until(d -> d.findElements(
                    By.xpath(MODAL + "//*[contains(normalize-space()," + xpathLiteral(question) + ")]")).stream().anyMatch(WebElement::isDisplayed));
        } catch (TimeoutException e) {
            return false;
        }
    }

    public boolean statusModalHasButtons() {
        return anyVisible(By.xpath(MODAL + "//button[normalize-space()='Proceed']"))
                && anyVisible(By.xpath(MODAL + "//button[normalize-space()='Cancel']"));
    }

    public boolean statusModalHasLogo() {
        // Teams' logo has alt='visdum_logo'; the Departments one has no alt, only the Visdum icon src.
        return driver.findElements(By.xpath(MODAL + "//img[@alt='visdum_logo' or contains(translate(@src,'VISDUM','visdum'),'visdum')]")).size() > 0;
    }

    public void proceedStatusChange() {
        click(By.xpath(MODAL + "//button[normalize-space()='Proceed']"));
    }

    public void cancelStatusChange() {
        click(By.xpath(MODAL + "//button[normalize-space()='Cancel']"));
    }

    public boolean isModalClosed() {
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(8)).until(d ->
                    d.findElements(By.xpath(MODAL)).stream().noneMatch(WebElement::isDisplayed));
        } catch (TimeoutException e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- Add Members modal

    public boolean isMembersModalOpen() {
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(10)).until(d -> d.findElements(
                    By.xpath(MODAL + "//button[normalize-space()='Add']")).stream().anyMatch(WebElement::isDisplayed));
        } catch (TimeoutException e) {
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    public List<String> modalHeaders() {
        return (List<String>) js("var m=document.querySelector('.modal.show');if(!m)return [];"
                + "return Array.from(m.querySelectorAll('.ag-header-cell'))"
                + ".sort((a,b)=>(+a.getAttribute('aria-colindex'))-(+b.getAttribute('aria-colindex')))"
                + ".map(h=>((h.querySelector('.ag-header-cell-text')||{}).textContent||'').trim()).filter(t=>t);");
    }

    public boolean modalHasSearch() {
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(10)).until(d ->
                    d.findElements(By.xpath(MODAL + "//input[@placeholder='Search']")).stream().anyMatch(WebElement::isDisplayed));
        } catch (TimeoutException e) {
            return false;
        }
    }

    /** True once the modal's user list has loaded with selection checkboxes (up to 15s). */
    public boolean modalHasCheckboxes() {
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(15)).until(d ->
                    d.findElements(By.xpath(MODAL + "//div[contains(@class,'ag-selection-checkbox')]")).size() > 0);
        } catch (TimeoutException e) {
            return false;
        }
    }

    /** Rows of the modal grid: {rowIndex -> [name, team, department, selectable]}. */
    @SuppressWarnings("unchecked")
    public Map<Integer, List<Object>> modalRows() {
        waitForModalRows();
        Map<String, List<Object>> raw = (Map<String, List<Object>>) js(
                "var m=document.querySelector('.modal.show');var out={};if(!m)return out;"
                        + "m.querySelectorAll('.ag-row[row-index]').forEach(r=>{var i=r.getAttribute('row-index');"
                        + "var o=out[i]||(out[i]=['','','',null]);"
                        + "var g=c=>{var e=r.querySelector(\"[col-id='\"+c+\"']\");return e?e.innerText.replace(/\\s+/g,' ').trim():null;};"
                        // The Name cell shows the avatar initials on their own line before the name: keep the last line.
                        + "var nm=r.querySelector(\"[col-id='name']\");if(nm){var ls=nm.innerText.split('\\n').map(x=>x.trim()).filter(x=>x);o[0]=ls.length?ls[ls.length-1]:'';}"
                        + "if(g('team')!==null)o[1]=g('team');if(g('department')!==null)o[2]=g('department');"
                        + "var cb=r.querySelector('.ag-selection-checkbox');if(cb)o[3]=!(cb.classList.contains('ag-invisible')||cb.classList.contains('ag-hidden'));});"
                        + "return out;");
        Map<Integer, List<Object>> out = new TreeMap<>();
        raw.forEach((k, v) -> out.put(Integer.parseInt(k), v));
        return out;
    }

    /** Waits (up to 15s) for real rows (a filled Name cell; server-side grids first show empty loading rows) or "no rows". */
    private void waitForModalRows() {
        try {
            new WebDriverWait(driver, Duration.ofSeconds(15)).until(d -> Boolean.TRUE.equals(js(
                    "var m=document.querySelector('.modal.show');if(!m)return false;"
                            + "if(m.querySelector('.ag-overlay-no-rows-wrapper, .ag-overlay-no-rows-center'))return true;"
                            + "return Array.from(m.querySelectorAll(\".ag-row:not(.ag-row-loading) [col-id='name']\")).some(c=>c.innerText.trim().length>0);")));
        } catch (TimeoutException ignored) {
        }
    }

    /** Types into the modal's own search box and waits until every row's name contains the term. */
    public boolean modalSearch(String term) {
        type(By.xpath(MODAL + "//input[@placeholder='Search']"), term);
        String t = term.toLowerCase();
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(15)).ignoring(org.openqa.selenium.StaleElementReferenceException.class)
                    .until(d -> {
                        Map<Integer, List<Object>> rows = modalRows();
                        return !rows.isEmpty() && rows.values().stream().allMatch(r -> String.valueOf(r.get(0)).toLowerCase().contains(t));
                    });
        } catch (TimeoutException e) {
            return false;
        }
    }

    /** Waits (up to 8s) until {@code expected} modal rows are selected; returns the count seen last. */
    public int waitForModalSelected(int expected) {
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(8)).until(d -> modalSelectedCount() == expected ? expected : null);
        } catch (TimeoutException e) {
            return modalSelectedCount();
        }
    }

    public int modalSelectedCount() {
        return ((Number) js("var m=document.querySelector('.modal.show');return m?new Set(Array.from(m.querySelectorAll('.ag-row-selected[row-index]'))"
                + ".map(r=>r.getAttribute('row-index'))).size:0;")).intValue();
    }

    /** Ticks the checkbox of the modal row whose name contains {@code name}. */
    public void selectModalUser(String name) {
        for (Map.Entry<Integer, List<Object>> e : modalRows().entrySet()) {
            if (String.valueOf(e.getValue().get(0)).toLowerCase().contains(name.toLowerCase())) {
                selectModalRow(e.getKey());
                return;
            }
        }
        throw new IllegalStateException("User '" + name + "' is not listed in the Add Members modal.");
    }

    public void selectModalRow(int rowIndex) {
        clickFresh(By.xpath(MODAL + "//div[@row-index='" + rowIndex + "']//div[contains(@class,'ag-selection-checkbox')]"
                + "//div[contains(@class,'ag-checkbox-input-wrapper')]"));
        recordStep("Ticked row " + rowIndex + " in Add Members");
    }

    public void tickModalHeaderCheckbox() {
        clickFresh(By.xpath(MODAL + "//div[contains(@class,'ag-header-select-all')]//div[contains(@class,'ag-checkbox-input-wrapper')]"));
        recordStep("Ticked the Add Members header checkbox");
    }

    public void clickModalAdd() {
        click(By.xpath(MODAL + "//button[normalize-space()='Add']"));
    }

    public void clickModalCancel() {
        click(By.xpath(MODAL + "//button[normalize-space()='Cancel']"));
    }

    /** Opens a column menu, retrying if the header re-rendered under the mouse (stale element). */
    @Override
    public void openColumnMenu(String colId) {
        for (int attempt = 1; ; attempt++) {
            try {
                waitForGridToSettle();
                super.openColumnMenu(colId);
                // The set filter's values are fetched from the server after the menu opens.
                new WebDriverWait(driver, Duration.ofSeconds(10)).until(d -> filterItems().keySet().stream().anyMatch(k -> !k.startsWith("(")));
                return;
            } catch (org.openqa.selenium.StaleElementReferenceException | TimeoutException e) {
                if (attempt >= 3) {
                    throw e;
                }
                clickAway();
            }
        }
    }

    /** Finds and clicks the element again if the grid re-rendered it in between (stale element). */
    private void clickFresh(By locator) {
        for (int attempt = 1; ; attempt++) {
            try {
                firstVisible(locator).click();
                return;
            } catch (org.openqa.selenium.StaleElementReferenceException e) {
                if (attempt >= 3) {
                    throw e;
                }
            }
        }
    }

    // ---------------------------------------------------------------- column set filter (AG Grid)

    /** Open set-filter list: label -> checked, including "(Select All)". */
    @SuppressWarnings("unchecked")
    public Map<String, Boolean> filterItems() {
        Map<String, Object> raw = (Map<String, Object>) js("var out={};document.querySelectorAll('.ag-set-filter-item').forEach(i=>{"
                + "var t=i.innerText.trim();if(t)out[t]=!!i.querySelector('input:checked');});return out;");
        Map<String, Boolean> out = new LinkedHashMap<>();
        raw.forEach((k, v) -> out.put(k, Boolean.TRUE.equals(v)));
        return out;
    }

    public boolean hasFilterSearchBox() {
        return driver.findElements(By.cssSelector(".ag-mini-filter input")).stream().anyMatch(WebElement::isDisplayed);
    }

    public void typeFilterSearch(String text) {
        WebElement in = firstVisible(By.cssSelector(".ag-mini-filter input"));
        // clear() does not fire the input event the filter listens to; select-all + backspace does.
        in.sendKeys(org.openqa.selenium.Keys.chord(org.openqa.selenium.Keys.CONTROL, "a"), org.openqa.selenium.Keys.BACK_SPACE);
        if (!text.isEmpty()) {
            in.sendKeys(text);
        }
        recordStep("Typed '" + text + "' in the column filter search");
        try {
            new WebDriverWait(driver, Duration.ofSeconds(5)).until(d -> filterItems().keySet().stream()
                    .filter(k -> !k.startsWith("(")).allMatch(k -> k.toLowerCase().contains(text.toLowerCase())));
        } catch (TimeoutException ignored) {
        }
    }

    /** Clicks one value's checkbox in the open set filter (live filter, no Apply button). */
    public void clickFilterItem(String label) {
        clickFresh(By.xpath("//div[contains(@class,'ag-set-filter-item')][normalize-space()=" + xpathLiteral(label) + "]"
                + "//div[contains(@class,'ag-checkbox-input-wrapper')]"));
        recordStep("Clicked filter value '" + label + "'");
        waitForGridToSettle();
    }

    public boolean filterItemChecked(String label) {
        return Boolean.TRUE.equals(filterItems().get(label));
    }

    /** Makes the Status set filter include every status (it defaults to ACTIVE only), then closes it. */
    public void showAllStatuses() {
        openColumnMenu("status");
        if (!filterItemChecked("(Select All)")) {
            clickFilterItem("(Select All)");
        }
        clickAway();
        waitForGridToSettle();
    }
}
