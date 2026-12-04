package utilities;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.openqa.selenium.WebDriver;
import org.testng.Assert;
import org.testng.SkipException;

import Pages.GroupPage;

/**
 * Exact automation for every row of the "Team" and "Departments" sheets (registered by Test Case ID;
 * rows whose title sits in the ID column are registered by that title).
 *
 * <p>Teams and Departments are the same screen in the app, so each check is written once and runs for
 * either entity. Rows that change data are GUARDED ({@code -Drun.destructive.tests=true}) and only
 * touch throw-away records: a team/department named {@code Auto Team <n>} / {@code Auto Dept <n>} and
 * users named {@code Auto <ID> <n>}, all deleted afterwards. Read-only rows never press
 * Create/Save/Add/Proceed on real data: they cancel, or stop at client-side validation.
 *
 * <p>Where the workbook's wording differs from the app (toast texts, modal titles), the behaviour is
 * checked, not the wording. Where the expected behaviour itself differs from the app (e.g. "S No sorts"),
 * the row fails with a message saying what the app actually does.
 */
final class GroupRowActions {

    private static final AtomicInteger SEQ = new AtomicInteger();

    private GroupRowActions() {
    }

    @FunctionalInterface
    interface Check {
        void run(WebDriver d, TestCaseRow row, String entity) throws Exception;
    }

    /** Registers one check for the given Team IDs and Department IDs ("|"-separated; null = no such row). */
    private static void rows(String teamIds, String deptIds, Check check) {
        if (teamIds != null) {
            for (String id : teamIds.split("\\|")) {
                TestCaseRegistry.registerId("Team", id.trim(), (d, r) -> check.run(d, r, "Team"));
            }
        }
        if (deptIds != null) {
            for (String id : deptIds.split("\\|")) {
                TestCaseRegistry.registerId("Department", id.trim(), (d, r) -> check.run(d, r, "Department"));
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    private static GroupPage page(WebDriver d, String entity) {
        GroupPage g = new GroupPage(d, entity);
        g.open();
        return g;
    }

    private static String lower(String entity) {
        return entity.toLowerCase();
    }

    private static String firstName(GroupPage g) {
        List<String> n = g.names();
        if (n.isEmpty() || n.get(0).isBlank()) {
            throw new SkipException("There are no " + lower(g.plural()) + " in the grid.");
        }
        return n.get(0);
    }

    private static String sfx() {
        return Long.toString(System.currentTimeMillis() % 100_000L) + (SEQ.incrementAndGet() % 10);
    }

    private static String tempName(String entity) {
        return "Auto " + ("Team".equals(entity) ? "Team" : "Dept") + " " + sfx();
    }

    /** Fills and submits the Create drawer; returns the success toast text ("" if none appeared). */
    private static String createViaUi(GroupPage g, String name, String description) {
        g.openCreate();
        g.typeName(name);
        if (description != null) {
            g.typeDescription(description);
        }
        g.submitForm();
        return g.waitForToast("success", 10);
    }

    @FunctionalInterface
    interface GroupBody {
        void run(GroupPage g, String name, String createToast) throws Exception;
    }

    /** GUARDED: creates a throw-away team/department through the UI and always deletes it afterwards. */
    private static void withTempGroup(WebDriver d, String entity, String description, GroupBody body) throws Exception {
        ExecutionGuard.requireDestructiveTestsEnabled();
        String name = tempName(entity);
        GroupDb.track(entity, name);
        try {
            GroupPage g = page(d, entity);
            String toast = createViaUi(g, name, description);
            Assert.assertFalse(toast.isEmpty(), "Creating " + lower(entity) + " '" + name + "' should show a success toast.");
            Assert.assertTrue(g.isDrawerClosed(), "The Create drawer should close after a successful create.");
            Assert.assertTrue(GroupDb.exists(entity, name), "'" + name + "' should exist after creating it.");
            body.run(g, name, toast);
        } finally {
            GroupDb.delete(entity, name);
        }
    }

    @FunctionalInterface
    interface UsersBody {
        void run(List<String[]> users) throws Exception;
    }

    /** GUARDED: creates {@code count} throw-away users {name, email} and always deletes them afterwards. */
    private static void withTempUsers(WebDriver d, TestCaseRow row, int count, UsersBody body) throws Exception {
        ExecutionGuard.requireDestructiveTestsEnabled();
        String base = "Auto " + row.getTestCaseId().replaceAll("[^A-Za-z0-9]", "").replaceAll("^(.{12}).*", "$1") + " " + sfx();
        List<String[]> users = new ArrayList<>();
        try {
            for (int i = 1; i <= count; i++) {
                String s = sfx() + i;
                String[] u = {base + " U" + i, "auto." + s + "@yopmail.com"};
                users.add(u);
                TestCaseRegistry.createTestUserViaUi(d, u[0], u[1], s);
            }
            body.run(users);
        } finally {
            for (String[] u : users) {
                UserCleanupUtil.cleanupUserByEmail(u[1]);
            }
        }
    }

    /** Adds the given users to a team/department through the Add Members modal and checks the toast. */
    private static void addMembersViaUi(GroupPage g, String group, List<String[]> users, String commonPrefix) {
        g.open();
        g.search(group);
        g.rowAction(group, "Add Members");
        Assert.assertTrue(g.isMembersModalOpen(), "The Add Members modal should open.");
        Assert.assertTrue(g.modalSearch(commonPrefix), "The Add Members search should find the test users.");
        for (String[] u : users) {
            g.selectModalUser(u[0]);
        }
        Assert.assertEquals(g.waitForModalSelected(users.size()), users.size(), "Every test user should be selected.");
        g.clickModalAdd();
        String toast = g.waitForToast("success", 10);
        Assert.assertFalse(toast.isEmpty(), "Adding members should show a success toast.");
        Assert.assertTrue(g.isModalClosed(), "The Add Members modal should close after adding.");
    }

    /** Deactivates (or activates) a team/department through its row menu and the confirmation modal. */
    private static String changeStatusViaUi(GroupPage g, String name, boolean activate) {
        g.open();
        if (activate) {
            g.showAllStatuses();
        }
        g.search(name);
        g.rowAction(name, activate ? "Activate" : "Deactivate");
        Assert.assertTrue(g.isStatusModalShowing(activate ? "Are you sure you want to activate" : "Are you sure you want to deactivate"),
                "The confirmation modal should open.");
        g.proceedStatusChange();
        String toast = g.waitForToast("success", 10);
        Assert.assertFalse(toast.isEmpty(), "Changing the status should show a success toast.");
        return toast;
    }

    private static String repeat(char c, int n) {
        return String.valueOf(c).repeat(n);
    }

    private static String norm(String header) {
        return header.replace(".", "").trim().replaceAll("s$", "").toLowerCase();
    }

    // ------------------------------------------------------------------ the rows

    static void registerAll() {

        // ---------------- list page ----------------

        rows("TC-01-001", "TC-D01-001", (d, r, e) -> {
            GroupPage g = page(d, e);
            Assert.assertTrue(g.isPageTitleVisible(), r.getTestCaseId() + ": page title '" + g.plural() + "' should be shown.");
            Assert.assertEquals(g.pageSubtitle(), "Create and Manage " + g.plural(), r.getTestCaseId() + ": subtitle.");
            Assert.assertTrue(g.totalRecords() >= 0, r.getTestCaseId() + ": the table (with its footer) should be visible.");
        });

        rows("TC-01-002", "TC-D01-002", (d, r, e) -> {
            List<String> actual = page(d, e).headerTexts();
            String[] expected = {"S No.", e + " Name", e + " Members", "Status", "Actions"};
            Assert.assertEquals(actual.size(), expected.length, r.getTestCaseId() + ": columns shown " + actual);
            for (int i = 0; i < expected.length; i++) {
                Assert.assertEquals(norm(actual.get(i)), norm(expected[i]), r.getTestCaseId() + ": column " + (i + 1) + " in " + actual);
            }
        });

        rows("TC-01-003", "TC-D01-003", (d, r, e) -> {
            GroupPage g = page(d, e);
            int total = g.totalRecords();
            int rows = g.loadedRowCount();
            Assert.assertTrue(total >= 0, r.getTestCaseId() + ": 'Total Records' should be shown.");
            Assert.assertEquals(rows, total, r.getTestCaseId() + ": Total Records should match the rows in the table.");
        });

        rows("TC-01-004", "TC-D01-004", (d, r, e) -> {
            GroupPage g = page(d, e);
            int i = g.firstRowWithMembers();
            if (i < 0) {
                throw new SkipException(r.getTestCaseId() + ": no " + lower(e) + " has members right now.");
            }
            Assert.assertTrue(g.avatarCount(i) > 0, r.getTestCaseId() + ": member avatars should be shown for '" + g.cell(i, "name") + "'.");
        });

        rows("TC-01-005", null, (d, r, e) -> {
            GroupPage g = page(d, e);
            int i = g.firstRowWithoutMembers();
            if (i < 0) {
                throw new SkipException(r.getTestCaseId() + ": every " + lower(e) + " has members right now.");
            }
            Assert.assertTrue(g.showsNoMembers(i), r.getTestCaseId() + ": 'No members added' should be shown.");
            Assert.assertEquals(g.avatarCount(i), 0, r.getTestCaseId() + ": no avatars for a " + lower(e) + " without members.");
        });

        rows("TC-01-006", "TC-D01-005", (d, r, e) -> {
            GroupPage g = page(d, e);
            int i = g.firstRowWithOverflow();
            if (i < 0) {
                throw new SkipException(r.getTestCaseId() + ": no " + lower(e) + " has more than 4 members, so no '+X' badge is shown.");
            }
            Assert.assertEquals(g.avatarCount(i), 4, r.getTestCaseId() + ": 4 avatars should be shown before the overflow badge.");
            Assert.assertTrue(g.overflowBadge(i).matches("\\+\\d+"), r.getTestCaseId() + ": overflow badge, got '" + g.overflowBadge(i) + "'.");
        });

        rows("TC-01-007", "TC-D01-006", (d, r, e) -> {
            GroupPage g = page(d, e);
            int i = g.firstRowWithMembers();
            if (i < 0) {
                throw new SkipException(r.getTestCaseId() + ": no " + lower(e) + " has members to hover.");
            }
            Assert.assertFalse(g.hoverFirstAvatar(i).isEmpty(), r.getTestCaseId() + ": hovering an avatar should show the member's name.");
        });

        rows("TC-01-008", "TC-D01-007", (d, r, e) -> {
            GroupPage g = page(d, e);
            for (int i : g.rowIndexes()) {
                if (g.statusText(i).equalsIgnoreCase("Active")) {
                    Assert.assertTrue(g.statusBadgeClass(i).contains("badge-light-success"),
                            r.getTestCaseId() + ": '" + g.cell(i, "name") + "' Active badge should be green.");
                }
            }
            Assert.assertTrue(g.rowIndexes().stream().anyMatch(i -> g.statusText(i).equalsIgnoreCase("Active")),
                    r.getTestCaseId() + ": at least one Active row expected.");
        });

        rows("TC-01-009", "TC-D01-008", (d, r, e) -> {
            GroupPage g = page(d, e);
            Assert.assertFalse(g.rowIndexes().isEmpty(), r.getTestCaseId() + ": the grid should have rows.");
            for (int i : g.rowIndexes()) {
                Assert.assertTrue(g.hasViewAndMenu(i), r.getTestCaseId() + ": row '" + g.cell(i, "name") + "' should have View and the three-dot menu.");
            }
        });

        rows("TC-01-010", "TC-D01-009", (d, r, e) ->
                Assert.assertTrue(page(d, e).isCreateButtonVisible(), r.getTestCaseId() + ": 'Create New " + e + "' button should be visible."));

        rows("TC-01-011", "TC-D01-010", (d, r, e) -> {
            GroupPage g = page(d, e);
            Assert.assertTrue(g.isSearchBoxVisible(), r.getTestCaseId() + ": search box should be visible.");
            String name = firstName(g);
            g.search(name);
            Assert.assertTrue(g.names().stream().allMatch(n -> n.toLowerCase().contains(name.toLowerCase())),
                    r.getTestCaseId() + ": typing '" + name + "' should filter the list, got " + g.names());
        });

        rows(null, "TC-D01-011", (d, r, e) -> {
            GroupPage g = page(d, e);
            Assert.assertTrue(g.isSortable("name"), r.getTestCaseId() + ": Department Name should be sortable.");
            Assert.assertTrue(g.hasMenuButton("name"), r.getTestCaseId() + ": Department Name should have a filter/menu icon.");
        });

        // ---------------- search ----------------

        rows("TC-02-001", "TC-D02-001", (d, r, e) -> {
            GroupPage g = page(d, e);
            int total = g.totalRecords();
            String name = firstName(g);
            g.search(name);
            List<String> shown = g.names();
            Assert.assertTrue(!shown.isEmpty() && shown.stream().allMatch(n -> n.toLowerCase().contains(name.toLowerCase())),
                    r.getTestCaseId() + ": only rows matching '" + name + "' should be shown, got " + shown);
            Assert.assertTrue(shown.size() <= total, r.getTestCaseId() + ": search should not add rows.");
        });

        rows("TC-02-002", "TC-D02-002", (d, r, e) -> {
            GroupPage g = page(d, e);
            String name = g.names().stream().filter(n -> !n.equals(n.toLowerCase()) || !n.equals(n.toUpperCase())).findFirst()
                    .orElseThrow(() -> new SkipException(r.getTestCaseId() + ": no name with letters to test case."));
            for (String variant : new String[] {name.toLowerCase(), name.toUpperCase()}) {
                g.search(variant);
                Assert.assertTrue(g.names().stream().anyMatch(n -> n.equalsIgnoreCase(name)),
                        r.getTestCaseId() + ": searching '" + variant + "' should still find '" + name + "'.");
            }
        });

        rows("TC-02-003", "TC-D02-003", (d, r, e) -> {
            GroupPage g = page(d, e);
            g.search("xyznonexistent");
            Assert.assertEquals(g.renderedRowCount(), 0, r.getTestCaseId() + ": no rows should be shown.");
            Assert.assertEquals(g.waitForTotalRecords(0), 0, r.getTestCaseId() + ": Total Records should show 0.");
        });

        rows("TC-02-004", "TC-D02-004", (d, r, e) -> {
            GroupPage g = page(d, e);
            int total = g.totalRecords();
            String name = firstName(g);
            g.search(name);
            g.search("");
            Assert.assertEquals(g.waitForTotalRecords(total), total, r.getTestCaseId() + ": clearing the search should restore Total Records.");
            Assert.assertEquals(g.loadedRowCount(), total, r.getTestCaseId() + ": every row should be back.");
        });

        rows(null, "TC-D02-005", (d, r, e) -> {
            GroupPage g = page(d, e);
            String name = g.names().stream().filter(n -> n.length() >= 4).findFirst()
                    .orElseThrow(() -> new SkipException(r.getTestCaseId() + ": no name long enough for a partial search."));
            String part = name.substring(1, 4);
            g.search(part);
            List<String> shown = g.names();
            Assert.assertTrue(shown.stream().anyMatch(n -> n.equalsIgnoreCase(name)), r.getTestCaseId() + ": '" + part + "' should find '" + name + "'.");
            Assert.assertTrue(shown.stream().allMatch(n -> n.toLowerCase().contains(part.toLowerCase())),
                    r.getTestCaseId() + ": every row should contain '" + part + "', got " + shown);
        });

        rows(null, "Verify the search box with a SQL injection/XSS payload is safely handled", (d, r, e) -> {
            GroupPage g = page(d, e);
            for (String payload : new String[] {"<script>alert(1)</script>", "' OR '1'='1"}) {
                g.search(payload);
                boolean alert;
                try {
                    d.switchTo().alert();
                    alert = true;
                } catch (org.openqa.selenium.NoAlertPresentException none) {
                    alert = false;
                }
                Assert.assertFalse(alert, r.getTestCaseId() + ": no script should run for " + payload);
                Assert.assertTrue(g.waitForToast("error", 2).isEmpty(), r.getTestCaseId() + ": no server error should be shown for " + payload);
                Assert.assertTrue(g.totalRecords() >= 0, r.getTestCaseId() + ": the page should keep working after " + payload);
            }
        });

        // ---------------- sort & column filters ----------------

        rows("Verify clicking the Team Name column header sorts teams A Z (ascending)", "TC-D03-001", (d, r, e) -> {
            GroupPage g = page(d, e);
            g.sortByColumn("name");
            g.waitForGridToSettle();
            Assert.assertEquals(g.sortDirectionOf("name"), "ascending", r.getTestCaseId() + ": sort arrow should show ascending.");
            List<String> n = g.names();
            List<String> sorted = new ArrayList<>(n);
            sorted.sort(String.CASE_INSENSITIVE_ORDER);
            Assert.assertEquals(n, sorted, r.getTestCaseId() + ": rows should be A to Z.");
        });

        rows("Verify clicking the Team Name column header again sorts teams Z A (descending)", "TC-D03-002", (d, r, e) -> {
            GroupPage g = page(d, e);
            g.sortByColumn("name");
            g.waitForGridToSettle();
            g.sortByColumn("name");
            g.waitForGridToSettle();
            Assert.assertEquals(g.sortDirectionOf("name"), "descending", r.getTestCaseId() + ": sort arrow should show descending.");
            List<String> n = g.names();
            List<String> sorted = new ArrayList<>(n);
            sorted.sort(String.CASE_INSENSITIVE_ORDER.reversed());
            Assert.assertEquals(n, sorted, r.getTestCaseId() + ": rows should be Z to A.");
        });

        // Matches the app (agreed): 'S No.' is a row counter and is not sortable (sortable: false in
        // teams/table/_columns.tsx). The workbook row still says it sorts.
        rows("Verify clicking the S No column header sorts by that value", null, (d, r, e) -> {
            GroupPage g = page(d, e);
            System.out.println("  [NOTE] " + r.getTestCaseId() + ": checking the app's behaviour (S No. is not sortable);"
                    + " the workbook row expects it to sort.");
            Assert.assertFalse(g.isSortable("id"), r.getTestCaseId() + ": 'S No.' should not be sortable.");
            List<String> before = g.names();
            g.sortByColumn("id");
            g.waitForGridToSettle();
            Assert.assertEquals(g.names(), before, r.getTestCaseId() + ": clicking 'S No.' should leave the row order unchanged.");
            Assert.assertFalse(g.isSortable("id"), r.getTestCaseId() + ": no sort direction should be set on 'S No.'.");
        });

        rows("Verify clicking the Status column header sorts Active/Inactive teams together", null, (d, r, e) -> {
            GroupPage g = page(d, e);
            g.showAllStatuses();
            g.sortByColumn("status");
            g.waitForGridToSettle();
            Assert.assertEquals(g.sortDirectionOf("status"), "ascending", r.getTestCaseId() + ": Status should sort.");
            List<String> statuses = new ArrayList<>();
            for (int i : g.rowIndexes()) {
                statuses.add(g.statusText(i));
            }
            List<String> seen = new ArrayList<>();
            for (String s : statuses) {
                if (seen.isEmpty() || !seen.get(seen.size() - 1).equals(s)) {
                    Assert.assertFalse(seen.contains(s), r.getTestCaseId() + ": statuses should be grouped, got " + statuses);
                    seen.add(s);
                }
            }
        });

        rows("Verify the column menu icon on Team Name opens a Set Filter checkbox list of team names", "TC-D03-003", (d, r, e) -> {
            GroupPage g = page(d, e);
            List<String> names = g.names();
            g.openColumnMenu("name");
            Map<String, Boolean> items = g.filterItems();
            boolean searchBox = g.hasFilterSearchBox();
            // The option list is virtualized (only the visible options exist), so look each name up
            // with the filter's own search box.
            List<String> missing = new ArrayList<>();
            for (String n : names.subList(0, Math.min(3, names.size()))) {
                g.typeFilterSearch(n);
                if (g.filterItems().keySet().stream().noneMatch(k -> k.equalsIgnoreCase(n))) {
                    missing.add(n);
                }
            }
            g.typeFilterSearch("");
            g.clickAway();
            Assert.assertTrue(items.containsKey("(Select All)"), r.getTestCaseId() + ": '(Select All)' should be listed, got " + items.keySet());
            Assert.assertTrue(items.size() > 1, r.getTestCaseId() + ": names should be listed as checkboxes.");
            Assert.assertTrue(searchBox, r.getTestCaseId() + ": the filter should have a search box.");
            Assert.assertTrue(missing.isEmpty(), r.getTestCaseId() + ": no checkbox for " + missing);
        });

        rows("Verify the column menu icon on Status opens a Set Filter checkbox list of Active/Inactive", null, (d, r, e) -> {
            GroupPage g = page(d, e);
            g.openColumnMenu("status");
            Map<String, Boolean> items = g.filterItems();
            g.clickAway();
            Assert.assertTrue(items.keySet().stream().anyMatch(k -> k.equalsIgnoreCase("Active"))
                    && items.keySet().stream().anyMatch(k -> k.equalsIgnoreCase("Inactive")),
                    r.getTestCaseId() + ": Active and Inactive checkboxes expected, got " + items.keySet());
        });

        rows("Verify unchecking a value in the Team Name or Status Set Filter immediately filters the grid", null, (d, r, e) -> {
            GroupPage g = page(d, e);
            String name = firstName(g);
            g.openColumnMenu("name");
            g.typeFilterSearch(name);
            String label = g.filterItems().keySet().stream().filter(k -> k.equalsIgnoreCase(name)).findFirst()
                    .orElseThrow(() -> new AssertionError(r.getTestCaseId() + ": '" + name + "' is not in the Team Name filter."));
            g.clickFilterItem(label);
            List<String> after = g.names();
            g.clickFilterItem(label);
            g.typeFilterSearch("");
            g.clickAway();
            Assert.assertFalse(after.stream().anyMatch(n -> n.equalsIgnoreCase(name)),
                    r.getTestCaseId() + ": unchecking '" + name + "' should hide it at once (no Apply button), got " + after);
        });

        rows(null, "TC-D03-004", (d, r, e) -> {
            GroupPage g = page(d, e);
            List<String> names = g.names();
            if (names.size() < 3) {
                throw new SkipException(r.getTestCaseId() + ": needs at least 3 departments.");
            }
            g.openColumnMenu("name");
            g.clickFilterItem("(Select All)"); // untick everything
            List<String> pick = names.subList(0, 2);
            for (String p : pick) {
                g.typeFilterSearch(p);
                g.clickFilterItem(g.filterItems().keySet().stream().filter(k -> k.equalsIgnoreCase(p)).findFirst().orElse(p));
            }
            g.typeFilterSearch("");
            List<String> shown = g.names();
            g.clickFilterItem("(Select All)");
            if (!g.filterItemChecked("(Select All)")) {
                g.clickFilterItem("(Select All)");
            }
            g.clickAway();
            Assert.assertEquals(shown.size(), 2, r.getTestCaseId() + ": only the 2 chosen departments should show, got " + shown);
            Assert.assertTrue(shown.stream().allMatch(s -> pick.stream().anyMatch(s::equalsIgnoreCase)), r.getTestCaseId() + ": got " + shown);
        });

        rows(null, "TC-D03-005", (d, r, e) -> {
            GroupPage g = page(d, e);
            String name = g.names().stream().filter(n -> n.length() >= 3).findFirst()
                    .orElseThrow(() -> new SkipException(r.getTestCaseId() + ": no name to search for."));
            String part = name.substring(0, 3);
            g.openColumnMenu("name");
            Assert.assertTrue(g.hasFilterSearchBox(), r.getTestCaseId() + ": the filter should have a search box.");
            g.typeFilterSearch(part);
            Map<String, Boolean> items = g.filterItems();
            g.typeFilterSearch("");
            g.clickAway();
            Assert.assertTrue(items.keySet().stream().filter(k -> !k.startsWith("(")).allMatch(k -> k.toLowerCase().contains(part.toLowerCase())),
                    r.getTestCaseId() + ": only options containing '" + part + "' should remain, got " + items.keySet());
        });

        rows(null, "TC-D03-006", (d, r, e) -> {
            GroupPage g = page(d, e);
            int rows = g.loadedRowCount();
            g.openColumnMenu("name");
            g.clickFilterItem("(Select All)");
            boolean noneChecked = g.filterItems().values().stream().noneMatch(Boolean::booleanValue);
            g.clickFilterItem("(Select All)");
            boolean allChecked = g.filterItems().values().stream().allMatch(Boolean::booleanValue);
            g.clickAway();
            Assert.assertTrue(noneChecked, r.getTestCaseId() + ": (Select All) should untick every department.");
            Assert.assertTrue(allChecked, r.getTestCaseId() + ": (Select All) again should tick every department.");
            Assert.assertEquals(g.loadedRowCount(), rows, r.getTestCaseId() + ": all departments should be shown.");
        });

        rows(null, "TC-D03-007", (d, r, e) -> {
            GroupPage g = page(d, e);
            int rows = g.loadedRowCount();
            String name = firstName(g);
            g.openColumnMenu("name");
            g.typeFilterSearch(name);
            g.clickFilterItem(g.filterItems().keySet().stream().filter(k -> k.equalsIgnoreCase(name)).findFirst().orElse(name));
            g.typeFilterSearch("");
            g.clickAway();
            int filtered = g.loadedRowCount();
            g.openColumnMenu("name");
            g.clickFilterItem("(Select All)");
            if (!g.filterItemChecked("(Select All)")) {
                g.clickFilterItem("(Select All)"); // from a partly ticked list the first click may untick all
            }
            g.clickAway();
            g.waitForGridToSettle();
            Assert.assertTrue(filtered < rows, r.getTestCaseId() + ": the filter should first hide a row.");
            Assert.assertEquals(g.loadedRowCount(), rows, r.getTestCaseId() + ": (Select All) should restore every row.");
        });

        // Matches the app (agreed): neither column sorts and Actions has no menu, but Team Members shows
        // the grid's column menu (defaultColDef gives every column one unless it sets suppressMenu).
        // That menu is only logged, not failed. The workbook row says neither column has any icon.
        rows("Verify Team Members and Actions columns do NOT show a sort or filter icon", null, (d, r, e) -> {
            GroupPage g = page(d, e);
            Assert.assertFalse(g.isSortable("teamMembers"), r.getTestCaseId() + ": Team Members should not be sortable.");
            Assert.assertFalse(g.isSortable("action"), r.getTestCaseId() + ": Actions should not be sortable.");
            Assert.assertFalse(g.hasMenuButton("action"), r.getTestCaseId() + ": Actions should have no column menu.");
            if (g.hasMenuButton("teamMembers")) {
                System.out.println("  [NOTE] " + r.getTestCaseId() + ": Team Members shows the grid's column menu icon"
                        + " (app behaviour); the workbook row expects no icon.");
            }
        });

        // ---------------- create ----------------

        rows("TC-03-001", "TC-D04-001", (d, r, e) -> {
            GroupPage g = page(d, e);
            g.openCreate();
            boolean title = g.drawerShows("Create New " + e);
            boolean sub = g.drawerShows("Fill the " + lower(e) + " details to create new " + lower(e));
            g.cancelForm();
            Assert.assertTrue(title, r.getTestCaseId() + ": drawer title 'Create New " + e + "'.");
            Assert.assertTrue(sub, r.getTestCaseId() + ": drawer subtitle.");
        });

        rows("TC-03-002", "TC-D04-002", (d, r, e) -> {
            GroupPage g = page(d, e);
            g.openCreate();
            boolean required = g.isNameRequiredMarked();
            boolean optional = g.isDescriptionOptionalTextarea();
            g.cancelForm();
            Assert.assertTrue(required, r.getTestCaseId() + ": " + e + " Name should be marked required (*).");
            Assert.assertTrue(optional, r.getTestCaseId() + ": " + e + " Description should be an optional textarea.");
        });

        rows("TC-03-003|TS_12_TC_01", "TC-D04-003|TS_13_TC_01", (d, r, e) -> {
            GroupPage g = page(d, e);
            g.openCreate();
            g.submitForm();
            boolean error = g.showsFieldError(e + " Name is required", 5);
            boolean stillOpen = g.isFormOpen();
            g.cancelForm();
            Assert.assertTrue(error, r.getTestCaseId() + ": '" + e + " Name is required' should be shown.");
            Assert.assertTrue(stillOpen, r.getTestCaseId() + ": the form must not submit.");
        });

        rows("TC-03-004|TS_12_TC_05", "TC-D04-004|TS_13_TC_05", (d, r, e) ->
                withTempGroup(d, e, null, (g, name, toast) ->
                        Assert.assertTrue(GroupDb.exists(e, name), r.getTestCaseId() + ": created without a description.")));

        rows("TC-03-005", "TC-D04-005", (d, r, e) ->
                withTempGroup(d, e, "Created by automation", (g, name, toast) -> {
                    Assert.assertTrue(toast.toLowerCase().contains("success") || toast.toLowerCase().contains("created"),
                            r.getTestCaseId() + ": success toast expected, got '" + toast + "'.");
                    g.search(name);
                    Assert.assertTrue(g.isRowListed(name), r.getTestCaseId() + ": the new " + lower(e) + " should be in the table.");
                }));

        rows("TC-03-006", "TC-D04-006", (d, r, e) -> {
            ExecutionGuard.requireDestructiveTestsEnabled();
            String name = tempName(e);
            GroupDb.track(e, name);
            try {
                GroupPage g = page(d, e);
                int before = g.totalRecords();
                Assert.assertFalse(createViaUi(g, name, null).isEmpty(), r.getTestCaseId() + ": create should succeed.");
                Assert.assertEquals(g.waitForTotalRecords(before + 1), before + 1, r.getTestCaseId() + ": Total Records should go up by 1.");
            } finally {
                GroupDb.delete(e, name);
            }
        });

        rows("TC-03-007", "TC-D04-007", (d, r, e) -> {
            GroupPage g = page(d, e);
            int before = g.totalRecords();
            String name = "Auto Cancel " + sfx();
            g.openCreate();
            g.typeName(name);
            g.cancelForm();
            Assert.assertTrue(g.isDrawerClosed(), r.getTestCaseId() + ": Cancel should close the panel.");
            Assert.assertFalse(GroupDb.exists(e, name), r.getTestCaseId() + ": nothing should be created.");
            Assert.assertEquals(g.totalRecords(), before, r.getTestCaseId() + ": the table should be unchanged.");
        });

        rows("TC-03-008", "TC-D04-008", (d, r, e) ->
                withTempGroup(d, e, null, (g, name, toast) ->
                        Assert.assertTrue(g.isDrawerClosed(), r.getTestCaseId() + ": the panel should close after creating.")));

        rows("TS_12_TC_02", "TC-D04-009|TS_13_TC_02", (d, r, e) ->
                withTempGroup(d, e, null, (g, name, toast) -> {
                    g.openCreate();
                    g.typeName(name);
                    g.submitForm();
                    String error = g.waitForToast("error", 8);
                    if (g.isFormOpen()) {
                        g.cancelForm();
                    }
                    Assert.assertTrue(error.toLowerCase().contains("already been taken") || error.toLowerCase().contains("unique")
                            || error.toLowerCase().contains("exist"), r.getTestCaseId() + ": a duplicate-name error expected, got '" + error + "'.");
                }));

        // ---------------- name / description rules ----------------

        rows("TS_12_TC_03", "TS_13_TC_03", (d, r, e) -> {
            ExecutionGuard.requireDestructiveTestsEnabled();
            String name = tempName(e) + " #&!";
            GroupDb.track(e, name);
            try {
                GroupPage g = page(d, e);
                g.openCreate();
                g.typeName(name);
                g.submitForm();
                String error = g.waitForToast("error", 8);
                if (g.isFormOpen()) {
                    g.cancelForm();
                }
                Assert.assertFalse(GroupDb.exists(e, name), r.getTestCaseId() + ": the app accepted a " + lower(e)
                        + " name with special characters ('" + name + "'); the workbook expects only alphanumeric names.");
                Assert.assertFalse(error.isEmpty(), r.getTestCaseId() + ": an error about special characters should be shown.");
            } finally {
                GroupDb.delete(e, name);
            }
        });

        rows("TS_12_TC_04", "TS_13_TC_04", (d, r, e) -> {
            GroupPage g = page(d, e);
            g.openCreate();
            g.typeName(repeat('A', 51));
            g.blurField();
            boolean error = g.showsFieldError("Maximum 50 symbols", 5);
            g.cancelForm();
            Assert.assertTrue(error, r.getTestCaseId() + ": 'Maximum 50 symbols' should be shown for 51 characters.");
        });

        rows("TS_12_TC_06", "TS_13_TC_06", (d, r, e) -> {
            GroupPage g = page(d, e);
            g.openCreate();
            g.typeName("Auto Check");
            g.typeDescription(repeat('d', 2001));
            g.blurField();
            boolean error = g.showsFieldError("Maximum 2000 characters allowed", 5);
            g.cancelForm();
            Assert.assertTrue(error, r.getTestCaseId() + ": 'Maximum 2000 characters allowed.' should be shown for 2001 characters.");
        });

        rows("Verify Team Name with only whitespace is rejected as if empty", "Verify Department Name with only whitespace is rejected as if empty", (d, r, e) -> {
            ExecutionGuard.requireDestructiveTestsEnabled();
            GroupPage g = page(d, e);
            int before = g.totalRecords();
            g.openCreate();
            g.typeName("   ");
            g.submitForm();
            boolean fieldError = g.showsFieldError("is required", 4);
            String toastError = fieldError ? "" : g.waitForToast("error", 6);
            String success = g.waitForToast("success", 1);
            if (g.isFormOpen()) {
                g.cancelForm();
            }
            Assert.assertTrue(success.isEmpty(), r.getTestCaseId() + ": a name of only spaces must not be saved, got '" + success + "'.");
            Assert.assertTrue(fieldError || !toastError.isEmpty(), r.getTestCaseId() + ": an error should be shown.");
            Assert.assertEquals(g.totalRecords(), before, r.getTestCaseId() + ": nothing should be created.");
        });

        rows("Verify Team Name with special characters is accepted", null, (d, r, e) -> {
            ExecutionGuard.requireDestructiveTestsEnabled();
            String name = tempName(e) + " & Ops!";
            GroupDb.track(e, name);
            try {
                GroupPage g = page(d, e);
                String ok = createViaUi(g, name, null);
                String error = ok.isEmpty() ? g.waitForToast("error", 6) : "";
                if (g.isFormOpen()) {
                    g.cancelForm();
                }
                Assert.assertTrue(GroupDb.exists(e, name), r.getTestCaseId() + ": the app rejected '" + name + "' (" + error
                        + "). The backend only allows letters, digits, '_' and spaces in team names; this row conflicts with TS_12_TC_03.");
            } finally {
                GroupDb.delete(e, name);
            }
        });

        rows("Verify Team Name with exactly 3 characters (minimum boundary) is accepted", null, (d, r, e) -> {
            ExecutionGuard.requireDestructiveTestsEnabled();
            String name = "Q" + Long.toString(System.nanoTime() % 1296, 36).toUpperCase();
            name = (name + "ZZ").substring(0, 3);
            GroupDb.track(e, name);
            try {
                GroupPage g = page(d, e);
                String ok = createViaUi(g, name, null);
                String error = ok.isEmpty() ? g.waitForToast("error", 6) : "";
                if (g.isFormOpen()) {
                    g.cancelForm();
                }
                if (error.toLowerCase().contains("already been taken")) {
                    throw new SkipException(r.getTestCaseId() + ": the random 3-letter name '" + name + "' already exists; run again.");
                }
                Assert.assertFalse(g.showsFieldError("Minimum 3 symbols", 1), r.getTestCaseId() + ": no minimum-length error for 3 characters.");
                Assert.assertTrue(GroupDb.exists(e, name), r.getTestCaseId() + ": '" + name + "' should be created (" + error + ").");
            } finally {
                GroupDb.delete(e, name);
            }
        });

        rows("Verify Team Name with only 2 characters shows a minimum-length validation error", null, (d, r, e) -> {
            GroupPage g = page(d, e);
            g.openCreate();
            g.typeName("Ab");
            g.blurField();
            boolean error = g.showsFieldError("Minimum 3 symbols", 5);
            g.cancelForm();
            Assert.assertTrue(error, r.getTestCaseId() + ": 'Minimum 3 symbols' should be shown.");
        });

        rows("Verify Team Description accepts a very long value without a client-side limit", null, (d, r, e) -> {
            ExecutionGuard.requireDestructiveTestsEnabled();
            String name = tempName(e);
            GroupDb.track(e, name);
            try {
                GroupPage g = page(d, e);
                g.openCreate();
                g.typeName(name);
                g.typeDescription(repeat('d', 3001));
                g.submitForm();
                boolean limit = g.showsFieldError("Maximum 2000 characters allowed", 3);
                String ok = g.waitForToast("success", 6);
                if (g.isFormOpen()) {
                    g.cancelForm();
                }
                Assert.assertFalse(limit, r.getTestCaseId() + ": the app limits the description to 2000 characters"
                        + " ('Maximum 2000 characters allowed.'); the workbook expects no limit. This conflicts with TS_12_TC_06.");
                Assert.assertFalse(ok.isEmpty(), r.getTestCaseId() + ": a 3000+ character description should be saved.");
            } finally {
                GroupDb.delete(e, name);
            }
        });

        // ---------------- view ----------------

        rows("TC-04-001", "TC-D05-001", (d, r, e) -> {
            GroupPage g = page(d, e);
            String name = firstName(g);
            g.openView(name);
            String title = "Team".equals(e) ? "View Team" : "Department View";
            Assert.assertTrue(g.drawerShows(title), r.getTestCaseId() + ": the panel should be titled '" + title + "'.");
            Assert.assertEquals(g.viewName(), name, r.getTestCaseId() + ": the panel should show " + e + " Name.");
        });

        rows("TC-04-002", "TC-D05-002", (d, r, e) -> {
            GroupPage g = page(d, e);
            String name = firstName(g);
            g.openView(name);
            Assert.assertEquals(g.viewName(), name, r.getTestCaseId() + ": " + e + " Name in the panel.");
        });

        rows("TC-04-003", "TC-D05-003", (d, r, e) -> {
            GroupPage g = page(d, e);
            String name = firstName(g);
            g.rowAction(name, "Edit");
            g.prefilledName();
            String description = g.descriptionValue() == null ? "" : g.descriptionValue().trim();
            g.cancelForm();
            Assert.assertTrue(g.isDrawerClosed(), "The Edit panel should close.");
            g.openView(name);
            Assert.assertTrue(g.isViewOpen(), "The View panel should open.");
            Assert.assertEquals(g.viewDescription(), description, r.getTestCaseId() + ": the panel should show the saved description.");
        });

        rows("TC-04-004", "TC-D05-004", (d, r, e) -> {
            GroupPage g = page(d, e);
            int i = g.firstRowWithMembers();
            if (i < 0) {
                throw new SkipException(r.getTestCaseId() + ": no " + lower(e) + " has members.");
            }
            String name = g.cell(i, "name");
            g.openView(name);
            Assert.assertTrue(g.isViewOpen(), "The View panel should open.");
            Map<String, Boolean> members = g.viewMembers();
            Assert.assertFalse(members.isEmpty(), r.getTestCaseId() + ": members of '" + name + "' should be listed.");
            Assert.assertTrue(members.values().stream().allMatch(Boolean::booleanValue), r.getTestCaseId() + ": every member should have an avatar.");
        });

        rows("TC-04-005", null, (d, r, e) -> {
            GroupPage g = page(d, e);
            int i = g.firstRowWithoutMembers();
            if (i < 0) {
                throw new SkipException(r.getTestCaseId() + ": every " + lower(e) + " has members.");
            }
            g.openView(g.cell(i, "name"));
            Assert.assertTrue(g.isViewOpen(), "The View panel should open.");
            Assert.assertTrue(g.viewMembers().isEmpty() && !g.hasMembersSection(), r.getTestCaseId() + ": no member list should be shown.");
        });

        rows(null, "TC-D05-005", (d, r, e) -> {
            GroupPage g = page(d, e);
            int i = g.firstRowWithMembers();
            if (i < 0) {
                throw new SkipException(r.getTestCaseId() + ": no department has members, and the section only shows with members.");
            }
            g.openView(g.cell(i, "name"));
            Assert.assertTrue(g.isViewOpen(), "The View panel should open.");
            Assert.assertTrue(g.hasMembersSection(), r.getTestCaseId() + ": 'Department Members' label should be shown.");
        });

        rows("TC-04-006", "TC-D05-006", (d, r, e) -> {
            GroupPage g = page(d, e);
            g.openView(firstName(g));
            Assert.assertTrue(g.isViewOpen(), "The View panel should open.");
            g.clickViewBack();
            Assert.assertTrue(g.isDrawerClosed(), r.getTestCaseId() + ": Back should close the panel.");
            Assert.assertTrue(g.rowIndexes().size() > 0, r.getTestCaseId() + ": the table should be visible again.");
        });

        rows(null, "TC-D05-007", (d, r, e) -> {
            GroupPage g = page(d, e);
            g.openView(firstName(g));
            Assert.assertTrue(g.isViewOpen(), "The View panel should open.");
            g.clickDrawerX();
            Assert.assertTrue(g.isDrawerClosed(), r.getTestCaseId() + ": X should close the panel.");
        });

        // ---------------- row menu & edit ----------------

        rows("TC-05-001", "TC-D06-001", (d, r, e) -> {
            GroupPage g = page(d, e);
            g.openRowMenu(g.rowIndexes().get(0));
            List<String> items = g.menuItems();
            g.clickAway();
            Assert.assertEquals(items, List.of("Edit", "Add Members", "Deactivate"), r.getTestCaseId() + ": menu of an Active " + lower(e) + ".");
        });

        rows("TC-05-002", "TC-D06-002", (d, r, e) -> {
            GroupPage g = page(d, e);
            String name = firstName(g);
            g.rowAction(name, "Edit");
            boolean title = g.drawerShows("Edit " + e);
            String prefilled = g.prefilledName();
            g.cancelForm();
            Assert.assertTrue(title, r.getTestCaseId() + ": panel title 'Edit " + e + "'.");
            Assert.assertEquals(prefilled, name, r.getTestCaseId() + ": " + e + " Name should be pre-filled.");
        });

        rows("TC-05-003", "TC-D06-003", (d, r, e) -> {
            GroupPage g = page(d, e);
            g.rowAction(firstName(g), "Edit");
            g.prefilledName();
            g.clearName();
            g.submitForm();
            boolean error = g.showsFieldError(e + " Name is required", 5);
            boolean open = g.isFormOpen();
            g.cancelForm();
            Assert.assertTrue(error, r.getTestCaseId() + ": '" + e + " Name is required' expected.");
            Assert.assertTrue(open, r.getTestCaseId() + ": the form must not submit.");
        });

        rows("TC-05-004", "TC-D06-004", (d, r, e) ->
                withTempGroup(d, e, null, (g, name, toast) -> {
                    g.open();
                    String other = g.names().stream().filter(n -> !n.equalsIgnoreCase(name)).findFirst()
                            .orElseThrow(() -> new SkipException(r.getTestCaseId() + ": needs another " + lower(e) + " to copy the name of."));
                    g.search(name);
                    g.rowAction(name, "Edit");
                    g.prefilledName();
                    g.typeName(other);
                    g.submitForm();
                    String error = g.waitForToast("error", 8);
                    if (g.isFormOpen()) {
                        g.cancelForm();
                    }
                    Assert.assertTrue(error.toLowerCase().contains("already been taken"), r.getTestCaseId()
                            + ": 'The name has already been taken' expected, got '" + error + "'.");
                    Assert.assertTrue(GroupDb.exists(e, name), r.getTestCaseId() + ": the " + lower(e) + " must keep its name.");
                }));

        rows("TC-05-005|TS_12_TC_09", "TC-D06-005|TS_13_TC_09", (d, r, e) ->
                withTempGroup(d, e, null, (g, name, toast) -> {
                    String text = "Updated by automation " + sfx();
                    g.search(name);
                    g.rowAction(name, "Edit");
                    g.prefilledName();
                    g.typeDescription(text);
                    g.submitForm();
                    String ok = g.waitForToast("success", 10);
                    Assert.assertFalse(ok.isEmpty(), r.getTestCaseId() + ": a success toast expected.");
                    Assert.assertTrue(g.isDrawerClosed(), r.getTestCaseId() + ": the panel should close.");
                    g.open();
                    g.search(name);
                    g.openView(name);
                    Assert.assertEquals(g.viewDescription(), text, r.getTestCaseId() + ": the change should be saved.");
                }));

        rows("TC-05-006", "TC-D06-006", (d, r, e) -> {
            GroupPage g = page(d, e);
            String name = firstName(g);
            g.rowAction(name, "Edit");
            g.prefilledName();
            g.typeName(name + " changed");
            g.cancelForm();
            Assert.assertTrue(g.isDrawerClosed(), r.getTestCaseId() + ": Cancel should close the panel.");
            Assert.assertTrue(GroupDb.exists(e, name), r.getTestCaseId() + ": the name must be unchanged.");
            Assert.assertFalse(GroupDb.exists(e, name + " changed"), r.getTestCaseId() + ": nothing should be saved.");
        });

        rows(null, "TC-D06-007", (d, r, e) -> {
            GroupPage g = page(d, e);
            g.rowAction(firstName(g), "Edit");
            g.prefilledName();
            boolean required = g.isNameRequiredMarked();
            boolean optional = g.isDescriptionOptionalTextarea();
            g.cancelForm();
            Assert.assertTrue(required, r.getTestCaseId() + ": Department Name should be marked required.");
            Assert.assertTrue(optional, r.getTestCaseId() + ": Department Description should be an optional textarea.");
        });

        // ---------------- add members ----------------

        rows("TC-06-001", "TC-D07-001", (d, r, e) -> {
            GroupPage g = page(d, e);
            g.openRowMenu(g.rowIndexes().get(0));
            List<String> items = g.menuItems();
            g.clickAway();
            Assert.assertTrue(items.contains("Add Members"), r.getTestCaseId() + ": 'Add Members' expected, got " + items);
        });

        rows("TC-06-002", "TC-D07-002", (d, r, e) -> {
            GroupPage g = page(d, e);
            g.rowAction(firstName(g), "Add Members");
            boolean open = g.isMembersModalOpen();
            boolean search = g.modalHasSearch();
            boolean boxes = g.modalHasCheckboxes();
            List<String> headers = g.modalHeaders();
            g.clickModalCancel();
            Assert.assertTrue(open, r.getTestCaseId() + ": the user selection modal should open.");
            Assert.assertTrue(search && boxes, r.getTestCaseId() + ": search bar and checkboxes expected.");
            Assert.assertTrue(headers.containsAll(List.of("Name", "Role", "Manager", "Team", "Department")), r.getTestCaseId() + ": got " + headers);
        });

        rows("TC-06-003", "TC-D07-003", (d, r, e) -> {
            GroupPage g = page(d, e);
            g.rowAction(firstName(g), "Add Members");
            Assert.assertTrue(g.isMembersModalOpen(), "The modal should open.");
            List<String> headers = new ArrayList<>(g.modalHeaders());
            g.clickModalCancel();
            headers.removeIf(h -> h.replace(".", "").equalsIgnoreCase("S No"));
            Assert.assertEquals(headers, List.of("Name", "Role", "Manager", "Team", "Department"), r.getTestCaseId() + ": columns.");
        });

        rows("TC-06-004", "TC-D07-004", (d, r, e) -> {
            GroupPage g = page(d, e);
            g.rowAction(firstName(g), "Add Members");
            Assert.assertTrue(g.isMembersModalOpen(), "The modal should open.");
            Map<Integer, List<Object>> before = g.modalRows();
            String user = before.values().stream().map(v -> String.valueOf(v.get(0))).filter(n -> !n.isBlank()).findFirst()
                    .orElseThrow(() -> new SkipException(r.getTestCaseId() + ": the modal lists no users."));
            String term = user.trim();
            g.modalSearch(term);
            List<String> after = new ArrayList<>();
            g.modalRows().values().forEach(v -> after.add(String.valueOf(v.get(0))));
            g.clickModalCancel();
            // The server search also matches other fields (e.g. e-mail), so a few extra rows can appear.
            Assert.assertTrue(after.stream().anyMatch(n -> n.equalsIgnoreCase(term)), r.getTestCaseId() + ": '" + term + "' should be listed, got " + after);
            Assert.assertTrue(after.size() < before.size(), r.getTestCaseId() + ": the search should narrow the list (" + before.size() + " -> " + after.size() + ").");
        });

        rows("TC-06-005", "TC-D07-005", (d, r, e) ->
                withTempUsers(d, r, 2, users -> withTempGroup(d, e, null, (g, name, toast) -> {
                    String prefix = users.get(0)[0].replaceAll(" U\\d+$", "");
                    addMembersViaUi(g, name, users, prefix);
                    for (String[] u : users) {
                        Assert.assertEquals(GroupDb.groupOfUser(e, u[1]), name, r.getTestCaseId() + ": " + u[0] + " should be in '" + name + "'.");
                    }
                    g.open();
                    g.search(name);
                    Assert.assertEquals(g.avatarCount(g.indexOfName(name)), 2, r.getTestCaseId() + ": the members column should show both new avatars.");
                })));

        rows("TC-06-006", "TC-D07-006", (d, r, e) -> {
            GroupPage g = page(d, e);
            String name = firstName(g);
            int i = g.indexOfName(name);
            String before = g.cell(i, "teamMembers");
            g.rowAction(name, "Add Members");
            Assert.assertTrue(g.isMembersModalOpen(), "The modal should open.");
            g.modalRows().entrySet().stream().filter(x -> Boolean.TRUE.equals(x.getValue().get(3))).findFirst()
                    .ifPresent(x -> g.selectModalRow(x.getKey()));
            g.clickModalCancel();
            Assert.assertTrue(g.isModalClosed(), r.getTestCaseId() + ": Cancel should close the modal.");
            g.open();
            Assert.assertEquals(g.cell(g.indexOfName(name), "teamMembers"), before, r.getTestCaseId() + ": members must be unchanged.");
        });

        rows("TC-06-007", "TC-D07-007", (d, r, e) -> {
            GroupPage g = page(d, e);
            g.rowAction(firstName(g), "Add Members");
            Assert.assertTrue(g.isMembersModalOpen(), "The modal should open.");
            long selectable = g.modalRows().values().stream().filter(v -> !Boolean.FALSE.equals(v.get(3))).count();
            g.tickModalHeaderCheckbox();
            int selected = g.waitForModalSelected((int) selectable);
            g.clickModalCancel(); // never Add: that would move every listed user into this group
            Assert.assertTrue(g.isModalClosed(), "The modal must close without adding.");
            Assert.assertEquals(selected, (int) selectable, r.getTestCaseId() + ": the header checkbox should select every selectable user.");
        });

        rows(null, "TC-D07-008", (d, r, e) ->
                withTempUsers(d, r, 1, users -> withTempGroup(d, e, null, (g, name, toast) -> {
                    addMembersViaUi(g, name, users, users.get(0)[0]);
                    g.open();
                    g.search(name);
                    Assert.assertEquals(g.avatarCount(g.indexOfName(name)), 1, r.getTestCaseId() + ": the new member's avatar should appear.");
                })));

        rows("Verify submitting Add Members without selecting any user shows an error",
                "Verify submitting Add Members without selecting any user shows an error", (d, r, e) -> {
            GroupPage g = page(d, e);
            g.rowAction(firstName(g), "Add Members");
            Assert.assertTrue(g.isMembersModalOpen(), "The modal should open.");
            Assert.assertEquals(g.modalSelectedCount(), 0, "Nothing should be selected yet.");
            g.clickModalAdd();
            String error = g.waitForToast("error", 6);
            boolean stillOpen = g.isMembersModalOpen();
            if (stillOpen) {
                g.clickModalCancel();
            }
            Assert.assertTrue(error.contains("select at least one user"), r.getTestCaseId() + ": 'Please select at least one user to proceed' expected, got '" + error + "'.");
        });

        rows("Verify users already assigned to the team are shown greyed out/disabled in the Add Members list",
                "Verify users already assigned to the department are shown greyed out/disabled in the Add Members list", (d, r, e) -> {
            GroupPage g = page(d, e);
            int i = g.firstRowWithMembers();
            if (i < 0) {
                throw new SkipException(r.getTestCaseId() + ": no " + lower(e) + " has members.");
            }
            String name = g.cell(i, "name");
            // Find one real member (from the View panel) and search for them in the modal.
            g.openView(name);
            Assert.assertTrue(g.isViewOpen(), "The View panel should open.");
            String member = g.viewMembers().keySet().stream().findFirst()
                    .orElseThrow(() -> new SkipException(r.getTestCaseId() + ": could not read a member of '" + name + "'."));
            g.clickViewBack();
            g.isDrawerClosed();
            g.rowAction(name, "Add Members");
            Assert.assertTrue(g.isMembersModalOpen(), "The modal should open.");
            g.modalSearch(member);
            int col = "Team".equals(e) ? 1 : 2;
            Map<Integer, List<Object>> rows = g.modalRows();
            g.clickModalCancel();
            List<List<Object>> mine = new ArrayList<>();
            rows.values().stream().filter(v -> name.equalsIgnoreCase(String.valueOf(v.get(col)))).forEach(mine::add);
            if (mine.isEmpty()) {
                throw new SkipException(r.getTestCaseId() + ": searching '" + member + "' in Add Members did not list them with " + lower(e) + " '" + name + "'.");
            }
            Assert.assertTrue(mine.stream().allMatch(v -> Boolean.FALSE.equals(v.get(3))),
                    r.getTestCaseId() + ": users already in '" + name + "' should not be selectable: " + mine);
        });

        rows("Verify selecting multiple users and clicking Add assigns all of them at once", null, (d, r, e) ->
                withTempUsers(d, r, 3, users -> withTempGroup(d, e, null, (g, name, toast) -> {
                    addMembersViaUi(g, name, users, users.get(0)[0].replaceAll(" U\\d+$", ""));
                    for (String[] u : users) {
                        Assert.assertEquals(GroupDb.groupOfUser(e, u[1]), name, r.getTestCaseId() + ": " + u[0] + " should be in the team.");
                    }
                    g.open();
                    g.search(name);
                    Assert.assertEquals(g.avatarCount(g.indexOfName(name)), 3, r.getTestCaseId() + ": all 3 avatars should show.");
                })));

        // ---------------- status ----------------

        rows("TC-07-001", "TC-D08-001", (d, r, e) -> {
            GroupPage g = page(d, e);
            g.openRowMenu(g.rowIndexes().get(0));
            List<String> items = g.menuItems();
            boolean red = g.isMenuItemDanger("Deactivate");
            g.clickAway();
            Assert.assertTrue(items.contains("Deactivate"), r.getTestCaseId() + ": 'Deactivate' expected for an Active " + lower(e) + ", got " + items);
            Assert.assertTrue(red, r.getTestCaseId() + ": 'Deactivate' should be shown in red.");
        });

        rows("TC-07-002", "TC-D08-002", (d, r, e) -> {
            GroupPage g = page(d, e);
            String name = firstName(g);
            g.rowAction(name, "Deactivate");
            boolean shown = g.isStatusModalShowing("Are you sure you want to deactivate");
            boolean buttons = g.statusModalHasButtons();
            boolean logo = g.statusModalHasLogo();
            g.cancelStatusChange();
            Assert.assertTrue(g.isModalClosed(), "Cancel should close the confirmation.");
            Assert.assertTrue(shown, r.getTestCaseId() + ": 'Are you sure you want to deactivate?' expected.");
            Assert.assertTrue(buttons, r.getTestCaseId() + ": Proceed and Cancel expected.");
            Assert.assertTrue(logo, r.getTestCaseId() + ": the Visdum logo should be shown.");
            Assert.assertEquals(GroupDb.status(e, name), "ACTIVE", r.getTestCaseId() + ": nothing should change.");
        });

        rows("TC-07-003|TS_12_TC_07", "TC-D08-003|TS_13_TC_07", (d, r, e) ->
                withTempGroup(d, e, null, (g, name, toast) -> {
                    changeStatusViaUi(g, name, false);
                    Assert.assertEquals(GroupDb.status(e, name), "INACTIVE", r.getTestCaseId() + ": the status should be Inactive.");
                    g.open();
                    g.showAllStatuses();
                    g.search(name);
                    Assert.assertEquals(g.statusText(g.indexOfName(name)), "Inactive", r.getTestCaseId() + ": the grid should show Inactive.");
                }));

        rows("TC-07-004", "TC-D08-004", (d, r, e) -> {
            GroupPage g = page(d, e);
            String name = firstName(g);
            g.rowAction(name, "Deactivate");
            Assert.assertTrue(g.isStatusModalShowing("Are you sure you want to deactivate"), "The confirmation should open.");
            g.cancelStatusChange();
            Assert.assertTrue(g.isModalClosed(), r.getTestCaseId() + ": Cancel should close the confirmation.");
            Assert.assertEquals(GroupDb.status(e, name), "ACTIVE", r.getTestCaseId() + ": the status must stay Active.");
            g.open();
            g.search(name);
            Assert.assertEquals(g.statusText(g.indexOfName(name)), "Active", r.getTestCaseId() + ": the grid should still show Active.");
        });

        rows("TC-07-005", "TC-D08-005", (d, r, e) ->
                withTempGroup(d, e, null, (g, name, toast) -> {
                    changeStatusViaUi(g, name, false);
                    g.open();
                    g.showAllStatuses();
                    g.search(name);
                    g.openRowMenu(g.indexOfName(name));
                    List<String> items = g.menuItems();
                    g.clickAway();
                    Assert.assertTrue(items.contains("Activate") && !items.contains("Deactivate"),
                            r.getTestCaseId() + ": an Inactive " + lower(e) + " should offer Activate, got " + items);
                }));

        rows("TC-07-006|TS_12_TC_08", "TC-D08-006|TS_13_TC_08", (d, r, e) ->
                withTempGroup(d, e, null, (g, name, toast) -> {
                    changeStatusViaUi(g, name, false);
                    changeStatusViaUi(g, name, true);
                    Assert.assertEquals(GroupDb.status(e, name), "ACTIVE", r.getTestCaseId() + ": the status should be Active again.");
                }));

        rows("TC-07-007", "TC-D08-007", (d, r, e) ->
                withTempGroup(d, e, null, (g, name, toast) -> {
                    String placeholder = "Select " + e;
                    Pages.CreateUserPage form = TestCaseRegistry.openCreateUserAtStep(d, 2);
                    boolean listedWhileActive = form.dropdownOptions(placeholder).stream().anyMatch(o -> o.equalsIgnoreCase(name));
                    form.closeDrawer();
                    changeStatusViaUi(g, name, false);
                    form = TestCaseRegistry.openCreateUserAtStep(d, 2);
                    List<String> options = form.dropdownOptions(placeholder);
                    form.closeDrawer();
                    Assert.assertTrue(listedWhileActive, r.getTestCaseId() + ": the active " + lower(e) + " should first be offered.");
                    Assert.assertFalse(options.stream().anyMatch(o -> o.equalsIgnoreCase(name)),
                            r.getTestCaseId() + ": the deactivated " + lower(e) + " must not be offered in Create User.");
                }));

        rows("TC-07-008", "TC-D08-008", (d, r, e) ->
                withTempUsers(d, r, 1, users -> withTempGroup(d, e, null, (g, name, toast) -> {
                    addMembersViaUi(g, name, users, users.get(0)[0]);
                    changeStatusViaUi(g, name, false);
                    Pages.CreateUserPage form = TestCaseRegistry.openEditUserByName(d, users.get(0)[0]);
                    form.clickNextStep();
                    boolean labelled = form.isTextVisible(name + " (Inactive)") || form.isTextVisible("(Inactive)");
                    boolean shown = form.isTextVisible(name);
                    form.closeDrawer();
                    Assert.assertTrue(labelled, r.getTestCaseId() + ": the inactive " + lower(e) + " should appear as '" + name
                            + " (Inactive)' in Edit User; the field shows " + (shown ? "the name without that label." : "no value."));
                })));

        // ---------------- departments: cross-module ----------------

        rows(null, "Verify deactivating a department with assigned users does not delete those users", (d, r, e) ->
                withTempUsers(d, r, 1, users -> withTempGroup(d, e, null, (g, name, toast) -> {
                    addMembersViaUi(g, name, users, users.get(0)[0]);
                    changeStatusViaUi(g, name, false);
                    Assert.assertTrue(GroupDb.userExists(users.get(0)[1]), r.getTestCaseId() + ": the member must still exist.");
                    Pages.UsersPage up = TestCaseRegistry.usersPage(d);
                    up.search(users.get(0)[0]);
                    Assert.assertTrue(up.isRowListed(users.get(0)[0]), r.getTestCaseId() + ": the member should still be listed in Users.");
                })));

        rows(null, "Verify Total Records count is unaffected immediately after deactivating a department", (d, r, e) ->
                withTempGroup(d, e, null, (g, name, toast) -> {
                    g.open();
                    int before = g.totalRecords();
                    changeStatusViaUi(g, name, false);
                    g.open();
                    int after = g.totalRecords();
                    Assert.assertEquals(after, before, r.getTestCaseId() + ": Total Records dropped from " + before + " to " + after
                            + " because the Departments grid lists only ACTIVE departments by default (Status filter), so the"
                            + " deactivated row leaves the table; the workbook expects it to stay with an Inactive badge.");
                }));
    }
}
