package utilities;

import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Reads the QA team's manual Excel test-case workbook and turns every sheet into executable
 * {@link TestCaseRow}s.
 *
 * <p>Handles the real workbook layout: a title/metadata band at the top, a header row located by
 * finding the "Test Case ID" column (row 3 on Login/Users, row 2 on Team/Departments), section
 * divider rows, and columns that appear in a slightly different order per sheet (mapped by header
 * NAME, so order does not matter).
 *
 * <p>Each sheet is mapped to a module ({@link #SHEET_MODULE}) and each row's free-text
 * "Test Scenario" is classified into an automation scenario token ({@link #classify}). The
 * resulting {@code Module:Scenario} key is what {@link TestCaseRegistry} dispatches on. Rows whose
 * scenario has no registered automation (or belong to the Login module, which is manual) are still
 * read and returned -- the runner reports them as skipped/manual rather than dropping them, so no
 * sheet or row is lost during configuration.
 */
public final class ExcelTestCaseReader {

    /** Sheet name -> automation module. Every sheet in the workbook is mapped here. */
    public static final Map<String, String> SHEET_MODULE = new LinkedHashMap<>();
    static {
        SHEET_MODULE.put("Login", "Login");        // manual (login/OTP/SSO not auto-driven)
        SHEET_MODULE.put("Users", "User");
        SHEET_MODULE.put("Team", "Team");
        SHEET_MODULE.put("Teams", "Team");
        SHEET_MODULE.put("Departments", "Department");
        SHEET_MODULE.put("Department", "Department");
        SHEET_MODULE.put("Data Streams", "DataStream");
        SHEET_MODULE.put("Change Quota", "ChangeQuota");
        SHEET_MODULE.put("Chargebee", "Chargebee");
        SHEET_MODULE.put("API and Other", "ApiOther");
        SHEET_MODULE.put("Recompute Module", "RecomputeModule");
        SHEET_MODULE.put("Recompute Drafts", "RecomputeDrafts");
        SHEET_MODULE.put("Stream Switch", "StreamSwitch");
        SHEET_MODULE.put("Earning Payout", "EarningPayout");
        SHEET_MODULE.put("Recompute", "Recompute");
        SHEET_MODULE.put("Computation", "Computation");
        SHEET_MODULE.put("Computations", "Computation");
        SHEET_MODULE.put("Reports", "Report");
        SHEET_MODULE.put("Report", "Report");
        SHEET_MODULE.put("Estimator", "Estimator");
        SHEET_MODULE.put("Estimators", "Estimator");
        SHEET_MODULE.put("Vault", "Vault");
        SHEET_MODULE.put("Vaults", "Vault");
        SHEET_MODULE.put("DataStreams", "DataStream");
        SHEET_MODULE.put("Data Stream", "DataStream");
        SHEET_MODULE.put("Resources", "Resource");
        SHEET_MODULE.put("Resource", "Resource");
        SHEET_MODULE.put("Refresh Columns", "RefreshColumns");
        SHEET_MODULE.put("RefreshColumns", "RefreshColumns");
        SHEET_MODULE.put("Raw Data", "RawData");
        SHEET_MODULE.put("RawData", "RawData");
        SHEET_MODULE.put("Plans", "Plan");
        SHEET_MODULE.put("Plan", "Plan");
        SHEET_MODULE.put("Create Plan", "Plan");
        SHEET_MODULE.put("CreatePlan", "Plan");
        SHEET_MODULE.put("Rate Table", "RateTable");
        SHEET_MODULE.put("RateTable", "RateTable");
        SHEET_MODULE.put("Rate Tables", "RateTable");
        SHEET_MODULE.put("RateTables", "RateTable");
        SHEET_MODULE.put("Assign Plans", "AssignPlan");
        SHEET_MODULE.put("AssignPlans", "AssignPlan");
        SHEET_MODULE.put("Assign Plan", "AssignPlan");
        SHEET_MODULE.put("E-Sign", "Esign");
        SHEET_MODULE.put("ESign", "Esign");
        SHEET_MODULE.put("Esign", "Esign");
        SHEET_MODULE.put("Organization", "Organization");
        SHEET_MODULE.put("Organizations", "Organization");
        SHEET_MODULE.put("organization creation", "Organization");
        SHEET_MODULE.put("Create Organization", "Organization");
    }

    /** Scenario tokens that have safe, read-only automation in TestCaseRegistry. */
    private static final List<String> AUTO_SCENARIOS = List.of(
            "search", "sort", "columnfilter", "view",
            "create", "edit", "deactivate", "changepassword", "customfilter", "fetch",
            "validlogin", "invalidpassword", "invalidemail", "emptyfields",
            "emailonly", "passwordonly", "emailformat", "emaillength", "passwordlength",
            "otpsent", "otp", "wrongotp", "emptyotp", "shortotp", "alphaotp",
            "pasteotp", "otpformat", "tabs", "historytracking", "stream",
            "addrow", "clone", "status", "delete", "grid", "expression", "bulk", "send", "withdraw", "export");

    private ExcelTestCaseReader() {
    }

    public static boolean matchesSheet(String sheetName, String filter) {
        if (filter == null || filter.isBlank()) {
            return true;
        }
        String s = sheetName.trim().toLowerCase().replaceAll("[\\s_-]", "");
        String f = filter.trim().toLowerCase().replaceAll("[\\s_-]", "");
        if (s.equals(f) || s.startsWith(f) || f.startsWith(s)) {
            return true;
        }
        if ((f.equals("user") || f.equals("employee") || f.equals("employees")) && s.equals("users")) return true;
        if ((f.equals("team") || f.equals("teams")) && (s.equals("team") || s.equals("teams"))) return true;
        if ((f.equals("department") || f.equals("departments") || f.equals("dept")) && (s.equals("departments") || s.equals("department"))) return true;
        if ((f.equals("rawdata") || f.equals("refreshcolumns") || f.equals("refresh")) && (s.equals("refreshcolumns") || s.equals("rawdata"))) return true;
        if ((f.equals("plan") || f.equals("plans") || f.equals("createplan")) && (s.equals("plan") || s.equals("plans") || s.equals("createplan"))) return true;
        if ((f.equals("ratetable") || f.equals("ratetables") || f.equals("rate")) && (s.equals("ratetable") || s.equals("ratetables"))) return true;
        if ((f.equals("datastream") || f.equals("datastreams") || f.equals("data")) && (s.equals("datastreams") || s.equals("datastream") || s.equals("data"))) return true;
        if ((f.equals("assignplan") || f.equals("assignplans") || f.equals("assign")) && (s.equals("assignplan") || s.equals("assignplans") || s.equals("plans"))) return true;
        if ((f.equals("esign") || f.equals("e-sign")) && (s.equals("esign") || s.equals("e-sign"))) return true;
        if ((f.equals("organization") || f.equals("org") || f.equals("organizations")) && (s.contains("organization") || s.contains("org"))) return true;
        return false;
    }

    /**
     * Optional {@code -Dexcel.ids=ID1,ID2,...} (',' or ';' separated): run only these Test Case IDs, e.g.
     * the rows that failed last time. Matched like the registry keys (ignoring case and punctuation), so
     * a row without an ID can be picked by its title. Empty = every row.
     */
    private static final java.util.Set<String> ID_FILTER = java.util.Arrays.stream(
                    System.getProperty("excel.ids", "").split("[,;]+"))
            .map(String::trim).filter(s -> !s.isEmpty()).map(TestCaseRegistry::idToken)
            .collect(java.util.stream.Collectors.toSet());

    public static List<TestCaseRow> readAll(String path) {
        List<TestCaseRow> rows = new ArrayList<>();
        DataFormatter fmt = new DataFormatter();
        try (InputStream in = new FileInputStream(path); Workbook wb = new XSSFWorkbook(in)) {
            String filterSheet = System.getProperty("excel.sheet", "").trim();
            for (Sheet sheet : wb) {
                String sheetName = sheet.getSheetName();
                if (!filterSheet.isEmpty() && !matchesSheet(sheetName, filterSheet)) {
                    continue;
                }
                String module = SHEET_MODULE.getOrDefault(sheetName, sheetName);
                int headerRowIdx = findHeaderRow(sheet, fmt);
                if (headerRowIdx < 0) {
                    continue;
                }
                Map<String, Integer> cols = headerIndex(sheet.getRow(headerRowIdx), fmt);
                Integer tcCol = cols.get("Test Case ID");
                if (tcCol == null) {
                    continue;
                }
                for (int r = headerRowIdx + 1; r <= sheet.getLastRowNum(); r++) {
                    Row row = sheet.getRow(r);
                    if (row == null) {
                        continue;
                    }
                    String tcId = cellVal(fmt, row, tcCol);
                    if (tcId.isEmpty() || tcId.equalsIgnoreCase("Test Case ID")) {
                        continue; // divider / metadata / blank row
                    }
                    if (!ID_FILTER.isEmpty() && !ID_FILTER.contains(TestCaseRegistry.idToken(tcId))) {
                        continue; // -Dexcel.ids=SS1-007,KM-013 runs only those rows
                    }
                    String scenarioText = colVal(fmt, row, cols, "Test Scenario");
                    String description = colVal(fmt, row, cols, "Test Case Description");
                    String testData = colVal(fmt, row, cols, "Test Data");
                    String runRaw = colVal(fmt, row, cols, "Run"); // optional column

                    String scenarioToken;
                    if ("RefreshColumns".equalsIgnoreCase(module) || "Refresh Columns".equalsIgnoreCase(module)) {
                        scenarioToken = tcId.toLowerCase();
                    } else {
                        scenarioToken = TestCaseRegistry.isMapped(TestCaseRegistry.idKey(module, tcId))
                                ? TestCaseRegistry.idToken(tcId)
                                : classify(module, scenarioText, description);
                    }
                    boolean run = resolveRun(runRaw, module, scenarioToken);

                    Map<String, String> data = new LinkedHashMap<>();
                    data.put("Sheet", sheetName);
                    data.put("TestScenarioText", scenarioText);
                    data.put("TestData", testData);
                    data.put("RunMetadata", (runRaw == null || runRaw.isBlank()) ? "BLANK" : runRaw.trim());
                    data.put("Param1", defaultParam(module, scenarioToken, testData));

                    rows.add(new TestCaseRow(tcId, module, scenarioToken, description, run, data));
                }
            }
        } catch (Exception e) {
            throw new RuntimeException("Failed to read Excel workbook: " + path, e);
        }
        return rows;
    }

    public static List<TestCaseRow> readRunnable(String path) {
        // As per mandate: Run column is metadata only and must NOT filter or drop test cases.
        // Return 100% of the test cases from the Excel workbook.
        return readAll(path);
    }

    /** Classifies free-text scenario/description into an automation scenario token (module-aware). */
    /**
     * For a Users-sheet description such as "Verify if email id is mandatory." returns the Create User
     * Step 1 field it is about (name, email, reference, role, currency), or null when the row is not
     * a "this field is required" check on one of those fields.
     */
    public static String userRequiredField(String description) {
        if (description == null) {
            return null;
        }
        String d = description.toLowerCase();
        if (!(d.contains("mandatory") || d.contains("required"))) {
            return null;
        }
        if (d.contains("not a mandatory") || d.contains("not mandatory") || d.contains("not required")
                || d.contains("manager") || d.contains("password")) {
            return null;
        }
        if (d.contains("reference")) return "reference";
        if (d.contains("email")) return "email";
        if (d.contains("currency")) return "currency";
        if (d.matches("(?s).*\\brole\\b.*")) return "role";
        if (d.matches("(?s).*\\bname\\b.*")) return "name";
        return null;
    }

    public static String classify(String module, String scenario, String description) {
        String t = (scenario + " " + description).toLowerCase();
        if ("Login".equalsIgnoreCase(module)) {
            // OTP / 2-step verification flow (OTP read live from the UAT database).
            if (t.contains("otp") || t.contains("2-step") || t.contains("two step")
                    || t.contains("two-factor") || t.contains("two factor")) {
                if (t.contains("is sent") || t.contains("sent after")
                        || t.contains("redirect to otp screen")) {
                    return "otpsent";
                }
                if (t.contains("wrong otp") || (t.contains("wrong") && t.contains("otp"))) {
                    return "wrongotp";
                }
                if (t.contains("empty otp") || t.contains("without entering otp")
                        || (t.contains("empty") && t.contains("otp"))
                        || (t.contains("blank") && t.contains("otp"))) {
                    return "emptyotp";
                }
                if (t.contains("incomplete") || t.contains("fewer than") || t.contains("partial")
                        || (t.contains("less than") && t.contains("digit"))) {
                    return "shortotp";
                }
                if (t.contains("alphab") || t.contains("special character")
                        || t.contains("combination of valid and invalid")) {
                    return "alphaotp";
                }
                if (t.contains("past")) {
                    return "pasteotp";
                }
                if (t.contains("correct otp") || t.contains("login success")
                        || t.contains("verified successfully")) {
                    return "otp";
                }
                if (t.contains("6-digit") || t.contains("six digit") || t.contains("numeric")) {
                    return "otpformat";
                }
                return "manual"; // resend / timer / expired / delivery / reuse / session / network
            }

            if (t.contains("valid login") || (t.contains("login") && t.contains("valid email and password"))) {
                return "validlogin";
            }
            if (t.contains("incorrect password") || t.contains("invalid password")
                    || t.contains("wrong password")) {
                return "invalidpassword";
            }
            if (t.contains("unregistered") || t.contains("invalid email") || t.contains("unregistered email")) {
                return "invalidemail";
            }
            if (t.contains("blank email & password") || t.contains("blank email and password")
                    || (t.contains("empty") && t.contains("blank"))) {
                return "emptyfields";
            }
            if (t.contains("only email")) return "emailonly";
            if (t.contains("only password")) return "passwordonly";
            if (t.contains("email format") || t.contains("invalid email format")) return "emailformat";
            if (t.contains("more than 50") || t.contains("maximum 50") || t.contains("50 char")) {
                return "emaillength";
            }
            if (t.contains("less than 8") || t.contains("minimum 8") || t.contains("8 char")) {
                return "passwordlength";
            }
            return "manual"; // OTP / 2FA / resend / timer / forgot-password / SSO / profile
        }
        if ("User".equalsIgnoreCase(module) && userRequiredField(description) != null) {
            return "requiredfield";
        }
        if (t.contains("expression") || t.contains("formula")) return "expression";
        if (t.contains("send envelope") || t.contains("send esign")) return "send";
        if (t.contains("withdraw")) return "withdraw";
        if (t.contains("compose email") || t.contains("email template")) return "email";
        if (t.contains("bulk assign") || t.contains("bulk")) return "bulk";
        if (t.contains("add member")) return "addmembers";
        if (t.contains("add row") || t.contains("addrow")) return "addrow";
        if (t.contains("clone")) return "clone";
        if (t.contains("change status")) return "status";
        if (t.contains("delete")) return "delete";
        if (t.contains("export") || t.contains("download")) return "export";
        if (t.matches("(?s).*\btabs?\b.*") || t.contains("recent") || t.contains("draft") || t.contains("template")) return "tabs";
        if (t.contains("change password") || t.contains("password modal")) return "changepassword";
        if (t.contains("deactivate") || t.contains("inactivate")) return "deactivate";
        if (t.contains("create") || t.contains("add new") || t.contains("wizard") || t.contains("add plan") || t.contains("assign plan")) return "create";
        if (t.contains("edit")) return "edit";
        if (t.contains("activate")) return "activate";
        if (t.contains("custom filter")) return "customfilter";
        if (t.contains("sort")) return "sort";
        if (t.contains("filter")) return "columnfilter";
        if (t.contains("search")) return "search";
        if (t.contains("view")) return "view";
        if (t.contains("grid") || t.contains("list")) return "grid";
        return "manual";
    }

    public static boolean isAutoExecutable(TestCaseRow row) {
        return TestCaseRegistry.isMapped(row.actionKey());
    }

    /** Prints a per-sheet coverage summary (total / auto-executable / manual). */
    public static String coverageSummary(String path) {
        List<TestCaseRow> all = readAll(path);
        Map<String, int[]> perSheet = new LinkedHashMap<>();
        for (TestCaseRow row : all) {
            String sheet = row.get("Sheet");
            int[] counts = perSheet.computeIfAbsent(sheet, k -> new int[2]);
            counts[0]++;
            if (isAutoExecutable(row)) {
                counts[1]++;
            }
        }
        StringBuilder sb = new StringBuilder();
        sb.append("=== Excel Coverage Summary ===\n");
        for (Map.Entry<String, int[]> e : perSheet.entrySet()) {
            String module = SHEET_MODULE.getOrDefault(e.getKey(), e.getKey());
            int total = e.getValue()[0];
            int auto = e.getValue()[1];
            sb.append(String.format("  Sheet '%s' -> module '%s': %d rows, %d auto-executable, %d manual%n",
                    e.getKey(), module, total, auto, total - auto));
        }
        return sb.toString();
    }

    // ---------- helpers ----------

    private static int findHeaderRow(Sheet sheet, DataFormatter fmt) {
        for (int r = sheet.getFirstRowNum(); r <= Math.min(sheet.getFirstRowNum() + 6, sheet.getLastRowNum()); r++) {
            Row row = sheet.getRow(r);
            if (row == null) {
                continue;
            }
            for (Cell cell : row) {
                if ("Test Case ID".equalsIgnoreCase(fmt.formatCellValue(cell).trim())) {
                    return r;
                }
            }
        }
        return -1;
    }

    private static Map<String, Integer> headerIndex(Row headerRow, DataFormatter fmt) {
        Map<String, Integer> cols = new LinkedHashMap<>();
        for (Cell cell : headerRow) {
            String name = fmt.formatCellValue(cell).trim();
            if (!name.isEmpty()) {
                cols.put(name, cell.getColumnIndex());
            }
        }
        return cols;
    }

    private static String colVal(DataFormatter fmt, Row row, Map<String, Integer> cols, String name) {
        Integer idx = cols.get(name);
        return idx == null ? "" : cellVal(fmt, row, idx);
    }

    private static String cellVal(DataFormatter fmt, Row row, int col) {
        return fmt.formatCellValue(row.getCell(col)).trim();
    }

    private static boolean resolveRun(String runRaw, String module, String scenarioToken) {
        // HIGHEST PRIORITY MANDATE:
        // The Run column must NOT control test execution.
        // Execute every test case regardless of its Run value (YES, NO, Blank, NULL, or any value).
        // Run is metadata only, not an execution condition.
        return true;
    }

    /**
     * True when Test Data is a bare value usable as a param: for sort/columnfilter an AG-Grid col-id
     * like {@code email} or {@code employee_number}; otherwise a short single-line value with no
     * "key: value", "=", ";", quotes or brackets.
     */
    private static boolean isPlainValue(String td, String scenarioToken) {
        if (scenarioToken.equals("sort") || scenarioToken.equals("columnfilter")) {
            return td.matches("[a-z][a-z0-9_]*");
        }
        return td.length() < 30 && !td.matches("(?s).*[\\n:=;'\"()\\[\\]].*");
    }

    private static String defaultParam(String module, String scenarioToken, String testData) {
        if (testData != null && !testData.isBlank() && !testData.equalsIgnoreCase("N/A")) {
            String td = testData.trim();
            if (td.toLowerCase().startsWith("name:")) {
                String val = td.substring(5).trim();
                if (!val.isBlank() && !val.contains("\n")) {
                    return val;
                }
            } else if (isPlainValue(td, scenarioToken)) {
                return td;
            }
            // Anything else ("New Name: Test User Edit", "Role=Admin AND Currency=USD",
            // "Filter: USD; Search: 'Ella'") is a description, not a lookup value or column id.
        }
        if (scenarioToken.equals("sort") || scenarioToken.equals("columnfilter")) {
            return "name"; // primary sortable/filterable column in every module grid
        }
        // search / view need a lookup term
        switch (module) {
            // Blank -> the registry action uses the first user in the grid.
            case "User": return System.getProperty("excel.user.search", "");
            case "Team": return System.getProperty("excel.team.search", "Sales");
            case "Department": return System.getProperty("excel.department.search", "Sales");
            case "DataStream": return System.getProperty("excel.datastream.search", "Deals");
            case "Resource": return System.getProperty("excel.resource.search", "abc");
            case "Plan": return System.getProperty("excel.plan.search", "Plan");
            case "RateTable": return System.getProperty("excel.ratetable.search", "Rate");
            case "AssignPlan": return System.getProperty("excel.assignplan.search", "John");
            case "Esign": return System.getProperty("excel.esign.search", "Envelope");
            default: return "";
        }
    }
}
