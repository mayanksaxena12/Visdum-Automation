package utilities;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.testng.Assert;

/**
 * Recompute "override handling" rows of ticket V20-1918 (Retain / Recompute Afresh), read from
 * {@code v20-1918-recompute-testcases.xlsx} (sheet "Recompute"; run with
 * {@code -Dexcel.file=src/test/resources/v20-1918-recompute-testcases.xlsx}). Row IDs are the QA workbook's
 * {@code V1918-0nn} (Master test cases) and {@code TC-nn} (test cases).
 *
 * <p>Only the DATABASE-INTEGRITY rows are automated, with SELECT / metadata reads (no UI, nothing written). Every row
 * that needs a recompute run, a draft override or adjustment, the Glue / System pipelines, the API, other roles or other
 * organizations creates or changes data and stays manual with the reason shown in the report.
 */
public final class RecomputeRowActions {

    private RecomputeRowActions() {
    }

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

    private static void reg(String id, TestAction a) {
        TestCaseRegistry.registerId("Recompute", id, a);
    }

    private static void manual(String id, String reason) {
        TestCaseRegistry.manualId("Recompute", id, reason);
    }

    private static void schema() {
        String type = scalar("SELECT COLUMN_TYPE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'recomputes' AND COLUMN_NAME = 'override_handling'");
        Assert.assertEquals(type.toLowerCase(), "enum('retain','clear')", "recomputes.override_handling should be enum(RETAIN,CLEAR).");
        Assert.assertEquals(scalar("SELECT IS_NULLABLE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'recomputes' AND COLUMN_NAME = 'override_handling'"),
                "YES", "recomputes.override_handling should be NULL-able (runs without a choice keep NULL).");
        Assert.assertEquals(scalar("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'recompute_retained_overrides'"),
                "1", "table recompute_retained_overrides should exist.");
        for (String col : new String[] {"organization_id", "user_id", "plan_component_id", "plan_allotment_id", "data_stream_transaction_id", "earning", "local_earning",
                "earning_formula", "earning_calculation", "is_locked", "overridden_by", "overridden_at"}) {
            Assert.assertEquals(scalar("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'recompute_retained_overrides' AND COLUMN_NAME = ?", col),
                    "1", "recompute_retained_overrides should have the column " + col + ".");
        }
    }

    public static void registerAll() {
        reg("V1918-052", (d, r) -> schema());
        reg("TC-17", (d, r) -> schema());

        reg("V1918-055", (d, r) -> {
            Assert.assertEquals(scalar("SELECT COUNT(*) FROM (SELECT 1 FROM recompute_retained_overrides GROUP BY organization_id, user_id, plan_component_id, plan_allotment_id, "
                    + "data_stream_transaction_id HAVING COUNT(*) > 1) t"), "0", "V1918-055: duplicate retained keys.");
            Assert.assertEquals(scalar("SELECT COUNT(*) FROM recompute_retained_overrides r LEFT JOIN organizations o ON o.id = r.organization_id WHERE o.id IS NULL"),
                    "0", "V1918-055: retained rows that belong to a non-existent organization.");
            Assert.assertEquals(scalar("SELECT COUNT(*) FROM recompute_retained_overrides r LEFT JOIN user_master u ON u.id = r.user_id WHERE u.id IS NULL"),
                    "0", "V1918-055: retained rows for a user that does not exist.");
            Assert.assertEquals(scalar("SELECT COUNT(*) FROM recompute_retained_overrides r JOIN user_master u ON u.id = r.user_id WHERE u.organization_id <> r.organization_id"),
                    "0", "V1918-055: retained rows whose user belongs to another organization.");
        });

        reg("V1918-056", (d, r) -> {
            Assert.assertEquals(scalar("SELECT COUNT(*) FROM recompute_earning_master_transaction_drafts WHERE is_overridden = 'YES' AND (overridden_by IS NULL OR overridden_at IS NULL)"),
                    "0", "V1918-056: overridden draft rows without overridden_by / overridden_at.");
            Assert.assertEquals(scalar("SELECT COUNT(*) FROM recompute_earning_master_transaction_drafts WHERE is_overridden = 'NO' AND pre_override_values IS NOT NULL"),
                    "0", "V1918-056: non-overridden draft rows that still carry pre_override_values.");
            Assert.assertEquals(scalar("SELECT COUNT(*) FROM recompute_retained_overrides WHERE overridden_by IS NULL OR overridden_at IS NULL"),
                    "0", "V1918-056: retained rows without overridden_by / overridden_at.");
        });

        reg("V1918-058", (d, r) -> {
            Assert.assertEquals(scalar("SELECT COUNT(*) FROM recomputes WHERE override_handling IS NOT NULL AND override_handling NOT IN ('RETAIN','CLEAR')"),
                    "0", "V1918-058: override_handling holds a value other than RETAIN / CLEAR.");
            // A choice is only made on a retrigger from an existing run, never on a run that has not started yet.
            String bad = scalar("SELECT COUNT(*) FROM recomputes WHERE override_handling IS NOT NULL AND status NOT IN ('PROCESSED','REJECTED','ACCEPTED','FAILED','INPROGRESS')");
            Assert.assertEquals(bad, "0", "V1918-058: runs with a choice and an unknown status.");
            Assert.assertEquals(scalar("SELECT COUNT(*) FROM recomputes WHERE override_handling IS NOT NULL AND processed_by NOT IN ('GLUE','SYSTEM')"),
                    "0", "V1918-058: runs with a choice and an unknown pipeline.");
        });

        String ui = "needs a draft override/adjustment, the Recompute screens and a real recompute run";
        for (int i = 1; i <= 67; i++) {
            String id = String.format("V1918-%03d", i);
            if (i == 52 || i == 55 || i == 56 || i == 58) {
                continue;
            }
            String why = i >= 38 && i <= 51 ? "API/security check (retrigger, tokens, roles, other organizations), not a UI row" : ui;
            if (i == 57) {
                why = "needs EXPLAIN on the new queries";
            }
            if (i == 60 || i == 61 || i == 62) {
                why = "responsive / stale-workspace behaviour of the Recompute screens";
            }
            manual(id, why);
        }
        for (int i = 1; i <= 24; i++) {
            String id = String.format("TC-%02d", i);
            if (i == 17) {
                continue;
            }
            manual(id, ui + " (or an API / security check)");
        }
    }
}
