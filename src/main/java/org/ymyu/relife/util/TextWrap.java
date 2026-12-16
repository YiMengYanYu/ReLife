package org.ymyu.relife.util;

import java.util.ArrayList;
import java.util.List;

/** 面向 Minecraft 物品 Lore 的纯文本折行（中文宽字符按 2、ASCII 按 1 估算）。 */
public final class TextWrap {
    private TextWrap() {
    }

    public static List<String> wrap(String text, int maxWidth) {
        List<String> lines = new ArrayList<>();
        if (text == null) {
            return lines;
        }
        for (String paragraph : text.split("\\r?\\n", -1)) {
            wrapParagraph(paragraph, maxWidth, lines);
        }
        return lines;
    }

    private static void wrapParagraph(String paragraph, int maxWidth, List<String> lines) {
        if (paragraph.isEmpty()) {
            lines.add("");
            return;
        }
        StringBuilder line = new StringBuilder();
        int width = 0;
        for (int i = 0; i < paragraph.length(); ) {
            int cp = paragraph.codePointAt(i);
            int chars = Character.charCount(cp);
            if (cp == '§' && i + 1 < paragraph.length()) {
                line.append(paragraph, i, i + 2);
                i += 2;
                continue;
            }
            int w = charWidth(cp);
            if (width + w > maxWidth && line.length() > 0) {
                lines.add(line.toString());
                line.setLength(0);
                width = 0;
                if (Character.isWhitespace(cp) && cp != '\u3000') {
                    i += chars;
                    continue;
                }
            }
            line.appendCodePoint(cp);
            width += w;
            i += chars;
        }
        if (line.length() > 0 || lines.isEmpty()) {
            lines.add(line.toString());
        }
    }

    public static int charWidth(int cp) {
        if (cp >= 0x1100 && (
                cp <= 0x115F || cp == 0x2329 || cp == 0x232A ||
                        (cp >= 0x2E80 && cp <= 0xA4CF && cp != 0x303F) ||
                        (cp >= 0xAC00 && cp <= 0xD7A3) ||
                        (cp >= 0xF900 && cp <= 0xFAFF) ||
                        (cp >= 0xFE30 && cp <= 0xFE6F) ||
                        (cp >= 0xFF00 && cp <= 0xFF60) ||
                        (cp >= 0xFFE0 && cp <= 0xFFE6) ||
                        (cp >= 0x20000 && cp <= 0x3FFFD)
        )) {
            return 2;
        }
        return 1;
    }

    public static String truncate(String text, int maxWidth) {
        if (text == null) {
            return "";
        }
        if (visualWidth(text) <= maxWidth) {
            return text;
        }
        StringBuilder sb = new StringBuilder();
        int width = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int w = charWidth(cp);
            if (width + w > maxWidth) {
                break;
            }
            sb.appendCodePoint(cp);
            width += w;
            i += Character.charCount(cp);
        }
        return sb.toString();
    }

    public static int visualWidth(String text) {
        int width = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if (cp == '§' && i + 1 < text.length()) {
                i += 2;
                continue;
            }
            width += charWidth(cp);
            i += Character.charCount(cp);
        }
        return width;
    }
}
