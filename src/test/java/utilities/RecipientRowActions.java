package utilities;

import java.time.Duration;
import java.util.List;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.testng.Assert;

/**
 * Client failure-mail recipient rows of ticket V20-1920, read from {@code v20-1920-recipients-testcases.xlsx}
 * (sheet "Organization", so the runner signs in as Super Admin; run with
 * {@code -Dexcel.file=src/test/resources/v20-1920-recipients-testcases.xlsx}). Row IDs {@code V20-1920-TC01..TC31}.
 *
 * <p>The rows use the Super Admin "Organization -> row menu -> Email Permissions" drawer (E-mail Configuration: Data Sync
 * Summary, Recompute Schedule, Raw Data Failure, Recompute Failure). They only type into the Name / Email boxes and press
 * Add, which edits the drawer's local list; the drawer's Submit is NEVER pressed and the drawer is closed afterwards, so
 * nothing is saved and no mail is sent. Rows that need a saved recipient, a real failure mail, other roles or the API stay
 * manual. The locators come from the live UAT DOM (the feature is not in the local frontend checkout).
 */
public final class RecipientRowActions {

    private static final int RAW = 0;
    private static final int RECOMPUTE = 1;
    private static final String DRAWER = "#rootActionDrawer";
    // Fills section {0 raw, 1 recompute} and presses its Add button (React-controlled inputs need the native setter).
    private static final String FILL_JS =
            "var i=arguments[0],n=arguments[1],e=arguments[2];"
                    + "var ns=document.querySelectorAll('#rootActionDrawer input[placeholder=Name]'),es=document.querySelectorAll('#rootActionDrawer input[placeholder=Email]');"
                    + "function set(el,v){var s=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set;s.call(el,v);"
                    + "el.dispatchEvent(new Event('input',{bubbles:true}));el.dispatchEvent(new Event('change',{bubbles:true}));}"
                    + "set(ns[i],n);set(es[i],e);"
                    + "Array.from(document.querySelectorAll('#rootActionDrawer button')).filter(function(x){return x.innerText.trim()==='Add';})[i].click();";
    // Error texts and the "Other recipients" text of one section.
    private static final String STATE_JS =
            "var i=arguments[0];var m=document.querySelector('#rootActionDrawer');"
                    + "var secs=m.innerText.split(/\\n\\d\\n/);"
                    + "var errs=Array.from(m.querySelectorAll('.text-danger,.invalid-feedback,.fv-help-block')).filter(function(e){return e.getClientRects().length;})"
                    + ".map(function(e){return e.innerText.trim();}).filter(function(x){return x;});"
                    + "return {errors:errs,text:m.innerText};";

    private RecipientRowActions() {
    }

    private static JavascriptExecutor js(WebDriver d) {
        return (JavascriptExecutor) d;
    }

    private static String base() {
        String u = ConfigReader.get("url");
        return u.endsWith("/") ? u.substring(0, u.length() - 1) : u;
    }

    /** Opens the first organization's E-mail Configuration drawer (nothing is ever submitted). */
    private static void openDrawer(WebDriver d) {
        d.get(base() + "/organization");
        new WebDriverWait(d, Duration.ofSeconds(25)).until(x -> !x.findElements(By.id("userAction0")).isEmpty());
        js(d).executeScript("document.getElementById('userAction0').click();");
        new WebDriverWait(d, Duration.ofSeconds(10)).until(x -> Boolean.TRUE.equals(js(x).executeScript(
                "return Array.from(document.querySelectorAll('.vis-action-menu__item,.menu-item,.dropdown-item')).some(function(e){return e.innerText.trim()==='Email Permissions';})")));
        js(d).executeScript("Array.from(document.querySelectorAll('.vis-action-menu__item,.menu-item,.dropdown-item'))"
                + ".find(function(e){return e.innerText.trim()==='Email Permissions';}).click();");
        new WebDriverWait(d, Duration.ofSeconds(20)).until(x -> {
            Object t = js(x).executeScript("var m=document.querySelector('#rootActionDrawer');return m?m.innerText:''");
            return t.toString().contains("Raw Data Failure") && t.toString().contains("Recompute Failure");
        });
    }

    private static void closeDrawer(WebDriver d) {
        try {
            js(d).executeScript("var b=document.getElementById('rootActionDrawer_close');if(b)b.click();");
        } catch (RuntimeException ignored) {
            // leaving the page below discards the unsaved drawer anyway
        }
        d.get(base() + "/organization"); // drops every unsaved entry
    }

    @SuppressWarnings("unchecked")
    private static java.util.Map<String, Object> add(WebDriver d, int section, String name, String email) {
        js(d).executeScript(FILL_JS, section, name, email);
        try {
            Thread.sleep(900); // the validation message appears after React re-renders; nothing to wait on when it is accepted
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return (java.util.Map<String, Object>) js(d).executeScript(STATE_JS, section);
    }

    @SuppressWarnings("unchecked")
    private static List<String> errors(java.util.Map<String, Object> state) {
        return (List<String>) state.get("errors");
    }

    private static String text(java.util.Map<String, Object> state) {
        return String.valueOf(state.get("text"));
    }

    private static void reg(String id, TestAction a) {
        TestCaseRegistry.registerId("Organization", id, a);
    }

    private static void manual(String id, String reason) {
        TestCaseRegistry.manualId("Organization", id, reason);
    }

    private interface Body {
        void run(WebDriver d);
    }

    /** Runs a body inside the drawer and always discards it afterwards. */
    private static TestAction inDrawer(Body b) {
        return (d, r) -> {
            openDrawer(d);
            try {
                b.run(d);
            } finally {
                closeDrawer(d);
            }
        };
    }

    private static void emptyAdd(WebDriver d, int section, String id) {
        java.util.Map<String, Object> s = add(d, section, "", "");
        Assert.assertTrue(errors(s).contains("Name is required.") && errors(s).contains("Email is required."), id + ": empty Add should show both required errors. Errors: " + errors(s));
    }

    private static void invalidEmail(WebDriver d, int section, String id) {
        java.util.Map<String, Object> s = add(d, section, "Bob", "notanemail");
        Assert.assertTrue(errors(s).contains("Wrong email format"), id + ": an invalid e-mail should show 'Wrong email format'. Errors: " + errors(s));
    }

    private static void longName(WebDriver d, int section, String id) {
        java.util.Map<String, Object> s = add(d, section, "X".repeat(51), "a51@example.com");
        Assert.assertTrue(errors(s).stream().anyMatch(e -> e.contains("maximum of 50 characters")), id + ": a 51-character name should be refused. Errors: " + errors(s));
        s = add(d, section, "X".repeat(50), "a50@example.com");
        Assert.assertTrue(errors(s).isEmpty(), id + ": a 50-character name should be accepted. Errors: " + errors(s));
        Assert.assertTrue(text(s).contains("a50@example.com"), id + ": the 50-character recipient should be listed.");
    }

    private static void duplicate(WebDriver d, int section, String id) {
        add(d, section, "Alice", "dup@example.com");
        java.util.Map<String, Object> s = add(d, section, "Alice2", "DUP@example.com");
        Assert.assertTrue(errors(s).contains("This email is already in this list."), id + ": the same e-mail in another case should be refused. Errors: " + errors(s));
    }

    public static void registerAll() {
        String t = "V20-1920-";

        reg(t + "TC01", inDrawer(d -> emptyAdd(d, RAW, "TC01")));
        reg(t + "TC02", inDrawer(d -> invalidEmail(d, RAW, "TC02")));
        reg(t + "TC03", inDrawer(d -> longName(d, RAW, "TC03")));
        reg(t + "TC05", inDrawer(d -> duplicate(d, RAW, "TC05")));

        reg(t + "TC09", inDrawer(d -> {
            add(d, RAW, "Shared", "same@example.com");
            java.util.Map<String, Object> s = add(d, RECOMPUTE, "Shared", "same@example.com");
            Assert.assertTrue(errors(s).isEmpty(), "TC09: the same e-mail in the Raw Data and Recompute lists should be allowed. Errors: " + errors(s));
        }));

        reg(t + "TC11", inDrawer(d -> {
            emptyAdd(d, RECOMPUTE, "TC11");
            invalidEmail(d, RECOMPUTE, "TC11");
            longName(d, RECOMPUTE, "TC11");
            duplicate(d, RECOMPUTE, "TC11");
        }));

        reg(t + "TC14", inDrawer(d -> {
            Object n = js(d).executeScript("return document.querySelectorAll('#rootActionDrawer input[type=checkbox]').length");
            String text = String.valueOf(js(d).executeScript("return document.querySelector('#rootActionDrawer').innerText"));
            Assert.assertTrue(text.contains("Admins"), "TC14: Raw Data and Recompute Failure should offer an 'Admins' list.");
            Assert.assertTrue(Integer.parseInt(n.toString()) >= 8, "TC14: every section should list the organization's admins as checkboxes, found " + n);
        }));

        reg(t + "TC24", inDrawer(d -> {
            java.util.Map<String, Object> s = add(d, RAW, "<b>x</b>", "tag@example.com");
            Assert.assertTrue(errors(s).isEmpty(), "TC24: an HTML name should not be rejected as a format error. Errors: " + errors(s));
            Assert.assertTrue(text(s).contains("<b>x</b>"), "TC24: the name should be shown as literal text.");
            Object rendered = js(d).executeScript("return document.querySelectorAll('#rootActionDrawer b').length");
            Assert.assertEquals(rendered.toString(), "0", "TC24: the HTML in the name must not be rendered as markup in the drawer.");
        }));

        for (String id : new String[] {"TC04", "TC06", "TC07", "TC08", "TC10", "TC12", "TC13"}) {
            manual(t + id, "needs Submit, which saves recipients for a real organization");
        }
        for (String id : new String[] {"TC15", "TC16", "TC16b", "TC17", "TC18", "TC19", "TC20", "TC21", "TC22", "TC23"}) {
            manual(t + id, "needs a real data-fetch or recompute failure and the received e-mail");
        }
        manual(t + "TC25", "needs an Org Admin session next to the Super Admin session the runner holds");
        manual(t + "TC26", "stream creation with a corrupt .xlsx belongs to the Data Streams wizard");
        manual(t + "TC27", "Edit/Delete of a saved Recompute recipient needs Submit");
        manual(t + "TC28", "API-level tests are not UI rows");
        manual(t + "TC29", "concurrency, multi-tab and concurrent edit");
        manual(t + "TC30", "responsive layouts");
        manual(t + "TC31", "performance of failure-mail dispatch with many recipients");
    }
}
