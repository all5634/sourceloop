package dev.sourceloop.document;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

/**
 * 把正文切成可检索的片段。
 *
 * 两条硬约束：
 * 1. 片段必须是原文的精确子串 —— 否则引用无法定位、高亮会错位；
 * 2. 片段之间不重叠、按顺序覆盖，长度落在 [TARGET, MAX] 附近。
 *
 * 切分策略：先按空行分段，超长段落再按句末标点切句，最后贪心合并到目标长度。
 * 不做固定窗口滑动，因为那会把句子拦腰截断，引用读起来会很别扭。
 */
@Component
public class TextChunker {

    /** 到目标长度就可以收尾，避免大量碎块。 */
    public static final int TARGET = 500;

    /** 硬上限：再长就超出「一段可引用的证据」的合理范围。 */
    public static final int MAX = 900;

    private static final String SENTENCE_END = "。！？；!?;\n";

    public List<ChunkDraft> split(String content) {
        if (content == null || content.isBlank()) {
            return List.of();
        }

        List<Segment> segments = toSegments(content);
        if (segments.isEmpty()) {
            return List.of();
        }

        List<ChunkDraft> chunks = new ArrayList<>();
        int chunkStart = segments.getFirst().start();
        int chunkEnd = segments.getFirst().end();

        for (int i = 1; i < segments.size(); i++) {
            Segment segment = segments.get(i);
            boolean exceedsMax = segment.end() - chunkStart > MAX;
            boolean reachedTarget = chunkEnd - chunkStart >= TARGET;

            if (exceedsMax || reachedTarget) {
                chunks.add(draft(content, chunkStart, chunkEnd, chunks.size()));
                chunkStart = segment.start();
                chunkEnd = segment.end();
            } else {
                chunkEnd = segment.end();
            }
        }

        chunks.add(draft(content, chunkStart, chunkEnd, chunks.size()));
        return chunks;
    }

    private List<Segment> toSegments(String content) {
        List<Segment> segments = new ArrayList<>();
        int cursor = 0;
        int length = content.length();

        while (cursor < length) {
            int paragraphEnd = content.indexOf("\n\n", cursor);
            if (paragraphEnd < 0) {
                paragraphEnd = length;
            }

            int start = trimStart(content, cursor, paragraphEnd);
            int end = trimEnd(content, start, paragraphEnd);

            if (start < end) {
                if (end - start <= MAX) {
                    segments.add(new Segment(start, end));
                } else {
                    segments.addAll(splitLongParagraph(content, start, end));
                }
            }

            cursor = paragraphEnd + 2;
        }
        return segments;
    }

    /** 超长段落：先切句，再把句子合并到不超过 MAX。 */
    private List<Segment> splitLongParagraph(String content, int start, int end) {
        List<Segment> sentences = new ArrayList<>();
        int sentenceStart = start;

        for (int i = start; i < end; i++) {
            if (SENTENCE_END.indexOf(content.charAt(i)) >= 0) {
                int sentenceEnd = trimEnd(content, sentenceStart, i + 1);
                if (sentenceEnd > sentenceStart) {
                    sentences.add(new Segment(sentenceStart, sentenceEnd));
                }
                sentenceStart = trimStart(content, i + 1, end);
                if (sentenceStart >= end) {
                    break;
                }
            }
        }
        if (sentenceStart < end) {
            int sentenceEnd = trimEnd(content, sentenceStart, end);
            if (sentenceEnd > sentenceStart) {
                sentences.add(new Segment(sentenceStart, sentenceEnd));
            }
        }
        if (sentences.isEmpty()) {
            return List.of(new Segment(start, end));
        }

        // 单句仍然超长（比如没有标点的长列表）就硬切
        List<Segment> pieces = new ArrayList<>();
        for (Segment sentence : sentences) {
            int cursor = sentence.start();
            while (sentence.end() - cursor > MAX) {
                int cut = cursor + MAX;
                if (cut < content.length() && Character.isLowSurrogate(content.charAt(cut))) {
                    cut++;
                }
                pieces.add(new Segment(cursor, cut));
                cursor = cut;
            }
            if (sentence.end() > cursor) {
                pieces.add(new Segment(cursor, sentence.end()));
            }
        }

        List<Segment> merged = new ArrayList<>();
        int mergeStart = pieces.getFirst().start();
        int mergeEnd = pieces.getFirst().end();

        for (int i = 1; i < pieces.size(); i++) {
            Segment piece = pieces.get(i);
            if (piece.end() - mergeStart > MAX) {
                merged.add(new Segment(mergeStart, mergeEnd));
                mergeStart = piece.start();
                mergeEnd = piece.end();
            } else {
                mergeEnd = piece.end();
            }
        }
        merged.add(new Segment(mergeStart, mergeEnd));
        return merged;
    }

    private static ChunkDraft draft(String content, int start, int end, int index) {
        return new ChunkDraft(index, start, end, content.substring(start, end));
    }

    private static int trimStart(String content, int from, int to) {
        int cursor = from;
        while (cursor < to && Character.isWhitespace(content.charAt(cursor))) {
            cursor++;
        }
        return cursor;
    }

    private static int trimEnd(String content, int from, int to) {
        int cursor = to;
        while (cursor > from && Character.isWhitespace(content.charAt(cursor - 1))) {
            cursor--;
        }
        return cursor;
    }

    private record Segment(int start, int end) {
    }
}
