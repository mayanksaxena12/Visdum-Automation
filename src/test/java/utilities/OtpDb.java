package utilities;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * SELECT-only reads of the one-time codes the UAT backend stores, so OTP screens can be tested end to end:
 * <ul>
 *   <li>Forgot Password: {@code password_resets} (email, otp, status, created_at, expires_at).</li>
 *   <li>Login 2-step verification: {@code two_factor_authentications} (user_id, two_factor_code).</li>
 * </ul>
 * Nothing is ever written here.
 */
public final class OtpDb {

    private OtpDb() {
    }

    private static String one(String sql, String param) {
        try (Connection c = ForceEndPlanDbHelper.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, param);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getString(1) != null ? rs.getString(1).trim() : "";
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not read an OTP from the database: " + e.getMessage(), e);
        }
    }

    /** The organization's two_factor_auth setting (ACTIVE / INACTIVE); "" if the organization is unknown. */
    public static String orgTwoFactor(int organizationId) {
        return one("SELECT two_factor_auth FROM organizations WHERE id = ?", String.valueOf(organizationId));
    }

    /** Newest ACTIVE reset-password OTP for this login e-mail; "" if there is none. */
    public static String resetOtp(String email) {
        return one("SELECT otp FROM password_resets WHERE email = ? AND status = 'ACTIVE' ORDER BY id DESC LIMIT 1", email);
    }

    /** How many minutes the newest reset OTP of this e-mail is valid for (expires_at - created_at); -1 if none. */
    public static int resetOtpLifetimeMinutes(String email) {
        String v = one("SELECT TIMESTAMPDIFF(MINUTE, created_at, expires_at) FROM password_resets WHERE email = ? ORDER BY id DESC LIMIT 1", email);
        return v.isEmpty() ? -1 : Integer.parseInt(v);
    }

    /** Newest login 2-step verification code of the user with this login e-mail; "" if none. */
    public static String loginOtp(String email) {
        return one("SELECT t.two_factor_code FROM two_factor_authentications t JOIN user_master u ON u.id = t.user_id "
                + "WHERE u.email = ? ORDER BY t.id DESC LIMIT 1", email);
    }

    /** Polls {@link #resetOtp} until a code exists (the request is written just before the page moves on). */
    public static String waitResetOtp(String email, int seconds) {
        return poll(() -> resetOtp(email), seconds, "reset OTP for " + email);
    }

    /** Polls {@link #loginOtp} until a code exists. */
    public static String waitLoginOtp(String email, int seconds) {
        return poll(() -> loginOtp(email), seconds, "login OTP for " + email);
    }

    /** Polls until {@code read} returns something different from {@code old}. */
    public static String waitChanged(java.util.function.Supplier<String> read, String old, int seconds) {
        long end = System.currentTimeMillis() + seconds * 1000L;
        String v = read.get();
        while (v.equals(old) && System.currentTimeMillis() < end) {
            pause(500);
            v = read.get();
        }
        return v;
    }

    private static String poll(java.util.function.Supplier<String> read, int seconds, String what) {
        long end = System.currentTimeMillis() + seconds * 1000L;
        String v = read.get();
        while (v.isEmpty() && System.currentTimeMillis() < end) {
            pause(500);
            v = read.get();
        }
        if (v.isEmpty()) {
            throw new IllegalStateException("No " + what + " appeared in the database within " + seconds + "s.");
        }
        return v;
    }

    /** Polling the database, not the page. */
    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
