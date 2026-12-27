package com.nookreader.app;

import java.util.ArrayList;

public final class BookModels {

    public static final int FONT_SERIF = 0;
    public static final int FONT_SANS = 1;
    public static final int FONT_MONO = 2;

    public static final int SPACING_NARROW = 0;
    public static final int SPACING_MEDIUM = 1;
    public static final int SPACING_WIDE = 2;

    public static final int MARGIN_NARROW = 0;
    public static final int MARGIN_MEDIUM = 1;
    public static final int MARGIN_WIDE = 2;

    public static final int REFRESH_1 = 1;
    public static final int REFRESH_5 = 5;
    public static final int REFRESH_10 = 10;

    public static final int BLOCK_PARAGRAPH = 0;
    public static final int BLOCK_TITLE = 1;
    public static final int BLOCK_SUBTITLE = 2;
    public static final int BLOCK_EMPTY = 3;

    public static class ReaderSettings {
        public int fontSizeSp = 24;
        public int fontFamily = FONT_SERIF;
        public int lineSpacing = SPACING_MEDIUM;
        public int margins = MARGIN_MEDIUM;
        public boolean justify = true;
        public boolean hyphenate = true;
        public int fullRefreshEvery = REFRESH_5;

        public float getLineHeightMultiplier() {
            if (lineSpacing == SPACING_NARROW) return 1.18f;
            if (lineSpacing == SPACING_WIDE) return 1.56f;
            return 1.36f;
        }

        public int getSideMarginDp() {
            if (margins == MARGIN_NARROW) return 14;
            if (margins == MARGIN_WIDE) return 44;
            return 28;
        }

        public ReaderSettings copy() {
            ReaderSettings s = new ReaderSettings();
            s.fontSizeSp = fontSizeSp;
            s.fontFamily = fontFamily;
            s.lineSpacing = lineSpacing;
            s.margins = margins;
            s.justify = justify;
            s.hyphenate = hyphenate;
            s.fullRefreshEvery = fullRefreshEvery;
            return s;
        }
    }

    public static class Block {
        public final int type;
        public final int chapterIndex;
        public final String text;
        public final int charOffset;

        public Block(int type, int chapterIndex, String text, int charOffset) {
            this.type = type;
            this.chapterIndex = chapterIndex;
            this.text = text;
            this.charOffset = charOffset;
        }
    }

    public static class Chapter {
        public final int index;
        public final String title;
        public final int startBlockIndex;
        public int startPage;

        public Chapter(int index, String title, int startBlockIndex) {
            this.index = index;
            this.title = title;
            this.startBlockIndex = startBlockIndex;
            this.startPage = 0;
        }
    }

    public static class Book {
        public String path;
        public String title;
        public String author;
        public boolean isDemo;
        public final ArrayList<Chapter> chapters = new ArrayList<Chapter>();
        public final ArrayList<Block> blocks = new ArrayList<Block>();
        public int totalChars;

        public String getChapterTitle(int index) {
            if (index >= 0 && index < chapters.size()) {
                return chapters.get(index).title;
            }
            return "";
        }
    }

    public static class PageLine {
        public final String[] words;
        public final float[] wordWidths;
        public final float y;
        public final float spaceWidth;
        public final float lineWidth;
        public final float indentX;
        public final boolean justify;
        public final boolean isTitle;
        public final boolean isSubtitle;
        public final String plainText;

        public PageLine(String[] words, float[] wordWidths, float y,
                        float spaceWidth, float lineWidth, float indentX,
                        boolean justify, boolean isTitle, boolean isSubtitle,
                        String plainText) {
            this.words = words;
            this.wordWidths = wordWidths;
            this.y = y;
            this.spaceWidth = spaceWidth;
            this.lineWidth = lineWidth;
            this.indentX = indentX;
            this.justify = justify;
            this.isTitle = isTitle;
            this.isSubtitle = isSubtitle;
            this.plainText = plainText;
        }
    }

    public static class Page {
        public final int index;
        public final int chapterIndex;
        public final int startCharOffset;
        public final ArrayList<PageLine> lines = new ArrayList<PageLine>();

        public Page(int index, int chapterIndex, int startCharOffset) {
            this.index = index;
            this.chapterIndex = chapterIndex;
            this.startCharOffset = startCharOffset;
        }

        public String getSnippet() {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < lines.size() && sb.length() < 90; i++) {
                String t = lines.get(i).plainText;
                if (t != null && t.length() > 0) {
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(t);
                }
            }
            String s = sb.toString().trim();
            if (s.length() > 86) {
                s = s.substring(0, 86).trim() + "…";
            }
            return s;
        }
    }

    public static class Bookmark {
        public int charOffset;
        public int page;
        public String chapterTitle;
        public String snippet;
        public long timestamp;
    }

    public static class Note {
        public int charOffset;
        public int page;
        public String chapterTitle;
        public String text;
        public long timestamp;
    }

    public static class BookState {
        public int charOffset;
        public int page;
        public int totalPages;
        public final ArrayList<Bookmark> bookmarks = new ArrayList<Bookmark>();
        public final ArrayList<Note> notes = new ArrayList<Note>();
    }

    public static class SearchHit {
        public final int blockIndex;
        public final int chapterIndex;
        public final int charOffset;
        public final int page;
        public final String snippet;

        public SearchHit(int blockIndex, int chapterIndex, int charOffset, int page, String snippet) {
            this.blockIndex = blockIndex;
            this.chapterIndex = chapterIndex;
            this.charOffset = charOffset;
            this.page = page;
            this.snippet = snippet;
        }
    }
}
