package Pages;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.Keys;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.interactions.Actions;
import org.openqa.selenium.support.ui.WebDriverWait;

/**
 * The two six-box OTP screens and the reset-password form (frontend {@code modules/auth/components}):
 * <ul>
 *   <li>Login 2-step verification {@code /auth/two-factor-auth} (TwoFactoreAuthVerification.tsx): 5-minute
 *       timer kept in localStorage {@code startTime}, "Don't ask again" checkbox #rememberMe, Verify
 *       #kt_sing_in_two_factor_submit, "Resend Code" (enabled only at 00:00), "Back to LogIn".</li>
 *   <li>Forgot-password OTP {@code /auth/two-factor} (TwoFactorVerification.tsx): heading "OTP", 2-minute
 *       timer, "edit" link, "Resend OTP", "Back to LogIn". The backend keeps the code 10 minutes.</li>
 *   <li>Reset password {@code /auth/reset-password} (PasswordReset.tsx): Enter / Re-Enter Password, Show
 *       password #dc_login_toc_agree, strength words (Upper case / Lower case / Numbers / Symbols / :Weak),
 *       Reset Password #dc_sign_up_submit.</li>
 * </ul>
 */
public class OtpFlowPage extends AuthFlowPage {

    public static final By BOXES = By.cssSelector("#kt_sing_in_two_factor_form input:not([type='checkbox'])");
    public static final By VERIFY = By.id("kt_sing_in_two_factor_submit");
    public static final By REMEMBER = By.id("rememberMe");
    public static final By TIMER = By.xpath("//p[contains(normalize-space(),'will expire in')]/span");
    public static final By BACK_TO_LOGIN = By.xpath("//button[normalize-space()='Back to LogIn']");
    public static final By EDIT_LINK = By.xpath("//a[normalize-space()='edit']");
    public static final By PW1 = By.cssSelector("input[placeholder='Enter Password']");
    public static final By PW2 = By.cssSelector("input[placeholder='Re-Enter Password']");
    public static final By SHOW_PW = By.id("dc_login_toc_agree");
    public static final By RESET_SUBMIT = By.id("dc_sign_up_submit");

    public OtpFlowPage(WebDriver driver) {
        super(driver);
    }

    private Object js(String script, Object... args) {
        return ((JavascriptExecutor) driver).executeScript(script, args);
    }

    public WebDriver webDriver() {
        return driver;
    }

    // ------------------------------------------------------------- reaching the screens

    /** Signs in with e-mail and password and waits for the login 2-step verification screen. */
    public void loginToTwoFactor(String email, String password) {
        openLogin();
        typeEmail(email);
        typePassword(password);
        clickLogin();
        if (!waitForPath("two-factor-auth")) {
            throw new IllegalStateException("The 2-step verification screen did not appear after signing in as '" + email + "' (at " + path()
                    + "); this device may already be remembered or the login failed.");
        }
        firstVisible(BOXES);
    }

    /** Forgot Password: enters the e-mail and presses Send OTP; true once the OTP screen is shown. */
    public boolean requestForgotOtp(String email) {
        openForgot();
        typeEmail(email);
        clickResetButton();
        return waitForPath("/auth/two-factor");
    }

    // ------------------------------------------------------------- OTP boxes

    public List<WebElement> boxes() {
        firstVisible(BOXES);
        return driver.findElements(BOXES);
    }

    /** Types one digit per box. */
    public void enterOtp(String code) {
        List<WebElement> b = boxes();
        for (int i = 0; i < 6 && i < code.length(); i++) {
            b.get(i).click();
            b.get(i).sendKeys(String.valueOf(code.charAt(i)));
        }
        recordStep("Entered the 6-digit code");
    }

    public String boxValues() {
        StringBuilder sb = new StringBuilder();
        for (WebElement e : boxes()) {
            String v = e.getAttribute("value");
            sb.append(v == null ? "" : v);
        }
        return sb.toString();
    }

    /** Index (0-5) of the focused OTP box, -1 when focus is elsewhere. */
    public int focusedBox() {
        Object o = js("var a=document.activeElement;var l=Array.from(document.querySelectorAll(\"#kt_sing_in_two_factor_form input:not([type='checkbox'])\"));return l.indexOf(a);");
        return ((Number) o).intValue();
    }

    public void focusBox(int i) {
        boxes().get(i).click();
    }

    /** Sends keys to whatever is focused (keeps the box focus logic of the page in play). */
    public void typeKeys(CharSequence keys) {
        new Actions(driver).sendKeys(keys).perform();
    }

    public void pressBackspace() {
        typeKeys(Keys.BACK_SPACE);
    }

    public String boxType() {
        return boxes().get(0).getAttribute("type");
    }

    public String boxInputMode() {
        String m = boxes().get(0).getAttribute("inputmode");
        return m == null ? "" : m;
    }

    public void clickVerify() {
        click(VERIFY);
    }

    public void pressEnterInBox(int i) {
        boxes().get(i).sendKeys(Keys.ENTER);
        recordStep("Pressed Enter in OTP box " + (i + 1));
    }

    public boolean verifyEnabled() {
        return firstVisible(VERIFY).isEnabled();
    }

    public String verifyText() {
        return firstVisible(VERIFY).getText().trim();
    }

    public By resendButton() {
        return By.xpath("//button[.//span[normalize-space()='Resend Code' or normalize-space()='Resend OTP']]");
    }

    public boolean resendEnabled() {
        return firstVisible(resendButton()).isEnabled();
    }

    public void clickResend() {
        click(resendButton());
    }

    public void clickBackToLogin() {
        click(BACK_TO_LOGIN);
    }

    public void clickEdit() {
        click(EDIT_LINK);
    }

    public void setRemember(boolean on) {
        WebElement cb = firstVisible(REMEMBER);
        if (cb.isSelected() != on) {
            click(REMEMBER);
        }
    }

    // ------------------------------------------------------------- timer

    public String timerText() {
        List<WebElement> l = driver.findElements(TIMER);
        for (WebElement e : l) {
            if (e.isDisplayed()) {
                return e.getText().trim();
            }
        }
        return "";
    }

    public int timerSeconds() {
        String t = timerText();
        if (!t.matches("\\d\\d:\\d\\d")) {
            return -1;
        }
        return Integer.parseInt(t.substring(0, 2)) * 60 + Integer.parseInt(t.substring(3));
    }

    /** Waits until the visible timer shows 00:00 (or the "has expired" text replaces it); true if reached. */
    public boolean waitTimerExpired(int seconds) {
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(seconds)).pollingEvery(Duration.ofSeconds(1)).until(d ->
                    timerSeconds() == 0 || bodyText().contains("has expired"));
        } catch (TimeoutException e) {
            return false;
        }
    }

    /** Pretends the 2-step code's 5 minutes have passed: back-dates localStorage startTime and reloads. */
    public void expireLoginTimer() {
        js("localStorage.setItem('startTime', String(Date.now()-310000));");
        driver.navigate().refresh();
        firstVisible(BOXES);
        recordStep("Moved the 5-minute timer start back and reloaded the OTP screen");
    }

    public String localStorageItem(String key) {
        Object o = js("return localStorage.getItem(arguments[0]);", key);
        return o == null ? "" : o.toString();
    }

    // ------------------------------------------------------------- tabs

    public String openNewTab() {
        String first = driver.getWindowHandle();
        driver.switchTo().newWindow(org.openqa.selenium.WindowType.TAB);
        return first;
    }

    public void switchTo(String handle) {
        driver.switchTo().window(handle);
    }

    // ------------------------------------------------------------- reset-password form

    public void openResetPassword() {
        driver.get(base() + "/auth/reset-password");
        firstVisible(PW1);
    }

    private static String base() {
        String u = utilities.ConfigReader.get("url");
        return u.endsWith("/") ? u.substring(0, u.length() - 1) : u;
    }

    public void setField(By field, String text) {
        WebElement e = firstVisible(field);
        e.click();
        e.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.BACK_SPACE);
        if (!text.isEmpty()) {
            js("var el=arguments[0],v=arguments[1];var s=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set;"
                    + "s.call(el,v);el.dispatchEvent(new Event('input',{bubbles:true}));", e, text);
        }
        recordStep("Set " + e.getAttribute("placeholder"));
    }

    public void clickResetPassword() {
        click(RESET_SUBMIT);
    }

    public boolean resetEnabled() {
        return firstVisible(RESET_SUBMIT).isEnabled();
    }

    public String attr(By locator, String name) {
        String v = firstVisible(locator).getAttribute(name);
        return v == null ? "" : v;
    }

    public void toggleShowPassword() {
        click(SHOW_PW);
    }

    /** Strength words that are lit green: subset of Upper case, Lower case, Numbers, Symbols. */
    public List<String> litCriteria() {
        List<String> out = new ArrayList<>();
        for (String w : new String[] {"Upper case", "Lower case", "Numbers", "Symbols"}) {
            List<WebElement> l = driver.findElements(By.xpath("//div[normalize-space()='" + w + "']"));
            if (!l.isEmpty() && l.get(0).getAttribute("class").contains("text-success")) {
                out.add(w);
            }
        }
        return out;
    }

    public boolean weakShown() {
        List<WebElement> l = driver.findElements(By.xpath("//div[normalize-space()=':Weak']"));
        return !l.isEmpty() && l.get(0).getAttribute("class").contains("text-danger");
    }

    /** Dispatches a paste event on a field; true if nothing cancelled it. */
    public boolean pasteAllowed(By field) {
        Object o = js("var e=new Event('paste',{bubbles:true,cancelable:true});return arguments[0].dispatchEvent(e);", firstVisible(field));
        return Boolean.TRUE.equals(o);
    }

    public String reLabel() {
        return firstVisible(By.xpath("//input[@placeholder='Re-Enter Password']/preceding-sibling::label")).getText().trim();
    }

    public void startRequestCounter() {
        js("window.__reqCount=0;if(!window.__patched){window.__patched=true;"
                + "var o=XMLHttpRequest.prototype.open;XMLHttpRequest.prototype.open=function(){window.__reqCount++;return o.apply(this,arguments);};"
                + "var f=window.fetch;window.fetch=function(){window.__reqCount++;return f.apply(this,arguments);};}");
    }

    public long requestCount() {
        return ((Number) js("return window.__reqCount||0;")).longValue();
    }

    public void doubleClickFast(By locator) {
        new Actions(driver).doubleClick(firstVisible(locator)).perform();
        recordStep("Double-clicked Reset Password");
    }

    public boolean hasHorizontalScroll() {
        return (Boolean) js("return document.documentElement.scrollWidth>document.documentElement.clientWidth+2;");
    }

    public void setViewport(int w, int h) {
        driver.manage().window().setSize(new org.openqa.selenium.Dimension(w, h));
    }

    // ------------------------------------------------------------- network emulation (Chromium DevTools)

    private org.openqa.selenium.chromium.ChromiumDriver chromium() {
        WebDriver d = driver;
        if (d instanceof org.openqa.selenium.support.decorators.Decorated) {
            @SuppressWarnings("unchecked")
            Object original = ((org.openqa.selenium.support.decorators.Decorated<WebDriver>) d).getOriginal();
            d = (WebDriver) original;
        }
        if (d instanceof org.openqa.selenium.chromium.ChromiumDriver) {
            return (org.openqa.selenium.chromium.ChromiumDriver) d;
        }
        throw new IllegalStateException("Network emulation needs Chrome or Edge, but the driver is " + d.getClass().getSimpleName());
    }

    /** Cuts the browser's network (offline) or restores it; latencyMs adds delay to every request. */
    public void setNetwork(boolean offline, int latencyMs) {
        org.openqa.selenium.chromium.ChromiumDriver c = chromium();
        c.executeCdpCommand("Network.enable", Map.of());
        c.executeCdpCommand("Network.emulateNetworkConditions", Map.of(
                "offline", offline, "latency", latencyMs, "downloadThroughput", -1, "uploadThroughput", -1));
        recordStep(offline ? "Network switched OFF" : (latencyMs > 0 ? "Network slowed by " + latencyMs + "ms" : "Network restored"));
    }
}
