package com.company.componenthub.config;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** Checks the full-reset coverage and production/test isolation without executing database DDL. */
class OracleScriptsTest {
    private static String script(String name) throws IOException {
        return Files.readString(Path.of("db", "oracle", name));
    }

    private static List<String> capture(String source, String regex) {
        return Pattern.compile(regex, Pattern.MULTILINE | Pattern.DOTALL).matcher(source)
                .results().map(result -> result.group(1)).toList();
    }

    @Test
    void schemaObjectAndConstraintNamesFitOracleThirtyByteLimit() throws IOException {
        var identifiers = capture(script("ddl.sql"),
                "\\b(?:CREATE (?:OR REPLACE |UNIQUE )?(?:TABLE|SEQUENCE|TRIGGER|INDEX)|CONSTRAINT) (\\w+)");
        assertThat(identifiers).isNotEmpty();
        for (String identifier : identifiers) {
            assertThat(identifier.getBytes(StandardCharsets.UTF_8).length)
                    .as("Oracle identifier %s", identifier).isLessThanOrEqualTo(30);
        }
    }

    @Test
    void resetCoversEveryApplicationTableAndSequenceAndOnlyIgnoresMissingObjects() throws IOException {
        String ddl = script("ddl.sql");
        String reset = script("rollback.sql");
        var tables = capture(ddl, "^CREATE TABLE (\\w+)");
        var sequences = capture(ddl, "^CREATE SEQUENCE (\\w+)");
        assertThat(tables).isNotEmpty().doesNotHaveDuplicates();
        assertThat(sequences).isNotEmpty().doesNotHaveDuplicates();
        assertThat(capture(reset, "drop_object\\('TABLE', '(\\w+)', -942\\)"))
                .containsExactlyInAnyOrderElementsOf(tables);
        assertThat(capture(reset, "drop_object\\('SEQUENCE', '(\\w+)', -2289\\)"))
                .containsExactlyInAnyOrderElementsOf(sequences);
        assertThat(reset).contains("IF SQLCODE <> p_missing_code THEN RAISE; END IF;")
                .doesNotContain("WHENEVER SQLERROR CONTINUE");
        assertThat(capture(ddl, "SELECT (\\w+)\\.NEXTVAL INTO :NEW\\.ID"))
                .containsExactlyInAnyOrderElementsOf(sequences);
    }

    @Test
    void productionSeedContainsOnlyLoginPrerequisitesAndNoBusinessOrTestData() throws IOException {
        String ddl = script("ddl.sql");
        String prod = script("dml_prod.sql");
        assertThat(capture(ddl, "\\bINSERT INTO (\\w+)" )).isEmpty();
        assertThat(capture(prod, "\\bINSERT INTO (\\w+)" )).containsOnly(
                "SYS_DEPARTMENT", "SYS_ROLE", "SYS_USER", "SYS_USER_ROLE", "AUTO_DRAFT_SETTING");
        assertThat(prod).contains("VALUES ('ADMIN'", "VALUES ('MAINTAINER'", "VALUES ('USER'",
                "VALUES (1, 0, 0, 0)", "COMMIT;")
                .doesNotContain("FE0001", "FE1001", "FE2001", "REPLACE_WITH_BCRYPT_HASH");
    }

    @Test
    void productionSeedRequiresLocalCredentialsBeforeWriting() throws IOException {
        String prod = script("dml_prod.sql");
        assertThat(prod).contains("CHANGE_ME_EMPLOYEE", "CHANGE_ME_BCRYPT", "NOT REGEXP_LIKE(v_hash",
                "VALUES (v_employee, v_name, v_hash, v_department_id, 1)");
        assertThat(prod.indexOf("RAISE_APPLICATION_ERROR(-20104")).isBetween(0, prod.indexOf("INSERT INTO") - 1);
        assertThat(prod).doesNotContain("$2a$", "$2b$", "$2y$");
    }

    @Test
    void bothInitializersCheckAllApplicationTablesBeforeWriting() throws IOException {
        var tables = capture(script("ddl.sql"), "^CREATE TABLE (\\w+)");
        for (String name : List.of("dml_prod.sql", "dml_test.sql")) {
            String source = script(name);
            var preflight = capture(source, "v_tables SYS\\.ODCIVARCHAR2LIST := SYS\\.ODCIVARCHAR2LIST\\((.*?)\\);");
            assertThat(preflight).hasSize(1);
            assertThat(capture(preflight.getFirst(), "'(\\w+)'"))
                    .containsExactlyInAnyOrderElementsOf(tables);
            assertThat(source).contains("IN EXCLUSIVE MODE NOWAIT", "IF v_count <> 0 THEN", "ROLLBACK;");
            assertThat(source.indexOf("IF v_count <> 0 THEN")).isLessThan(source.indexOf("INSERT INTO"));
        }
    }

    @Test
    void testAccountsHaveWorkingPasswordsAndDoNotCollideWithApplicationSequences() throws IOException {
        String test = script("dml_test.sql");
        var hashes = capture(test, "VALUES \\([123], 'FE[012]001', '[^']+', '([^']+)'");
        assertThat(hashes).hasSize(3);
        var encoder = new SecurityConfig().passwordEncoder();
        assertThat(hashes).allMatch(hash -> encoder.matches("HubSample_Only#742", hash));
        assertThat(capture(test, "INSERT INTO \\w+ \\(ID,[^;]*?VALUES \\((\\d+),"))
                .isNotEmpty().allMatch(id -> Long.parseLong(id) < 1000);
        assertThat(script("ddl.sql")).contains("START WITH 1000 NOCACHE");
    }

    @Test
    void clearOnlyTargetsTheAutomaticMarkerAndNeverPublishedDrafts() throws IOException {
        String clear = script("clear.sql");
        assertThat(capture(clear, "c_predicate CONSTANT VARCHAR2\\(1000\\) :=\\s*q'\\[(.*?)\\]';"))
                .containsExactly("STATUS = 'DRAFT' AND PUBLISHED_AT IS NULL AND MAINTAINER_NAME = :maintainer_name");
        assertThat(clear).contains("c_auto_maintainer CONSTANT VARCHAR2(128) := '系统自动生成'",
                "USING c_auto_maintainer", "DELETE FROM COMPONENT WHERE ' || c_predicate",
                "WHENEVER SQLERROR EXIT FAILURE ROLLBACK", "EXCEPTION WHEN OTHERS THEN\n    ROLLBACK;\n    RAISE;")
                .doesNotContain("DROP TABLE", "TRUNCATE TABLE", "DELETE FROM FILE_OBJECT", "DELETE FROM COMPONENT_TAG ");
        assertThat(clear.indexOf("LOCK TABLE COMPONENT")).isLessThan(clear.indexOf("'DELETE FROM '"));
        assertThat(clear.indexOf("IF v_deleted <> v_expected")).isLessThan(clear.indexOf("    COMMIT;"));
        assertThat(Files.readString(Path.of("src/main/java/com/company/componenthub/ai/application/AutoDraftService.java")))
                .contains("\"系统自动生成\"");
    }

    @Test
    void clearCoversEveryComponentForeignKeyWithoutDeletingSharedEntities() throws IOException {
        var children = new java.util.ArrayList<String>();
        var tables = Pattern.compile("^CREATE TABLE (\\w+) \\((.*?)^\\);", Pattern.MULTILINE | Pattern.DOTALL)
                .matcher(script("ddl.sql"));
        while (tables.find()) {
            if (tables.group(2).contains("FOREIGN KEY (COMPONENT_ID) REFERENCES COMPONENT (ID)"))
                children.add(tables.group(1));
        }
        var lists = capture(script("clear.sql"), "v_child_tables SYS\\.ODCIVARCHAR2LIST := SYS\\.ODCIVARCHAR2LIST\\((.*?)\\);");
        assertThat(lists).hasSize(1);
        var actual = capture(lists.getFirst(), "'(\\w+)'");
        assertThat(children).hasSize(11);
        assertThat(actual).doesNotHaveDuplicates().containsExactlyInAnyOrderElementsOf(children)
                .doesNotContain("FILE_OBJECT", "COMPONENT_TAG", "AUTO_DRAFT_LOG", "AUDIT_LOG", "SYS_USER");
    }

    @Test
    void autoScanUpgradeMatchesFreshSchemaAndPreservesBusinessData() throws IOException {
        String upgrade = Files.readString(Path.of("deploy/production/prepare-auto-scan.sql"));
        for (String sql : List.of(upgrade, script("ddl.sql"))) {
            assertThat(sql).contains("OVERWRITE_POLICY VARCHAR2(16)", "CK_AUTO_DRAFT_OVERWRITE",
                    "OVERWRITE_POLICY IN ('SKIP', 'OVERWRITE')", "CK_AUTO_DRAFT_LOG_RESULT",
                    "STATUS IN ('SUCCESS', 'FAILED', 'SKIPPED')");
        }
        assertThat(upgrade).contains("USER_TAB_COLUMNS", "USER_CONSTRAINTS", "WHENEVER SQLERROR EXIT")
                .doesNotContain("DROP TABLE", "TRUNCATE", "DELETE FROM", "INSERT INTO");
        assertThat(upgrade.indexOf("ADD CONSTRAINT CK_AUTO_DRAFT_LOG_RESULT"))
                .isLessThan(upgrade.indexOf("DROP CONSTRAINT CK_AUTO_DRAFT_LOG_STATUS"));
    }

    @Test
    void reliabilityUpgradeCoversRuntimeColumnsAndSharedModelTableWithoutResettingData() throws IOException {
        String upgrade = Files.readString(Path.of("deploy/production/prepare-reliability.sql"));
        String ddl = script("ddl.sql");
        var additions = Pattern.compile("add_column\\('([A-Z_]+)','([A-Z_]+)','([^']+)'\\)").matcher(upgrade);
        int columns = 0;
        while (additions.find()) {
            String table = additions.group(1);
            String column = additions.group(2);
            String type = additions.group(3);
            var body = capture(ddl, "CREATE TABLE " + table + " \\((.*?)\\n\\);");
            assertThat(body).hasSize(1);
            assertThat(body.getFirst()).contains(column + " " + type);
            columns++;
        }
        assertThat(columns).isEqualTo(4);
        var fullTable = capture(ddl, "CREATE TABLE AI_MODEL_LEASE \\((.*?)\\n\\);");
        var incrementalTable = capture(upgrade, "CREATE TABLE AI_MODEL_LEASE \\((.*?)\\)';");
        assertThat(fullTable).hasSize(1);
        assertThat(incrementalTable).hasSize(1);
        assertThat(incrementalTable.getFirst().replaceAll("\\s+", " ").trim())
                .isEqualTo(fullTable.getFirst().replaceAll("\\s+", " ").trim());
        assertThat(upgrade).contains("WHENEVER SQLERROR EXIT", "USER_TAB_COLUMNS", "USER_INDEXES", "USER_TABLES",
                "IDX_AI_TASK_DISPATCH", "IDX_COMP_CSS_VAR_COMPONENT", "IDX_COMP_PREVIEW_COMPONENT")
                .doesNotContain("DROP TABLE", "TRUNCATE", "DELETE FROM", "INSERT INTO");
    }
}
