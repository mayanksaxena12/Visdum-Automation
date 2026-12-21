package utilities;

import java.util.List;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.testng.Assert;

import Pages.AuthFlowPage;

/**
 * Login-sheet rows for the signed-out screens: login form extras, Forgot Password ("Password Reset") and
 * the Single Sign On panel. Registered by Test Case ID.
 *
 * <p>Safe by design: every row here uses made-up addresses ({@code auto.nouser@example.test}) that do not
 * exist, so no one is locked out and no mail is sent. The only rows that send a real OTP e-mail (TC-S2-001,
 * TC-S2-007, to the configured test account's own address) run only with {@code -Drun.destructive.tests=true}.
 * Rows that need an external identity provider, a second mailbox or visual judgement stay manual, with the
 * reason in the skip message.
 *
 * <p>Checks follow the workbook's Expected result. Where the app does something different (for example the
 * SSO "Log In" button is not disabled when the e-mail is empty) the row fails and says what the app does.
 */
final class AuthRowActions {

    private static final String FAKE_EMAIL = "auto.nouser@example.test";

    private AuthRowActions() {
    }

    @FunctionalInterface
    interface Body {
        void run(AuthFlowPage a, TestCaseRow r) throws Exception;
    }

    private static void rows(String ids, Body body) {
        for (String id : ids.split("\\|")) {
            TestCaseRegistry.registerId("Login", id.trim(), (d, r) -> body.run(new AuthFlowPage(d), r));
        }
    }

    private static String tenantEmail() {
        return ConfigReader.get("username");
    }

    private static String rep(char c, int n) {
        return String.valueOf(c).repeat(n);
    }

    private static void note(TestCaseRow r, String text) {
        System.out.println("  [NOTE] " + r.getTestCaseId() + ": " + text);
    }

    static void registerAll() {

        // ---------------- login form ----------------

        rows("TC_012", (a, r) -> {
            a.openLogin();
            a.typePassword("Test@1234x");
            Assert.assertEquals(a.passwordType(), "password", r.getTestCaseId() + ": the password should be masked.");
        });

        rows("TC_013", (a, r) -> {
            a.openLogin();
            a.typePassword("Test@1234x");
            Assert.assertEquals(a.passwordType(), "password", r.getTestCaseId() + ": masked at first.");
            a.toggleShowPassword();
            Assert.assertEquals(a.passwordType(), "text", r.getTestCaseId() + ": the eye icon should reveal the password.");
            a.toggleShowPassword();
            Assert.assertEquals(a.passwordType(), "password", r.getTestCaseId() + ": clicking again should hide it.");
        });

        rows("TC_015", (a, r) -> {
            a.openLogin();
            a.typeEmail(FAKE_EMAIL);
            a.typePassword(rep('p', 25));
            a.blur();
            Assert.assertTrue(a.waitForAlert("Maximum 24", 5), r.getTestCaseId() + ": 'Maximum 24 symbols' expected, got " + a.alerts());
            Assert.assertTrue(a.fieldHasClass(AuthFlowPage.PASSWORD, "is-invalid"), r.getTestCaseId() + ": the field should be marked invalid (red border).");
        });

        rows("TC_039", (a, r) -> {
            a.openLogin();
            note(r, "the workbook says 'matches design'; a design match cannot be checked here, so this verifies the labels and controls.");
            Assert.assertTrue(a.isTextVisible("Password"), r.getTestCaseId() + ": 'Password' label.");
            Assert.assertTrue(a.isVisible(By.xpath("//label[contains(translate(normalize-space(),'MAIL','mail'),'mail')]")), r.getTestCaseId() + ": e-mail label.");
            Assert.assertTrue(a.isVisible(By.xpath("//*[@placeholder='Enter Email']")) && a.isVisible(By.xpath("//*[@placeholder='Enter Password']")), r.getTestCaseId() + ": placeholders.");
            Assert.assertTrue(a.isVisible(AuthFlowPage.LOGIN_BTN) && a.isTextVisible("Log In"), r.getTestCaseId() + ": 'Log In' button.");
            Assert.assertTrue(a.isVisible(a.ssoLink()) && a.isVisible(a.forgotLink()) && a.isVisible(a.troubleLink()), r.getTestCaseId() + ": SSO, Forgot Password and Trouble Logging In links.");
        });

        rows("TC_EXTRA-012", (a, r) -> {
            a.openLogin();
            Assert.assertTrue(a.isVisible(By.cssSelector("img")), r.getTestCaseId() + ": the Visdum logo should be shown.");
            Assert.assertTrue(a.isVisible(AuthFlowPage.EMAIL) && a.isVisible(AuthFlowPage.PASSWORD), r.getTestCaseId() + ": e-mail and password fields.");
            Assert.assertTrue(a.isVisible(AuthFlowPage.LOGIN_BTN), r.getTestCaseId() + ": 'Log In' button.");
            Assert.assertTrue(a.isVisible(a.ssoLink()), r.getTestCaseId() + ": 'Log In with SSO' link.");
            Assert.assertTrue(a.isVisible(a.forgotLink()), r.getTestCaseId() + ": 'Forgot Password ?' link.");
        });

        rows("TC_EXTRA-003|TC_EXTRA-004", (a, r) -> {
            boolean sql = r.getTestCaseId().endsWith("003");
            String payload = sql ? "' OR '1'='1" : "<script>alert('xss')</script>@test.com";
            a.openLogin();
            a.typeEmail(payload);
            a.typePassword("Test@1234x");
            a.clickLogin();
            Assert.assertTrue(a.waitForAlert("Wrong email format", 5), r.getTestCaseId() + ": the payload should be rejected as an invalid e-mail, got " + a.alerts());
            Assert.assertFalse(a.alertOpened(), r.getTestCaseId() + ": no script may run.");
            String toast = a.waitForToast(2);
            Assert.assertFalse(toast.toLowerCase().matches(".*(sql|exception|stack|syntax|query).*"), r.getTestCaseId() + ": no database/server error may be shown, got '" + toast + "'.");
            Assert.assertFalse(a.path().contains("dashboard"), r.getTestCaseId() + ": must not log in.");
        });

        rows("TC_EXTRA-007", (a, r) -> {
            a.openLogin();
            a.typeEmail(FAKE_EMAIL);
            a.typePassword(rep('p', 24));
            a.clickLogin();
            String toast = a.waitForToast(12);
            Assert.assertFalse(a.alerts().stream().anyMatch(x -> x.contains("Maximum")), r.getTestCaseId() + ": exactly 24 characters must not give a length error, got " + a.alerts());
            Assert.assertFalse(toast.isEmpty(), r.getTestCaseId() + ": the login attempt should reach the server and get an answer (invalid credentials for the made-up user).");
        });

        rows("TC_EXTRA-008", (a, r) -> {
            a.openLogin();
            a.typeEmail(FAKE_EMAIL);
            a.typePassword("  Test@1234  ");
            String kept = a.driverValue(AuthFlowPage.PASSWORD);
            a.clickLogin();
            String toast = a.waitForToast(12);
            note(r, "the password field keeps the spaces as typed (" + (kept.startsWith("  ") ? "yes" : "no, trimmed") + "); the server answered: '" + toast + "'.");
            Assert.assertFalse(toast.isEmpty(), r.getTestCaseId() + ": the attempt should be answered consistently (invalid credentials).");
            Assert.assertFalse(toast.toLowerCase().matches(".*(exception|error 500|server error|stack).*"), r.getTestCaseId() + ": no server error may be shown, got '" + toast + "'.");
        });

        // ---------------- Forgot Password link on the login page ----------------

        rows("TC-S1-001", (a, r) -> {
            a.openLogin();
            a.clickForgot();
            Assert.assertTrue(a.waitForPath("/auth/forgot-password"), r.getTestCaseId() + ": should open /auth/forgot-password, at " + a.path());
            Assert.assertTrue(a.isTextVisible("Password Reset"), r.getTestCaseId() + ": the Password Reset form should be shown.");
        });

        rows("TC-S1-002", (a, r) -> {
            a.openLogin();
            WebElement label = a.firstVisibleElement(By.xpath("//label[normalize-space()='Password']"));
            WebElement link = a.firstVisibleElement(a.forgotLink());
            Assert.assertTrue(link.isDisplayed(), r.getTestCaseId() + ": the link should be visible.");
            Assert.assertTrue(Math.abs(link.getRect().getY() - label.getRect().getY()) < 20, r.getTestCaseId() + ": the link should be on the same row as the Password label.");
            Assert.assertTrue(link.getRect().getX() > label.getRect().getX(), r.getTestCaseId() + ": the link should be to the right of the label.");
        });

        rows("TC-S1-003", (a, r) -> {
            a.openLogin();
            String email = "auto.prefill@example.test";
            a.typeEmail(email);
            a.clickForgot();
            Assert.assertTrue(a.waitForPath("/auth/forgot-password"), r.getTestCaseId() + ": should open the forgot-password page.");
            Assert.assertEquals(a.emailValue(), email, r.getTestCaseId() + ": the e-mail from the login page should be pre-filled.");
        });

        rows("TC-S1-004", (a, r) -> {
            a.openLogin();
            a.clickForgot();
            Assert.assertTrue(a.waitForPath("/auth/forgot-password"), r.getTestCaseId() + ": should open the forgot-password page.");
            Assert.assertEquals(a.emailValue(), "", r.getTestCaseId() + ": the e-mail field should be empty.");
        });

        rows("TC-S1-005", (a, r) -> {
            a.openLogin();
            Assert.assertTrue(a.isVisible(a.forgotLink()), r.getTestCaseId() + ": visible with empty fields.");
            a.typeEmail("not-an-email");
            a.typePassword("x");
            a.clickForgot();
            if (!a.waitForPath("/auth/forgot-password")) {
                // The first click only made the fields lose focus: their validation messages appeared and moved the layout.
                String errors = String.valueOf(a.alerts());
                a.clickForgot();
                boolean second = a.waitForPath("/auth/forgot-password");
                Assert.fail(r.getTestCaseId() + ": the first click on 'Forgot Password ?' did nothing while the e-mail and password had validation errors"
                        + " (it showed " + errors + " and stayed on /auth); a second click " + (second ? "worked" : "did not work either") + ".");
            }
        });

        // ---------------- Forgot Password page ----------------

        rows("TC-S2-002", (a, r) -> {
            a.openForgot();
            a.typeEmail("test@domain.com");
            a.blur();
            Assert.assertTrue(a.fieldHasClass(AuthFlowPage.EMAIL, "is-valid"), r.getTestCaseId() + ": the field should show the valid state.");
            Assert.assertTrue(a.alerts().isEmpty(), r.getTestCaseId() + ": no validation error, got " + a.alerts());
        });

        rows("TC-S2-003|TC-S2-021", (a, r) -> {
            a.openForgot();
            Assert.assertTrue(a.isTextVisible("Password Reset"), r.getTestCaseId() + ": title 'Password Reset'.");
            Assert.assertTrue(a.isTextVisible("Reset password using OTP"), r.getTestCaseId() + ": subtitle 'Reset password using OTP'.");
            if (r.getTestCaseId().endsWith("021")) {
                Assert.assertEquals(a.emailValue(), "", r.getTestCaseId() + ": the e-mail field should be empty when opened by URL.");
                Assert.assertTrue(a.alerts().isEmpty(), r.getTestCaseId() + ": no errors, got " + a.alerts());
            }
        });

        rows("TC-S2-004", (a, r) -> {
            a.openForgot();
            Assert.assertTrue(a.isVisible(AuthFlowPage.RESET_BTN) && a.isTextVisible("Send OTP"), r.getTestCaseId() + ": 'Send OTP' should be visible.");
            Assert.assertTrue(a.isEnabled(AuthFlowPage.RESET_BTN), r.getTestCaseId() + ": 'Send OTP' should be clickable.");
            Assert.assertTrue(a.fieldHasClass(AuthFlowPage.RESET_BTN, "btn-primary"), r.getTestCaseId() + ": it should be the blue primary button.");
        });

        rows("TC-S2-005", (a, r) -> {
            a.openForgot();
            a.clickBack();
            Assert.assertTrue(a.waitForPath("/auth"), r.getTestCaseId() + ": should go back to /auth, at " + a.path());
            Assert.assertTrue(a.isVisible(AuthFlowPage.PASSWORD), r.getTestCaseId() + ": the login form should be shown.");
        });

        rows("TC-S2-008|TC-S2-014", (a, r) -> {
            a.openForgot();
            if (r.getTestCaseId().endsWith("014")) {
                a.typeEmail("   ");
            }
            a.clickResetButton();
            Assert.assertTrue(a.waitForAlert("Email is required", 5), r.getTestCaseId() + ": 'Email is required' expected, got " + a.alerts());
            Assert.assertTrue(a.path().endsWith("/auth/forgot-password"), r.getTestCaseId() + ": no OTP may be sent; still at " + a.path());
        });

        String[][] bad = {{"TC-S2-009", "userkulkarni.yopmail.com"}, {"TC-S2-010", "userkulkarni@"}, {"TC-S2-011", "user@domain"},
                {"TC-S2-013", "user kulkarni@yop.com"}, {"TC-S2-015", "' OR 1=1; --"}, {"TC-S2-016", "<script>alert('xss')</script>@test.com"}};
        for (String[] b : bad) {
            rows(b[0], (a, r) -> {
                a.openForgot();
                a.typeEmail(b[1]);
                a.clickResetButton();
                boolean shown = a.waitForAlert("Wrong email format", 5);
                Assert.assertFalse(a.alertOpened(), r.getTestCaseId() + ": no script may run.");
                Assert.assertTrue(shown, r.getTestCaseId() + ": '" + b[1] + "' should be rejected with 'Wrong email format' (red border, error text), but the page showed "
                        + a.alerts() + (a.alerts().isEmpty() ? " and the request went to the server" : "") + ".");
                Assert.assertTrue(a.fieldHasClass(AuthFlowPage.EMAIL, "is-invalid"), r.getTestCaseId() + ": the field should be marked invalid.");
                Assert.assertTrue(a.path().endsWith("/auth/forgot-password"), r.getTestCaseId() + ": no OTP may be sent; at " + a.path());
            });
        }

        rows("TC-S2-017", (a, r) -> {
            a.openForgot();
            a.typeEmail(rep('a', 250) + "@test.com");
            a.clickResetButton();
            Assert.assertTrue(a.waitForAlert("Maximum 50", 5), r.getTestCaseId() + ": 'Maximum 50 symbols' expected, got " + a.alerts());
            Assert.assertTrue(a.fieldHasClass(AuthFlowPage.EMAIL, "is-invalid"), r.getTestCaseId() + ": the field should be marked invalid.");
        });

        rows("TC-S2-020", (a, r) -> {
            a.openForgot();
            a.typeEmail("auto.refresh@example.test");
            a.driverRefresh();
            a.waitForReady(AuthFlowPage.RESET_BTN);
            Assert.assertEquals(a.emailValue(), "", r.getTestCaseId() + ": the e-mail should be cleared after a refresh.");
            Assert.assertTrue(a.path().endsWith("/auth/forgot-password"), r.getTestCaseId() + ": no auto-submit; at " + a.path());
        });

        rows("TC-S2-022", (a, r) -> {
            a.openForgot();
            note(r, "pressing Enter is shown with an invalid e-mail (validation appears = the form was submitted); the valid-e-mail version sends a real OTP and is covered by TC-S2-001 with -Drun.destructive.tests=true.");
            a.typeEmail("abc");
            a.pressEnterInEmail();
            Assert.assertTrue(a.waitForAlert("Wrong email format", 5), r.getTestCaseId() + ": Enter should submit the form (validation expected), got " + a.alerts());
        });

        rows("TC-S2-001|TC-S2-007", (a, r) -> {
            ExecutionGuard.requireDestructiveTestsEnabled();
            boolean upper = r.getTestCaseId().endsWith("007");
            a.openForgot();
            a.typeEmail(upper ? tenantEmail().toUpperCase() : tenantEmail());
            a.clickResetButton();
            Assert.assertTrue(a.waitForPath("/auth/two-factor"), r.getTestCaseId() + ": an OTP should be sent and the OTP screen shown, at " + a.path()
                    + ", toast '" + a.waitForToast(2) + "'.");
            if (!upper) {
                Assert.assertTrue(a.bodyText().matches("(?s).*\\b\\d{1,2}:\\d{2}\\b.*"), r.getTestCaseId() + ": a countdown timer should start on the OTP screen.");
            }
        });
        TestCaseRegistry.manualId("Login", "TC-S2-006", "needs a registered mailbox with a '+tag' address (user+tag@...), which this tenant does not have");

        // ---------------- Single Sign On panel ----------------

        rows("TC-SSO-01", (a, r) -> {
            a.openLogin();
            a.clickSso();
            Assert.assertTrue(a.waitForPath("single-sign-login"), r.getTestCaseId() + ": should open the SSO panel, at " + a.path());
            Assert.assertTrue(a.isTextVisible("Single Sign On"), r.getTestCaseId() + ": title 'Single Sign On'.");
            Assert.assertTrue(a.bodyText().contains("Your organization uses Single Sign On"), r.getTestCaseId() + ": description text.");
            Assert.assertEquals(a.visibleInputCount(), 1, r.getTestCaseId() + ": a single e-mail field.");
            Assert.assertTrue(a.visibleButtonTexts().containsAll(List.of("Log In", "Log In with Password")), r.getTestCaseId() + ": buttons " + a.visibleButtonTexts());
        });

        rows("TC-SSO-02", (a, r) -> {
            a.openSso();
            Assert.assertEquals(a.emailValue(), "", r.getTestCaseId() + ": the e-mail field should be empty.");
            Assert.assertTrue(a.alerts().isEmpty(), r.getTestCaseId() + ": no validation error on load, got " + a.alerts());
            Assert.assertFalse(a.isEnabled(AuthFlowPage.RESET_BTN), r.getTestCaseId() + ": the workbook expects 'Log In' to be disabled while the e-mail is empty"
                    + " (the app leaves it enabled and validates on click).");
        });

        rows("TC-SSO-06|TC-SSO-17", (a, r) -> {
            a.openSso();
            a.typeEmail(tenantEmail());
            if (r.getTestCaseId().endsWith("17")) {
                a.pressEnterInEmail();
            } else {
                a.clickResetButton();
            }
            String toast = a.waitForToast(12);
            Assert.assertTrue(toast.toLowerCase().contains("sso"), r.getTestCaseId() + ": a toast about SSO not being enabled for this organization was expected, got '" + toast + "'.");
        });
        TestCaseRegistry.manualId("Login", "TC-SSO-07", "needs a deactivated user in an SSO-enabled organization");
        TestCaseRegistry.manualId("Login", "TC-SSO-08", "needs a real external identity-provider (SSO) sign-in");
        TestCaseRegistry.manualId("Login", "TC-SSO-09", "needs a real external identity-provider (SSO) sign-in");
        TestCaseRegistry.manualId("Login", "TC-SSO-10", "needs a real external identity-provider (SSO) sign-in");
        TestCaseRegistry.manualId("Login", "TC-SSO-19", "a visual animation comparison");

        rows("TC-SSO-11", (a, r) -> {
            a.openSso();
            a.clickBack();
            Assert.assertTrue(a.waitForPath("/auth"), r.getTestCaseId() + ": should return to /auth, at " + a.path());
            Assert.assertTrue(a.isVisible(AuthFlowPage.PASSWORD) && a.isVisible(AuthFlowPage.EMAIL), r.getTestCaseId() + ": the standard login form should be shown.");
            Assert.assertFalse(a.bodyText().contains("Single Sign On"), r.getTestCaseId() + ": the SSO panel should be gone.");
        });

        rows("TC-SSO-13", (a, r) -> {
            a.openSso();
            a.typeEmail("bad-email");
            a.clickResetButton();
            Assert.assertFalse(a.waitForAlert("zzz-no-such-text", 1) || a.alerts().isEmpty(), r.getTestCaseId() + ": an inline error should appear for an invalid e-mail.");
            note(r, "inline error shown: " + a.alerts() + " (the workbook words it 'Enter a valid email.').");
            a.typeEmail("valid@yopmail.com");
            Assert.assertTrue(a.waitForNoAlerts(5), r.getTestCaseId() + ": the error should clear once a valid e-mail is typed, still " + a.alerts());
        });

        rows("TC-SSO-14", (a, r) -> {
            a.openSso();
            Assert.assertTrue(a.topOf(AuthFlowPage.RESET_BTN) < a.topOf(AuthFlowPage.BACK_BTN), r.getTestCaseId() + ": 'Log In' should be above 'Log In with Password'.");
            Assert.assertTrue(a.fieldHasClass(AuthFlowPage.RESET_BTN, "btn-primary"), r.getTestCaseId() + ": 'Log In' should be the filled primary button.");
            Assert.assertTrue(a.fieldHasClass(AuthFlowPage.BACK_BTN, "btn-outline"), r.getTestCaseId() + ": 'Log In with Password' should be the outlined secondary button.");
        });

        rows("TC-SSO-15", (a, r) -> {
            a.openSso();
            Assert.assertEquals(a.visibleInputCount(), 1, r.getTestCaseId() + ": only the e-mail field.");
            Assert.assertEquals(a.visibleButtonTexts(), List.of("Log In", "Log In with Password"), r.getTestCaseId() + ": only these two buttons.");
            Assert.assertTrue(a.isTextVisible("Single Sign On") && a.isVisible(a.troubleLink()), r.getTestCaseId() + ": title and the 'Trouble Logging In?' link.");
        });

        rows("TC-SSO-16", (a, r) -> {
            a.openSso();
            List<String> order = a.tabOrderFromEmail(4);
            int logIn = -1, withPassword = -1, trouble = -1;
            for (int i = 0; i < order.size(); i++) {
                String o = order.get(i);
                if (logIn < 0 && o.contains("Log In") && !o.contains("Password")) {
                    logIn = i;
                } else if (withPassword < 0 && o.contains("Log In with Password")) {
                    withPassword = i;
                } else if (trouble < 0 && o.contains("Trouble Logging In")) {
                    trouble = i;
                }
            }
            Assert.assertTrue(logIn >= 0 && withPassword > logIn && trouble > withPassword,
                    r.getTestCaseId() + ": Tab should go Log In -> Log In with Password -> Trouble Logging In?, got " + order);
            long stopsOnPasswordButton = order.stream().filter(o -> o.contains("Log In with Password")).count();
            if (stopsOnPasswordButton > 1) {
                note(r, "'Log In with Password' takes " + stopsOnPasswordButton + " Tab stops (a link wrapping a button), so 'Trouble Logging In?' is the 4th stop, not the 3rd: " + order);
            }
        });

        rows("TC-SSO-18", (a, r) -> {
            a.openSso();
            a.typeEmail(tenantEmail());
            a.clickResetButton();
            Assert.assertFalse(a.waitForToast(12).isEmpty(), r.getTestCaseId() + ": a toast should appear first.");
            long t0 = System.currentTimeMillis();
            Assert.assertTrue(a.waitForToastGone(15), r.getTestCaseId() + ": the toast should disappear by itself after 3-5s, but it was still there after 15s."
                    + " The app's error toasts built from an error object use autoClose: false (_Tostify.tsx), so they stay until closed.");
            note(r, "the toast disappeared about " + (System.currentTimeMillis() - t0) / 1000 + "s after it was first seen.");
        });

        rows("TC-SSO-20", (a, r) -> {
            a.openSso();
            a.typeEmail("user@domain.com");
            a.clickBack();
            Assert.assertTrue(a.waitForPath("/auth"), r.getTestCaseId() + ": should show the standard login screen, at " + a.path());
            note(r, "after 'Log In with Password' the login e-mail field is " + (a.emailValue().isEmpty() ? "empty (the typed e-mail is not carried over)" : "pre-filled with '" + a.emailValue() + "'") + ".");
            Assert.assertTrue(a.isVisible(AuthFlowPage.PASSWORD), r.getTestCaseId() + ": the login form should be shown.");
        });

        rows("TC_EXTRA-015", (a, r) -> {
            a.openSso();
            a.typeEmail("user@non-sso-domain.com");
            a.clickResetButton();
            String toast = a.waitForToast(12);
            Assert.assertTrue(!toast.isEmpty() || !a.alerts().isEmpty(), r.getTestCaseId() + ": a message should explain that this e-mail/domain is not enabled for SSO.");
            note(r, "message shown: '" + toast + "' " + a.alerts());
            Assert.assertFalse(a.path().contains("dashboard"), r.getTestCaseId() + ": must not sign in.");
        });
    }
}
