package Pages;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.Keys;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.interactions.Actions;
import org.openqa.selenium.support.ui.WebDriverWait;

/**
 * My Profile ({@code /profile}) and the header user menu (avatar -> "My Profile" / "Sign Out").
 * From the frontend source: {@code app/pages/my-profile/MyProfileActionModals/ProfilePersonalInfo.tsx}
 * (react-dropzone image area, Name input, read-only Email/Status spans, Bank/Tax inputs, "Update"),
 * {@code _dcode/partials/layout/header-menus/HeaderUserMenu.tsx} and {@code PageTittle.tsx} (back arrow
 * {@code img[alt=backMe]}). Yup rules: Name required ("Name is required."), Bank/Tax max 256.
 */
public class ProfilePage extends BasePage {

    public static final By NAME = By.cssSelector("input[placeholder='Name']");
    public static final By BANK = By.cssSelector("input[placeholder='Bank Details']");
    public static final By TAX = By.cssSelector("input[placeholder='Tax Details']");
    public static final By UPDATE = By.xpath("//button[.//span[normalize-space()='Update']]");
    public static final By FILE_INPUT = By.cssSelector("input[type='file']");
    public static final By AVATAR_TRIGGER = By.xpath("//div[@data-dc-menu-trigger and .//div[contains(@class,'symbol-circle')]]");
    public static final By MY_PROFILE = By.xpath("//a[normalize-space()='My Profile']");
    public static final By SIGN_OUT = By.xpath("//p[normalize-space()='Sign Out']");
    public static final By BACK_ARROW = By.cssSelector("img[alt='backMe']");
    public static final By PREVIEW = By.cssSelector("img.rounded-circle[src^='blob:']");
    public static final By TRASH = By.cssSelector("i.fa-trash");

    public ProfilePage(WebDriver driver) {
        super(driver);
    }

    public void clickBackArrow() {
        click(BACK_ARROW);
    }

    /** Clicks a blank spot in the page content (well away from the header and the menu). */
    public void clickPageBody() {
        new Actions(driver).moveToLocation(600, 400).click().perform();
        recordStep("Clicked a blank area of the page");
    }

    public WebDriver driver() {
        return driver;
    }

    private Object js(String script, Object... args) {
        return ((JavascriptExecutor) driver).executeScript(script, args);
    }

    private static String base() {
        String u = utilities.ConfigReader.get("url");
        return u.endsWith("/") ? u.substring(0, u.length() - 1) : u;
    }

    // ------------------------------------------------------------- session / navigation

    /** Signs in with the tenant test account and waits for the header avatar. */
    public void loginTenant() {
        new LoginPage(driver).login(utilities.ConfigReader.get("username"), utilities.ConfigReader.get("password"));
        firstVisible(AVATAR_TRIGGER);
    }

    public void openProfileUrl() {
        driver.get(base() + "/profile");
        firstVisible(NAME);
    }

    public void openUrl(String path) {
        driver.get(base() + path);
    }

    public String path() {
        try {
            return new java.net.URI(driver.getCurrentUrl()).getPath();
        } catch (Exception e) {
            return "";
        }
    }

    public boolean waitForPath(String contains) {
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(15)).until(d -> path().contains(contains));
        } catch (TimeoutException e) {
            return false;
        }
    }

    public boolean onSignInForm() {
        return anyVisible(By.name("password")) && anyVisible(By.name("email"));
    }

    // ------------------------------------------------------------- header menu

    public void openMenu() {
        for (int attempt = 1; attempt <= 3; attempt++) {
            click(AVATAR_TRIGGER);
            try {
                new WebDriverWait(driver, Duration.ofSeconds(4)).until(d -> anyVisible(SIGN_OUT));
                return;
            } catch (TimeoutException e) {
                recordStep("Menu did not open after click " + attempt + "; clicking again");
            }
        }
        firstVisible(SIGN_OUT);
    }

    public boolean menuVisible() {
        return anyVisible(SIGN_OUT);
    }

    public boolean waitMenuClosed() {
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(5)).until(d -> !anyVisible(SIGN_OUT));
        } catch (TimeoutException e) {
            return false;
        }
    }

    public void signOut() {
        openMenu();
        click(SIGN_OUT);
    }

    /** Header menu: avatar -> My Profile. */
    public void goToProfileViaMenu() {
        openMenu();
        click(MY_PROFILE);
        firstVisible(NAME);
    }

    public String menuUserName() {
        openMenu();
        Object t = js("var m=document.querySelector('[data-dc-menu=\"true\"]');"
                + "if(!m)return '';var c=m.querySelector('.menu-content');return c?c.innerText.trim().split('\\n')[0].trim():'';");
        return String.valueOf(t);
    }

    // ------------------------------------------------------------- form

    public String value(By field) {
        String v = firstVisible(field).getAttribute("value");
        return v == null ? "" : v;
    }

    public void set(By field, String text) {
        WebElement e = firstVisible(field);
        e.click();
        e.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.BACK_SPACE);
        if (!text.isEmpty()) {
            // long values: set through the native setter so React sees one change event
            js("var el=arguments[0],v=arguments[1];"
                    + "var s=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set;"
                    + "s.call(el,v);el.dispatchEvent(new Event('input',{bubbles:true}));", e, text);
        }
        recordStep("Set " + e.getAttribute("placeholder") + " to " + (text.length() > 30 ? text.length() + " characters" : "'" + text + "'"));
    }

    public void blur() {
        js("if(document.activeElement){document.activeElement.blur();}");
    }

    public void clickUpdate() {
        click(UPDATE);
    }

    public boolean updateEnabled() {
        return firstVisible(UPDATE).isEnabled();
    }

    public String updateText() {
        return firstVisible(UPDATE).getText().trim();
    }

    /** Text of the e-mail / status display ({@code span.form-control} next to the label). */
    public String readOnlyValue(String label) {
        return firstVisible(By.xpath("//label[normalize-space()='" + label + "']/following-sibling::*[1]")).getText().trim();
    }

    public String readOnlyTag(String label) {
        return firstVisible(By.xpath("//label[normalize-space()='" + label + "']/following-sibling::*[1]")).getTagName();
    }

    public List<String> errors() {
        List<String> out = new ArrayList<>();
        for (WebElement e : driver.findElements(By.cssSelector("span[role='alert'], .fv-plugins-message-container"))) {
            if (e.isDisplayed() && !e.getText().isBlank()) {
                out.add(e.getText().trim());
            }
        }
        return out;
    }

    public boolean waitForError(String text) {
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(5)).until(d ->
                    errors().stream().anyMatch(x -> x.toLowerCase().contains(text.toLowerCase())));
        } catch (TimeoutException e) {
            return false;
        }
    }

    /** True if the Name label carries the red required asterisk (CSS ::after content). */
    public boolean nameHasAsterisk() {
        Object c = js("var l=Array.from(document.querySelectorAll('label')).find(x=>x.innerText.trim()==='Name');"
                + "return l?getComputedStyle(l,'::after').content:'';");
        return String.valueOf(c).contains("*");
    }

    /** Active element's placeholder or text, for tab-order checks. */
    public String focusedLabel() {
        Object o = js("var a=document.activeElement;if(!a)return '';"
                + "return a.getAttribute('placeholder')||(a.innerText||'').trim()||a.tagName;");
        return String.valueOf(o);
    }

    public void tab() {
        new Actions(driver).sendKeys(Keys.TAB).perform();
    }

    // ------------------------------------------------------------- image upload

    public void chooseFile(String absolutePath) {
        driver.findElement(FILE_INPUT).sendKeys(absolutePath);
        recordStep("Chose file " + absolutePath.substring(absolutePath.lastIndexOf('\\') + 1));
    }

    /** Simulates dropping a file (base64 content) on the upload area. */
    public void dropFile(String base64, String fileName, String mime) {
        js("var b=atob(arguments[0]),n=b.length,u=new Uint8Array(n);for(var i=0;i<n;i++)u[i]=b.charCodeAt(i);"
                + "var f=new File([u],arguments[1],{type:arguments[2]});var dt=new DataTransfer();dt.items.add(f);"
                + "var t=document.querySelector(\"input[type='file']\").parentElement.parentElement;"
                + "['dragenter','dragover','drop'].forEach(function(n){t.dispatchEvent(new DragEvent(n,{bubbles:true,cancelable:true,dataTransfer:dt}));});",
                base64, fileName, mime);
        recordStep("Dropped " + fileName + " on the upload area");
    }

    public boolean previewShown() {
        try {
            new WebDriverWait(driver, Duration.ofSeconds(4)).until(d -> !d.findElements(PREVIEW).isEmpty());
            return true;
        } catch (TimeoutException e) {
            return false;
        }
    }

    public boolean noPreviewAfterWait() {
        try {
            Thread.sleep(1500);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        return driver.findElements(PREVIEW).isEmpty();
    }

    public void clickTrash() {
        click(TRASH);
    }

    public boolean trashVisible() {
        return anyVisible(TRASH);
    }

    public boolean uploadAreaVisible() {
        return anyVisible(By.xpath("//*[normalize-space()='Upload files of type PNG, JPG']"))
                && anyVisible(By.xpath("//*[contains(normalize-space(),'Upload an file')]"));
    }

    // ------------------------------------------------------------- toasts / network / layout

    public String waitForToast(int seconds) {
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(seconds)).pollingEvery(Duration.ofMillis(100)).until(d -> {
                for (WebElement t : d.findElements(By.cssSelector(".Toastify__toast"))) {
                    String s = t.getText().replaceAll("\\s+", " ").trim();
                    if (t.isDisplayed() && !s.isEmpty()) {
                        return s;
                    }
                }
                return null;
            });
        } catch (TimeoutException e) {
            return "";
        }
    }

    public boolean toastCloseButtonPresent() {
        return !driver.findElements(By.cssSelector(".Toastify__toast .Toastify__close-button")).isEmpty();
    }

    /** Starts counting XHR/fetch calls from now on. */
    public void startRequestCounter() {
        js("window.__reqCount=0;if(!window.__patched){window.__patched=true;"
                + "var o=XMLHttpRequest.prototype.open;XMLHttpRequest.prototype.open=function(){window.__reqCount++;return o.apply(this,arguments);};"
                + "var f=window.fetch;window.fetch=function(){window.__reqCount++;return f.apply(this,arguments);};}");
    }

    public long requestCount() {
        return ((Number) js("return window.__reqCount||0;")).longValue();
    }

    public boolean hasHorizontalScroll() {
        return (Boolean) js("return document.documentElement.scrollWidth>document.documentElement.clientWidth+2;");
    }

    public String title() {
        return driver.getTitle();
    }

    public void setViewport(int w, int h) {
        driver.manage().window().setSize(new org.openqa.selenium.Dimension(w, h));
    }

    public void setDomText(By locator, String text) {
        js("arguments[0].textContent=arguments[1];", firstVisible(locator), text);
    }

    public boolean authTokenStored() {
        Object o = js("var r=false;for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);"
                + "if(/auth/i.test(k)&&/token/i.test(localStorage.getItem(k)||'')){r=true;}}return r;");
        return Boolean.TRUE.equals(o);
    }

    public String bodyText() {
        Object t = js("return document.body?document.body.innerText:'';");
        return t == null ? "" : t.toString();
    }

    public boolean alertOpened() {
        try {
            driver.switchTo().alert().dismiss();
            return true;
        } catch (org.openqa.selenium.NoAlertPresentException e) {
            return false;
        }
    }
}
