package utilities;

import Pages.OrganizationPage;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.openqa.selenium.WebDriver;
import org.testng.Assert;
import org.testng.SkipException;

/**
 * Organization sheet rows that were still manual: TC_ORG_003, 004, 007 (wizard validation, nothing is saved)
 * and TC_ORG_008 (GUARDED: creates one throw-away organization "Auto Org &lt;n&gt;" with its admin and has it
 * purged again by {@link AutomationCleanupRegistry}). Rules from {@code OrganizationForm.tsx}: Step 1 name /
 * e-mail required, "Wrong email format."; Step 3 password 8..20 characters with upper, lower, digit and special.
 * The runner logs in with the Super Admin account for this module.
 */
public final class OrgRowActions {

    private OrgRowActions() {
    }

    private static OrganizationPage openWizard(WebDriver d) {
        OrganizationPage p = new OrganizationPage(d);
        p.navigateToOrganizations();
        Assert.assertTrue(p.isAddOrganizationButtonVisible(), "The Add New Organization button should show for the Super Admin.");
        p.clickAddOrganization();
        Assert.assertTrue(p.isDrawerOpen(), "The Add Organization drawer should open.");
        return p;
    }

    private static String sfx() {
        return Long.toString(System.nanoTime() % 1_000_000L);
    }

    /** Fills Step 1 with valid data and moves to Step 2, and Step 2 to Step 3. Nothing is submitted. */
    private static void toStep3(OrganizationPage p, String org, String orgEmail, String adminEmail) {
        p.enterStep1Details(org, orgEmail, "100 Main St", "USD", "UTC", "JAN");
        p.clickStep1Next();
        Assert.assertTrue(p.isStep2Visible(), "Step 2 (Admin User) should open for valid Step 1 data.");
        p.enterStep2Details("Auto Admin", adminEmail, "100 Main St", "9876543210");
        p.clickStep2Next();
        Assert.assertTrue(p.isStep3Visible(), "Step 3 (Admin Password) should open for valid Step 2 data.");
    }

    private static long countOf(String sql, Object param) {
        try (Connection c = ForceEndPlanDbHelper.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setObject(1, param);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : -1;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Database read failed: " + e.getMessage(), e);
        }
    }

    private static String textOf(String sql, Object param) {
        try (Connection c = ForceEndPlanDbHelper.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setObject(1, param);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getString(1) != null ? rs.getString(1) : "";
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Database read failed: " + e.getMessage(), e);
        }
    }

    public static void registerAll() {
        TestCaseRegistry.registerId("Organization", "TC_ORG_003", (d, r) -> {
            OrganizationPage p = openWizard(d);
            p.clickStep1Next();
            Assert.assertTrue(p.isValidationMessagePresent("Organization Name is required."), "TC_ORG_003: expected 'Organization Name is required.'");
            Assert.assertTrue(p.isValidationMessagePresent("Organization Email is required."), "TC_ORG_003: expected 'Organization Email is required.'");
            Assert.assertFalse(p.isStep2Visible(), "TC_ORG_003: the wizard must stay on Step 1.");
        });

        TestCaseRegistry.registerId("Organization", "TC_ORG_004", (d, r) -> {
            OrganizationPage p = openWizard(d);
            p.enterStep1Details("Auto Org " + sfx(), "invalid-email", "100 Main St");
            p.clickStep1Next();
            Assert.assertTrue(p.isValidationMessagePresent("Wrong email format."), "TC_ORG_004: expected 'Wrong email format.'");
            Assert.assertFalse(p.isStep2Visible(), "TC_ORG_004: the wizard must stay on Step 1.");
        });

        TestCaseRegistry.registerId("Organization", "TC_ORG_007", (d, r) -> {
            OrganizationPage p = openWizard(d);
            String s = sfx();
            toStep3(p, "Auto Org " + s, "autoorg." + s + "@yopmail.com", "autoadmin." + s + "@yopmail.com");
            // The sheet's own example, 'weak': at 4 characters the length rule is reported first.
            p.enterStep3Password("weak", "weak");
            p.submitOrganizationCreation();
            Assert.assertTrue(p.isValidationMessagePresent("Password must be at least 8 characters."),
                    "TC_ORG_007: 'weak' should be rejected (length rule).");
            // Long enough but missing one class each: the complexity rule must reject every one of them.
            String complexity = "Password must contain at least one uppercase letter";
            String[][] cases = {{"abcdefg1!", "no uppercase"}, {"ABCDEFG1!", "no lowercase"}, {"Abcdefgh!", "no digit"}, {"Abcdefg12", "no special character"}};
            for (String[] c : cases) {
                p.enterStep3Password(c[0], c[0]);
                p.submitOrganizationCreation();
                Assert.assertTrue(p.isValidationMessagePresent(complexity), "TC_ORG_007: a password with " + c[1] + " should show the complexity message.");
            }
            Assert.assertTrue(p.isStep3Visible(), "TC_ORG_007: the wizard must stay on Step 3 (nothing is submitted).");
        });

        TestCaseRegistry.registerId("Organization", "TC_ORG_008", (d, r) -> {
            ExecutionGuard.requireDestructiveTestsEnabled();
            String s = sfx();
            String org = "Auto Org " + s;
            if (countOf("SELECT COUNT(*) FROM organizations WHERE organization_name = ?", org) != 0) {
                throw new SkipException("Manual: an organization named '" + org + "' already exists; refusing to create or purge it.");
            }
            try {
                OrganizationPage p = openWizard(d);
                p.enterStep1Details(org, "autoorg." + s + "@yopmail.com", "100 Innovation Way", "USD", "UTC", "JAN");
                p.clickStep1Next();
                Assert.assertTrue(p.isStep2Visible(), "TC_ORG_008: Step 2 should open.");
                p.enterStep2Details("Auto Admin " + s, "autoadmin." + s + "@yopmail.com", "100 Innovation Way", "9876543210");
                p.clickStep2Next();
                Assert.assertTrue(p.isStep3Visible(), "TC_ORG_008: Step 3 should open.");
                p.enterStep3Password("TempAdmin@1234", "TempAdmin@1234");
                AutomationCleanupRegistry.trackCreatedOrganization("TC_ORG_008", null, org);
                p.submitOrganizationCreation();

                long end = System.currentTimeMillis() + 30_000;
                long id = -1;
                while (System.currentTimeMillis() < end) {
                    id = countOf("SELECT COALESCE(MAX(id), -1) FROM organizations WHERE organization_name = ?", org);
                    if (id > 0) {
                        break;
                    }
                    Thread.sleep(500); // polling the database for the new row, nothing on the page to wait for
                }
                Assert.assertTrue(id > 0, "TC_ORG_008: the organization '" + org + "' should exist in the database after Submit.");
                Assert.assertEquals(textOf("SELECT currency FROM organizations WHERE id = ?", id), "USD", "TC_ORG_008: currency should be USD.");
                Assert.assertEquals(textOf("SELECT status FROM organizations WHERE id = ?", id).toUpperCase(), "ACTIVE", "TC_ORG_008: the organization should be ACTIVE.");
                Assert.assertTrue(countOf("SELECT COUNT(*) FROM vis_rbac_roles WHERE organization_id = ?", id) > 0, "TC_ORG_008: roles should be cloned into the new organization.");
                Assert.assertEquals(countOf("SELECT COUNT(*) FROM user_master WHERE organization_id = ?", id), 1L, "TC_ORG_008: exactly one admin user should be created.");
                long reports = countOf("SELECT COUNT(*) FROM reports WHERE organization_id = ?", id);
                System.out.println("[INFO] TC_ORG_008: default reports created for the new organization = " + reports);
                Assert.assertTrue(reports > 0, "TC_ORG_008: default reports should be created for the new organization (found " + reports + ").");

                p.navigateToOrganizations();
                p.searchOrganization(org);
                Assert.assertTrue(p.isOrganizationPresentInGrid(org), "TC_ORG_008: the organization should be listed in the grid.");
            } finally {
                AutomationCleanupRegistry.executeSuiteCleanup();
            }
        });
    }
}
