package utilities;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Base64;
import java.util.List;

import javax.imageio.ImageIO;

import org.openqa.selenium.By;
import org.testng.Assert;

import Pages.ProfilePage;

/**
 * Login-sheet rows TC-PR-001..067: the header user menu, My Profile ({@code /profile}) and Sign Out.
 *
 * <p>Read-only rows (menu, validation messages, previews that are never saved, layout, sign-out and
 * sign-in again) run by default. Rows that SAVE the Profile form change the shared test account, so
 * they need {@code -Drun.destructive.tests=true}; each one restores the original name, bank and tax
 * values afterwards. Image rows only preview the picture and never press Update, because the old
 * avatar cannot be restored. Rows that need a second user, a real outage or an INACTIVE account stay
 * manual with the reason in the skip message.
 */
final class ProfileRowActions {

    private ProfileRowActions() {
    }

    @FunctionalInterface
    interface Body {
        void run(ProfilePage p, TestCaseRow r) throws Exception;
    }

    /** Signed-in row that starts on /profile. */
    private static void onProfile(String ids, Body body) {
        for (String id : ids.split("\\|")) {
            TestCaseRegistry.registerId("Login", id.trim(), (d, r) -> {
                ProfilePage p = new ProfilePage(d);
                p.loginTenant();
                p.openProfileUrl();
                body.run(p, r);
            });
        }
    }

    /** Signed-in row that starts on the landing page. */
    private static void signedIn(String ids, Body body) {
        for (String id : ids.split("\\|")) {
            TestCaseRegistry.registerId("Login", id.trim(), (d, r) -> {
                ProfilePage p = new ProfilePage(d);
                p.loginTenant();
                body.run(p, r);
            });
        }
    }

    /** Data-changing row: signs in, remembers name/bank/tax, runs, then puts them back. */
    private static void saving(String ids, Body body) {
        for (String id : ids.split("\\|")) {
            TestCaseRegistry.registerId("Login", id.trim(), (d, r) -> {
                ExecutionGuard.requireDestructiveTestsEnabled();
                ProfilePage p = new ProfilePage(d);
                p.loginTenant();
                p.openProfileUrl();
                String name = p.value(ProfilePage.NAME);
                String bank = p.value(ProfilePage.BANK);
                String tax = p.value(ProfilePage.TAX);
                try {
                    body.run(p, r);
                } finally {
                    try {
                        p.openProfileUrl();
                        p.set(ProfilePage.NAME, name);
                        p.set(ProfilePage.BANK, bank);
                        p.set(ProfilePage.TAX, tax);
                        p.clickUpdate();
                        p.waitForToast(8);
                    } catch (RuntimeException e) {
                        System.out.println("  [CLEANUP] could not restore the profile (name='" + name + "', bank='" + bank + "', tax='" + tax + "'): " + e.getMessage());
                    }
                }
            });
        }
    }

    private static void note(TestCaseRow r, String text) {
        System.out.println("  [NOTE] " + r.getTestCaseId() + ": " + text);
    }

    private static String rep(char c, int n) {
        return String.valueOf(c).repeat(n);
    }

    private static File imageFile(String format, String ext) throws IOException {
        BufferedImage img = new BufferedImage(60, 60, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < 60; x++) {
            for (int y = 0; y < 60; y++) {
                img.setRGB(x, y, (x * 4) << 16 | (y * 4) << 8 | 120);
            }
        }
        File f = File.createTempFile("auto-profile-", "." + ext);
        f.deleteOnExit();
        ImageIO.write(img, format, f);
        return f;
    }

    private static File bytesFile(String ext, byte[] data) throws IOException {
        File f = File.createTempFile("auto-profile-", "." + ext);
        f.deleteOnExit();
        Files.write(f.toPath(), data);
        return f;
    }

    static void registerAll() {

        // ---------------- header menu / navigation ----------------

        signedIn("TC-PR-001", (p, r) -> {
            p.openMenu();
            Assert.assertTrue(p.menuVisible(), r.getTestCaseId() + ": the dropdown should open.");
            Assert.assertTrue(p.bodyText().contains("My Profile") && p.bodyText().contains("Sign Out"), r.getTestCaseId() + ": 'My Profile' and 'Sign Out' should be listed.");
        });

        signedIn("TC-PR-002", (p, r) -> {
            p.goToProfileViaMenu();
            Assert.assertTrue(p.path().endsWith("/profile"), r.getTestCaseId() + ": should be on /profile, at " + p.path());
        });

        onProfile("TC-PR-003", (p, r) -> {
            Assert.assertTrue(p.path().endsWith("/profile"), r.getTestCaseId() + ": /profile should open directly, at " + p.path());
            Assert.assertTrue(p.bodyText().contains("Personal info"), r.getTestCaseId() + ": the Personal info tab should be shown.");
        });

        TestCaseRegistry.registerId("Login", "TC-PR-004", (d, r) -> {
            ProfilePage p = new ProfilePage(d);
            p.openUrl("/profile");
            Assert.assertTrue(p.waitForPath("/auth"), r.getTestCaseId() + ": a signed-out user should be sent to the login page, at " + p.path());
            Assert.assertTrue(p.onSignInForm(), r.getTestCaseId() + ": the sign-in form should be shown.");
        });

        signedIn("TC-PR-005", (p, r) -> {
            String before = p.path();
            p.goToProfileViaMenu();
            p.clickBackArrow();
            Assert.assertTrue(!p.path().endsWith("/profile") || p.waitForPath(before), r.getTestCaseId() + ": the back arrow should leave /profile, at " + p.path());
            Assert.assertFalse(p.path().endsWith("/profile"), r.getTestCaseId() + ": still on /profile.");
        });

        signedIn("TC-PR-006", (p, r) -> {
            p.openMenu();
            p.clickPageBody();
            Assert.assertTrue(p.waitMenuClosed(), r.getTestCaseId() + ": the dropdown should close when clicking elsewhere.");
        });

        signedIn("TC-PR-064", (p, r) -> {
            for (String page : new String[] {"/dashboard", "/users", "/teams"}) {
                p.openUrl(page);
                p.waitForPath(page);
                p.goToProfileViaMenu();
                Assert.assertTrue(p.path().endsWith("/profile"), r.getTestCaseId() + ": 'My Profile' from " + page + " should open /profile, at " + p.path());
            }
        });

        // ---------------- image area (previews only, nothing is saved) ----------------

        onProfile("TC-PR-007", (p, r) -> Assert.assertTrue(p.uploadAreaVisible(), r.getTestCaseId() + ": the upload area with its two texts should be visible."));

        TestCaseRegistry.manualId("Login", "TC-PR-008", "opens the operating system's file picker, which Selenium cannot see; the file input itself is exercised by TC-PR-009/010");

        onProfile("TC-PR-009|TC-PR-010", (p, r) -> {
            boolean png = r.getTestCaseId().endsWith("009");
            p.chooseFile(imageFile(png ? "png" : "jpg", png ? "png" : "jpg").getAbsolutePath());
            Assert.assertTrue(p.previewShown(), r.getTestCaseId() + ": a preview of the chosen image should appear (not saved; Update is not pressed).");
        });

        onProfile("TC-PR-011", (p, r) -> {
            File pdf = bytesFile("pdf", "%PDF-1.4 test".getBytes(StandardCharsets.UTF_8));
            p.chooseFile(pdf.getAbsolutePath());
            Assert.assertTrue(p.noPreviewAfterWait(), r.getTestCaseId() + ": a PDF should be rejected (no preview).");
            File gif = imageFile("gif", "gif");
            p.chooseFile(gif.getAbsolutePath());
            Assert.assertTrue(p.noPreviewAfterWait(), r.getTestCaseId() + ": a GIF should be rejected (no preview).");
            note(r, "the PDF and the GIF were silently ignored (no error message is shown). The dropzone's accept list also includes .webp and .html, so WEBP is accepted although the workbook lists it as invalid.");
        });

        onProfile("TC-PR-012", (p, r) -> {
            String b64 = Base64.getEncoder().encodeToString(Files.readAllBytes(imageFile("png", "png").toPath()));
            p.dropFile(b64, "dropped.png", "image/png");
            Assert.assertTrue(p.previewShown(), r.getTestCaseId() + ": the dropped image should show as a preview.");
        });

        onProfile("TC-PR-013", (p, r) -> {
            p.dropFile(Base64.getEncoder().encodeToString("%PDF-1.4 test".getBytes(StandardCharsets.UTF_8)), "dropped.pdf", "application/pdf");
            Assert.assertTrue(p.noPreviewAfterWait(), r.getTestCaseId() + ": a dropped PDF should be rejected (no preview).");
        });

        onProfile("TC-PR-014", (p, r) -> {
            p.chooseFile(imageFile("png", "png").getAbsolutePath());
            Assert.assertTrue(p.previewShown(), r.getTestCaseId() + ": preview first.");
            p.clickTrash();
            Assert.assertTrue(p.noPreviewAfterWait(), r.getTestCaseId() + ": the bin icon should remove the preview.");
        });

        TestCaseRegistry.manualId("Login", "TC-PR-015", "saving an empty avatar overwrites the shared account's current image and it cannot be restored");

        onProfile("TC-PR-016", (p, r) -> {
            p.chooseFile(imageFile("png", "png").getAbsolutePath());
            Assert.assertTrue(p.previewShown(), r.getTestCaseId() + ": preview first.");
            p.openProfileUrl();
            Assert.assertTrue(p.noPreviewAfterWait(), r.getTestCaseId() + ": an image that was not saved with Update must be gone after reloading.");
        });

        onProfile("TC-PR-017", (p, r) -> {
            p.chooseFile(bytesFile("png", new byte[5 * 1024 * 1024 + 1024]).getAbsolutePath());
            boolean none = p.noPreviewAfterWait();
            Assert.assertTrue(none, r.getTestCaseId() + ": a file over 4 MB must not be accepted.");
            Assert.assertTrue(p.errors().stream().anyMatch(e -> e.toLowerCase().contains("size") || e.toLowerCase().contains("mb")) || !p.waitForToast(1).isEmpty(),
                    r.getTestCaseId() + ": the workbook expects a size error message, but the 5 MB file was dropped silently with no message (handleDrop only checks size <= 4 MB and has an empty else branch).");
        });

        TestCaseRegistry.manualId("Login", "TC-PR-018", "replacing an image needs an existing saved avatar and saving would overwrite it permanently");

        onProfile("TC-PR-065", (p, r) -> {
            p.chooseFile(bytesFile("png", "this is not a png".getBytes(StandardCharsets.UTF_8)).getAbsolutePath());
            note(r, "a corrupted .png is accepted for preview by the browser (extension check only); the page must stay usable.");
            Assert.assertTrue(p.errors().isEmpty() && p.updateEnabled(), r.getTestCaseId() + ": the page must not break, errors " + p.errors());
            Assert.assertTrue(p.value(ProfilePage.NAME).length() > 0, r.getTestCaseId() + ": the form must still be filled in.");
        });

        // ---------------- name / email / status ----------------

        onProfile("TC-PR-019", (p, r) -> {
            String shown = p.value(ProfilePage.NAME);
            Assert.assertFalse(shown.isBlank(), r.getTestCaseId() + ": Name should be pre-filled.");
            p.openMenu();
            Assert.assertTrue(p.bodyText().contains(shown), r.getTestCaseId() + ": the Name '" + shown + "' should match the name shown in the header menu.");
        });

        onProfile("TC-PR-020", (p, r) -> {
            p.set(ProfilePage.NAME, "Auto Edited Name");
            Assert.assertEquals(p.value(ProfilePage.NAME), "Auto Edited Name", r.getTestCaseId() + ": the field should accept a new value (not saved).");
        });

        onProfile("TC-PR-022|TC-PR-046", (p, r) -> {
            p.set(ProfilePage.NAME, "");
            p.startRequestCounter();
            p.clickUpdate();
            Assert.assertTrue(p.waitForError("Name is required"), r.getTestCaseId() + ": 'Name is required.' expected, got " + p.errors());
            Assert.assertEquals(p.requestCount(), 0L, r.getTestCaseId() + ": no API call may be made while the Name is empty.");
        });

        onProfile("TC-PR-023", (p, r) -> Assert.assertTrue(p.nameHasAsterisk(), r.getTestCaseId() + ": the Name label should carry the required asterisk."));

        onProfile("TC-PR-028|TC-PR-029", (p, r) -> {
            Assert.assertEquals(p.readOnlyTag("Email"), "span", r.getTestCaseId() + ": the e-mail should be plain text, not an input.");
            Assert.assertTrue(p.readOnlyValue("Email").equalsIgnoreCase(ConfigReader.get("username")), r.getTestCaseId() + ": e-mail should be the account's, got '" + p.readOnlyValue("Email") + "'.");
            Assert.assertTrue(p.driver().findElements(By.xpath("//label[normalize-space()='Email']/following-sibling::*[1]//i")).isEmpty(), r.getTestCaseId() + ": no edit icon next to the e-mail.");
        });

        onProfile("TC-PR-030", (p, r) -> {
            Assert.assertEquals(p.readOnlyTag("Status"), "span", r.getTestCaseId() + ": the status should be plain text, not an input.");
            Assert.assertEquals(p.readOnlyValue("Status").toUpperCase(), "ACTIVE", r.getTestCaseId() + ": the logged-in account should show ACTIVE.");
        });

        TestCaseRegistry.manualId("Login", "TC-PR-031", "an INACTIVE user cannot sign in, so the Profile page cannot be opened for one");

        saving("TC-PR-032", (p, r) -> {
            String real = p.readOnlyValue("Email");
            p.setDomText(By.xpath("//label[normalize-space()='Email']/following-sibling::*[1]"), "hacker@evil.test");
            p.clickUpdate();
            p.waitForToast(8);
            p.openProfileUrl();
            Assert.assertEquals(p.readOnlyValue("Email"), real, r.getTestCaseId() + ": editing the e-mail in the DOM must not change the stored e-mail.");
        });

        // ---------------- bank / tax details ----------------

        onProfile("TC-PR-033|TC-PR-036", (p, r) -> {
            By f = r.getTestCaseId().endsWith("033") ? ProfilePage.BANK : ProfilePage.TAX;
            p.set(f, "Auto edit 123");
            Assert.assertEquals(p.value(f), "Auto edit 123", r.getTestCaseId() + ": the field should be editable.");
        });

        onProfile("TC-PR-040", (p, r) -> {
            p.set(ProfilePage.BANK, rep('b', 300));
            p.set(ProfilePage.TAX, rep('t', 300));
            p.clickUpdate();
            Assert.assertTrue(p.waitForError("Bank Details should be maximum of 256"), r.getTestCaseId() + ": Bank limit message expected, got " + p.errors());
            Assert.assertTrue(p.errors().stream().anyMatch(e -> e.contains("Tax Details should be maximum of 256")), r.getTestCaseId() + ": Tax limit message expected, got " + p.errors());
        });

        onProfile("TC-PR-042", (p, r) -> {
            Assert.assertTrue(p.updateEnabled(), r.getTestCaseId() + ": 'Update' should be enabled.");
            Assert.assertEquals(p.updateText(), "Update", r.getTestCaseId() + ": button label.");
        });

        // ---------------- saving rows (need -Drun.destructive.tests=true; restore afterwards) ----------------

        saving("TC-PR-021|TC-PR-027", (p, r) -> {
            String n = "Auto Name " + (System.currentTimeMillis() % 100000);
            p.set(ProfilePage.NAME, n);
            p.clickUpdate();
            String toast = p.waitForToast(8);
            Assert.assertFalse(toast.isEmpty(), r.getTestCaseId() + ": a success toast should appear after saving.");
            p.openProfileUrl();
            Assert.assertEquals(p.value(ProfilePage.NAME), n, r.getTestCaseId() + ": the new name should persist after a refresh (toast '" + toast + "').");
        });

        saving("TC-PR-024", (p, r) -> {
            p.set(ProfilePage.NAME, "     ");
            p.clickUpdate();
            boolean rejected = p.waitForError("required") || !p.waitForToast(6).toLowerCase().contains("success");
            Assert.assertTrue(rejected, r.getTestCaseId() + ": a name made only of spaces should be rejected, but the app accepted it (the form only checks 'required' without trimming).");
        });

        saving("TC-PR-025", (p, r) -> {
            p.set(ProfilePage.NAME, "O'Brien-Smith & Co.");
            p.clickUpdate();
            String toast = p.waitForToast(8);
            p.openProfileUrl();
            Assert.assertEquals(p.value(ProfilePage.NAME), "O'Brien-Smith & Co.", r.getTestCaseId() + ": special characters should be stored as typed (toast '" + toast + "').");
        });

        saving("TC-PR-026", (p, r) -> {
            p.set(ProfilePage.NAME, rep('N', 300));
            p.clickUpdate();
            String toast = p.waitForToast(8);
            p.openProfileUrl();
            int stored = p.value(ProfilePage.NAME).length();
            note(r, "a 300-character name: toast '" + toast + "', stored length " + stored + ", errors " + p.errors());
            Assert.assertTrue(stored <= 255 || !toast.toLowerCase().contains("success"), r.getTestCaseId() + ": a 300-character name should be limited or rejected, but " + stored + " characters were saved.");
        });

        saving("TC-PR-034|TC-PR-037|TC-PR-039", (p, r) -> {
            String id = r.getTestCaseId();
            boolean bank = id.endsWith("034") || id.endsWith("039");
            boolean tax = id.endsWith("037") || id.endsWith("039");
            if (bank) {
                p.set(ProfilePage.BANK, "AUTO-BANK-1234");
            }
            if (tax) {
                p.set(ProfilePage.TAX, "AUTO-TAX-5678");
            }
            p.clickUpdate();
            Assert.assertFalse(p.waitForToast(8).isEmpty(), id + ": a success toast should appear.");
            p.openProfileUrl();
            if (bank) {
                Assert.assertEquals(p.value(ProfilePage.BANK), "AUTO-BANK-1234", id + ": Bank Details should persist.");
            }
            if (tax) {
                Assert.assertEquals(p.value(ProfilePage.TAX), "AUTO-TAX-5678", id + ": Tax Details should persist.");
            }
        });

        saving("TC-PR-035|TC-PR-038", (p, r) -> {
            By f = r.getTestCaseId().endsWith("035") ? ProfilePage.BANK : ProfilePage.TAX;
            p.set(f, "");
            p.clickUpdate();
            Assert.assertTrue(p.errors().isEmpty(), r.getTestCaseId() + ": an empty optional field must not give an error, got " + p.errors());
            Assert.assertFalse(p.waitForToast(8).isEmpty(), r.getTestCaseId() + ": saving with the field empty should succeed.");
        });

        saving("TC-PR-041", (p, r) -> {
            String special = "A/C #12-34 (INR) @HDFC & <b>x</b>";
            p.set(ProfilePage.BANK, special);
            p.set(ProfilePage.TAX, special);
            p.clickUpdate();
            String toast = p.waitForToast(8);
            p.openProfileUrl();
            Assert.assertEquals(p.value(ProfilePage.BANK), special, r.getTestCaseId() + ": special characters should be stored as typed (toast '" + toast + "').");
            Assert.assertFalse(p.alertOpened(), r.getTestCaseId() + ": no script may run.");
        });

        saving("TC-PR-043|TC-PR-044|TC-PR-045", (p, r) -> {
            p.clickUpdate();
            String toast = p.waitForToast(8);
            Assert.assertFalse(toast.isEmpty(), r.getTestCaseId() + ": saving with no changes should still answer with a success toast.");
            if (r.getTestCaseId().endsWith("045")) {
                Assert.assertTrue(p.toastCloseButtonPresent(), r.getTestCaseId() + ": the toast should have a close (X) button, but it has none (ToastContainer has no closeButton and the toast auto-closes after 1.5s; clicking the toast closes it).");
            }
        });

        saving("TC-PR-047", (p, r) -> {
            p.clickUpdate();
            boolean loading = p.updateText().contains("Please wait") || !p.updateEnabled();
            p.waitForToast(8);
            Assert.assertTrue(loading, r.getTestCaseId() + ": while saving, the button should show 'Please wait...' and be disabled (it finished too fast to observe if it did not).");
        });

        TestCaseRegistry.manualId("Login", "TC-PR-048", "needs the network to be cut during the save (browser offline mode / throttling)");

        saving("TC-PR-067", (p, r) -> {
            String payload = "<img src=x onerror=alert('xss')>";
            p.set(ProfilePage.NAME, payload);
            p.clickUpdate();
            p.waitForToast(8);
            p.openProfileUrl();
            Assert.assertFalse(p.alertOpened(), r.getTestCaseId() + ": no script may run on the Profile page.");
            p.openUrl("/dashboard");
            p.waitForPath("/dashboard");
            Assert.assertFalse(p.alertOpened(), r.getTestCaseId() + ": no script may run in the header after saving the payload.");
            note(r, "the payload was stored as text and is rendered escaped.");
        });

        // ---------------- Sign Out ----------------

        signedIn("TC-PR-049", (p, r) -> {
            p.openMenu();
            Assert.assertTrue(p.menuVisible(), r.getTestCaseId() + ": 'Sign Out' should be visible in the dropdown.");
        });

        signedIn("TC-PR-050|TC-PR-055", (p, r) -> {
            p.signOut();
            Assert.assertTrue(p.waitForPath("/auth"), r.getTestCaseId() + ": Sign Out should go to the login page, at " + p.path());
            Assert.assertTrue(p.onSignInForm(), r.getTestCaseId() + ": the login form should be shown.");
        });

        signedIn("TC-PR-051", (p, r) -> {
            p.signOut();
            Assert.assertTrue(p.waitForPath("/auth"), r.getTestCaseId() + ": signed out.");
            p.driver().navigate().back();
            Assert.assertTrue(p.waitForPath("/auth") && p.onSignInForm(), r.getTestCaseId() + ": Back must not bring the session back, at " + p.path());
        });

        signedIn("TC-PR-052", (p, r) -> {
            p.signOut();
            Assert.assertTrue(p.waitForPath("/auth"), r.getTestCaseId() + ": signed out.");
            p.openUrl("/dashboard");
            Assert.assertTrue(p.waitForPath("/auth"), r.getTestCaseId() + ": a direct URL after sign out should redirect to login, at " + p.path());
        });

        signedIn("TC-PR-053", (p, r) -> {
            Assert.assertTrue(p.authTokenStored(), r.getTestCaseId() + ": a token should be stored while signed in.");
            p.signOut();
            Assert.assertTrue(p.waitForPath("/auth"), r.getTestCaseId() + ": signed out.");
            Assert.assertFalse(p.authTokenStored(), r.getTestCaseId() + ": the stored token should be cleared after Sign Out.");
        });

        onProfile("TC-PR-054", (p, r) -> {
            p.signOut();
            Assert.assertTrue(p.waitForPath("/auth") && p.onSignInForm(), r.getTestCaseId() + ": Sign Out from the Profile page should end the session, at " + p.path());
        });

        signedIn("TC-PR-056", (p, r) -> {
            p.signOut();
            Assert.assertTrue(p.waitForPath("/auth"), r.getTestCaseId() + ": signed out.");
            p.loginTenant();
            Assert.assertFalse(p.path().contains("/auth"), r.getTestCaseId() + ": logging back in should open the app, at " + p.path());
        });

        TestCaseRegistry.manualId("Login", "TC-PR-057", "needs a second signed-in user to prove their session stays alive");

        // ---------------- layout / keyboard / misc ----------------

        onProfile("TC-PR-058", (p, r) -> {
            p.setViewport(1280, 800);
            p.openProfileUrl();
            Assert.assertFalse(p.hasHorizontalScroll(), r.getTestCaseId() + ": no horizontal scrollbar at 1280px.");
            Assert.assertTrue(p.uploadAreaVisible() && p.updateEnabled(), r.getTestCaseId() + ": all fields and the Update button should be shown.");
            note(r, "checked: no horizontal scroll and all controls present; pixel-level alignment needs a human.");
        });

        onProfile("TC-PR-059", (p, r) -> {
            p.setViewport(375, 812);
            p.openProfileUrl();
            boolean scroll = p.hasHorizontalScroll();
            note(r, "at 375px: horizontal scroll " + (scroll ? "YES" : "no") + ", Name field visible " + p.value(ProfilePage.NAME).isEmpty());
            Assert.assertFalse(scroll, r.getTestCaseId() + ": the page should fit a 375px viewport without horizontal scrolling.");
        });

        onProfile("TC-PR-060", (p, r) -> {
            p.set(ProfilePage.NAME, p.value(ProfilePage.NAME));
            p.tab();
            Assert.assertEquals(p.focusedLabel(), "Bank Details", r.getTestCaseId() + ": Tab from Name should reach Bank Details.");
            p.tab();
            Assert.assertEquals(p.focusedLabel(), "Tax Details", r.getTestCaseId() + ": then Tax Details.");
            p.tab();
            Assert.assertTrue(p.focusedLabel().contains("Update"), r.getTestCaseId() + ": then the Update button, got '" + p.focusedLabel() + "'.");
        });

        onProfile("TC-PR-061", (p, r) -> Assert.assertEquals(p.title(), "Profile | Visdum",
                r.getTestCaseId() + ": the browser tab title is '" + p.title() + "' (the app keeps one static title from index.html)."));

        TestCaseRegistry.manualId("Login", "TC-PR-062", "needs two browser sessions saving the same profile at once (race condition)");

        onProfile("TC-PR-063", (p, r) -> {
            String original = p.value(ProfilePage.NAME);
            p.set(ProfilePage.NAME, "Unsaved change");
            p.set(ProfilePage.BANK, "unsaved bank");
            p.openProfileUrl();
            Assert.assertEquals(p.value(ProfilePage.NAME), original, r.getTestCaseId() + ": an unsaved name must be discarded after a refresh.");
            Assert.assertNotEquals(p.value(ProfilePage.BANK), "unsaved bank", r.getTestCaseId() + ": unsaved bank text must be discarded.");
        });

        TestCaseRegistry.manualId("Login", "TC-PR-066", "needs a second user's credentials to prove one user cannot see another's profile (the page has no user id in its URL)");
    }

    /** Silences the unused-import warning for List when a row list is trimmed. */
    @SuppressWarnings("unused")
    private static final List<String> NONE = List.of();
}
