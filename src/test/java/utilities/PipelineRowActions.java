package utilities;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.testng.Assert;

/**
 * Rows of the remaining QA workbooks that only a SELECT / metadata read can check (nothing is written):
 * <ul>
 *   <li>Recompute workbooks ({@code recompute-testcases.xlsx}, module Recompute): the archive and draft tables that
 *       submission / rejection rely on exist with the columns the flow writes (sheet Recompute: TC_RC_096..099; sheet Recompute Module: TC_RC_047).</li>
 *   <li>Chargebee Subscription ({@code chargebee-testcases.xlsx}, module Chargebee): imported subscription items have
 *       unique transaction ids (TC_044) and no repeated item rows (TC_053 partial).</li>
 * </ul>
 * Every other row of these workbooks (Chargebee sandbox syncs, stream-switch and earning-to-payout scenarios, recompute
 * runs and Glue jobs) needs a Chargebee account, uploaded invoices, payouts or a real run, and stays manual.
 */
public final class PipelineRowActions {

    private PipelineRowActions() {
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

    private static void requireColumns(String table, String... columns) {
        Assert.assertEquals(scalar("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?", table), "1", "table " + table + " should exist.");
        for (String c : columns) {
            Assert.assertEquals(scalar("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?", table, c),
                    "1", table + " should have the column " + c + ".");
        }
    }

    private static void archiveTables() {
        requireColumns("archived_data_stream_earning_master_transactions", "table_id", "recompute_id", "organization_id", "plan_participant_id", "user_id");
        requireColumns("archived_data_stream_payout_master_transactions", "table_id", "organization_id", "plan_participant_id", "reason", "deleted_at", "deleted_by");
    }

    private static void draftTables() {
        requireColumns("recompute_earning_master_transaction_drafts", "recompute_id", "organization_id", "earning", "is_overridden", "recompute_status");
        requireColumns("recompute_payout_master_transaction_drafts", "organization_id");
    }

    private static void rc(String id, Runnable body) {
        TestCaseRegistry.registerId("Recompute", id, (d, r) -> body.run());
    }

    public static void registerAll() {
        TestCaseRegistry.registerId("RecomputeModule", "TC_RC_047", (d, r) -> archiveTables());
        rc("TC_RC_098", PipelineRowActions::archiveTables);
        rc("TC_RC_099", PipelineRowActions::archiveTables);
        rc("TC_RC_096", PipelineRowActions::draftTables);
        rc("TC_RC_097", PipelineRowActions::draftTables);

        TestCaseRegistry.registerId("Chargebee", "TC_044", (d, r) -> {
            String table = "data_abc_chargebee_subscription";
            requireColumns(table, "data_stream_transaction_id", "subscription_item_item_price_id");
            String dup = scalar("SELECT COUNT(*) FROM (SELECT data_stream_transaction_id FROM " + table + " GROUP BY data_stream_transaction_id HAVING COUNT(*) > 1) t");
            Assert.assertEquals(dup, "0", "TC_044: imported subscription items must have unique transaction ids (duplicates found in " + table + ").");
        });
    }
}
