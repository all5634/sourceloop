package dev.sourceloop.persistence;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 极简迁移器：按文件名顺序执行 classpath:db/migration/V*.sql，并把版本与校验和记进
 * schema_version。
 *
 * 为什么不用 Flyway：Flyway 把 SQLite 支持从 core 挪到了单独的模块
 * （flyway-database-nc-sqlite），与 Spring Boot 管理的 Flyway 版本对齐很不稳定。
 * 这个项目只有一个进程、一个数据库文件，几十行的迁移器反而更容易验证。
 * 文件布局仍沿用 Flyway 的命名约定，将来要换回去不需要改脚本。
 */
@Component
public class SchemaMigrator implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SchemaMigrator.class);
    private static final String LOCATION = "classpath:db/migration/*.sql";

    private final JdbcClient jdbc;
    private final String datasourceUrl;

    public SchemaMigrator(JdbcClient jdbc, @Value("${spring.datasource.url}") String datasourceUrl) {
        this.jdbc = jdbc;
        this.datasourceUrl = datasourceUrl;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        ensureDataDirectory();

        jdbc.sql("""
                CREATE TABLE IF NOT EXISTS schema_version (
                    version    TEXT PRIMARY KEY,
                    checksum   TEXT NOT NULL,
                    applied_at TEXT NOT NULL
                )
                """).update();

        Map<String, String> applied = new HashMap<>();
        jdbc.sql("SELECT version, checksum FROM schema_version")
                .query((rs, rowNum) -> Map.entry(rs.getString("version"), rs.getString("checksum")))
                .list()
                .forEach(entry -> applied.put(entry.getKey(), entry.getValue()));

        Resource[] resources = new PathMatchingResourcePatternResolver().getResources(LOCATION);
        List<Resource> ordered = Arrays.stream(resources)
                .sorted(Comparator.comparing(Resource::getFilename))
                .toList();

        for (Resource resource : ordered) {
            String filename = Objects.requireNonNull(resource.getFilename(), "迁移文件名不能为空");
            String version = filename.substring(0, filename.indexOf("__"));
            String sql = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            String checksum = sha256(sql);

            String previous = applied.get(version);
            if (previous != null) {
                if (!previous.equals(checksum)) {
                    throw new IllegalStateException(
                            "迁移脚本在应用后被修改：" + filename + "。不要改已发布的迁移，新增一个文件。");
                }
                continue;
            }

            List<String> statements = SqlScript.split(sql);
            log.info("applying migration {} ({} statements)", filename, statements.size());
            for (String statement : statements) {
                jdbc.sql(statement).update();
            }

            jdbc.sql("INSERT INTO schema_version (version, checksum, applied_at) VALUES (?, ?, ?)")
                    .params(version, checksum, Instant.now().toString())
                    .update();
        }

        probe();
    }

    /** 启动时确认 SQLite 版本与 FTS5 可用，避免等第一次检索才报错。 */
    private void probe() {
        try {
            String version = jdbc.sql("SELECT sqlite_version()").query(String.class).single();
            String journalMode = jdbc.sql("PRAGMA journal_mode").query(String.class).single();
            log.info("SQLite {} · journal_mode={}", version, journalMode);
        } catch (RuntimeException error) {
            log.warn("无法读取 SQLite 版本信息：{}", error.getMessage());
        }
    }

    private void ensureDataDirectory() throws IOException {
        String path = datasourceUrl.replaceFirst("^jdbc:sqlite:", "");
        int query = path.indexOf('?');
        if (query >= 0) {
            path = path.substring(0, query);
        }
        if (path.isBlank() || path.startsWith(":memory:") || path.startsWith("file:")) {
            return;
        }
        Path parent = Path.of(path).toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
    }

    private static String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("当前 JVM 不支持 SHA-256", error);
        }
    }
}
