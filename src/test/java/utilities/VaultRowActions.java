package utilities;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.Keys;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.testng.Assert;
import org.testng.SkipException;

/**
 * Vault module rows, read from {@code vault-testcases.xlsx}
 * (run with {@code -Dexcel.file=src/test/resources/vault-testcases.xlsx}; sheet "Vault" -> module {@code Vault}).
 * Row IDs {@code VLT-*}.
 *
 * <p>The Vault screen ({@code /vault}, title "Vault") is Admin-gated and has two Bootstrap tabs -- <b>Folder</b>
 * ({@code #folder-tab}) and <b>All Documents</b> ({@code #document-tab}) -- each with an AG-Grid list view (plus a
 * list/tile toggle; automation stays in the default list view). The Folder grid columns are
 * {@code name}/{@code created_by}/{@code created_at} (+ an action column); the Document grid adds {@code folder_name}.
 * Opening a folder swaps the Folder grid for an in-folder document grid (which also shows {@code folder_name}).
 *
 * <p>Every automated row is READ-ONLY: list screens are only browsed, row kebab menus and the Create dropdown are
 * opened and dismissed without choosing a destructive action, Create/Upload modals are opened and closed without
 * submitting, and the database is checked with SELECTs on {@code vault_folders} / {@code vault_documents} (org 94;
 * both soft-deleted with {@code deleted_at}, neither has a status column). Creating a folder, uploading, downloading,
 * renaming and deleting all write data or trigger a file transfer, so they stay manual.
 *
 * <p>Row actions are NOT inline buttons: each row's action cell is a kebab trigger
 * ({@code div.btn.btn-sm.btn-active-secondary}, id {@code vaultFolderAction{id}} / {@code vaultDocAction{id}}) that
 * opens a custom dropdown with Download/Delete items (located by label text). The Create control is a dropdown
 * button (text "Create") with "Folder" / "Document" items. Locators come from the live frontend
 * (Repository.tsx / FolderGrid.tsx / DocumentGrid.tsx / CreateModal.tsx).
 */
public final class VaultRowActions {

    private static final int ORG = 94;

    /** Collect only VISIBLE AG-Grid rows (offsetParent==null skips the inactive tab pane and the hidden tile view). */
    private static final String ROWS_JS =
            "var m={};document.querySelectorAll('div[role=row][row-index]').forEach(function(r){"
                    + "if(r.offsetParent===null)return;var i=r.getAttribute('row-index');m[i]=m[i]||{};"
                    + "r.querySelectorAll('div[role=gridcell]').forEach(function(c){m[i][c.getAttribute('col-id')]=c.innerText.trim();});});"
                    + "return Object.keys(m).sort(function(a,b){return a-b;}).map(function(k){return m[k];}).filter(function(o){return o.name;});";

    /** col-ids of only the VISIBLE grid header (scopes to the active tab's grid, ignoring the hidden one). */
    private static final String HEADERS_JS =
            "return Array.from(document.querySelectorAll('div.ag-header-cell[col-id]'))"
                    + ".filter(function(h){return h.offsetParent!==null;})"
                    + ".map(function(h){return h.getAttribute('col-id');});";

    private VaultRowActions() {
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

    private static Object js(WebDriver d, String script) {
        return ((JavascriptExecutor) d).executeScript(script);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, String>> rows(WebDriver d) {
        return (List<Map<String, String>>) js(d, ROWS_JS);
    }

    @SuppressWarnings("unchecked")
    private static List<String> headers(WebDriver d) {
        return (List<String>) js(d, HEADERS_JS);
    }

    private static boolean gridSettled(WebDriver d) {
        // Either the grid has visible data rows, or the custom empty overlay is shown.
        if (!rows(d).isEmpty()) {
            return true;
        }
        String body = d.findElement(By.tagName("body")).getText();
        return body.contains("No folders found") || body.contains("No documents found")
                || body.contains("No Folders to display") || body.contains("No Documents to display");
    }

    private static void openList(WebDriver d) {
        String u = ConfigReader.get("url");
        d.get((u.endsWith("/") ? u.substring(0, u.length() - 1) : u) + "/vault");
        new WebDriverWait(d, Duration.ofSeconds(30))
                .until(x -> !x.findElements(By.id("folder-tab")).isEmpty() && !x.findElements(By.id("document-tab")).isEmpty());
        new WebDriverWait(d, Duration.ofSeconds(25)).until(VaultRowActions::gridSettled);
    }

    private static void clickTab(WebDriver d, String tabId) {
        d.findElement(By.id(tabId)).click();
        new WebDriverWait(d, Duration.ofSeconds(25)).until(VaultRowActions::gridSettled);
    }

    private static WebElement searchBox(WebDriver d) {
        return d.findElements(By.cssSelector("input[placeholder='Search'], input.form-control.w-250px")).stream()
                .filter(e -> e.isDisplayed())
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Vault search box not found."));
    }

    private static void reg(String id, TestAction a) {
        TestCaseRegistry.registerId("Vault", id, a);
    }

    private static void manual(String id, String reason) {
        TestCaseRegistry.manualId("Vault", id, reason);
    }

    public static void registerAll() {
        // --- UI: page + Folder tab (read-only) ---------------------------------------------------
        reg("VLT-001", (d, r) -> {
            openList(d);
            String body = d.findElement(By.tagName("body")).getText();
            Assert.assertFalse(d.findElements(By.id("dc_page_title")).isEmpty(),
                    "VLT-001: the Vault screen should render the page title container.");
            Assert.assertTrue(body.contains("Folder") && body.contains("All Documents"),
                    "VLT-001: the Vault screen should show the 'Folder' and 'All Documents' tabs.");
            Assert.assertFalse(
                    d.findElements(By.xpath("//button[contains(@class,'dropdown-toggle') and normalize-space()='Create']")).isEmpty(),
                    "VLT-001: the Vault screen should show the 'Create' dropdown button.");
        });

        reg("VLT-002", (d, r) -> {
            openList(d);
            List<String> h = headers(d);
            for (String colId : new String[] {"name", "created_by", "created_at"}) {
                Assert.assertTrue(h.contains(colId),
                        "VLT-002: the Folder grid should have the column '" + colId + "' (visible headers: " + h + ").");
            }
            Assert.assertFalse(h.contains("folder_name"),
                    "VLT-002: the Folder tab grid should NOT show the document-only 'folder_name' column.");
            String dbFolders = scalar("SELECT COUNT(*) FROM vault_folders WHERE organization_id = ? AND deleted_at IS NULL", ORG);
            if (Integer.parseInt(dbFolders) > 0) {
                Assert.assertFalse(rows(d).isEmpty(),
                        "VLT-002: the Folder tab should list the org's folders (DB has " + dbFolders + ").");
            }
        });

        reg("VLT-003", (d, r) -> {
            openList(d);
            String term = scalar("SELECT name FROM vault_folders WHERE organization_id = ? AND deleted_at IS NULL "
                    + "ORDER BY CHAR_LENGTH(name) DESC LIMIT 1", ORG);
            if (term.isBlank()) {
                throw new SkipException("VLT-003: org " + ORG + " has no folder to search.");
            }
            WebElement box = searchBox(d);
            box.clear();
            box.sendKeys(term);
            new WebDriverWait(d, Duration.ofSeconds(20)).until(x -> {
                List<Map<String, String>> rs = rows(x);
                return !rs.isEmpty() && rs.stream().allMatch(row -> row.toString().toLowerCase().contains(term.toLowerCase()));
            });
            Assert.assertTrue(rows(d).stream().allMatch(row -> row.toString().toLowerCase().contains(term.toLowerCase())),
                    "VLT-003: searching '" + term + "' should list only matching folders.");
        });

        reg("VLT-004", (d, r) -> {
            openList(d);
            WebElement box = searchBox(d);
            box.clear();
            box.sendKeys("zzzzz-no-such-folder-" + System.currentTimeMillis());
            new WebDriverWait(d, Duration.ofSeconds(20)).until(x -> rows(x).isEmpty());
            Assert.assertTrue(rows(d).isEmpty(), "VLT-004: a gibberish search should return no folders.");
        });

        reg("VLT-005", (d, r) -> {
            openList(d);
            if (rows(d).isEmpty()) {
                throw new SkipException("VLT-005: the Folder tab is empty, nothing to sort.");
            }
            d.findElement(By.cssSelector("div.ag-header-cell[col-id='name'] .ag-header-cell-label, div.ag-header-cell[col-id='name']")).click();
            new WebDriverWait(d, Duration.ofSeconds(15)).until(x -> !rows(x).isEmpty());
            Assert.assertFalse(rows(d).isEmpty(), "VLT-005: sorting by Folder Name should keep the grid populated (no error).");
        });

        // --- UI: All Documents tab (read-only) ---------------------------------------------------
        reg("VLT-006", (d, r) -> {
            openList(d);
            clickTab(d, "document-tab");
            List<String> h = headers(d);
            for (String colId : new String[] {"name", "folder_name", "created_by", "created_at"}) {
                Assert.assertTrue(h.contains(colId),
                        "VLT-006: the All Documents grid should have the column '" + colId + "' (visible headers: " + h + ").");
            }
            String dbDocs = scalar("SELECT COUNT(*) FROM vault_documents WHERE organization_id = ? AND deleted_at IS NULL", ORG);
            if (Integer.parseInt(dbDocs) > 0) {
                Assert.assertFalse(rows(d).isEmpty(),
                        "VLT-006: the All Documents tab should list the org's documents (DB has " + dbDocs + ").");
            }
        });

        reg("VLT-007", (d, r) -> {
            openList(d);
            clickTab(d, "document-tab");
            // Most distinctive (longest) document name to avoid partial-match false positives.
            String term = scalar("SELECT name FROM vault_documents WHERE organization_id = ? AND deleted_at IS NULL "
                    + "ORDER BY CHAR_LENGTH(name) DESC LIMIT 1", ORG);
            if (term.isBlank()) {
                throw new SkipException("VLT-007: org " + ORG + " has no document to search.");
            }
            WebElement box = searchBox(d);
            box.clear();
            box.sendKeys(term);
            new WebDriverWait(d, Duration.ofSeconds(20)).until(x -> {
                List<Map<String, String>> rs = rows(x);
                return !rs.isEmpty() && rs.stream().allMatch(row -> row.toString().toLowerCase().contains(term.toLowerCase()));
            });
            Assert.assertTrue(rows(d).stream().allMatch(row -> row.toString().toLowerCase().contains(term.toLowerCase())),
                    "VLT-007: searching '" + term + "' should list only matching documents.");
        });

        reg("VLT-008", (d, r) -> {
            openList(d);
            clickTab(d, "document-tab");
            WebElement box = searchBox(d);
            box.clear();
            box.sendKeys("zzzzz-no-such-document-" + System.currentTimeMillis());
            new WebDriverWait(d, Duration.ofSeconds(20)).until(x -> rows(x).isEmpty());
            Assert.assertTrue(rows(d).isEmpty(), "VLT-008: a gibberish search should return no documents.");
        });

        reg("VLT-009", (d, r) -> {
            openList(d);
            clickTab(d, "document-tab");
            if (rows(d).isEmpty()) {
                throw new SkipException("VLT-009: no document rows to open an action menu on.");
            }
            // The per-row kebab (id vaultDocAction{id}) renders slightly after the grid rows settle.
            new WebDriverWait(d, Duration.ofSeconds(20)).until(x ->
                    x.findElements(By.cssSelector("[id^='vaultDocAction']")).stream().anyMatch(WebElement::isDisplayed));
            List<WebElement> kebabs = d.findElements(By.cssSelector("[id^='vaultDocAction']")).stream()
                    .filter(WebElement::isDisplayed).toList();
            kebabs.get(0).click();
            boolean menu = new WebDriverWait(d, Duration.ofSeconds(15)).until(x -> {
                List<WebElement> dl = x.findElements(By.xpath("//*[normalize-space()='Download']"));
                List<WebElement> de = x.findElements(By.xpath("//*[normalize-space()='Delete']"));
                return dl.stream().anyMatch(WebElement::isDisplayed) && de.stream().anyMatch(WebElement::isDisplayed);
            });
            Assert.assertTrue(menu, "VLT-009: a document row's action menu should offer 'Download' and 'Delete'.");
            // Read-only: dismiss the menu without choosing anything.
            d.findElement(By.tagName("body")).sendKeys(Keys.ESCAPE);
        });

        // --- UI: Create dropdown + modals (read-only; opened and dismissed, never submitted) ------
        reg("VLT-010", (d, r) -> {
            openList(d);
            d.findElement(By.xpath("//button[contains(@class,'dropdown-toggle') and normalize-space()='Create']")).click();
            boolean items = new WebDriverWait(d, Duration.ofSeconds(15)).until(x -> {
                boolean f = x.findElements(By.xpath("//*[contains(@class,'dropdown-item') and normalize-space()='Folder']"))
                        .stream().anyMatch(WebElement::isDisplayed);
                boolean doc = x.findElements(By.xpath("//*[contains(@class,'dropdown-item') and normalize-space()='Document']"))
                        .stream().anyMatch(WebElement::isDisplayed);
                return f && doc;
            });
            Assert.assertTrue(items, "VLT-010: the Create dropdown should offer 'Folder' and 'Document'.");
            d.findElement(By.tagName("body")).sendKeys(Keys.ESCAPE);
        });

        reg("VLT-011", (d, r) -> {
            openList(d);
            d.findElement(By.xpath("//button[contains(@class,'dropdown-toggle') and normalize-space()='Create']")).click();
            new WebDriverWait(d, Duration.ofSeconds(15)).until(x ->
                    x.findElements(By.xpath("//*[contains(@class,'dropdown-item') and normalize-space()='Folder']"))
                            .stream().anyMatch(WebElement::isDisplayed));
            d.findElement(By.xpath("//*[contains(@class,'dropdown-item') and normalize-space()='Folder']")).click();
            boolean modal = new WebDriverWait(d, Duration.ofSeconds(15)).until(x ->
                    x.findElements(By.id("create-modal-title")).stream()
                            .anyMatch(e -> e.isDisplayed() && e.getText().contains("Create Folder")));
            Assert.assertTrue(modal, "VLT-011: 'Create -> Folder' should open the 'Create Folder' modal.");
            Assert.assertFalse(d.findElements(By.name("newFolderName")).isEmpty(),
                    "VLT-011: the Create Folder modal should have a Folder Name field.");
            // Read-only: close the modal without submitting.
            closeModal(d);
        });

        reg("VLT-012", (d, r) -> {
            openList(d);
            d.findElement(By.xpath("//button[contains(@class,'dropdown-toggle') and normalize-space()='Create']")).click();
            new WebDriverWait(d, Duration.ofSeconds(15)).until(x ->
                    x.findElements(By.xpath("//*[contains(@class,'dropdown-item') and normalize-space()='Document']"))
                            .stream().anyMatch(WebElement::isDisplayed));
            d.findElement(By.xpath("//*[contains(@class,'dropdown-item') and normalize-space()='Document']")).click();
            boolean modal = new WebDriverWait(d, Duration.ofSeconds(15)).until(x ->
                    x.findElements(By.id("create-modal-title")).stream()
                            .anyMatch(e -> e.isDisplayed() && e.getText().contains("Upload Document")));
            Assert.assertTrue(modal, "VLT-012: 'Create -> Document' should open the 'Upload Document' modal.");
            // Read-only: close the modal without uploading.
            closeModal(d);
        });

        // --- UI: open a folder -> in-folder documents view (read-only navigation) -----------------
        reg("VLT-013", (d, r) -> {
            openList(d);
            if (rows(d).isEmpty()) {
                throw new SkipException("VLT-013: no folder to open.");
            }
            // Not inside a folder yet: the "Folder > {name}" breadcrumb is absent.
            Assert.assertTrue(d.findElements(By.cssSelector("span.breadcrumb-item")).stream().noneMatch(WebElement::isDisplayed),
                    "VLT-013: before opening a folder, the folder breadcrumb should be absent.");
            // Click the first folder's name cell (blue, clickable) to open it (FolderGrid.onCellClicked).
            d.findElements(By.cssSelector("div[role=gridcell][col-id='name']")).stream()
                    .filter(WebElement::isDisplayed).findFirst()
                    .orElseThrow(() -> new SkipException("VLT-013: no folder name cell to click.")).click();
            // Inside a folder, Repository shows a "Folder > {folderName}" breadcrumb (the in-folder document list).
            boolean opened = new WebDriverWait(d, Duration.ofSeconds(25)).until(x ->
                    x.findElements(By.cssSelector("span.breadcrumb-item")).stream().anyMatch(WebElement::isDisplayed));
            Assert.assertTrue(opened,
                    "VLT-013: clicking a folder should open its document view (a 'Folder > {name}' breadcrumb appears).");
        });

        // --- Database validation (read-only SELECTs) ---------------------------------------------
        reg("VLT-DB-001", (d, r) -> {
            String n = scalar("SELECT COUNT(*) FROM vault_folders WHERE organization_id = ? AND deleted_at IS NULL", ORG);
            Assert.assertTrue(Integer.parseInt(n) >= 1,
                    "VLT-DB-001: org " + ORG + " should have at least one live Vault folder (found " + n + ").");
        });

        reg("VLT-DB-002", (d, r) -> {
            String n = scalar("SELECT COUNT(*) FROM vault_documents WHERE organization_id = ? AND deleted_at IS NULL", ORG);
            Assert.assertTrue(Integer.parseInt(n) >= 1,
                    "VLT-DB-002: org " + ORG + " should have at least one live Vault document (found " + n + ").");
        });

        reg("VLT-DB-003", (d, r) -> {
            String crossOrg = scalar("SELECT COUNT(*) FROM vault_documents vd JOIN vault_folders vf ON vf.id = vd.folder_id "
                    + "WHERE vd.organization_id = ? AND vd.deleted_at IS NULL AND vf.organization_id <> vd.organization_id", ORG);
            Assert.assertEquals(crossOrg, "0",
                    "VLT-DB-003: a document must not reference a folder from another organization (tenant leak).");
            String orphan = scalar("SELECT COUNT(*) FROM vault_documents vd LEFT JOIN vault_folders vf "
                    + "ON vf.id = vd.folder_id AND vf.organization_id = vd.organization_id "
                    + "WHERE vd.organization_id = ? AND vd.deleted_at IS NULL AND vd.folder_id IS NOT NULL AND vf.id IS NULL", ORG);
            Assert.assertEquals(orphan, "0",
                    "VLT-DB-003: every filed document's folder_id should resolve to a folder in the same org (orphans found).");
        });

        reg("VLT-DB-004", (d, r) -> {
            // The app rejects duplicate folder names (vault.folder_name_already_exists); verify DB uniqueness.
            String dups = scalar("SELECT COUNT(*) FROM (SELECT name FROM vault_folders "
                    + "WHERE organization_id = ? AND deleted_at IS NULL GROUP BY name HAVING COUNT(*) > 1) t", ORG);
            Assert.assertEquals(dups, "0",
                    "VLT-DB-004: there should be no duplicate live folder names in org " + ORG + " (uniqueness enforced).");
        });

        // --- Manual: writes, file transfers, destructive ------------------------------------------
        manual("VLT-CRE-FOLDER-001", "creating a folder writes 'vault_folders' (POST /vault/folder); mutates shared UAT data");
        manual("VLT-UPL-DOC-001", "uploading a document writes 'vault_documents' + Spatie media (POST /vault/document); needs a real file upload");
        manual("VLT-DL-DOC-001", "downloading a document (GET /vault/document/{id}) triggers a file download");
        manual("VLT-RENAME-001", "renaming a folder/document rewrites its name; mutates shared UAT data");
        manual("VLT-DEL-FOLDER-001", "deleting a folder soft-deletes it and its documents (DELETE /vault/{id}/folder); destructive");
        manual("VLT-DEL-DOC-001", "deleting a document soft-deletes it (DELETE /vault/{id}/document); destructive");
    }

    private static void closeModal(WebDriver d) {
        // The Create/Upload modal uses backdrop='static' + keyboard=false, so ESC and backdrop clicks are
        // ignored; the only close control is the custom header button.close-button (onClick resetModal).
        List<WebElement> close = d.findElements(By.cssSelector(".modal button.close-button, button.close-button"));
        if (!close.isEmpty() && close.get(0).isDisplayed()) {
            close.get(0).click();
        } else {
            // Fallback: JS-click whichever close control is present.
            js(d, "var b=document.querySelector('.modal button.close-button')||document.querySelector('.modal .btn-close');if(b)b.click();");
        }
        new WebDriverWait(d, Duration.ofSeconds(10))
                .until(x2 -> x2.findElements(By.cssSelector(".modal.show")).isEmpty());
    }
}
