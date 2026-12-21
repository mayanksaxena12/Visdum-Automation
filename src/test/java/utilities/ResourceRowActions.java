package utilities;

import Pages.DashboardPage;
import Pages.LoginPage;
import Pages.ProfilePage;
import Pages.ResourceDeleteModal;
import Pages.ResourceFlowPage;
import Pages.ResourcesPage;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.openqa.selenium.WebDriver;
import org.testng.Assert;
import org.testng.SkipException;

/**
 * Resources sheet rows that were still manual: TC-RES-11..13, 15..26, 27..31 and 33, written once over
 * {@link ResourceFlowPage}. From {@code ResourceSettings.tsx}: name 3..100 characters (trimmed), at least one of
 * Role / Department / User, a required PDF or MP4 (accept list on the dropzone, 50 MB check on submit).
 *
 * <p>Rows that only open the modal (select-all, validation, file card, cancel) change nothing. Rows that save
 * a resource or a user are GUARDED ({@code -Drun.destructive.tests=true}): they use throw-away names
 * "Auto R&lt;n&gt;" / "Auto &lt;tag&gt; &lt;n&gt;" and delete them again in a finally block (resources through the
 * app's own Delete, users through {@link UserCleanupUtil}).
 */
public final class ResourceRowActions {

    private ResourceRowActions() {
    }

    // ------------------------------------------------------------------ plumbing

    private static ResourceFlowPage openForm(WebDriver d) {
        new DashboardPage(d).navigateToResources();
        ResourcesPage p = new ResourcesPage(d);
        Assert.assertTrue(p.isLoaded(), "The Resource settings page should load.");
        p.openAddResource();
        ResourceFlowPage f = new ResourceFlowPage(d);
        Assert.assertTrue(f.isModalOpen(), "The Add Resource modal should open.");
        return f;
    }

    private static File tempDir;

    private static File tmp(String name) throws IOException {
        if (tempDir == null) {
            tempDir = Files.createTempDirectory("autores").toFile();
            tempDir.deleteOnExit();
        }
        File f = new File(tempDir, name);
        f.deleteOnExit();
        return f;
    }

    /** A small valid-looking PDF of exactly {@code size} bytes. */
    private static File pdf(String name, int size) throws IOException {
        File f = tmp(name);
        byte[] head = "%PDF-1.4\n1 0 obj<</Type/Catalog>>endobj\ntrailer<</Root 1 0 R>>\n%%EOF\n".getBytes(StandardCharsets.US_ASCII);
        byte[] all = new byte[Math.max(size, head.length)];
        java.util.Arrays.fill(all, (byte) ' ');
        System.arraycopy(head, 0, all, 0, head.length);
        Files.write(f.toPath(), all);
        return f;
    }

    /** A file of exactly {@code size} bytes (zeros) with the given name. */
    private static File blob(String name, long size) throws IOException {
        File f = tmp(name);
        try (RandomAccessFile r = new RandomAccessFile(f, "rw")) {
            r.setLength(size);
        }
        return f;
    }

    private static String sfx() {
        return Long.toString(System.nanoTime() % 1_000_000L);
    }

    private static void fillBasics(ResourceFlowPage f, String name, String role) {
        f.enterResourceName(name);
        if (role != null) {
            f.selectRole(role);
            f.closeMenus();
        }
    }

    // ------------------------------------------------------------------ guarded create / delete

    /** Saves a resource through the Add Resource modal; returns once the modal has closed. */
    private static void createResource(WebDriver d, String name, String role, String dept, String user, File file) {
        ResourceFlowPage f = openForm(d);
        f.enterResourceName(name);
        if (role != null) {
            f.selectRole(role);
            f.closeMenus();
        }
        if (dept != null) {
            f.selectDepartment(dept);
            f.closeMenus();
        }
        if (user != null) {
            f.selectUser(user);
            f.closeMenus();
        }
        f.uploadFile(file.getAbsolutePath());
        Assert.assertTrue(f.waitForFileCard(), "The uploaded file should show a card.");
        f.submit();
        Assert.assertTrue(f.isModalClosed(),
                "Saving the resource '" + name.trim() + "' should close the modal. Alerts: " + f.alertTexts() + " Toasts: " + f.toasts());
    }

    /** Deletes a resource this run created (by exact name) through the app's own Delete; never throws. */
    private static void deleteResource(WebDriver d, String name) {
        try {
            new DashboardPage(d).navigateToResources();
            ResourcesPage p = new ResourcesPage(d);
            p.search(name);
            if (p.getRowCount() == 0) {
                return;
            }
            p.openDeleteResource(name);
            ResourceDeleteModal m = new ResourceDeleteModal(d);
            if (m.isDeleteModalOpen()) {
                m.confirmDelete();
                m.isDeleteSuccessToastDisplayed();
            }
        } catch (RuntimeException e) {
            System.err.println("[CLEANUP] could not delete resource '" + name + "': " + e.getMessage());
        }
    }

    @FunctionalInterface
    private interface Body {
        void run(List<String> resources) throws Exception;
    }

    /** GUARDED: runs {@code body}; every resource name added to the list is deleted afterwards. */
    private static void guarded(WebDriver d, Body body) {
        ExecutionGuard.requireDestructiveTestsEnabled();
        List<String> created = new ArrayList<>();
        try {
            body.run(created);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        } finally {
            for (String n : created) {
                deleteResource(d, n);
            }
        }
    }

    // ------------------------------------------------------------------ throw-away users

    private static final class TUser {
        String name;
        String email;
        String password;
    }

    private static TUser createUser(WebDriver d, String tag, String role, String dept) {
        String s = sfx();
        TUser u = new TUser();
        u.name = "Auto " + tag + " " + s;
        u.email = "auto." + s + "@yopmail.com";
        u.password = "Auto@" + s + "x";
        Pages.UsersPage page = TestCaseRegistry.usersPage(d);
        page.openCreateUser();
        Pages.CreateUserPage form = new Pages.CreateUserPage(d);
        form.enterPersonalDetails(u.name, u.email, "AUTO-" + s, role, "USD");
        form.clickNextStep();
        if (dept != null) {
            form.enterOfficialDetails("", null, null, null, null, null, dept, null, null);
        }
        form.clickNextStep();
        form.enterPasswordDetails(u.password, false);
        form.submitNewUser();
        long end = System.currentTimeMillis() + 25_000;
        while (!GroupDb.userExists(u.email)) {
            if (System.currentTimeMillis() > end) {
                throw new IllegalStateException("The test user '" + u.name + "' was not created after Submit.");
            }
            sleep(500); // polling the database, nothing on the page to wait for
        }
        return u;
    }

    /** First Department option offered by the Add New User form (read only; nothing is saved). */
    private static String firstDepartment(WebDriver d) {
        Pages.UsersPage page = TestCaseRegistry.usersPage(d);
        page.openCreateUser();
        Pages.CreateUserPage form = new Pages.CreateUserPage(d);
        String s = sfx();
        form.fillPersonalDetailsExcept("none", "Dept Probe " + s, "dept.probe." + s + "@example.test", "DP-" + s,
                System.getProperty("test.user.role", "Individual Contributor"), "USD");
        form.clickNextStep();
        List<String> options = form.dropdownOptions("Select Department");
        String name = options.stream().filter(o -> !o.isBlank()).findFirst().orElse(null);
        if (name == null) {
            throw new SkipException("Manual: the organization has no Department to put a user in.");
        }
        return name;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** Signs the admin out, signs {@code u} in, returns what the header Resources dropdown shows, then signs the admin back in. */
    private static String headerListOf(WebDriver d, TUser u) {
        new ProfilePage(d).signOut();
        try {
            new LoginPage(d).login(u.email, u.password);
            ResourceFlowPage f = new ResourceFlowPage(d);
            Assert.assertTrue(f.headerIconPresent(), "The Resources icon should show in the header of " + u.name + ".");
            long end = System.currentTimeMillis() + 15_000;
            while (!f.resourceListLoaded() && System.currentTimeMillis() < end) {
                sleep(500); // waiting for the header list request to finish
            }
            return f.openHeaderResources();
        } finally {
            try {
                new ProfilePage(d).signOut();
            } catch (RuntimeException e) {
                System.err.println("[CLEANUP] could not sign " + u.name + " out: " + e.getMessage());
            }
            new ProfilePage(d).loginTenant();
        }
    }

    private static void deleteUsers(TUser... users) {
        for (TUser u : users) {
            if (u != null) {
                UserCleanupUtil.cleanupUserByEmail(u.email);
            }
        }
    }

    private static final String MGR = "Manager";
    private static final String IC = "Individual Contributor";

    // ------------------------------------------------------------------ registration

    public static void registerAll() {
        // ---- Select All in the three multi-selects (nothing is saved) ----
        String[][] selects = {{"TC-RES-11", "0", "Roles"}, {"TC-RES-12", "1", "Departments"}, {"TC-RES-13", "2", "Users"}};
        for (String[] s : selects) {
            TestCaseRegistry.registerId("Resource", s[0], (d, r) -> {
                int idx = Integer.parseInt(s[1]);
                ResourceFlowPage f = openForm(d);
                f.openSelect(idx);
                int total = f.visibleOptionCount();
                if (total == 0) {
                    throw new SkipException("Manual: the " + s[2] + " list has no options.");
                }
                f.tickSelectAll();
                Assert.assertEquals(f.chipCount(idx), total, s[0] + ": Select All should select every one of the " + total + " " + s[2] + ".");
                Assert.assertTrue(f.isSelectAllChecked(), s[0] + ": the Select All box should be ticked once everything is selected.");
                f.tickSelectAll();
                Assert.assertEquals(f.chipCount(idx), 0, s[0] + ": untick Select All should clear the selection.");
                f.closeMenus();
                f.cancel();
            });
        }

        // ---- Name rules ----
        TestCaseRegistry.registerId("Resource", "TC-RES-15", (d, r) -> {
            ResourceFlowPage f = openForm(d);
            f.submit();
            Assert.assertTrue(f.waitForAlert("Resource name is required."), "TC-RES-15: empty name should show 'Resource name is required.' Alerts: " + f.alertTexts());
            f.enterResourceName("   ");
            f.submit();
            Assert.assertTrue(f.waitForAlert("Resource name"), "TC-RES-15: a name of only spaces should also be rejected with a name message. Alerts: " + f.alertTexts());
            Assert.assertTrue(f.isModalOpen(), "TC-RES-15: the modal must stay open.");
            f.cancel();
        });
        TestCaseRegistry.registerId("Resource", "TC-RES-16", (d, r) -> {
            ResourceFlowPage f = openForm(d);
            f.enterResourceName("N".repeat(101));
            f.submit();
            Assert.assertTrue(f.waitForAlert("Resource name cannot exceed 100 characters."),
                    "TC-RES-16: 101 characters should be rejected. Alerts: " + f.alertTexts());
            f.enterResourceName("N".repeat(100));
            f.submit();
            Assert.assertTrue(f.alertAbsent("cannot exceed"), "TC-RES-16: exactly 100 characters should be accepted. Alerts: " + f.alertTexts());
            f.enterResourceName("N".repeat(51));
            f.submit();
            boolean rejected51 = !f.alertAbsent("cannot exceed");
            f.cancel();
            Assert.assertTrue(rejected51, "TC-RES-16: the test case says the limit is 50 characters, but the app accepts 51 "
                    + "(its limit is 100: the message 'Resource name cannot exceed 100 characters.' only appears at 101). "
                    + "Either the app or the test case needs correcting.");
        });
        TestCaseRegistry.registerId("Resource", "TC-RES-17", (d, r) -> guarded(d, created -> {
            String clean = "Auto R" + sfx();
            created.add(clean);
            createResource(d, "   " + clean + "   ", MGR, null, null, pdf("autoTrim.pdf", 1500));
            ResourcesPage p = new ResourcesPage(d);
            p.search(clean);
            Assert.assertTrue(p.isRowListed(clean), "TC-RES-17: the resource should be listed.");
            Assert.assertEquals(p.getFirstRowValue("name"), clean, "TC-RES-17: the name should be stored trimmed.");
        }));

        // ---- File rules ----
        TestCaseRegistry.registerId("Resource", "TC-RES-18", (d, r) -> {
            ResourceFlowPage f = openForm(d);
            fillBasics(f, "Auto File Required", MGR);
            f.submit();
            Assert.assertTrue(f.waitForAlert("Please upload a file"), "TC-RES-18: a missing file should show 'Please upload a file (PDF/MP4).' Alerts: " + f.alertTexts());
            Assert.assertTrue(f.isModalOpen(), "TC-RES-18: the modal must stay open.");
            f.cancel();
        });
        TestCaseRegistry.registerId("Resource", "TC-RES-19", (d, r) -> guarded(d, created -> {
            String name = "Auto R" + sfx();
            created.add(name);
            createResource(d, name, MGR, null, null, pdf("autoKeep.pdf", 1500));
            ResourcesPage p = new ResourcesPage(d);
            p.search(name);
            p.openEditResource(name);
            ResourceFlowPage f = new ResourceFlowPage(d);
            Assert.assertTrue(f.isModalOpen(), "TC-RES-19: the Update Resource modal should open.");
            Assert.assertTrue(f.waitForFileCard(), "TC-RES-19: the existing file should show in Update mode.");
            String renamed = name + "E";
            created.set(0, renamed);
            f.enterResourceName(renamed);
            f.submit();
            Assert.assertTrue(f.isModalClosed(), "TC-RES-19: updating without choosing a new file should save. Alerts: " + f.alertTexts());
            new DashboardPage(d).navigateToResources();
            ResourcesPage again = new ResourcesPage(d);
            again.search(renamed);
            Assert.assertTrue(again.isRowListed(renamed), "TC-RES-19: the renamed resource should be listed.");
        }));
        TestCaseRegistry.registerId("Resource", "TC-RES-20", (d, r) -> guarded(d, created -> {
            String name = "Auto R" + sfx();
            created.add(name);
            createResource(d, name, MGR, null, null, pdf("autoFirst.pdf", 2048));
            ResourcesPage p = new ResourcesPage(d);
            p.search(name);
            p.openEditResource(name);
            ResourceFlowPage f = new ResourceFlowPage(d);
            Assert.assertTrue(f.waitForFileCard(), "TC-RES-20: the existing file should show.");
            String before = f.fileCardText();
            f.uploadFile(pdf("autoSecond.pdf", 3000).getAbsolutePath()); // the card's "Replace" opens this same file input
            Assert.assertTrue(f.waitForFileCard(), "TC-RES-20: the new file should show a card.");
            f.submit();
            Assert.assertTrue(f.isModalClosed(), "TC-RES-20: saving the replacement should close the modal. Alerts: " + f.alertTexts());
            new DashboardPage(d).navigateToResources();
            ResourcesPage again = new ResourcesPage(d);
            again.search(name);
            again.openEditResource(name);
            ResourceFlowPage g = new ResourceFlowPage(d);
            Assert.assertTrue(g.waitForFileCard(), "TC-RES-20: the saved file should show.");
            String after = g.fileCardText();
            g.cancel();
            Assert.assertNotEquals(after, before, "TC-RES-20: the file card should show the replacement (before: [" + before + "], after: [" + after + "]).");
        }));
        TestCaseRegistry.registerId("Resource", "TC-RES-21", (d, r) -> {
            ResourceFlowPage f = openForm(d);
            for (String n : new String[] {"autoBad.exe", "autoBad.zip", "autoBad.png"}) {
                f.uploadFile(blob(n, 2048).getAbsolutePath());
                Assert.assertFalse(f.fileCardAppearsWithin(3), "TC-RES-21: " + n + " should be rejected, but a file card appeared.");
                System.out.println("[INFO] TC-RES-21: after uploading " + n + " the toasts on screen were: '" + f.toasts() + "'");
            }
            fillBasics(f, "Auto Bad Type", MGR);
            f.submit();
            Assert.assertTrue(f.waitForAlert("Please upload a file"), "TC-RES-21: nothing should be attached after rejected files. Alerts: " + f.alertTexts());
            f.cancel();
        });
        TestCaseRegistry.registerId("Resource", "TC-RES-22", (d, r) -> {
            File big = blob("autoBig.pdf", 51L * 1024 * 1024);
            try {
                ResourceFlowPage f = openForm(d);
                f.uploadFile(big.getAbsolutePath());
                // Watch for a card or a (short-lived) message right after the file is picked.
                StringBuilder seen = new StringBuilder();
                boolean picked = false;
                long until = System.currentTimeMillis() + 5_000;
                while (System.currentTimeMillis() < until && !picked) {
                    picked = f.hasFileCard();
                    String t = f.toasts() + String.join(" ", f.alertTexts());
                    if (!t.isBlank() && !seen.toString().contains(t)) {
                        seen.append(t).append(' ');
                    }
                    sleep(100); // sampling a message that disappears after about a second
                }
                fillBasics(f, "Auto Too Big", MGR);
                if (picked) {
                    // The size is checked on submit.
                    f.submit();
                    Assert.assertTrue(f.waitForAlert("50 MB"), "TC-RES-22: a 51 MB file should show the 50 MB message. Alerts: " + f.alertTexts() + " Toasts: " + f.toasts());
                } else {
                    // The deployed dropzone may refuse the file as soon as it is picked: then a message must say why.
                    String msg = seen + " " + f.toasts() + " " + String.join(" ", f.alertTexts());
                    Assert.assertTrue(msg.contains("50"), "TC-RES-22: the 51 MB file was not accepted but no message about the 50 MB limit "
                            + "was shown (toasts / alerts: [" + msg.trim() + "]). HTML: " + f.dropzoneHtml());
                }
                Assert.assertTrue(f.isModalOpen(), "TC-RES-22: the modal must stay open.");
                f.cancel();
            } finally {
                big.delete();
            }
        });
        TestCaseRegistry.registerId("Resource", "TC-RES-23", (d, r) -> {
            ResourceFlowPage f = openForm(d);
            f.uploadFile(pdf("autoRes23.pdf", 2048).getAbsolutePath());
            Assert.assertTrue(f.waitForFileCard(), "TC-RES-23: the PDF should show a card. HTML: " + f.dropzoneHtml());
            Assert.assertTrue(f.fileIconClass().contains("fa-file-pdf"), "TC-RES-23: the card should use the PDF icon, was: " + f.fileIconClass());
            String card = f.fileCardText();
            Assert.assertTrue(card.contains("autoRes23.pdf"), "TC-RES-23: the card should show the file name. Card: " + card);
            Assert.assertTrue(card.contains("Size: 2 KB"), "TC-RES-23: the card should show 'Size: 2 KB' for 2048 bytes. Card: " + card);
            f.cancel();
        });
        TestCaseRegistry.registerId("Resource", "TC-RES-24", (d, r) -> {
            ResourceFlowPage f = openForm(d);
            f.uploadFile(blob("autoRes24.mp4", 1024 * 1024).getAbsolutePath());
            Assert.assertTrue(f.waitForFileCard(), "TC-RES-24: the MP4 should show a card.");
            Assert.assertTrue(f.fileIconClass().contains("fa-file-video"), "TC-RES-24: the card should use the video icon, was: " + f.fileIconClass());
            String card = f.fileCardText();
            Assert.assertTrue(card.contains("Size: 1 MB"), "TC-RES-24: the card should show 'Size: 1 MB'. Card: " + card);
            f.cancel();
        });
        TestCaseRegistry.registerId("Resource", "TC-RES-25", (d, r) -> {
            ResourceFlowPage f = openForm(d);
            fillBasics(f, "Auto Remove File", MGR);
            f.uploadFile(pdf("autoRes25.pdf", 1500).getAbsolutePath());
            Assert.assertTrue(f.waitForFileCard(), "TC-RES-25: the file should show a card first.");
            boolean hasTrash = f.hasRemoveControl();
            String card = f.fileCardText().replace('\n', ' ');
            f.cancel();
            Assert.assertTrue(hasTrash, "TC-RES-25: the test case removes the file with a trash icon, but the deployed file card has no "
                    + "remove / trash control - it only offers 'Replace'. Card text: [" + card + "]. "
                    + "Either the feature was removed or the test case is out of date.");
        });
        TestCaseRegistry.registerId("Resource", "TC-RES-26", (d, r) -> {
            ResourceFlowPage f = openForm(d);
            fillBasics(f, "Auto Cancel Check", MGR);
            f.uploadFile(pdf("autoRes26.pdf", 1500).getAbsolutePath());
            Assert.assertTrue(f.waitForFileCard(), "TC-RES-26: the file should show a card.");
            long before = f.apiCalls();
            f.cancel();
            Assert.assertTrue(f.isModalClosed(), "TC-RES-26: Cancel should close the modal.");
            Assert.assertEquals(f.apiCalls(), before, "TC-RES-26: Cancel should not call the API.");
            new ResourcesPage(d).openAddResource();
            ResourceFlowPage g = new ResourceFlowPage(d);
            Assert.assertTrue(g.isModalOpen(), "TC-RES-26: the Add Resource modal should open again.");
            Assert.assertEquals(g.getResourceNameValue(), "", "TC-RES-26: the reopened form should be empty.");
            Assert.assertFalse(g.fileCardAppearsWithin(2), "TC-RES-26: the reopened form should have no file.");
            g.cancel();
        });

        // ---- Who sees a resource (throw-away users; GUARDED) ----
        TestCaseRegistry.registerId("Resource", "TC-RES-31", (d, r) -> guarded(d, created -> {
            String name = "Auto R" + sfx();
            created.add(name);
            createResource(d, name, MGR, null, null, pdf("autoAdmin.pdf", 1500));
            new DashboardPage(d).navigateToResources();
            ResourcesPage p = new ResourcesPage(d);
            p.search(name);
            Assert.assertTrue(p.isRowListed(name),
                    "TC-RES-31: the admin should see a resource that is assigned only to the Manager role.");
        }));
        TestCaseRegistry.registerId("Resource", "TC-RES-29", (d, r) -> guarded(d, created -> {
            TUser a = null;
            TUser b = null;
            try {
                a = createUser(d, "ResA", IC, null);
                b = createUser(d, "ResB", IC, null);
                String name = "Auto R" + sfx();
                created.add(name);
                createResource(d, name, null, null, a.name, pdf("autoUser.pdf", 1500));
                Assert.assertTrue(headerListOf(d, a).contains(name), "TC-RES-29: the assigned user should see '" + name + "'.");
                Assert.assertFalse(headerListOf(d, b).contains(name), "TC-RES-29: a user who is not assigned must not see '" + name + "'.");
            } finally {
                deleteUsers(a, b);
            }
        }));
        TestCaseRegistry.registerId("Resource", "TC-RES-27", (d, r) -> guarded(d, created -> {
            TUser m = null;
            TUser i = null;
            try {
                m = createUser(d, "ResM", MGR, null);
                i = createUser(d, "ResI", IC, null);
                String name = "Auto R" + sfx();
                created.add(name);
                createResource(d, name, MGR, null, null, pdf("autoRole.pdf", 1500));
                Assert.assertTrue(headerListOf(d, m).contains(name), "TC-RES-27: a Manager should see '" + name + "'.");
                Assert.assertFalse(headerListOf(d, i).contains(name), "TC-RES-27: an Individual Contributor must not see a Manager-only resource.");
            } finally {
                deleteUsers(m, i);
            }
        }));
        TestCaseRegistry.registerId("Resource", "TC-RES-28", (d, r) -> guarded(d, created -> {
            String dept = firstDepartment(d);
            TUser a = null;
            TUser m = null;
            TUser n = null;
            try {
                a = createUser(d, "ResDa", IC, dept);
                m = createUser(d, "ResDm", MGR, dept);
                n = createUser(d, "ResDn", IC, null);
                String name = "Auto R" + sfx();
                created.add(name);
                createResource(d, name, null, dept, null, pdf("autoDept.pdf", 1500));
                Assert.assertTrue(headerListOf(d, a).contains(name), "TC-RES-28: an Individual Contributor in '" + dept + "' should see '" + name + "'.");
                Assert.assertTrue(headerListOf(d, m).contains(name), "TC-RES-28: a Manager in '" + dept + "' should see '" + name + "'.");
                Assert.assertFalse(headerListOf(d, n).contains(name), "TC-RES-28: a user outside '" + dept + "' must not see '" + name + "'.");
            } finally {
                deleteUsers(a, m, n);
            }
        }));
        TestCaseRegistry.registerId("Resource", "TC-RES-30", (d, r) -> guarded(d, created -> {
            String dept = firstDepartment(d);
            TUser m1 = null;
            TUser m2 = null;
            TUser i1 = null;
            try {
                m1 = createUser(d, "ResBoth", MGR, dept);
                m2 = createUser(d, "ResRoleOnly", MGR, null);
                i1 = createUser(d, "ResDeptOnly", IC, dept);
                String name = "Auto R" + sfx();
                created.add(name);
                createResource(d, name, MGR, dept, null, pdf("autoBoth.pdf", 1500));
                Assert.assertTrue(headerListOf(d, m1).contains(name), "TC-RES-30: a Manager in '" + dept + "' (both conditions) should see '" + name + "'.");
                Assert.assertFalse(headerListOf(d, m2).contains(name), "TC-RES-30: a Manager outside '" + dept + "' must not see it (Role AND Department).");
                Assert.assertFalse(headerListOf(d, i1).contains(name), "TC-RES-30: an Individual Contributor in '" + dept + "' must not see it (Role AND Department).");
            } finally {
                deleteUsers(m1, m2, i1);
            }
        }));
        TestCaseRegistry.registerId("Resource", "TC-RES-33", (d, r) -> {
            ExecutionGuard.requireDestructiveTestsEnabled();
            TUser u = null;
            try {
                u = createUser(d, "ResNone", "Leader", null); // a role no existing resource is assigned to
                String list = headerListOf(d, u);
                if (!list.contains("No resource found")) {
                    throw new SkipException("Manual: this new Leader already sees resources through its role, so the empty state "
                            + "cannot be reached without removing other resources. Header list: " + list.replace('\n', ' '));
                }
            } finally {
                deleteUsers(u);
            }
        });
    }
}
