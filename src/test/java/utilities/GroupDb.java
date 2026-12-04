package utilities;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * UAT database access for the throw-away teams and departments that the Teams / Departments rows
 * create. A team is a row in {@code user_teams}, a department one in {@code user_departments}; a user's
 * team/department is the {@code team_id} / {@code department_id} column on {@code user_master}.
 *
 * <p>Safety: {@link #delete} only removes a name this run registered with {@link #track} (i.e. one the
 * test itself just created), only in organization 94, and only rows created in the last 6 hours.
 */
public final class GroupDb {

    private static final Set<String> TRACKED = Collections.synchronizedSet(new HashSet<>());

    private GroupDb() {
    }

    private static String table(String entity) {
        return "Team".equals(entity) ? "user_teams" : "user_departments";
    }

    private static String userColumn(String entity) {
        return "Team".equals(entity) ? "team_id" : "department_id";
    }

    /** Registers a name the current test is about to create, so it may be deleted afterwards. */
    public static void track(String entity, String name) {
        TRACKED.add(entity + "|" + name);
    }

    /** ACTIVE / INACTIVE of the team/department with this exact name in org 94; "" if there is none. */
    public static String status(String entity, String name) {
        String sql = "SELECT status FROM " + table(entity) + " WHERE name = ? AND organization_id = 94 AND deleted_at IS NULL";
        try (Connection c = ForceEndPlanDbHelper.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? String.valueOf(rs.getString(1)).trim().toUpperCase() : "";
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not read " + entity + " '" + name + "' from the database: " + e.getMessage(), e);
        }
    }

    /** True if a team/department with exactly this name exists in org 94. */
    public static boolean exists(String entity, String name) {
        return !status(entity, name).isEmpty();
    }

    /** Name of the team/department a user (by e-mail) belongs to; "" if none. */
    public static String groupOfUser(String entity, String email) {
        String sql = "SELECT g.name FROM user_master u JOIN " + table(entity) + " g ON g.id = u." + userColumn(entity)
                + " WHERE u.email = ? AND u.organization_id = 94";
        try (Connection c = ForceEndPlanDbHelper.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, email);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : "";
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not read the " + entity.toLowerCase() + " of " + email + ": " + e.getMessage(), e);
        }
    }

    /** Whether a user (by e-mail) still exists in org 94. */
    public static boolean userExists(String email) {
        String sql = "SELECT COUNT(*) FROM user_master WHERE email = ? AND organization_id = 94";
        try (Connection c = ForceEndPlanDbHelper.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, email);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not look up user " + email + ": " + e.getMessage(), e);
        }
    }

    /**
     * Deletes a team/department this run created (see class note). Users still pointing at it are
     * unassigned first; in practice those are only the run's own throw-away users.
     */
    public static void delete(String entity, String name) {
        if (!TRACKED.remove(entity + "|" + name)) {
            System.err.println(">>> [GROUP CLEANUP] Refusing to delete " + entity + " '" + name + "': not created by this run.");
            return;
        }
        String table = table(entity);
        try (Connection c = ForceEndPlanDbHelper.getConnection()) {
            c.setAutoCommit(false);
            try {
                Long id = null;
                try (PreparedStatement ps = c.prepareStatement("SELECT id FROM " + table
                        + " WHERE name = ? AND organization_id = 94 AND created_at >= NOW() - INTERVAL 6 HOUR")) {
                    ps.setString(1, name);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            id = rs.getLong(1);
                        }
                    }
                }
                if (id == null) {
                    c.rollback();
                    System.out.println(">>> [GROUP CLEANUP] " + entity + " '" + name + "' was not created; nothing to delete.");
                    return;
                }
                try (PreparedStatement ps = c.prepareStatement("UPDATE user_master SET " + userColumn(entity)
                        + " = NULL WHERE " + userColumn(entity) + " = ? AND organization_id = 94")) {
                    ps.setLong(1, id);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + table + " WHERE id = ? AND organization_id = 94 AND name = ?")) {
                    ps.setLong(1, id);
                    ps.setString(2, name);
                    ps.executeUpdate();
                }
                c.commit();
                System.out.println(">>> [GROUP CLEANUP] Deleted test " + entity.toLowerCase() + " '" + name + "'.");
            } catch (SQLException e) {
                c.rollback();
                System.err.println(">>> [GROUP CLEANUP] Could not delete " + entity + " '" + name + "': " + e.getMessage());
            }
        } catch (SQLException e) {
            System.err.println(">>> [GROUP CLEANUP] DB connection failed for " + entity + " '" + name + "': " + e.getMessage());
        }
    }
}
