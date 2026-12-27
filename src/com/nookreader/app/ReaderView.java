package com.nookreader.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

public class ReaderView extends View {

    public interface ReaderTapListener {
        void onPrevPage();
        void onNextPage();
        void onCenterTap();
    }

    private BookModels.Book book;
    private BookModels.Page page;
    private BookModels.ReaderSettings settings = new BookModels.ReaderSettings();
    private int pageNumber = 1;
    private int totalPages = 1;
    private String statusMessage = null;
    private ReaderTapListener tapListener;

    private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint uiPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF barRect = new RectF();

    private float downX;
    private float downY;
    private boolean moved;

    public ReaderView(Context context) {
        super(context);
        setBackgroundColor(Color.WHITE);
        uiPaint.setTypeface(Typeface.SANS_SERIF);
    }

    public void setTapListener(ReaderTapListener l) {
        this.tapListener = l;
    }

    public void setStatusMessage(String msg) {
        this.statusMessage = msg;
        invalidate();
    }

    public void setPageData(BookModels.Book book, BookModels.Page page,
                            BookModels.ReaderSettings settings, int pageNumber, int totalPages) {
        this.book = book;
        this.page = page;
        this.settings = settings;
        this.pageNumber = pageNumber;
        this.totalPages = Math.max(1, totalPages);
        this.statusMessage = null;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawColor(Color.WHITE);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float d = getResources().getDisplayMetrics().density;
        float sd = getResources().getDisplayMetrics().scaledDensity;

        if (statusMessage != null) {
            uiPaint.setColor(Color.BLACK);
            uiPaint.setTextSize(16f * sd);
            uiPaint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(statusMessage, w / 2f, h / 2f, uiPaint);
            return;
        }

        if (book == null || page == null) return;

        float sideMargin = settings.getSideMarginDp() * d;

        String chNumText = "Глава " + (page.chapterIndex + 1);
        String header = book.title + " · " + chNumText;
        uiPaint.setColor(Color.BLACK);
        uiPaint.setTextSize(13f * sd);
        uiPaint.setTextAlign(Paint.Align.CENTER);
        if (header.length() > 54) header = header.substring(0, 52) + "…";
        canvas.drawText(header, w / 2f, 26f * d, uiPaint);

        float textSizePx = settings.fontSizeSp * sd;
        bodyPaint.setTypeface(Paginator.resolveTypeface(settings.fontFamily, false));
        bodyPaint.setTextSize(textSizePx);
        bodyPaint.setColor(Color.BLACK);
        bodyPaint.setTextAlign(Paint.Align.LEFT);

        titlePaint.setTypeface(Paginator.resolveTypeface(settings.fontFamily, true));
        titlePaint.setTextSize(textSizePx * 1.15f);
        titlePaint.setColor(Color.BLACK);
        titlePaint.setTextAlign(Paint.Align.LEFT);

        for (int i = 0; i < page.lines.size(); i++) {
            BookModels.PageLine line = page.lines.get(i);
            Paint p = (line.isTitle || line.isSubtitle) ? titlePaint : bodyPaint;
            float x = sideMargin + line.indentX;

            if (line.words.length == 0) continue;

            if (line.justify && line.words.length > 1) {
                float wordsSum = 0f;
                for (int k = 0; k < line.wordWidths.length; k++) {
                    wordsSum += line.wordWidths[k];
                }
                float gap = (line.lineWidth - wordsSum) / (line.words.length - 1);
                if (gap > line.spaceWidth * 2.8f) {
                    gap = line.spaceWidth;
                }
                for (int k = 0; k < line.words.length; k++) {
                    canvas.drawText(line.words[k], x, line.y, p);
                    x += line.wordWidths[k] + gap;
                }
            } else {
                canvas.drawText(line.plainText, x, line.y, p);
            }
        }

        float barY = h - 42f * d;
        float barH = 4.5f * d;
        float barW = w - sideMargin * 2f;
        float radius = barH / 2f;

        float ratio = totalPages > 0 ? (pageNumber / (float) totalPages) : 0f;
        if (ratio < 0f) ratio = 0f;
        if (ratio > 1f) ratio = 1f;
        int percent = Math.round(ratio * 100f);

        uiPaint.setStyle(Paint.Style.FILL);
        uiPaint.setColor(Color.rgb(220, 220, 220));
        barRect.set(sideMargin, barY, sideMargin + barW, barY + barH);
        canvas.drawRoundRect(barRect, radius, radius, uiPaint);

        if (ratio > 0f) {
            float fillW = Math.max(barH, barW * ratio);
            uiPaint.setColor(Color.BLACK);
            barRect.set(sideMargin, barY, sideMargin + fillW, barY + barH);
            canvas.drawRoundRect(barRect, radius, radius, uiPaint);
        }

        float footY = h - 18f * d;
        uiPaint.setColor(Color.BLACK);
        uiPaint.setTextSize(13f * sd);
        uiPaint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(pageNumber + " из " + totalPages, sideMargin, footY, uiPaint);

        uiPaint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(percent + "%", w - sideMargin, footY, uiPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (tapListener == null) return super.onTouchEvent(event);
        float d = getResources().getDisplayMetrics().density;
        switch (event.getAction()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                moved = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (Math.abs(event.getX() - downX) > 18f * d || Math.abs(event.getY() - downY) > 18f * d) {
                    moved = true;
                }
                return true;
            case MotionEvent.ACTION_UP:
                float dx = event.getX() - downX;
                if (moved && Math.abs(dx) > 48f * d) {
                    if (dx < 0) tapListener.onNextPage();
                    else tapListener.onPrevPage();
                } else {
                    float rx = event.getX() / Math.max(1f, getWidth());
                    if (rx < 0.28f) tapListener.onPrevPage();
                    else if (rx > 0.72f) tapListener.onNextPage();
                    else tapListener.onCenterTap();
                }
                return true;
        }
        return true;
    }
}
