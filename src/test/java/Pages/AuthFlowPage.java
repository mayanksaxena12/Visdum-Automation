package Pages;

import java.net.URI;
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
 * The signed-out auth screens (modules/auth): the standard login form, Forgot Password ("Password
 * Reset") and the Single Sign On panel. From the frontend source and the live page:
 * <ul>
 *   <li>Login {@code /auth}: input[name=email], input[name=password], button#dc_sign_in_submit,
 *       "Forgot Password ?" (a span that navigates to /auth/forgot-password), "Log In with SSO" link.</li>
 *   <li>Forgot Password {@code /auth/forgot-password}: title "Password Reset", subtitle "Reset password
 *       using OTP", input[type=email], button#dc_password_reset_submit "Send OTP", "Back to Login".</li>
 *   <li>SSO {@code /auth/single-sign-login}: title "Single Sign On", input[type=email], button
 *       #dc_password_reset_submit "Log In", button#dc_login_password_reset_form_cancel_button
 *       "Log In with Password", "Trouble Logging In?" link.</li>
 *   <li>Field errors are {@code span[role=alert]} under the input, and the input gets {@code is-invalid}
 *       / {@code is-valid}. Yup rules: email "Wrong email format" / min 3 / max 50 / "Email is required";
 *       password min 8 / max 24 / "Password is required".</li>
 * </ul>
 */
public class AuthFlowPage extends BasePage {

    public static final By EMAIL = By.cssSelector("input[type='email'], input[name='email']");
    public static final By PASSWORD = By.name("password");
    public static final By LOGIN_BTN = By.id("dc_sign_in_submit");
    public static final By RESET_BTN = By.id("dc_password_reset_submit");
    public static final By BACK_BTN = By.id("dc_login_password_reset_form_cancel_button");

    public AuthFlowPage(WebDriver driver) {
        super(driver);
    }

    private Object js(String script, Object... args) {
        return ((JavascriptExecutor) driver).executeScript(script, args);
    }

    private static String base() {
        String u = utilities.ConfigReader.get("url");
        return u.endsWith("/") ? u.substring(0, u.length() - 1) : u;
    }

    // ------------------------------------------------------------- navigation

    public void openLogin() {
        driver.get(base() + "/auth");
        firstVisible(PASSWORD);
    }

    public void openForgot() {
        driver.get(base() + "/auth/forgot-password");
        firstVisible(RESET_BTN);
    }

    public void openSso() {
        driver.get(base() + "/auth/single-sign-login");
        firstVisible(RESET_BTN);
    }

    /** Path of the current URL, e.g. "/auth/forgot-password". */
    public String path() {
        try {
            String p = new URI(driver.getCurrentUrl()).getPath();
            return p == null ? "" : p;
        } catch (Exception e) {
            return "";
        }
    }

    /** Waits up to 10s for the URL path to end with {@code suffix}; returns whether it did. */
    public boolean waitForPath(String suffix) {
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(10)).until(d -> path().endsWith(suffix));
        } catch (TimeoutException e) {
            return false;
        }
    }

    // ------------------------------------------------------------- fields

    public void typeEmail(String value) {
        type(EMAIL, value);
    }

    public void typePassword(String value) {
        type(PASSWORD, value);
    }

    public String emailValue() {
        return firstVisible(EMAIL).getAttribute("value");
    }

    public String passwordType() {
        return firstVisible(PASSWORD).getAttribute("type");
    }

    /** Leaves the focused field so Formik marks it touched and shows its error. */
    public void blur() {
        js("if (document.activeElement) { document.activeElement.blur(); }");
    }

    /** Visible inline error texts ({@code span[role=alert]}). */
    public List<String> alerts() {
        List<String> out = new ArrayList<>();
        for (WebElement e : driver.findElements(By.cssSelector("span[role='alert']"))) {
            if (e.isDisplayed() && !e.getText().isBlank()) {
                out.add(e.getText().trim());
            }
        }
        return out;
    }

    /** Waits up to {@code seconds} for an inline error containing {@code text}. */
    public boolean waitForAlert(String text, int seconds) {
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(seconds)).until(d ->
                    alerts().stream().anyMatch(a -> a.toLowerCase().contains(text.toLowerCase())));
        } catch (TimeoutException e) {
            return false;
        }
    }

    public boolean waitForNoAlerts(int seconds) {
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(seconds)).until(d -> alerts().isEmpty());
        } catch (TimeoutException e) {
            return false;
        }
    }

    public boolean fieldHasClass(By field, String cssClass) {
        return firstVisible(field).getAttribute("class").contains(cssClass);
    }

    // ------------------------------------------------------------- buttons / links

    /** Clicks Log In with JavaScript after removing old toasts (stuck error toasts can cover the form). */
    public void clickLoginViaScript() {
        js("document.querySelectorAll('.Toastify__toast').forEach(function(t){t.remove();});arguments[0].click();", firstVisible(LOGIN_BTN));
        recordStep("Clicked Log In");
    }

    public void clickLogin() {
        click(LOGIN_BTN);
    }

    public void clickResetButton() {
        click(RESET_BTN);
    }

    public void clickBack() {
        click(BACK_BTN);
    }

    public boolean isEnabled(By locator) {
        return firstVisible(locator).isEnabled();
    }

    public boolean isVisible(By locator) {
        return anyVisible(locator);
    }

    public boolean isTextVisible(String text) {
        return anyVisible(By.xpath("//*[normalize-space()=" + xpathLiteral(text) + "]"));
    }

    public By forgotLink() {
        return By.xpath("//*[normalize-space()='Forgot Password ?']");
    }

    public By ssoLink() {
        return By.xpath("//a[normalize-space()='Log In with SSO']");
    }

    public By troubleLink() {
        return By.xpath("//a[normalize-space()='Trouble Logging In?']");
    }

    public void clickForgot() {
        click(forgotLink());
    }

    public void clickSso() {
        click(ssoLink());
    }

    public void toggleShowPassword() {
        click(By.xpath("//i[contains(@class,'fa-eye')]"));
        recordStep("Toggled the show/hide password eye icon");
    }

    public void pressEnterInEmail() {
        firstVisible(EMAIL).sendKeys(Keys.ENTER);
        recordStep("Pressed Enter in the email field");
    }

    /** Y coordinate of an element's top edge (for "above / below" layout checks). */
    public int topOf(By locator) {
        return firstVisible(locator).getRect().getY();
    }

    /** Presses Tab {@code n} times from the email field; returns a label of the element focused after each press. */
    public List<String> tabOrderFromEmail(int n) {
        firstVisible(EMAIL).click();
        List<String> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            new Actions(driver).sendKeys(Keys.TAB).perform();
            Object label = js("var a=document.activeElement;if(!a)return '';"
                    + "return (a.id?('#'+a.id+' '):'')+(a.tagName||'')+' '+((a.innerText||a.value||a.name||'').trim().substring(0,40));");
            out.add(String.valueOf(label).trim());
        }
        return out;
    }

    /** True when the page shows exactly these many visible text/email/password inputs. */
    public int visibleInputCount() {
        return (int) driver.findElements(By.cssSelector("input:not([type='hidden']):not([type='checkbox'])")).stream()
                .filter(WebElement::isDisplayed).count();
    }

    public List<String> visibleButtonTexts() {
        List<String> out = new ArrayList<>();
        for (WebElement b : driver.findElements(By.cssSelector("form button"))) {
            if (b.isDisplayed() && !b.getText().isBlank()) {
                out.add(b.getText().trim());
            }
        }
        return out;
    }

    // ------------------------------------------------------------- small helpers for the row checks

    /** Current value of an input. */
    public String driverValue(By locator) {
        String v = firstVisible(locator).getAttribute("value");
        return v == null ? "" : v;
    }

    public WebElement firstVisibleElement(By locator) {
        return firstVisible(locator);
    }

    public void driverRefresh() {
        driver.navigate().refresh();
        recordStep("Refreshed the page");
    }

    /** Waits until {@code locator} is visible after a (re)load. */
    public void waitForReady(By locator) {
        firstVisible(locator);
    }

    /** Whole visible page text. */
    public String bodyText() {
        Object t = js("return document.body ? document.body.innerText : '';");
        return t == null ? "" : t.toString();
    }

    // ------------------------------------------------------------- toasts

    /** Text of the first visible toast ({@code .Toastify__toast}) within {@code seconds}; "" if none. */
    public String waitForToast(int seconds) {
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(seconds)).pollingEvery(Duration.ofMillis(150)).until(d -> {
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

    /** True once no toast is left on screen (waits up to {@code seconds}). */
    public boolean waitForToastGone(int seconds) {
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(seconds)).until(d ->
                    d.findElements(By.cssSelector(".Toastify__toast")).stream().noneMatch(WebElement::isDisplayed));
        } catch (TimeoutException e) {
            return false;
        }
    }

    /** True if a JavaScript alert is open (an XSS payload ran). The alert is dismissed. */
    public boolean alertOpened() {
        try {
            driver.switchTo().alert().dismiss();
            return true;
        } catch (org.openqa.selenium.NoAlertPresentException e) {
            return false;
        }
    }
}
