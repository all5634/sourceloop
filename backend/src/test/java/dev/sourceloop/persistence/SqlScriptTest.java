package dev.sourceloop.persistence;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import static org.assertj.core.api.Assertions.assertThat;

class SqlScriptTest {

    @Test
    void keepsTriggerBodiesIntact() {
        String script = """
                CREATE TABLE t (id INTEGER);

                CREATE TRIGGER t_ai AFTER INSERT ON t BEGIN
                    INSERT INTO t(id) VALUES (1);
                    INSERT INTO t(id) VALUES (2);
                END;

                CREATE INDEX ix_t ON t(id);
                """;

        List<String> statements = SqlScript.split(script);

        assertThat(statements).hasSize(3);
        assertThat(statements.get(1))
                .contains("CREATE TRIGGER")
                .contains("BEGIN")
                .contains("VALUES (1)")
                .contains("VALUES (2)")
                .endsWith("END;");
    }

    @Test
    void doesNotSplitOnSemicolonsInsideStrings() {
        List<String> statements = SqlScript.split("INSERT INTO t VALUES ('a;b');");

        assertThat(statements).hasSize(1);
        assertThat(statements.getFirst()).contains("'a;b'");
    }

    @Test
    void stripsComments() {
        String script = """
                -- 注释里有分号; 不能当成语句结束
                CREATE TABLE t (id INTEGER); -- 行尾注释
                /* 块注释; 同样不行 */
                """;

        List<String> statements = SqlScript.split(script);

        assertThat(statements).hasSize(1);
        assertThat(statements.getFirst()).doesNotContain("注释");
    }

    @Test
    void parsesTheRealMigrationWithoutBreakingTriggers() throws Exception {
        String sql = new String(
                new ClassPathResource("db/migration/V1__init.sql").getInputStream().readAllBytes(),
                StandardCharsets.UTF_8);

        List<String> statements = SqlScript.split(sql);

        assertThat(statements).hasSizeGreaterThan(20);
        assertThat(statements).allSatisfy(statement -> assertThat(statement).endsWith(";"));

        long triggers = statements.stream().filter(s -> s.contains("CREATE TRIGGER")).count();
        assertThat(triggers).isEqualTo(3);
        assertThat(statements).allSatisfy(statement -> {
            if (statement.contains("CREATE TRIGGER")) {
                assertThat(statement).contains("BEGIN").contains("END;");
            }
        });
    }
}
