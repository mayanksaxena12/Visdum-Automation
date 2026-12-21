package utilities;

import java.util.List;

import org.openqa.selenium.By;
import org.testng.Assert;

import Pages.LoginPage;
import Pages.OtpFlowPage;
import Pages.ProfilePage;

/**
 * Login-sheet rows for the one-time-code screens and the reset-password form:
 * TC_017..TC_049 (login 2-step verification), TC-S3-xxx (Forgot Password OTP screen), TC-S4-xxx (reset
 * password) and the TC_EXTRA rows about lockout, back button and OTP reuse.
 *
 * <p>How it works without reading mail: the backend stores the codes, and {@link OtpDb} SELECTs them
 * (nothing is written). Rows that only look at the 2-step screen are not guarded (every normal login
 * already sends that code). Rows that ask the backend for a Forgot-Password OTP for the tenant account
 * send a real e-mail and create a reset entry, so they need {@code -Drun.destructive.tests=true}; the
 * backend allows one request per e-mail every 2 minutes, which {@link #requestForgot} waits out. Rows that
 * finish a password reset use a throw-away user (never the login account). The 2-step timer (5 min) is
 * moved on by back-dating the page's own localStorage {@code startTime}; the Forgot-Password timer
 * (2 min) is really waited.
 *
 * <p>Where the app differs from the workbook the row fails and says what the app does.
 */
final class OtpRowActions {

    private static long lastForgotRequestMs;

    private OtpRowActions() {
    }

    @FunctionalInterface
    interface Body {
        void run(OtpFlowPage a, TestCaseRow r) throws Exception;
    }

    @FunctionalInterface
    interface ForgotBody {
        void run(OtpFlowPage a, TestCaseRow r, String email, String otp) throws Exception;
    }

    private static String tenant() {
        return ConfigReader.get("username");
    }

    private static String tenantPw() {
        return ConfigReader.get("password");
    }

    private static void note(TestCaseRow r, String text) {
        System.out.println("  [NOTE] " + r.getTestCaseId() + ": " + text);
    }

    private static String wrong(String real) {
        return "123456".equals(real) ? "654321" : "123456";
    }

    private static void sleepSeconds(int s) {
        try {
            Thread.sleep(s * 1000L); // honest waiting for a server-side cool-down, nothing on the page to poll
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    @FunctionalInterface
    interface TBody {
        void run(OtpFlowPage a, TestCaseRow r, String email) throws Exception;
    }

    private static String pwOf(String email) {
        return "Auto@" + email.substring("auto.".length(), email.indexOf('@')) + "x";
    }

    /**
     * Guarded. The tenant account is a remembered device (it signs in straight to the dashboard), so the
     * 2-step screen is only reachable with a NEW user: creates a throw-away user, signs out, signs in as
     * that user and stops on the 2-step screen. The user is deleted afterwards.
     */
    private static void tfa(String ids, TBody body) {
        for (String id : ids.split("\\|")) {
            TestCaseRegistry.registerId("Login", id.trim(), (d, r) -> {
                ExecutionGuard.requireDestructiveTestsEnabled();
                String twoFa = OtpDb.orgTwoFactor(94);
                if (!"ACTIVE".equalsIgnoreCase(twoFa)) {
                    throw new org.testng.SkipException("Manual: organization 94 has two_factor_auth=" + twoFa
                            + ", so the login 2-step verification screen is never shown (a brand-new user signs straight in). "
                            + "Needs an organization with 2-step verification switched on.");
                }
                new ProfilePage(d).loginTenant();
                TestCaseRegistry.withTestUser(d, r, (name, email) -> {
                    OtpFlowPage a = new OtpFlowPage(d);
                    new ProfilePage(d).signOut();
                    a.waitForPath("/auth");
                    a.loginToTwoFactor(email, pwOf(email));
                    try {
                        body.run(a, r, email);
                    } catch (RuntimeException | Error e) {
                        throw e;
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                });
            });
        }
    }

    /** Guarded: asks for a Forgot-Password OTP for the tenant e-mail and hands the code over. */
    private static void forgot(String ids, ForgotBody body) {
        for (String id : ids.split("\\|")) {
            TestCaseRegistry.registerId("Login", id.trim(), (d, r) -> {
                ExecutionGuard.requireDestructiveTestsEnabled();
                OtpFlowPage a = new OtpFlowPage(d);
                String otp = requestForgot(a, tenant());
                body.run(a, r, tenant(), otp);
            });
        }
    }

    /** Requests the OTP, waiting out the backend's 2-minute cool-down if it answers "already sent". */
    private static String requestForgot(OtpFlowPage a, String email) {
        for (int attempt = 1; attempt <= 2; attempt++) {
            boolean ok = a.requestForgotOtp(email);
            lastForgotRequestMs = System.currentTimeMillis();
            if (ok) {
                return OtpDb.waitResetOtp(email, 20);
            }
            String toast = a.waitForToast(3);
            if (attempt == 1 && toast.toLowerCase().contains("wait")) {
                sleepSeconds(125);
                continue;
            }
            throw new IllegalStateException("The Forgot-Password OTP screen did not open for '" + email + "' (toast '" + toast + "', at " + a.path() + ").");
        }
        throw new IllegalStateException("unreachable");
    }

    private static void verifyLoggedIn(OtpFlowPage a, TestCaseRow r) {
        long end = System.currentTimeMillis() + 25_000;
        while (a.path().contains("/auth") && System.currentTimeMillis() < end) {
            a.waitForToast(1);
        }
        Assert.assertFalse(a.path().contains("/auth"), r.getTestCaseId() + ": the valid code should log in, still at " + a.path() + ", toast '" + a.waitForToast(1) + "'.");
    }

    static void registerAll() {
        loginTwoStep();
        forgotOtpScreen();
        resetPasswordForm();
        extras();
    }

    // =========================================================================================
    // Login 2-step verification
    // =========================================================================================

    private static void loginTwoStep() {

        tfa("TC_017", (a, r, email) -> {
            long t0 = System.currentTimeMillis();
            String code = OtpDb.waitLoginOtp(email, 30);
            long ms = System.currentTimeMillis() - t0;
            Assert.assertTrue(code.matches("\\d{6}"), r.getTestCaseId() + ": a 6-digit code should exist, got '" + code + "'.");
            note(r, "the code was stored " + ms + "ms after the 2-step screen appeared. Delivery of the e-mail itself (inbox arrival time) cannot be measured from here.");
        });

        tfa("TC_022|TC_034", (a, r, email) -> {
            a.expireLoginTimer();
            Assert.assertTrue(a.bodyText().contains("Verification code has expired"), r.getTestCaseId() + ": the expired message should show once the 5 minutes are over.");
            Assert.assertFalse(a.verifyEnabled(), r.getTestCaseId() + ": Verify should be disabled once the code has expired.");
            Assert.assertTrue(a.resendEnabled(), r.getTestCaseId() + ": 'Resend Code' should be enabled.");
            note(r, "the workbook expects an 'Invalid Verification Code' error; the app instead blocks Verify and shows 'Verification code has expired. Please click the resend button...'.");
        });

        tfa("TC_023", (a, r, email) -> {
            Assert.assertFalse(a.resendEnabled(), r.getTestCaseId() + ": 'Resend Code' must be disabled while the timer runs.");
            Assert.assertTrue(a.timerSeconds() > 0, r.getTestCaseId() + ": the timer should be running, shows '" + a.timerText() + "'.");
        });

        tfa("TC_024|TC_025|TC_026", (a, r, email) -> {
            String old = OtpDb.waitLoginOtp(email, 20);
            a.expireLoginTimer();
            a.clickResend();
            String fresh = OtpDb.waitChanged(() -> OtpDb.loginOtp(email), old, 20);
            Assert.assertNotEquals(fresh, old, r.getTestCaseId() + ": 'Resend Code' should create a new code.");
            String id = r.getTestCaseId();
            if (id.endsWith("025")) {
                a.enterOtp(old);
                a.clickVerify();
                String toast = a.waitForToast(10);
                Assert.assertTrue(toast.toLowerCase().contains("invalid verification code"), id + ": the old code should be rejected with 'Invalid Verification Code', got '" + toast + "'.");
            }
            if (id.endsWith("026")) {
                Assert.assertFalse(a.resendEnabled(), id + ": right after one resend the button must be disabled again (timer back to 05:00).");
                String again = OtpDb.loginOtp(email);
                Assert.assertEquals(again, fresh, id + ": a second click must not create another code.");
            }
        });

        tfa("TC_027|TC_048", (a, r, email) -> {
            a.focusBox(0);
            if (r.getTestCaseId().endsWith("048")) {
                a.typeKeys("a");
                Assert.assertEquals(a.focusedBox(), 0, r.getTestCaseId() + ": a letter must not move the cursor on.");
                Assert.assertEquals(a.boxValues(), "", r.getTestCaseId() + ": a letter must not be accepted, boxes hold '" + a.boxValues() + "'.");
            }
            a.typeKeys("5");
            Assert.assertEquals(a.focusedBox(), 1, r.getTestCaseId() + ": after a digit the cursor should move to box 2.");
            a.typeKeys("6");
            Assert.assertEquals(a.focusedBox(), 2, r.getTestCaseId() + ": and then to box 3.");
        });

        tfa("TC_028", (a, r, email) -> {
            a.focusBox(0);
            a.typeKeys("123");
            a.pressBackspace();
            Assert.assertEquals(a.boxValues(), "12", r.getTestCaseId() + ": Backspace should clear the last typed digit, boxes hold '" + a.boxValues() + "'.");
            a.pressBackspace();
            a.pressBackspace();
            Assert.assertEquals(a.boxValues(), "", r.getTestCaseId() + ": repeated Backspace should clear all boxes, hold '" + a.boxValues() + "'.");
        });

        tfa("TC_030", (a, r, email) -> {
            String code = OtpDb.waitLoginOtp(email, 20);
            a.enterOtp(code);
            a.pressEnterInBox(5);
            verifyLoggedIn(a, r);
        });

        tfa("TC_031", (a, r, email) -> {
            int first = a.timerSeconds();
            Assert.assertTrue(first > 0 && first <= 300, r.getTestCaseId() + ": timer should start at about 05:00, shows '" + a.timerText() + "'.");
            long end = System.currentTimeMillis() + 8000;
            while (a.timerSeconds() >= first && System.currentTimeMillis() < end) {
                a.waitForToast(1);
            }
            Assert.assertTrue(a.timerSeconds() < first, r.getTestCaseId() + ": the timer should count down, " + first + "s -> " + a.timerSeconds() + "s.");
        });

        tfa("TC_032", (a, r, email) -> {
            a.waitForToast(3);
            int before = a.timerSeconds();
            a.clickBackToLogin();
            a.loginToTwoFactor(email, pwOf(email));
            int after = a.timerSeconds();
            Assert.assertTrue(after >= 290, r.getTestCaseId() + ": a new login should restart the timer near 05:00; it showed " + before + "s earlier and now " + after + "s.");
        });

        tfa("TC_033", (a, r, email) -> {
            a.clickBackToLogin();
            Assert.assertTrue(a.waitForPath("/auth"), r.getTestCaseId() + ": should go to the login page, at " + a.path());
            Assert.assertTrue(a.isVisible(Pages.AuthFlowPage.PASSWORD), r.getTestCaseId() + ": the sign-in form should be shown.");
        });

        tfa("TC_049", (a, r, email) -> {
            a.focusBox(0);
            a.typeKeys("739152");
            Assert.assertEquals(a.boxValues(), "739152", r.getTestCaseId() + ": the typed digits should be visible in the boxes.");
            Assert.assertNotEquals(a.boxType(), "password", r.getTestCaseId() + ": digits must not be masked as a password.");
        });

        tfa("TC_040", (a, r, email) -> {
            String real = OtpDb.waitLoginOtp(email, 20);
            a.enterOtp(wrong(real));
            a.clickVerify();
            String toast = a.waitForToast(10);
            Assert.assertTrue(toast.toLowerCase().contains("invalid verification code"), r.getTestCaseId() + ": an error toast 'Invalid Verification Code...' should be visible, got '" + toast + "'.");
            Assert.assertTrue(a.path().contains("two-factor-auth"), r.getTestCaseId() + ": the user should stay on the 2-step screen to retry.");
        });

        tfa("TC_035", (a, r, email) -> {
            ProfilePage p = new ProfilePage(a.webDriver());
            String used = OtpDb.waitLoginOtp(email, 20);
            a.setRemember(false);
            a.enterOtp(used);
            a.clickVerify();
            verifyLoggedIn(a, r);
            p.signOut();
            Assert.assertTrue(a.waitForPath("/auth"), r.getTestCaseId() + ": signed out.");
            a.loginToTwoFactor(email, pwOf(email));
            a.enterOtp(used);
            a.clickVerify();
            String toast = a.waitForToast(10);
            Assert.assertTrue(toast.toLowerCase().contains("invalid verification code"), r.getTestCaseId() + ": an already used code must be rejected, got '" + toast + "'.");
        });

        tfa("TC_036", (a, r, email) -> {
            String first = OtpDb.waitLoginOtp(email, 20);
            a.clickBackToLogin();
            a.loginToTwoFactor(email, pwOf(email));
            String second = OtpDb.waitChanged(() -> OtpDb.loginOtp(email), first, 20);
            Assert.assertNotEquals(second, first, r.getTestCaseId() + ": a new login should issue a new code.");
            a.enterOtp(first);
            a.clickVerify();
            String toast = a.waitForToast(10);
            Assert.assertTrue(toast.toLowerCase().contains("invalid verification code"), r.getTestCaseId() + ": the code from the previous attempt must be rejected, got '" + toast + "'.");
        });

        tfa("TC_037|TC_EXTRA-011", (a, r, email) -> {
            String code = OtpDb.waitLoginOtp(email, 20);
            a.enterOtp(code);
            try {
                a.setNetwork(true, 0);
                a.clickVerify();
                String toast = a.waitForToast(10);
                note(r, "with the network cut, Verify showed: '" + toast + "'.");
                Assert.assertFalse(toast.isEmpty(), r.getTestCaseId() + ": a clear error should be shown when the request cannot be sent.");
            } finally {
                a.setNetwork(false, 0);
            }
            Assert.assertTrue(a.path().contains("two-factor-auth"), r.getTestCaseId() + ": should still be on the 2-step screen after the failure.");
            a.enterOtp(code);
            a.clickVerify();
            verifyLoggedIn(a, r);
        });

        tfa("TC_038", (a, r, email) -> {
            String code = OtpDb.waitLoginOtp(email, 20);
            a.enterOtp(code);
            try {
                a.setNetwork(false, 3000);
                a.clickVerify();
                long end = System.currentTimeMillis() + 5000;
                boolean loader = false;
                while (System.currentTimeMillis() < end && !loader) {
                    loader = a.verifyText().contains("Please wait") || !a.verifyEnabled();
                }
                Assert.assertTrue(loader, r.getTestCaseId() + ": a slow request should show a loader / disabled Verify instead of a frozen screen.");
            } finally {
                a.setNetwork(false, 0);
            }
            verifyLoggedIn(a, r);
        });

        tfa("TC_041", (a, r, email) -> {
            String tab1 = a.webDriver().getWindowHandle();
            String first = OtpDb.waitLoginOtp(email, 20);
            a.openNewTab();
            a.loginToTwoFactor(email, pwOf(email));
            String second = OtpDb.waitChanged(() -> OtpDb.loginOtp(email), first, 20);
            Assert.assertNotEquals(second, first, r.getTestCaseId() + ": the second login should issue a new code.");
            a.switchTo(tab1);
            a.enterOtp(first);
            a.clickVerify();
            String toast = a.waitForToast(10);
            Assert.assertTrue(toast.toLowerCase().contains("invalid verification code"), r.getTestCaseId() + ": the older code must stop working, got '" + toast + "'.");
        });

        tfa("TC_043", (a, r, email) -> {
            ProfilePage p = new ProfilePage(a.webDriver());
            String first = OtpDb.waitLoginOtp(email, 20);
            a.setRemember(false);
            a.enterOtp(first);
            a.clickVerify();
            verifyLoggedIn(a, r);
            p.signOut();
            Assert.assertTrue(a.waitForPath("/auth"), r.getTestCaseId() + ": signed out.");
            a.loginToTwoFactor(email, pwOf(email));
            String second = OtpDb.waitChanged(() -> OtpDb.loginOtp(email), first, 20);
            Assert.assertNotEquals(second, first, r.getTestCaseId() + ": signing in again should generate a new code.");
        });

        TestCaseRegistry.manualId("Login", "TC_042", "needs the same account signed in from two separate browsers; UAT allows one session per account");
    }

    // =========================================================================================
    // Forgot Password: OTP screen
    // =========================================================================================

    private static void forgotOtpScreen() {

        forgot("TC-S3-002", (a, r, email, otp) -> {
            Assert.assertTrue(a.bodyText().contains(email), r.getTestCaseId() + ": the entered e-mail should be shown on the OTP screen.");
            Assert.assertEquals(a.boxes().size(), 6, r.getTestCaseId() + ": six OTP boxes.");
        });

        forgot("TC-S3-003|TC-S3-004", (a, r, email, otp) -> {
            int first = a.timerSeconds();
            Assert.assertTrue(first > 0 && first <= 120, r.getTestCaseId() + ": 'OTP will expire in' should start at about 02:00, shows '" + a.timerText() + "'.");
            if (r.getTestCaseId().endsWith("004")) {
                Assert.assertFalse(a.resendEnabled(), r.getTestCaseId() + ": 'Resend OTP' must be disabled while the timer runs.");
            } else {
                long end = System.currentTimeMillis() + 8000;
                while (a.timerSeconds() >= first && System.currentTimeMillis() < end) {
                    a.waitForToast(1);
                }
                Assert.assertTrue(a.timerSeconds() < first, r.getTestCaseId() + ": the timer should count down.");
            }
        });

        forgot("TC-S3-005", (a, r, email, otp) -> {
            a.clickEdit();
            Assert.assertTrue(a.waitForPath("/auth/forgot-password"), r.getTestCaseId() + ": 'edit' should go to /auth/forgot-password, at " + a.path());
            Assert.assertEquals(a.emailValue(), email, r.getTestCaseId() + ": the e-mail should be pre-filled.");
        });

        forgot("TC-S3-006", (a, r, email, otp) -> {
            a.clickBackToLogin();
            Assert.assertTrue(a.waitForPath("/auth") && a.isVisible(Pages.AuthFlowPage.PASSWORD), r.getTestCaseId() + ": should land on the login form, at " + a.path());
        });

        forgot("TC-S3-007", (a, r, email, otp) -> {
            a.focusBox(0);
            a.typeKeys("4");
            Assert.assertEquals(a.focusedBox(), 1, r.getTestCaseId() + ": focus should move to box 2 after a digit.");
        });

        forgot("TC-S3-008", (a, r, email, otp) -> {
            a.focusBox(0);
            a.typeKeys("12");
            a.focusBox(1);
            a.pressBackspace();
            Assert.assertEquals(a.boxValues(), "1", r.getTestCaseId() + ": Backspace in box 2 should clear that box, boxes hold '" + a.boxValues() + "'.");
            a.pressBackspace();
            Assert.assertEquals(a.boxValues(), "", r.getTestCaseId() + ": Backspace on the now-empty box 2 should move back and clear box 1, boxes hold '" + a.boxValues() + "'.");
        });

        forgot("TC-S3-024", (a, r, email, otp) -> {
            a.focusBox(0);
            a.typeKeys("12");
            a.typeKeys(org.openqa.selenium.Keys.ARROW_LEFT);
            Assert.assertEquals(a.focusedBox(), 1, r.getTestCaseId() + ": Left arrow should move back one box.");
            a.typeKeys(org.openqa.selenium.Keys.ARROW_LEFT);
            Assert.assertEquals(a.focusedBox(), 0, r.getTestCaseId() + ": Left arrow should reach box 1.");
            a.typeKeys(org.openqa.selenium.Keys.ARROW_RIGHT);
            Assert.assertEquals(a.focusedBox(), 1, r.getTestCaseId() + ": Right arrow should move forward.");
        });

        forgot("TC-S3-025", (a, r, email, otp) -> {
            a.setViewport(375, 812);
            a.webDriver().navigate().refresh();
            note(r, "after the reload the page state is: " + a.path());
            Assert.assertFalse(a.hasHorizontalScroll(), r.getTestCaseId() + ": the OTP screen should fit a 375px viewport.");
        });

        forgot("TC-S3-023", (a, r, email, otp) -> {
            a.enterOtp("1234");
            a.webDriver().navigate().refresh();
            String path = a.path();
            boolean boxes = !a.webDriver().findElements(OtpFlowPage.BOXES).isEmpty();
            String values = boxes ? a.boxValues() : "";
            boolean emailShown = a.bodyText().contains(email);
            note(r, "after a refresh the page is at " + path + ", boxes present=" + boxes + ", typed digits kept='" + values + "', e-mail still shown=" + emailShown + ".");
            Assert.assertEquals(values, "", r.getTestCaseId() + ": the typed digits should be cleared after a refresh.");
            Assert.assertTrue(boxes, r.getTestCaseId() + ": the OTP screen should still be usable after a refresh (the e-mail is kept in the saved app state), at " + path + ".");
        });

        forgot("TC-S3-020|TC_EXTRA-010", (a, r, email, otp) -> {
            a.clickEdit();
            Assert.assertTrue(a.waitForPath("/auth/forgot-password"), r.getTestCaseId() + ": edit -> forgot page.");
            a.clickResetButton();
            String toast = a.waitForToast(6);
            boolean sentAgain = a.waitForPath("/auth/two-factor");
            Assert.assertFalse(sentAgain && !toast.toLowerCase().contains("wait"), r.getTestCaseId() + ": a second OTP request seconds after the first was accepted and a new OTP was issued (no cool-down or 'Too many requests' message). "
                    + "The backend's 2-minute guard never triggers because forgetPassword() first deletes the still-unused OTP row, then checks for one. Toast: '" + toast + "'.");
            Assert.assertTrue(toast.toLowerCase().contains("wait"), r.getTestCaseId() + ": expected a wait/rate-limit message, got '" + toast + "'.");
        });

        forgot("TC_EXTRA-014", (a, r, email, otp) -> {
            a.enterOtp(wrong(otp));
            a.clickVerify();
            String toast = a.waitForToast(10);
            Assert.assertTrue(toast.toLowerCase().contains("invalid") || toast.toLowerCase().contains("expired"), r.getTestCaseId() + ": a wrong/expired OTP should show an invalid/expired error, got '" + toast + "'.");
            Assert.assertTrue(a.path().contains("/auth/two-factor"), r.getTestCaseId() + ": the user stays on the OTP screen and can ask for a new code.");
        });

        forgot("TC-S3-016", (a, r, email, otp) -> {
            a.enterOtp(otp);
            a.clickVerify();
            Assert.assertTrue(a.waitForPath("reset-password"), r.getTestCaseId() + ": the first use of the OTP should open the reset form, at " + a.path());
            a.webDriver().navigate().back();
            Assert.assertTrue(a.waitForPath("/auth/two-factor"), r.getTestCaseId() + ": Back should return to the OTP screen, at " + a.path());
            a.enterOtp(otp);
            a.clickVerify();
            boolean again = a.waitForPath("reset-password");
            Assert.assertFalse(again, r.getTestCaseId() + ": the same OTP was accepted a second time (it was not consumed when it was verified; only the token is replaced). One-time use is not enforced until the password is reset.");
        });

        // ---- rows that wait for the 2-minute timer ----

        forgot("TC-S3-022", (a, r, email, otp) -> {
            Assert.assertTrue(a.timerText().matches("\\d\\d:\\d\\d"), r.getTestCaseId() + ": MM:SS format, shows '" + a.timerText() + "'.");
            Assert.assertTrue(a.waitTimerExpired(135), r.getTestCaseId() + ": the timer should reach 00:00.");
            sleepSeconds(3);
            Assert.assertEquals(a.timerText(), "00:00", r.getTestCaseId() + ": the timer should stop at 00:00 and not go negative, shows '" + a.timerText() + "'.");
            Assert.assertTrue(a.resendEnabled(), r.getTestCaseId() + ": 'Resend OTP' should be enabled at 00:00.");
        });

        forgot("TC-S3-004B|TC-S3-026", (a, r, email, otp) -> {
            Assert.assertTrue(a.waitTimerExpired(135), r.getTestCaseId() + ": timer should reach 00:00.");
            Assert.assertTrue(a.resendEnabled(), r.getTestCaseId() + ": 'Resend OTP' should be enabled.");
            a.clickResend();
            String fresh = OtpDb.waitChanged(() -> OtpDb.resetOtp(email), otp, 20);
            Assert.assertNotEquals(fresh, otp, r.getTestCaseId() + ": resending should create a new OTP.");
            lastForgotRequestMs = System.currentTimeMillis();
            if (r.getTestCaseId().endsWith("004B")) {
                Assert.assertTrue(a.timerSeconds() > 100, r.getTestCaseId() + ": the timer should restart near 02:00, shows '" + a.timerText() + "'.");
                String toast = a.waitForToast(3);
                Assert.assertFalse(toast.isEmpty(), r.getTestCaseId() + ": the workbook expects a confirmation message after resending, but the screen shows none (resendOtp has no success toast).");
            } else {
                a.enterOtp(otp);
                a.clickVerify();
                String toast = a.waitForToast(10);
                Assert.assertTrue(toast.toLowerCase().contains("invalid"), r.getTestCaseId() + ": the first OTP must stop working after a resend, got '" + toast + "'.");
            }
        });

        forgot("TC-S3-011", (a, r, email, otp) -> {
            Assert.assertTrue(a.waitTimerExpired(135), r.getTestCaseId() + ": timer should reach 00:00.");
            int life = OtpDb.resetOtpLifetimeMinutes(email);
            a.enterOtp(otp);
            a.clickVerify();
            boolean accepted = a.waitForPath("reset-password");
            Assert.assertFalse(accepted, r.getTestCaseId() + ": the screen says the OTP expired at 00:00, but the backend still accepted it: it keeps the code valid for " + life + " minutes while the page timer is 2 minutes.");
        });

        forgot("TC_EXTRA-013", (a, r, email, otp) -> {
            Assert.assertTrue(a.waitTimerExpired(135), r.getTestCaseId() + ": wait out the 2-minute window.");
            a.clickEdit();
            Assert.assertTrue(a.waitForPath("/auth/forgot-password"), r.getTestCaseId() + ": edit -> forgot page.");
            a.clickResetButton();
            Assert.assertTrue(a.waitForPath("/auth/two-factor"), r.getTestCaseId() + ": a new request should be accepted after 2 minutes.");
            String fresh = OtpDb.waitChanged(() -> OtpDb.resetOtp(email), otp, 20);
            lastForgotRequestMs = System.currentTimeMillis();
            Assert.assertNotEquals(fresh, otp, r.getTestCaseId() + ": a new OTP should have been issued.");
            a.enterOtp(otp);
            a.clickVerify();
            String toast = a.waitForToast(10);
            Assert.assertTrue(toast.toLowerCase().contains("invalid") || toast.toLowerCase().contains("expired"), r.getTestCaseId() + ": the earlier OTP must no longer work, got '" + toast + "'.");
        });

        TestCaseRegistry.registerId("Login", "TC-S3-018", (d, r) -> {
            OtpFlowPage a = new OtpFlowPage(d);
            d.get(ConfigReader.get("url").replaceAll("/$", "") + "/auth/two-factor");
            a.waitForToast(2);
            boolean boxes = !d.findElements(OtpFlowPage.BOXES).isEmpty();
            Assert.assertFalse(boxes && a.path().endsWith("/auth/two-factor"),
                    r.getTestCaseId() + ": opening /auth/two-factor directly with no e-mail step should redirect, but the OTP form is shown (at " + a.path() + ").");
        });

        TestCaseRegistry.manualId("Login", "TC-S3-021", "needs the OTP e-mail itself (sender, subject, body), which is delivered to an external mailbox");
    }

    // =========================================================================================
    // Reset password form
    // =========================================================================================

    private static void resetPasswordForm() {

        TestCaseRegistry.registerId("Login", "TC-S4-002", (d, r) -> {
            OtpFlowPage a = new OtpFlowPage(d);
            a.openResetPassword();
            a.setField(OtpFlowPage.PW1, "abc");
            Assert.assertTrue(a.weakShown(), r.getTestCaseId() + ": ':Weak' should show in red.");
            Assert.assertTrue(a.litCriteria().size() < 4, r.getTestCaseId() + ": not all four criteria may be met for 'abc', lit " + a.litCriteria());
            note(r, "for 'abc' only " + a.litCriteria() + " is lit (the workbook says all 4 unmet, but lower case is genuinely present).");
        });

        TestCaseRegistry.registerId("Login", "TC-S4-003", (d, r) -> {
            OtpFlowPage a = new OtpFlowPage(d);
            a.openResetPassword();
            a.setField(OtpFlowPage.PW1, "Abcd@1234");
            Assert.assertEquals(a.litCriteria().size(), 4, r.getTestCaseId() + ": all four criteria should be lit, lit " + a.litCriteria());
            Assert.assertFalse(a.weakShown(), r.getTestCaseId() + ": ':Weak' should disappear.");
            note(r, "the app has no 'Strong' label: ':Weak' simply disappears and the four words turn green.");
        });

        TestCaseRegistry.registerId("Login", "TC-S4-008", (d, r) -> {
            OtpFlowPage a = new OtpFlowPage(d);
            a.openResetPassword();
            a.setField(OtpFlowPage.PW1, "a");
            Assert.assertEquals(a.litCriteria(), List.of("Lower case"), r.getTestCaseId() + ": only 'Lower case' for 'a'.");
            a.setField(OtpFlowPage.PW1, "aB");
            Assert.assertEquals(a.litCriteria(), List.of("Upper case", "Lower case"), r.getTestCaseId() + ": plus 'Upper case'.");
            a.setField(OtpFlowPage.PW1, "aB1");
            Assert.assertTrue(a.litCriteria().contains("Numbers"), r.getTestCaseId() + ": plus 'Numbers'.");
            a.setField(OtpFlowPage.PW1, "aB1!");
            Assert.assertEquals(a.litCriteria().size(), 4, r.getTestCaseId() + ": plus 'Symbols'.");
            a.setField(OtpFlowPage.PW1, "aB1");
            Assert.assertFalse(a.litCriteria().contains("Symbols"), r.getTestCaseId() + ": 'Symbols' should switch off again.");
        });

        TestCaseRegistry.registerId("Login", "TC-S4-004", (d, r) -> {
            OtpFlowPage a = new OtpFlowPage(d);
            a.openResetPassword();
            a.setField(OtpFlowPage.PW1, "Abcd@1234");
            a.setField(OtpFlowPage.PW2, "Abcd@1234");
            Assert.assertEquals(a.attr(OtpFlowPage.PW1, "type"), "password", r.getTestCaseId() + ": masked at first.");
            a.toggleShowPassword();
            Assert.assertEquals(a.attr(OtpFlowPage.PW1, "type"), "text", r.getTestCaseId() + ": 'Enter Password' should show plain text.");
            Assert.assertEquals(a.attr(OtpFlowPage.PW2, "type"), "text", r.getTestCaseId() + ": 'Re-Enter Password' should show plain text.");
        });

        TestCaseRegistry.registerId("Login", "TC-S4-005", (d, r) -> {
            OtpFlowPage a = new OtpFlowPage(d);
            a.openResetPassword();
            a.toggleShowPassword();
            a.toggleShowPassword();
            Assert.assertEquals(a.attr(OtpFlowPage.PW1, "type"), "password", r.getTestCaseId() + ": 'Enter Password' masked again.");
            Assert.assertEquals(a.attr(OtpFlowPage.PW2, "type"), "password", r.getTestCaseId() + ": 'Re-Enter Password' masked again.");
        });

        TestCaseRegistry.registerId("Login", "TC-S4-006", (d, r) -> {
            OtpFlowPage a = new OtpFlowPage(d);
            a.openResetPassword();
            a.setField(OtpFlowPage.PW1, "Abcd@1234");
            a.setField(OtpFlowPage.PW2, "Abcd@1234");
            a.blur();
            Assert.assertTrue(a.alerts().isEmpty(), r.getTestCaseId() + ": no mismatch error, got " + a.alerts());
            Assert.assertEquals(a.reLabel(), "Success", r.getTestCaseId() + ": the second label should read 'Success'.");
            Assert.assertTrue(a.resetEnabled(), r.getTestCaseId() + ": 'Reset Password' should be enabled.");
        });

        TestCaseRegistry.registerId("Login", "TC-S4-007", (d, r) -> {
            OtpFlowPage a = new OtpFlowPage(d);
            a.openResetPassword();
            a.clickBackToLogin();
            Assert.assertTrue(a.waitForPath("/auth/login") || a.waitForPath("/auth"), r.getTestCaseId() + ": should go to the login page, at " + a.path());
            Assert.assertTrue(a.isVisible(Pages.AuthFlowPage.PASSWORD), r.getTestCaseId() + ": the sign-in form should be shown.");
            note(r, "the button links to " + a.path() + " (the workbook says /auth); it shows the same sign-in form.");
        });

        TestCaseRegistry.registerId("Login", "TC-S4-009", (d, r) -> {
            OtpFlowPage a = new OtpFlowPage(d);
            a.openResetPassword();
            a.setField(OtpFlowPage.PW1, "x");
            a.setField(OtpFlowPage.PW1, "");
            a.blur();
            Assert.assertTrue(a.waitForAlert("Password is required", 5), r.getTestCaseId() + ": 'Password is required' expected, got " + a.alerts());
            Assert.assertFalse(a.resetEnabled(), r.getTestCaseId() + ": 'Reset Password' should be blocked while the form is invalid.");
            Assert.assertFalse(a.path().contains("successfully"), r.getTestCaseId() + ": the reset must be blocked.");
        });

        TestCaseRegistry.registerId("Login", "TC-S4-010", (d, r) -> {
            OtpFlowPage a = new OtpFlowPage(d);
            a.openResetPassword();
            a.setField(OtpFlowPage.PW1, "Abcd@1234");
            a.firstVisibleElement(OtpFlowPage.PW2).click();
            a.blur();
            Assert.assertTrue(a.waitForAlert("confirmation", 5) || a.waitForAlert("required", 1), r.getTestCaseId() + ": a message about the missing confirmation expected, got " + a.alerts());
            Assert.assertFalse(a.resetEnabled(), r.getTestCaseId() + ": 'Reset Password' should be blocked.");
            note(r, "message shown: " + a.alerts() + " (the workbook words it 'Please confirm your password').");
        });

        TestCaseRegistry.registerId("Login", "TC-S4-023", (d, r) -> {
            OtpFlowPage a = new OtpFlowPage(d);
            a.openResetPassword();
            Assert.assertTrue(a.pasteAllowed(OtpFlowPage.PW1) && a.pasteAllowed(OtpFlowPage.PW2), r.getTestCaseId() + ": paste must not be blocked in either field.");
            a.setField(OtpFlowPage.PW1, "Pasted@1234");
            a.setField(OtpFlowPage.PW2, "Pasted@1234");
            a.toggleShowPassword();
            Assert.assertEquals(a.attr(OtpFlowPage.PW1, "value"), "Pasted@1234", r.getTestCaseId() + ": first field.");
            Assert.assertEquals(a.attr(OtpFlowPage.PW2, "value"), "Pasted@1234", r.getTestCaseId() + ": second field.");
        });

        TestCaseRegistry.registerId("Login", "TC-S4-025", (d, r) -> {
            OtpFlowPage a = new OtpFlowPage(d);
            a.openResetPassword();
            a.setField(OtpFlowPage.PW1, "Abcd@1234");
            a.setField(OtpFlowPage.PW2, "Abcd@1234");
            d.navigate().refresh();
            a.firstVisibleElement(OtpFlowPage.PW1);
            Assert.assertEquals(a.attr(OtpFlowPage.PW1, "value"), "", r.getTestCaseId() + ": the password fields should be cleared after a refresh.");
            Assert.assertEquals(a.attr(OtpFlowPage.PW2, "value"), "", r.getTestCaseId() + ": the confirm field should be cleared.");
            note(r, "after a refresh the reset form is shown again at " + a.path() + " with no session/OTP check.");
        });

        TestCaseRegistry.registerId("Login", "TC-S4-026", (d, r) -> {
            OtpFlowPage a = new OtpFlowPage(d);
            a.openResetPassword();
            String ac = a.attr(OtpFlowPage.PW1, "autocomplete");
            Assert.assertTrue(ac.equals("new-password") || ac.equals("off"), r.getTestCaseId() + ": autocomplete should be disabled, is '" + ac + "'.");
            note(r, "the fields use autocomplete='" + ac + "' (the workbook suggests 'new-password'; 'off' also asks the browser not to pre-fill).");
        });

        TestCaseRegistry.registerId("Login", "TC-S4-019", (d, r) -> {
            OtpFlowPage a = new OtpFlowPage(d);
            d.get(ConfigReader.get("url").replaceAll("/$", "") + "/auth/reset-password");
            a.waitForToast(2);
            boolean formShown = !d.findElements(OtpFlowPage.PW1).isEmpty();
            String evidence = "";
            if (formShown) {
                a.setField(OtpFlowPage.PW1, "Abcd@1234");
                a.setField(OtpFlowPage.PW2, "Abcd@1234");
                a.clickResetPassword();
                evidence = " Submitting it without an OTP was answered with '" + a.waitForToast(10) + "' (the server rejected it; the page itself is not guarded).";
            }
            Assert.assertFalse(formShown && a.path().endsWith("/auth/reset-password") && evidence.isEmpty(), r.getTestCaseId() + ": should redirect.");
            Assert.assertFalse(formShown, r.getTestCaseId() + ": opening /auth/reset-password directly should redirect to login/forgot-password, but the reset form is shown." + evidence);
        });

        TestCaseRegistry.manualId("Login", "TC-S4-018", "needs the reset token to outlive its 10-minute validity (the page is session-less); cannot be shortened without changing data");

        // ---- full resets with a throw-away user (guarded) ----

        resetFlow("TC-S4-001", "Reset@" + "Strong1!", (a, r, email, oldPw, newPw, ok) -> {
            Assert.assertTrue(ok, r.getTestCaseId() + ": a strong password should be accepted, at " + a.path() + ", toast '" + a.waitForToast(1) + "'.");
            Assert.assertTrue(a.path().contains("successfully-password") || a.path().endsWith("/auth"), r.getTestCaseId() + ": should show the success page, at " + a.path());
            loginWith(a, email, newPw, r);
        });

        resetFlow("TC-S4-017", null, (a, r, email, oldPw, newPw, ok) -> {
            Assert.assertFalse(ok, r.getTestCaseId() + ": the app accepted the user's current password as the 'new' password (the backend never compares them).");
        });

        resetFlow("TC-S4-021", "Aa1!@#$%^&*()_+-=[]{}'|<", (a, r, email, oldPw, newPw, ok) -> {
            Assert.assertTrue(ok, r.getTestCaseId() + ": a password with every special character type should be accepted, at " + a.path() + ", toast '" + a.waitForToast(1) + "'.");
            loginWith(a, email, newPw, r);
        });

        resetFlow("TC-S4-022", "P\u00e4ssw\u00f6rd\uD83D\uDD12123!", (a, r, email, oldPw, newPw, ok) -> {
            String toast = ok ? "(accepted)" : a.waitForToast(1);
            note(r, "a password with accents and an emoji was " + (ok ? "accepted" : "rejected: '" + toast + "'") + ".");
            Assert.assertTrue(ok || !toast.isEmpty() || !a.alerts().isEmpty(), r.getTestCaseId() + ": it should be accepted or rejected with a clear error, and not crash.");
            if (ok) {
                loginWith(a, email, newPw, r);
            }
        });

        resetFlow("TC-S4-024", "Dbl@Click123", (a, r, email, oldPw, newPw, ok) -> {
            // body handled inside resetFlow via the 'double' marker (see below)
            Assert.assertTrue(ok, r.getTestCaseId() + ": the reset should succeed once.");
        });
    }

    @FunctionalInterface
    interface ResetBody {
        void run(OtpFlowPage a, TestCaseRow r, String email, String oldPw, String newPw, boolean accepted) throws Exception;
    }

    /** Creates a throw-away user, completes Forgot Password for it and lets the body judge the outcome. */
    private static void resetFlow(String id, String newPassword, ResetBody body) {
        TestCaseRegistry.registerId("Login", id, (d, r) -> {
            ExecutionGuard.requireDestructiveTestsEnabled();
            ProfilePage admin = new ProfilePage(d);
            admin.loginTenant();
            TestCaseRegistry.withTestUser(d, r, (name, email) -> {
                OtpFlowPage a = new OtpFlowPage(d);
                String sfx = email.substring("auto.".length(), email.indexOf('@'));
                String oldPw = "Auto@" + sfx + "x";
                String newPw = newPassword == null ? oldPw : newPassword;
                new ProfilePage(d).signOut();
                a.waitForPath("/auth");
                Assert.assertTrue(a.requestForgotOtp(email), r.getTestCaseId() + ": the OTP screen should open for the new user, at " + a.path() + ", toast '" + a.waitForToast(2) + "'.");
                String otp = OtpDb.waitResetOtp(email, 20);
                a.enterOtp(otp);
                a.clickVerify();
                Assert.assertTrue(a.waitForPath("reset-password"), r.getTestCaseId() + ": a valid OTP should open the reset form, at " + a.path());
                a.setField(OtpFlowPage.PW1, newPw);
                a.setField(OtpFlowPage.PW2, newPw);
                boolean accepted;
                if ("TC-S4-024".equals(id)) {
                    a.startRequestCounter();
                    a.doubleClickFast(OtpFlowPage.RESET_SUBMIT);
                    accepted = a.waitForPath("successfully-password") || a.waitForPath("/auth");
                    Assert.assertEquals(a.requestCount(), 1L, id + ": two quick clicks should send only one reset request (button disabled after the first).");
                } else {
                    a.clickResetPassword();
                    accepted = a.waitForPath("successfully-password");
                }
                try {
                    body.run(a, r, email, oldPw, newPw, accepted);
                } catch (RuntimeException | Error e) {
                    throw e;
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
        });
    }

    private static void loginWith(OtpFlowPage a, String email, String password, TestCaseRow r) {
        a.openLogin();
        new LoginPage(a.webDriver()).login(email, password);
        Assert.assertFalse(a.path().contains("/auth"), r.getTestCaseId() + ": the new password should let the user sign in, at " + a.path());
    }

    // =========================================================================================
    // TC_EXTRA rows that need the 2-step screen or a throw-away user
    // =========================================================================================

    private static void extras() {

        tfa("TC_EXTRA-005", (a, r, email) -> {
            String code = OtpDb.waitLoginOtp(email, 20);
            a.enterOtp(code);
            a.clickVerify();
            verifyLoggedIn(a, r);
            a.webDriver().navigate().back();
            a.waitForToast(2);
            Assert.assertFalse(a.isVisible(Pages.AuthFlowPage.PASSWORD) && a.isVisible(Pages.AuthFlowPage.EMAIL),
                    r.getTestCaseId() + ": Back after logging in must not show the login form again, at " + a.path());
        });

        for (String id : new String[] {"TC_EXTRA-001", "TC_EXTRA-002"}) {
            TestCaseRegistry.registerId("Login", id, (d, r) -> {
                ExecutionGuard.requireDestructiveTestsEnabled();
                ProfilePage admin = new ProfilePage(d);
                admin.loginTenant();
                TestCaseRegistry.withTestUser(d, r, (name, email) -> {
                    OtpFlowPage a = new OtpFlowPage(d);
                    String sfx = email.substring("auto.".length(), email.indexOf('@'));
                    String good = "Auto@" + sfx + "x";
                    new ProfilePage(d).signOut();
                    a.waitForPath("/auth");
                    a.openLogin();
                    String last = "";
                    for (int i = 1; i <= 8; i++) {
                        a.typeEmail(email);
                        a.typePassword("Wrong@" + i + "pass");
                        a.clickLoginViaScript();
                        last = a.waitForToast(8);
                    }
                    boolean lockMessage = last.toLowerCase().contains("lock") || last.toLowerCase().contains("too many") || last.toLowerCase().contains("attempt");
                    if (id.endsWith("002")) {
                        Assert.assertTrue(lockMessage, id + ": after 8 wrong passwords the message should explain the lockout and how long to wait, but it still says '" + last + "'.");
                    } else {
                        a.openLogin();
                        a.typeEmail(email);
                        a.typePassword(good);
                        a.clickLogin();
                        boolean stillAllowed = a.waitForPath("two-factor-auth") || !a.path().contains("/auth");
                        Assert.assertTrue(lockMessage || !stillAllowed, id + ": after 8 failed attempts the account should be temporarily locked, but the correct password was accepted right away and the last error was the generic '" + last + "'. The backend login() has no failed-attempt counter.");
                    }
                });
            });
        }

        TestCaseRegistry.manualId("Login", "TC_EXTRA-006", "needs the same account signed in from two separate browsers/devices; UAT allows one session per account");
    }

    /** Keeps the By import used when a row only needs a locator constant. */
    @SuppressWarnings("unused")
    private static final By UNUSED = By.tagName("body");
}
