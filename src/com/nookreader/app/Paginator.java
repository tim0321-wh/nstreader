package com.nookreader.app;

import android.graphics.Paint;
import android.graphics.Typeface;

import java.util.ArrayList;

public class Paginator {

    public static Typeface resolveTypeface(int fontFamily, boolean bold) {
        Typeface base = Typeface.SERIF;
        if (fontFamily == BookModels.FONT_SANS) base = Typeface.SANS_SERIF;
        else if (fontFamily == BookModels.FONT_MONO) base = Typeface.MONOSPACE;
        return bold ? Typeface.create(base, Typeface.BOLD) : base;
    }

    public static ArrayList<BookModels.Page> paginate(
            BookModels.Book book,
            BookModels.ReaderSettings settings,
            int viewWidthPx,
            int viewHeightPx,
            float density,
            float scaledDensity,
            CancelCheck cancel) {

        ArrayList<BookModels.Page> pages = new ArrayList<BookModels.Page>();
        if (book == null || viewWidthPx <= 0 || viewHeightPx <= 0) return pages;

        float sideMargin = settings.getSideMarginDp() * density;
        float topPadding = 52f * density;
        float bottomPadding = 64f * density;
        float contentWidth = Math.max(120f, viewWidthPx - sideMargin * 2f);
        float maxBottomY = viewHeightPx - bottomPadding;

        float textSizePx = settings.fontSizeSp * scaledDensity;
        float lineStep = textSizePx * settings.getLineHeightMultiplier();
        float indentPx = textSizePx * 1.15f;

        Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        bodyPaint.setTypeface(resolveTypeface(settings.fontFamily, false));
        bodyPaint.setTextSize(textSizePx);

        Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        titlePaint.setTypeface(resolveTypeface(settings.fontFamily, true));
        titlePaint.setTextSize(textSizePx * 1.15f);

        Paint.FontMetrics bodyFm = bodyPaint.getFontMetrics();
        float ascentOffset = -bodyFm.ascent;
        float bodySpaceW = bodyPaint.measureText(" ");
        float titleSpaceW = titlePaint.measureText(" ");

        for (int i = 0; i < book.chapters.size(); i++) {
            book.chapters.get(i).startPage = -1;
        }

        BookModels.Page currentPage = new BookModels.Page(0, 0, 0);
        float curY = topPadding + ascentOffset;
        int currentChapter = 0;

        for (int bi = 0; bi < book.blocks.size(); bi++) {
            if (cancel != null && cancel.isCancelled()) return pages;

            BookModels.Block b = book.blocks.get(bi);
            currentChapter = b.chapterIndex;

            if (b.type == BookModels.BLOCK_EMPTY) {
                curY += lineStep * 0.65f;
                continue;
            }

            boolean isTitle = (b.type == BookModels.BLOCK_TITLE);
            boolean isSubtitle = (b.type == BookModels.BLOCK_SUBTITLE);

            if (isTitle && currentPage.lines.size() > 0) {
                pages.add(currentPage);
                currentPage = new BookModels.Page(pages.size(), currentChapter, b.charOffset);
                curY = topPadding + ascentOffset;
            }

            if (currentChapter >= 0 && currentChapter < book.chapters.size()
                    && book.chapters.get(currentChapter).startPage < 0) {
                book.chapters.get(currentChapter).startPage = pages.size();
            }

            Paint p = (isTitle || isSubtitle) ? titlePaint : bodyPaint;
            float spaceW = (isTitle || isSubtitle) ? titleSpaceW : bodySpaceW;
            float curLineStep = isTitle ? lineStep * 1.2f : lineStep;

            if ((isTitle || isSubtitle) && curY + curLineStep > maxBottomY && currentPage.lines.size() > 0) {
                pages.add(currentPage);
                currentPage = new BookModels.Page(pages.size(), currentChapter, b.charOffset);
                curY = topPadding + ascentOffset;
            }

            ArrayList<String> tokens = splitWords(b.text);
            int idx = 0;
            boolean firstLineOfBlock = true;
            String carry = null;

            while (idx < tokens.size() || carry != null) {
                if (cancel != null && cancel.isCancelled()) return pages;

                float indent = (!isTitle && !isSubtitle && firstLineOfBlock) ? indentPx : 0f;
                float availW = contentWidth - indent;

                ArrayList<String> lineWords = new ArrayList<String>();
                ArrayList<Float> lineWidths = new ArrayList<Float>();
                float usedW = 0f;
                boolean lineEndedByBreak = false;

                while (idx < tokens.size() || carry != null) {
                    boolean fromCarry = (carry != null);
                    String word = fromCarry ? carry : tokens.get(idx);
                    float ww = p.measureText(word);
                    float needed = (lineWords.size() == 0) ? ww : (usedW + spaceW + ww);

                    if (needed <= availW) {
                        lineWords.add(word);
                        lineWidths.add(Float.valueOf(ww));
                        usedW = needed;
                        if (fromCarry) carry = null;
                        else idx++;
                    } else {
                        boolean hyphenated = false;
                        if (settings.hyphenate && !isTitle && !isSubtitle) {
                            float remainW = (lineWords.size() == 0) ? availW : (availW - usedW - spaceW);
                            if (remainW > textSizePx * 1.6f) {
                                int[] pts = Hyphenator.findBreakPoints(word);
                                for (int k = 0; k < pts.length; k++) {
                                    int bp = pts[k];
                                    String left = word.substring(0, bp) + "-";
                                    float lw = p.measureText(left);
                                    if (lw <= remainW) {
                                        lineWords.add(left);
                                        lineWidths.add(Float.valueOf(lw));
                                        usedW = (lineWords.size() == 1) ? lw : (usedW + spaceW + lw);
                                        if (!fromCarry) idx++;
                                        carry = word.substring(bp);
                                        hyphenated = true;
                                        break;
                                    }
                                }
                            }
                        }

                        if (!hyphenated && lineWords.size() == 0) {
                            lineWords.add(word);
                            lineWidths.add(Float.valueOf(ww));
                            usedW = ww;
                            if (fromCarry) carry = null;
                            else idx++;
                        }
                        lineEndedByBreak = true;
                        break;
                    }
                }

                if (curY > maxBottomY && currentPage.lines.size() > 0) {
                    pages.add(currentPage);
                    currentPage = new BookModels.Page(pages.size(), currentChapter, b.charOffset);
                    curY = topPadding + ascentOffset;
                }

                int wc = lineWords.size();
                String[] wa = new String[wc];
                float[] wwa = new float[wc];
                StringBuilder plain = new StringBuilder();
                for (int w = 0; w < wc; w++) {
                    wa[w] = lineWords.get(w);
                    wwa[w] = lineWidths.get(w).floatValue();
                    if (w > 0) plain.append(' ');
                    plain.append(wa[w]);
                }

                boolean isLastLineOfBlock = (idx >= tokens.size() && carry == null);
                boolean doJustify = settings.justify && !isTitle && !isSubtitle
                        && !isLastLineOfBlock && lineEndedByBreak && wc > 1;

                currentPage.lines.add(new BookModels.PageLine(
                        wa, wwa, curY, spaceW, availW, indent, doJustify, isTitle, isSubtitle, plain.toString()));
                curY += curLineStep;
                firstLineOfBlock = false;
            }

            if (isTitle || isSubtitle) {
                curY += lineStep * 0.35f;
            }
        }

        if (currentPage.lines.size() > 0 || pages.size() == 0) {
            pages.add(currentPage);
        }

        int lastKnown = 0;
        for (int i = 0; i < book.chapters.size(); i++) {
            BookModels.Chapter ch = book.chapters.get(i);
            if (ch.startPage < 0) ch.startPage = lastKnown;
            else lastKnown = ch.startPage;
        }
        return pages;
    }

    private static ArrayList<String> splitWords(String text) {
        ArrayList<String> words = new ArrayList<String>();
        if (text == null) return words;
        int n = text.length();
        int i = 0;
        while (i < n) {
            while (i < n && text.charAt(i) <= ' ') i++;
            int start = i;
            while (i < n && text.charAt(i) > ' ') i++;
            if (i > start) {
                words.add(text.substring(start, i));
            }
        }
        return words;
    }

    public static int findPageByCharOffset(ArrayList<BookModels.Page> pages, int charOffset) {
        if (pages == null || pages.size() == 0) return 0;
        int best = 0;
        for (int i = 0; i < pages.size(); i++) {
            if (pages.get(i).startCharOffset <= charOffset) {
                best = i;
            } else {
                break;
            }
        }
        return best;
    }

    public interface CancelCheck {
        boolean isCancelled();
    }
}
