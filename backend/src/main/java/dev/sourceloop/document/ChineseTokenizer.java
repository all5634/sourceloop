package dev.sourceloop.document;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.huaban.analysis.jieba.JiebaSegmenter;
import com.huaban.analysis.jieba.SegToken;
import org.springframework.stereotype.Component;

/**
 * 中文分词。
 *
 * FTS5 自带的 unicode61 会把一整段连续汉字当成一个 token，检索「向量检索」什么都命中不了；
 * trigram 又要求查询至少 3 个字符，两个字的词直接失效。所以入库前先切好词，
 * 用空格连接写进 content_tokens，FTS5 只索引这一列。
 *
 * 分词器版本是实验变量，必须随配置记录，否则不同批次的实验不可比。
 */
@Component
public class ChineseTokenizer {

    public static final String VERSION = "jieba-analysis-1.0.2";

    private static final Pattern WORD = Pattern.compile("[\\p{IsHan}a-z0-9]+");

    private final JiebaSegmenter segmenter = new JiebaSegmenter();

    public List<String> tokens(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }

        List<String> tokens = new ArrayList<>();
        for (SegToken token : segmenter.process(text, JiebaSegmenter.SegMode.SEARCH)) {
            String word = token.word.trim().toLowerCase(Locale.ROOT);
            if (!word.isEmpty() && WORD.matcher(word).matches()) {
                tokens.add(word);
            }
        }
        return tokens;
    }

    /** 写进 chunks.content_tokens 的形式：空格分隔。 */
    public String indexText(String text) {
        return String.join(" ", tokens(text));
    }

    /**
     * 把用户查询转成 FTS5 MATCH 表达式。每个词加引号，避免 OR / NOT / * 之类
     * 被当成 FTS 语法；词之间用 OR 提高召回。
     */
    public String matchExpression(String query) {
        List<String> tokens = tokens(query);
        if (tokens.isEmpty()) {
            return "";
        }
        return tokens.stream()
                .map(token -> "\"" + token.replace("\"", "\"\"") + "\"")
                .collect(Collectors.joining(" OR "));
    }
}
