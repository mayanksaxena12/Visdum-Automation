package utilities;

import Pages.RateTableListPage;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.openqa.selenium.WebDriver;
import org.testng.Assert;
import org.testng.SkipException;

/**
 * Rate Table rows of ticket V20-1928 (Active / Inactive status on the Rate Tables listing), read from
 * {@code v20-1928-ratetable-testcases.xlsx} (run with {@code -Dexcel.file=src/test/resources/v20-1928-ratetable-testcases.xlsx}).
 * Row IDs are {@code V20-1928-TC01..TC53}, the IDs of the QA execution report.
 *
 * <p>This class holds the READ-ONLY rows: they open the listing, filters, row menus, the confirmation modal (always
 * cancelled) and the View drawer. Expected results are the ticket's, so a row FAILS when the deployed screen still
 * deviates from the ticket (the QA report's bugs: Inactive tables hidden by default, search skipping Inactive tables,
 * modal wording, no Edit action in View Details). Data comes from org 94's {@code rates} table with SELECTs only.
 */
public final class RateTableRowActions {

    private static final int ORG = 94;

    private RateTableRowActions() {
    }

    // ------------------------------------------------------------------ SELECT-only helpers

    private static List<String> namesWithStatus(String status) {
        List<String> out = new ArrayList<>();
        try (Connection c = ForceEndPlanDbHelper.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT name FROM rates WHERE organization_id = ? AND status = ? ORDER BY id")) {
            ps.setInt(1, ORG);
            ps.setString(2, status);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(rs.getString(1));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not read rate tables: " + e.getMessage(), e);
        }
        return out;
    }

    private static String dbStatus(String name) {
        try (Connection c = ForceEndPlanDbHelper.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT status FROM rates WHERE organization_id = ? AND name = ? LIMIT 1")) {
            ps.setInt(1, ORG);
            ps.setString(2, name);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : "";
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not read a rate table status: " + e.getMessage(), e);
        }
    }

    private static String inactiveName() {
        List<String> n = namesWithStatus("INACTIVE");
        if (n.isEmpty()) {
            throw new SkipException("Manual: organization " + ORG + " has no Inactive rate table to look at.");
        }
        // A name that is unique among rate tables keeps the grid row lookup unambiguous.
        return n.get(0);
    }

    private static String activeName(RateTableListPage p) {
        for (Map<String, String> r : p.rows()) {
            if ("Active".equalsIgnoreCase(RateTableListPage.statusOf(r))) {
                return RateTableListPage.nameOf(r);
            }
        }
        throw new SkipException("Manual: the listing shows no Active rate table.");
    }

    private static RateTableListPage list(WebDriver d) {
        RateTableListPage p = new RateTableListPage(d);
        p.openList();
        return p;
    }

    /** Opens the listing with both statuses ticked so an Inactive row can be reached. */
    private static RateTableListPage listWithAll(WebDriver d, String search) {
        RateTableListPage p = list(d);
        p.setStatusFilter(true, true);
        // The grid renders only the rows in view; searching brings the wanted row to the top.
        p.search(search);
        return p;
    }


    // ------------------------------------------------------------------ status-changing rows (GUARDED)

    private static String scalar(String sql, Object... params) {
        try (Connection c = ForceEndPlanDbHelper.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getString(1) != null ? rs.getString(1) : "";
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Database read failed: " + e.getMessage(), e);
        }
    }

    private static long idOf(String name) {
        return Long.parseLong(scalar("SELECT id FROM rates WHERE organization_id = ? AND name = ? LIMIT 1", ORG, name));
    }

    private static String refreshedAt(String name) {
        return scalar("SELECT COALESCE(CAST(data_refreshed_at AS CHAR), 'NULL') FROM rates WHERE organization_id = ? AND name = ? LIMIT 1", ORG, name);
    }

    private static int logCount(long rateId) {
        return Integer.parseInt(scalar("SELECT COUNT(*) FROM activity_log WHERE log_name = 'Rate Table' AND properties LIKE ?",
                "%\"rate_id\": " + rateId + ",%"));
    }

    private static String latestLog(long rateId, String column) {
        return scalar("SELECT " + column + " FROM activity_log WHERE log_name = 'Rate Table' AND properties LIKE ? ORDER BY id DESC LIMIT 1",
                "%\"rate_id\": " + rateId + ",%");
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** Polls the database until the table has this status (the PATCH finishes just after the modal closes). */
    private static boolean waitDbStatus(String name, String want, int seconds) {
        long end = System.currentTimeMillis() + seconds * 1000L;
        while (System.currentTimeMillis() < end) {
            if (want.equals(dbStatus(name))) {
                return true;
            }
            sleep(300); // polling the database, nothing on the page to wait for
        }
        return want.equals(dbStatus(name));
    }

    /** Opens the row menu of {@code name} (all statuses ticked, searched) and starts Deactivate / Activate up to the modal. */
    private static RateTableListPage openStatusModal(WebDriver d, String name, boolean activate) {
        RateTableListPage p = listWithAll(d, name);
        p.openRowMenu(name);
        p.clickMenuItem(activate ? "Activate" : "Deactivate");
        p.modalText();
        return p;
    }

    /** Changes the status through the UI (Proceed) and returns the toast text. */
    private static String changeStatus(WebDriver d, String name, boolean activate) {
        RateTableListPage p = openStatusModal(d, name, activate);
        p.clickModalButton("Proceed");
        String toast = p.waitToast(8);
        p.waitModalClosed();
        Assert.assertTrue(waitDbStatus(name, activate ? "ACTIVE" : "INACTIVE", 15),
                (activate ? "Activate" : "Deactivate") + " of '" + name + "' should reach the database. Toast: [" + toast + "]");
        return toast;
    }

    /**
     * GUARDED. Picks an Active rate table of org 94 with no data and no plan using it ("Plans using this Rate Table (0)"),
     * runs {@code body} with its name and ALWAYS puts it back to Active afterwards (checked in the database).
     */
    private static void scratchTable(WebDriver d, java.util.function.Consumer<String> body) {
        ExecutionGuard.requireDestructiveTestsEnabled();
        String name = null;
        for (String cand : new String[] {"wertyui", "Emplo", "Table 3"}) {
            if (!"ACTIVE".equals(dbStatus(cand))) {
                continue;
            }
            RateTableListPage p = listWithAll(d, cand);
            String drawer = p.viewDetails(cand);
            p.closeDrawerWithBack();
            if (drawer.contains("Plans using this Rate Table (0)")) {
                name = cand;
                break;
            }
        }
        if (name == null) {
            throw new SkipException("Manual: no Active rate table in organization " + ORG + " is free of plans, so none can be switched safely.");
        }
        System.out.println("[INFO] scratch rate table: " + name);
        try {
            body.accept(name);
        } finally {
            try {
                new Pages.OtpFlowPage(d).setNetwork(false, 0);
            } catch (RuntimeException ignored) {
                // not emulating offline
            }
            if (!"ACTIVE".equals(dbStatus(name))) {
                try {
                    changeStatus(d, name, true);
                } catch (RuntimeException e) {
                    System.err.println("[CLEANUP] could not re-activate rate table '" + name + "' - do it by hand: " + e.getMessage());
                }
            }
            System.out.println("[INFO] scratch rate table '" + name + "' final status: " + dbStatus(name));
        }
    }

    private static void registerStatusRows(String t) {
        reg(t + "TC25", (d, r) -> {
            // GUARDED: deactivates an Active org-94 table that plans use, checks it is NOT blocked, then always restores Active.
            ExecutionGuard.requireDestructiveTestsEnabled();
            String name = null;
            for (String cand : new String[] {"Rate", "Table 2", "Table 1"}) {
                if (!"ACTIVE".equals(dbStatus(cand))) {
                    continue;
                }
                RateTableListPage p = listWithAll(d, cand);
                String drawer = p.viewDetails(cand);
                p.closeDrawerWithBack();
                if (drawer.contains("Plans using this Rate Table") && !drawer.contains("Plans using this Rate Table (0)")) {
                    name = cand;
                    break;
                }
            }
            if (name == null) {
                throw new SkipException("Manual: no Active rate table of organization " + ORG + " is used by a plan.");
            }
            try {
                String toast = changeStatus(d, name, false);
                Assert.assertEquals(dbStatus(name), "INACTIVE", "TC25: deactivating a table used by plans should not be blocked.");
                System.out.println("[INFO] TC25: '" + name + "' deactivated while used by plans, toast = '" + toast + "'");
            } finally {
                if (!"ACTIVE".equals(dbStatus(name))) {
                    try {
                        changeStatus(d, name, true);
                    } catch (RuntimeException e) {
                        System.err.println("[CLEANUP] could not re-activate rate table '" + name + "' - do it by hand: " + e.getMessage());
                    }
                }
                System.out.println("[INFO] TC25: '" + name + "' final status: " + dbStatus(name));
            }
        });

        reg(t + "TC11", (d, r) -> scratchTable(d, name -> {
            String toast = changeStatus(d, name, false);
            RateTableListPage p = listWithAll(d, name);
            Assert.assertTrue(p.visibleStatuses().contains("Inactive"), "TC11: the row should show the Inactive badge.");
            Assert.assertEquals(p.openRowMenu(name), List.of("Edit", "Activate"), "TC11: the menu should now offer Activate.");
            Assert.assertFalse(toast.isBlank(), "TC11: a success toast should show.");
            System.out.println("[INFO] TC11: toast = '" + toast + "'");
        }));

        reg(t + "TC12", (d, r) -> scratchTable(d, name -> {
            changeStatus(d, name, false);
            String toast = changeStatus(d, name, true);
            Assert.assertEquals(dbStatus(name), "ACTIVE", "TC12: the table should be Active again.");
            Assert.assertFalse(toast.isBlank(), "TC12: a success toast should show.");
            System.out.println("[INFO] TC12: toast = '" + toast + "'");
        }));

        reg(t + "TC13", (d, r) -> scratchTable(d, name -> {
            long id = idOf(name);
            int before = logCount(id);
            RateTableListPage p = openStatusModal(d, name, false);
            p.doubleClickModalButton("Proceed");
            p.waitToast(8);
            sleep(4000); // let any second request finish before counting
            int delta = logCount(id) - before;
            String status = dbStatus(name);
            String lastDescription = latestLog(id, "description");
            Assert.assertTrue(delta == 1 && "INACTIVE".equals(status),
                    "TC13: a double-clicked Proceed should change the status once (one activity-log entry, table Inactive), but "
                            + delta + " log entr" + (delta == 1 ? "y was" : "ies were") + " created, the table is " + status
                            + " and the newest log says: " + lastDescription);
        }));

        reg(t + "TC14", (d, r) -> scratchTable(d, name -> {
            long id = idOf(name);
            changeStatus(d, name, false);
            String desc = latestLog(id, "description");
            String props = latestLog(id, "properties");
            Assert.assertTrue(desc.contains("deactivated"), "TC14: the log description should say 'deactivated': " + desc);
            for (String f : new String[] {"rate_id", "rate_table_name", "old_status", "new_status"}) {
                Assert.assertTrue(props.contains(f), "TC14: the log properties should contain " + f + ": " + props);
            }
            Assert.assertTrue(props.contains("ACTIVE") && props.contains("INACTIVE"), "TC14: old and new status expected: " + props);
            Assert.assertFalse(latestLog(id, "causer_id").isBlank(), "TC14: the log should name the user (causer_id).");
            Assert.assertFalse(latestLog(id, "created_at").isBlank(), "TC14: the log should have a time.");
            Assert.assertEquals(latestLog(id, "organization"), String.valueOf(ORG), "TC14: the log should carry the organization.");
        }));

        reg(t + "TC15", (d, r) -> scratchTable(d, name -> {
            String before = refreshedAt(name);
            changeStatus(d, name, false);
            Assert.assertEquals(refreshedAt(name), before, "TC15: Deactivate must not change Last Refreshed.");
            changeStatus(d, name, true);
            Assert.assertEquals(refreshedAt(name), before, "TC15: Activate must not change Last Refreshed.");
        }));

        reg(t + "TC51", (d, r) -> scratchTable(d, name -> {
            String before = refreshedAt(name);
            changeStatus(d, name, false);
            RateTableListPage p = new RateTableListPage(d);
            p.openOperationalPage();
            Assert.assertFalse(p.operationalTabs().contains(name), "TC51: an Inactive table must have no tab.");
            changeStatus(d, name, true);
            p.openOperationalPage();
            Assert.assertTrue(p.operationalTabs().contains(name), "TC51: after Activate the tab should be back. Tabs: " + p.operationalTabs());
            Assert.assertEquals(refreshedAt(name), before, "TC51: Last Refreshed should be unchanged.");
        }));

        reg(t + "TC43", (d, r) -> scratchTable(d, name -> {
            RateTableListPage p = openStatusModal(d, name, false);
            new Pages.OtpFlowPage(d).setNetwork(true, 0);
            p.clickModalButton("Proceed");
            String toast = p.waitToast(10);
            String text = p.bodyText();
            new Pages.OtpFlowPage(d).setNetwork(false, 0);
            Assert.assertEquals(dbStatus(name), "ACTIVE", "TC43: a failed request must leave the table Active.");
            Assert.assertTrue(!toast.isBlank() || text.toLowerCase().contains("error") || text.toLowerCase().contains("retry"),
                    "TC43: an error should be shown when the status request fails. Toast: [" + toast + "]");
            System.out.println("[INFO] TC43: toast = '" + toast + "'");
        }));

        reg(t + "TC46", (d, r) -> {
            RateTableListPage p = list(d);
            String name = activeName(p);
            p.openRowMenu(name);
            p.clickMenuItem("Edit");
            p.waitForEditPage();
            String body = p.bodyText();
            Assert.assertTrue(body.contains("Review"), "TC46: Edit should open at the Review & Submit step. Page: " + body.replace('\n', ' '));
            d.get(utilities.ConfigReader.get("url") + "/plans/rate-table/list"); // leave without submitting
        });

        reg(t + "TC20", (d, r) -> scratchTable(d, name -> {
            String before = refreshedAt(name);
            changeStatus(d, name, false);
            RateTableListPage p = listWithAll(d, name);
            p.openRowMenu(name);
            p.clickMenuItem("Edit");
            p.waitForEditPage();
            new Pages.CreateRateTableWizardPage(d).clickSubmit();
            String toast = p.waitToast(10);
            System.out.println("[INFO] TC20: toast after Submit = '" + toast + "'");
            Assert.assertTrue(waitForListUrl(p), "TC20: Submit should return to the listing, at " + p.path());
            Assert.assertEquals(dbStatus(name), "INACTIVE", "TC20: editing an Inactive table must keep it Inactive.");
            Assert.assertEquals(refreshedAt(name), before, "TC20: Last Refreshed must not change.");
        }));

        reg(t + "TC47", (d, r) -> {
            RateTableListPage p = new RateTableListPage(d);
            p.openOperationalPage();
            List<String> tabs = p.operationalTabs();
            Assert.assertTrue(tabs.size() > 1, "TC47: needs at least two tables.");
            String pick = tabs.get(tabs.size() - 1);
            p.selectTab(pick);
            p.clickViewButton();
            p.waitForListLoaded();
            Assert.assertTrue(p.hasBackArrow(), "TC47: the listing should have a back arrow.");
            p.clickBackArrow();
            p.openOperationalPageNoReload();
            Assert.assertEquals(p.activeTab(), pick, "TC47: the back arrow should restore the selected tab.");
        });

        reg(t + "TC44", (d, r) -> scratchTable(d, name -> {
            RateTableListPage p = new RateTableListPage(d);
            p.openOperationalPage();
            p.selectTab(name);
            p.clickViewButton();
            p.waitForListLoaded();
            changeStatusOnOpenList(d, p, name);
            Assert.assertTrue(p.hasBackArrow(), "TC44: the listing should have a back arrow.");
            p.clickBackArrow();
            p.openOperationalPageNoReload();
            String active = p.activeTab();
            Assert.assertFalse(p.operationalTabs().contains(name), "TC44: the Inactive table must have no tab.");
            Assert.assertFalse(active.isBlank() || active.equals(name), "TC44: the page should fall back to an Active tab, but the selected tab is [" + active + "].");
        }));
    }

    private static boolean waitForListUrl(RateTableListPage p) {
        long end = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < end) {
            if ("/plans/rate-table/list".equals(p.path())) {
                return true;
            }
            sleep(300); // waiting for the app's redirect
        }
        return "/plans/rate-table/list".equals(p.path());
    }

    /** Deactivates from the listing that is already open (the selected-table state must survive, so no reload). */
    private static void changeStatusOnOpenList(WebDriver d, RateTableListPage p, String name) {
        p.search(name);
        p.openRowMenu(name);
        p.clickMenuItem("Deactivate");
        p.modalText();
        p.clickModalButton("Proceed");
        p.waitToast(8);
        p.waitModalClosed();
        Assert.assertTrue(waitDbStatus(name, "INACTIVE", 15), "Deactivate should reach the database.");
    }


    // ------------------------------------------------------------------ parity with Data Streams (read-only)

    private static void registerParityRows(String t) {
        reg(t + "TC35", (d, r) -> {
            Pages.DataStreamListPage ds = new Pages.DataStreamListPage(d);
            ds.openRawData();
            List<String> dsButtons = ds.toolbarButtons();
            RateTableListPage p = new RateTableListPage(d);
            p.openOperationalPage();
            String rt = p.bodyText();
            Assert.assertTrue(dsButtons.contains("Create") && dsButtons.contains("View"), "TC35: Raw Data should show Create and View. Found: " + dsButtons);
            Assert.assertTrue(rt.contains("Create") && rt.contains("View"), "TC35: the Rate Table page should show Create and View too.");
        });

        reg(t + "TC36", (d, r) -> {
            Pages.DataStreamListPage ds = new Pages.DataStreamListPage(d);
            ds.openList();
            List<String> dsMenu = ds.openFirstRowMenu();
            RateTableListPage p = list(d);
            List<String> rtMenu = p.openRowMenu(activeName(p));
            System.out.println("[INFO] TC36: Data Streams menu " + dsMenu + ", Rate Table menu " + rtMenu);
            List<String> dsCommon = new ArrayList<>(dsMenu);
            dsCommon.remove("Set History Tracking");
            Assert.assertTrue(dsMenu.contains("Set History Tracking"), "TC36: Data Streams should keep its extra 'Set History Tracking'. Menu: " + dsMenu);
            Assert.assertEquals(rtMenu, dsCommon, "TC36: apart from 'Set History Tracking' the two menus should follow the same pattern.");
        });

        reg(t + "TC37", (d, r) -> {
            Pages.DataStreamListPage ds = new Pages.DataStreamListPage(d);
            ds.openList();
            int total = ds.totalRecords();
            int dbActive = Integer.parseInt(scalar("SELECT COUNT(*) FROM data_streams WHERE organization_id = ? AND deleted_at IS NULL AND status = 'ACTIVE'", ORG));
            int dbInactive = Integer.parseInt(scalar("SELECT COUNT(*) FROM data_streams WHERE organization_id = ? AND deleted_at IS NULL AND status = 'INACTIVE'", ORG));
            String inactive = scalar("SELECT name FROM data_streams WHERE organization_id = ? AND deleted_at IS NULL AND status = 'INACTIVE' ORDER BY id LIMIT 1", ORG);
            ds.search(inactive);
            boolean inactiveListed = ds.rows().stream().anyMatch(row -> inactive.equals(row.get("name")));
            RateTableListPage p = list(d);
            boolean rtDefaultActiveOnly = p.totalRecords() == Integer.parseInt(scalar("SELECT COUNT(*) FROM rates WHERE organization_id = ? AND status = 'ACTIVE'", ORG));
            System.out.println("[INFO] TC37: Data Streams Total Records " + total + " (DB active " + dbActive + ", inactive " + dbInactive
                    + "); Inactive stream '" + inactive + "' listed by default: " + inactiveListed + "; Rate Table default is Active only: " + rtDefaultActiveOnly);
            Assert.assertEquals(inactiveListed, !rtDefaultActiveOnly,
                    "TC37: Data Streams and Rate Table should share the same default status filter (Data Streams lists Inactive by default: "
                            + inactiveListed + "; Rate Table lists Inactive by default: " + !rtDefaultActiveOnly + ").");
        });

        reg(t + "TC38", (d, r) -> {
            Pages.DataStreamListPage ds = new Pages.DataStreamListPage(d);
            ds.openList();
            ds.openFirstRowMenu();
            ds.clickMenuItem("Deactivate");
            String dsModal = ds.modalText();
            ds.cancelModal();
            RateTableListPage p = list(d);
            String name = activeName(p);
            p.openRowMenu(name);
            p.clickMenuItem("Deactivate");
            String rtModal = p.modalText();
            p.clickModalButton("Cancel");
            p.waitModalClosed();
            Assert.assertEquals(dbStatus(name), "ACTIVE", "TC38: Cancel must leave the table Active.");
            Assert.assertEquals(rtModal.replaceAll("\\s+", " "), dsModal.replaceAll("\\s+", " "), "TC38: the Rate Table and Data Streams Deactivate modals should be identical.");
        });

        reg(t + "TC39", (d, r) -> {
            Pages.DataStreamListPage ds = new Pages.DataStreamListPage(d);
            ds.openList();
            String drawer = ds.viewFirstRow();
            List<String> dsButtons = ds.drawerButtons();
            RateTableListPage p = list(d);
            p.viewDetails(activeName(p));
            List<String> rtButtons = p.drawerButtons();
            System.out.println("[INFO] TC39: Data Streams drawer buttons " + dsButtons + ", Rate Table drawer buttons " + rtButtons);
            Assert.assertFalse(drawer.isBlank() || drawer.contains("Title Here"), "TC39: the Data Streams View drawer should show details, got: " + drawer);
            Assert.assertEquals(rtButtons.contains("Edit"), dsButtons.contains("Edit"), "TC39: both View Details drawers should offer the same Edit action (Data Streams: " + dsButtons + ", Rate Table: " + rtButtons + ").");
        });
    }


    // ------------------------------------------------------------------ plan usage (read-only)

    private static int plansUsing(String rateName) {
        return Integer.parseInt(scalar("SELECT COUNT(DISTINCT s.plan_id) FROM plan_component_statements s JOIN plan_master p ON p.id = s.plan_id AND p.deleted_at IS NULL "
                + "WHERE s.organization_id = ? AND s.statement_id IN (10, 12) AND s.answer_value = ? AND s.deleted_at IS NULL", ORG, rateName));
    }

    private static void registerPlanRows() {
        String v = "V1928-";
        reg(v + "TC031", (d, r) -> {
            RateTableListPage p = listWithAll(d, "Rate");
            String drawer = p.viewDetails("Rate");
            System.out.println("[INFO] V1928-TC031 drawer: " + drawer.replace('\n', ' '));
            for (String f : new String[] {"Rate Table Name", "Status", "Number of Records", "Department", "Created By", "Created On",
                    "Last Updated By", "Last Updated On", "Last Refreshed", "Data Column", "Lookup Rule", "Plans using this Rate Table"}) {
                Assert.assertTrue(drawer.contains(f), "V1928-TC031: the drawer should show '" + f + "'. Drawer: " + drawer.replace('\n', ' '));
            }
            Assert.assertFalse(p.drawerButtons().contains("Edit"), "V1928-TC031: the drawer is read-only, so it must not offer Edit.");
            p.closeDrawerWithBack();
        });

        reg(v + "TC033", (d, r) -> {
            int expected = plansUsing("Rate");
            RateTableListPage p = listWithAll(d, "Rate");
            String drawer = p.viewDetails("Rate");
            System.out.println("[INFO] V1928-TC033 drawer: " + drawer.replace('\n', ' ') + " | plans in DB: " + expected);
            Assert.assertTrue(drawer.contains("Plans using this Rate Table (" + expected + ")"),
                    "V1928-TC033: the plan count should be " + expected + " (plans in the database). Drawer: " + drawer.replace('\n', ' '));
            String after = drawer.substring(drawer.indexOf("Plans using this Rate Table"));
            Assert.assertTrue(after.toLowerCase().contains("active") || after.toLowerCase().contains("inactive") || after.toLowerCase().contains("draft"),
                    "V1928-TC033: each listed plan should show its status. Plans section: " + after.replace('\n', ' '));
            p.closeDrawerWithBack();
        });

        reg(v + "TC035", (d, r) -> {
            String name = "wertyui";
            Assert.assertEquals(plansUsing(name), 0, "V1928-TC035: precondition - '" + name + "' must have no plans.");
            RateTableListPage p = listWithAll(d, name);
            String drawer = p.viewDetails(name);
            System.out.println("[INFO] V1928-TC035 drawer: " + drawer.replace('\n', ' '));
            Assert.assertTrue(drawer.contains("Plans using this Rate Table (0)"), "V1928-TC035: count should be 0. Drawer: " + drawer.replace('\n', ' '));
            Assert.assertTrue(drawer.toLowerCase().contains("not used in any plan"), "V1928-TC035: the drawer should say 'Not used in any plan'. Drawer: " + drawer.replace('\n', ' '));
            p.closeDrawerWithBack();
        });

        reg(v + "TC089", (d, r) -> {
            String orphans = scalar("SELECT COUNT(*) FROM plan_component_statements s WHERE s.organization_id = ? AND s.statement_id IN (10, 12) AND s.deleted_at IS NULL "
                    + "AND NOT EXISTS (SELECT 1 FROM rates r WHERE r.organization_id = s.organization_id AND r.name = s.answer_value)", ORG);
            Assert.assertEquals(orphans, "0", "V1928-TC089: plan_component_statements rows pointing at a rate table that does not exist.");
        });
    }

    // ------------------------------------------------------------------ registration

    private static void manual(String id, String reason) {
        TestCaseRegistry.manualId("RateTable", id, reason);
    }

    private static void reg(String id, TestAction a) {
        TestCaseRegistry.registerId("RateTable", id, a);
    }

    public static void registerAll() {
        String t = "V20-1928-";

        reg(t + "TC01", (d, r) -> {
            RateTableListPage p = new RateTableListPage(d);
            p.openOperationalPage();
            p.clickViewButton();
            p.waitForListLoaded();
            Assert.assertEquals(p.path(), "/plans/rate-table/list", "TC01: View should open the Rate Tables listing.");
        });

        reg(t + "TC02", (d, r) -> {
            RateTableListPage p = list(d);
            List<String> h = p.headerTexts();
            String joined = String.join("|", h);
            for (String want : new String[] {"Name", "Department", "Last Refreshed", "Status", "Action"}) {
                Assert.assertTrue(joined.contains(want), "TC02: the grid should have a '" + want + "' column. Headers: " + h);
            }
            Assert.assertTrue(p.totalRecords() >= 0, "TC02: 'Total Records' should be shown.");
            System.out.println("[INFO] TC02: headers = " + h + " (the ticket says 'Last Refreshed at'; the screen reads 'Last Refreshed')");
        });

        reg(t + "TC03", (d, r) -> {
            int inactive = namesWithStatus("INACTIVE").size();
            if (inactive == 0) {
                throw new SkipException("Manual: organization " + ORG + " has no Inactive rate table.");
            }
            RateTableListPage p = list(d);
            List<String> statuses = p.visibleStatuses();
            Assert.assertTrue(statuses.stream().anyMatch(s -> s.equalsIgnoreCase("Inactive")),
                    "TC03: the listing should show Active AND Inactive tables by default, but only these statuses are shown: "
                            + new java.util.TreeSet<>(statuses) + " (Total Records " + p.totalRecords() + "; the database has "
                            + inactive + " Inactive table(s)). The Status column is pre-filtered: " + p.isStatusFilterActive() + ".");
        });

        reg(t + "TC04", (d, r) -> {
            String name = inactiveName();
            RateTableListPage p = list(d);
            p.search(name);
            Assert.assertTrue(p.visibleNames().contains(name),
                    "TC04: searching '" + name + "' (an Inactive table) should return it, but the grid shows " + p.visibleNames()
                            + " (Total Records " + p.totalRecords() + ").");
        });

        manual(t + "TC05", "needs an organization where every rate table is Inactive (organization 94 has Active ones)");

        reg(t + "TC06", (d, r) -> {
            RateTableListPage p = list(d);
            String name = activeName(p);
            List<String> items = p.openRowMenu(name);
            Assert.assertEquals(items, List.of("Edit", "Deactivate"), "TC06: an Active table's menu.");
        });

        reg(t + "TC07", (d, r) -> {
            String name = inactiveName();
            RateTableListPage p = listWithAll(d, name);
            Assert.assertTrue(p.visibleNames().contains(name), "TC07: with both statuses ticked, Inactive '" + name + "' should be listed.");
            List<String> items = p.openRowMenu(name);
            Assert.assertEquals(items, List.of("Edit", "Activate"), "TC07: an Inactive table's menu.");
        });

        reg(t + "TC08", (d, r) -> {
            RateTableListPage p = list(d);
            String name = activeName(p);
            p.openRowMenu(name);
            p.clickMenuItem("Deactivate");
            String modal = p.modalText();
            p.clickModalButton("Cancel");
            p.waitModalClosed();
            Assert.assertTrue(modal.contains("Deactivate Rate Table?"), "TC08: the modal title should be 'Deactivate Rate Table?'. Modal text: [" + modal.replace('\n', ' ') + "]");
            Assert.assertTrue(modal.toLowerCase().contains("plan"), "TC08: the modal should say how many plans use the table. Modal text: [" + modal.replace('\n', ' ') + "]");
        });

        reg(t + "TC09", (d, r) -> {
            String name = inactiveName();
            RateTableListPage p = listWithAll(d, name);
            p.openRowMenu(name);
            p.clickMenuItem("Activate");
            String modal = p.modalText();
            p.clickModalButton("Cancel");
            p.waitModalClosed();
            Assert.assertTrue(modal.contains("Activate Rate Table?"), "TC09: the modal title should be 'Activate Rate Table?'. Modal text: [" + modal.replace('\n', ' ') + "]");
        });

        reg(t + "TC10", (d, r) -> {
            RateTableListPage p = list(d);
            String name = activeName(p);
            p.openRowMenu(name);
            p.clickMenuItem("Deactivate");
            p.modalText();
            p.clickModalButton("Cancel");
            p.waitModalClosed();
            Assert.assertEquals(dbStatus(name), "ACTIVE", "TC10: Cancel must leave '" + name + "' Active in the database.");
            Assert.assertTrue(p.visibleNames().contains(name), "TC10: the row should still be listed.");
        });

        reg(t + "TC50", (d, r) -> {
            String name = inactiveName();
            RateTableListPage p = listWithAll(d, name);
            p.openRowMenu(name);
            p.clickMenuItem("Activate");
            p.modalText();
            p.clickModalButton("Cancel");
            p.waitModalClosed();
            Assert.assertEquals(dbStatus(name), "INACTIVE", "TC50: Cancel must leave '" + name + "' Inactive in the database.");
        });

        reg(t + "TC16", (d, r) -> {
            List<String> inactive = namesWithStatus("INACTIVE");
            if (inactive.isEmpty()) {
                throw new SkipException("Manual: organization " + ORG + " has no Inactive rate table.");
            }
            RateTableListPage p = new RateTableListPage(d);
            p.openOperationalPage();
            List<String> tabs = p.operationalTabs();
            for (String n : inactive) {
                Assert.assertFalse(tabs.contains(n), "TC16: Inactive table '" + n + "' must not have a tab on /plans/rate-table. Tabs: " + tabs);
            }
        });

        manual(t + "TC17", "needs an organization where every rate table is Inactive");

        reg(t + "TC18", (d, r) -> {
            RateTableListPage p = list(d);
            String name = activeName(p);
            String drawer = p.viewDetails(name);
            for (String f : new String[] {"Rate Table Name", "Status", "Number of Records", "Created By", "Created On", "Last Updated By",
                    "Last Updated On", "Last Refreshed", "Data Column & Orders", "Lookup Rule", "Plans using this Rate Table"}) {
                Assert.assertTrue(drawer.contains(f), "TC18: View Details should show '" + f + "'. Drawer: " + drawer.replace('\n', ' '));
            }
            p.closeDrawerWithBack();
        });

        reg(t + "TC19", (d, r) -> {
            RateTableListPage p = list(d);
            String name = activeName(p);
            p.viewDetails(name);
            List<String> buttons = p.drawerButtons();
            Assert.assertTrue(buttons.contains("Edit"), "TC19: View Details should have an Edit action for a user with edit access. Buttons: " + buttons);
        });

        reg(t + "TC45", (d, r) -> {
            String name = inactiveName();
            RateTableListPage p = listWithAll(d, name);
            String drawer = p.viewDetails(name);
            Assert.assertTrue(drawer.contains("Inactive"), "TC45: View Details of an Inactive table should show status Inactive. Drawer: " + drawer.replace('\n', ' '));
            p.closeDrawerWithBack();
        });

        manual(t + "TC48", "organization 94's rate tables have no Department, so a Department filter cannot be exercised");
        manual(t + "TC49", "organization 94's rate tables have no Department, so search + Department filter cannot be exercised");

        registerStatusRows(t);

        // Parity with Data Streams, Plans screens, compute/recompute, RBAC users and API checks are not UI-automatable here.
        registerParityRows(t);
        registerPlanRows();
        manual(t + "TC40", "needs the Create Rate Table wizard (column mapping + lookup rule) which is not automated and writes data");
        manual(t + "TC41", "needs a file upload into a rate table, which writes data");
        manual(t + "TC42", "needs an invalid file upload into a rate table, which writes data");
        manual(t + "TC52", "the deployed UAT Edit screen of a rate table has no editable configuration to save (Edit only opens)");
        manual(t + "TC53", "needs the Create Plan wizard to read its rate-table dropdown");
        manual(t + "TC21", "needs the Create Plan wizard with a rate table component");
        manual(t + "TC22", "needs a draft plan whose component uses a table that is then deactivated");
        manual(t + "TC23", "needs a draft plan whose component uses an Inactive table");
        manual(t + "TC24", "needs a draft plan whose component uses an Inactive table");
        manual(t + "TC26", "skipped by decision in the QA report: org data cannot prove the lookup");
        manual(t + "TC27", "skipped by decision in the QA report");
        manual(t + "TC28", "skipped by decision in the QA report");
        manual(t + "TC29", "needs a Departmental Admin login");
        manual(t + "TC30", "needs a view-only login");
        manual(t + "TC31", "needs a low-privilege API token");
        manual(t + "TC33", "not conclusive in the QA report: needs tables whose names sort differently from their status");
        manual(t + "TC34", "responsive and performance checks are manual");
    }
}
