package dev.sourceloop.persistence;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 把迁移脚本切成单条语句。
 *
 * 为什么不用 Spring 的 ScriptUtils：它按分号切分，会把
 * `CREATE TRIGGER ... BEGIN ... END;` 从中间切断，导致触发器建不起来。
 * 这里额外跟踪 BEGIN/END 深度，触发器体内的分号不切。
 *
 * 已知限制：不做 CASE ... END 的区分（当前迁移里没有 CASE）。
 */
final class SqlScript {

    private SqlScript() {
    }

    static List<String> split(String script) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int depth = 0;
        int i = 0;

        while (i < script.length()) {
            char c = script.charAt(i);

            // 行注释：整行丢弃，但保留换行，避免两条语句粘在一起
            if (c == '-' && i + 1 < script.length() && script.charAt(i + 1) == '-') {
                while (i < script.length() && script.charAt(i) != '\n') {
                    i++;
                }
                current.append('\n');
                continue;
            }

            // 块注释
            if (c == '/' && i + 1 < script.length() && script.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < script.length()
                        && !(script.charAt(i) == '*' && script.charAt(i + 1) == '/')) {
                    i++;
                }
                i = Math.min(i + 2, script.length());
                current.append(' ');
                continue;
            }

            // 字符串与带引号标识符：内部的分号、BEGIN/END 都不算语法
            if (c == '\'' || c == '"') {
                char quote = c;
                current.append(c);
                i++;
                while (i < script.length()) {
                    char inner = script.charAt(i);
                    current.append(inner);
                    if (inner == quote) {
                        if (i + 1 < script.length() && script.charAt(i + 1) == quote) {
                            current.append(quote);
                            i += 2;
                            continue;
                        }
                        i++;
                        break;
                    }
                    i++;
                }
                continue;
            }

            if (Character.isLetter(c) || c == '_') {
                int start = i;
                while (i < script.length()
                        && (Character.isLetterOrDigit(script.charAt(i)) || script.charAt(i) == '_')) {
                    i++;
                }
                String word = script.substring(start, i);
                current.append(word);

                String upper = word.toUpperCase(Locale.ROOT);
                if ("BEGIN".equals(upper)) {
                    depth++;
                } else if ("END".equals(upper) && depth > 0) {
                    depth--;
                }
                continue;
            }

            if (c == ';' && depth == 0) {
                String statement = current.toString().trim();
                if (!statement.isEmpty()) {
                    statements.add(statement + ";");
                }
                current.setLength(0);
                i++;
                continue;
            }

            current.append(c);
            i++;
        }

        String tail = current.toString().trim();
        if (!tail.isEmpty()) {
            statements.add(tail.endsWith(";") ? tail : tail + ";");
        }
        return statements;
    }
}
