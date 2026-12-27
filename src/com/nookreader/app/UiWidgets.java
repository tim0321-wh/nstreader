package com.nookreader.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class UiWidgets {

    public static int dp(Context ctx, float dp) {
        return Math.round(dp * ctx.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable sheetBackground(Context ctx) {
        float r = dp(ctx, 26);
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.WHITE);
        d.setStroke(dp(ctx, 1.5f), Color.BLACK);
        d.setCornerRadii(new float[] { r, r, r, r, 0, 0, 0, 0 });
        return d;
    }

    public static GradientDrawable pillBackground(Context ctx, int fillColor, int strokeColor, float strokeDp, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fillColor);
        if (strokeDp > 0f) {
            d.setStroke(dp(ctx, strokeDp), strokeColor);
        }
        d.setCornerRadius(dp(ctx, radiusDp));
        return d;
    }

    public static View makeDragHandle(Context ctx) {
        View handle = new View(ctx);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(ctx, 44), dp(ctx, 4));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.topMargin = dp(ctx, 10);
        lp.bottomMargin = dp(ctx, 14);
        handle.setLayoutParams(lp);
        handle.setBackgroundDrawable(pillBackground(ctx, Color.BLACK, Color.BLACK, 0, 2));
        return handle;
    }

    public static class SegmentedToggle extends View {
        public interface OnSelectListener {
            void onSelected(int index);
        }

        private final String[] labels;
        private int selectedIndex;
        private final OnSelectListener listener;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final Path clipPath = new Path();
        private final float strokePx;

        public SegmentedToggle(Context ctx, String[] labels, int selectedIndex, OnSelectListener listener) {
            super(ctx);
            this.labels = labels;
            this.selectedIndex = selectedIndex;
            this.listener = listener;
            this.strokePx = Math.max(1.5f, ctx.getResources().getDisplayMetrics().density * 1.4f);
            paint.setTextSize(15f * ctx.getResources().getDisplayMetrics().scaledDensity);
            paint.setTextAlign(Paint.Align.CENTER);
        }

        public void setSelectedIndex(int idx) {
            if (idx >= 0 && idx < labels.length) {
                this.selectedIndex = idx;
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0 || labels.length == 0) return;

            float half = strokePx / 2f;
            rect.set(half, half, w - half, h - half);
            float radius = h / 2f;

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            canvas.drawRoundRect(rect, radius, radius, paint);

            float segW = w / (float) labels.length;

            canvas.save();
            clipPath.reset();
            clipPath.addRoundRect(rect, radius, radius, Path.Direction.CW);
            canvas.clipPath(clipPath);

            float sx = selectedIndex * segW;
            paint.setColor(Color.BLACK);
            canvas.drawRect(sx, 0, sx + segW, h, paint);

            paint.setStrokeWidth(strokePx);
            paint.setColor(Color.BLACK);
            for (int i = 1; i < labels.length; i++) {
                float lx = i * segW;
                canvas.drawLine(lx, 0, lx, h, paint);
            }
            canvas.restore();

            Paint.FontMetrics fm = paint.getFontMetrics();
            float ty = (h - fm.ascent - fm.descent) / 2f;
            for (int i = 0; i < labels.length; i++) {
                boolean active = (i == selectedIndex);
                paint.setTypeface(active ? Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) : Typeface.SANS_SERIF);
                paint.setColor(active ? Color.WHITE : Color.BLACK);
                canvas.drawText(labels[i], i * segW + segW / 2f, ty, paint);
            }

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(strokePx);
            paint.setColor(Color.BLACK);
            canvas.drawRoundRect(rect, radius, radius, paint);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (event.getAction() == MotionEvent.ACTION_UP && getWidth() > 0) {
                int idx = (int) (event.getX() * labels.length / getWidth());
                if (idx < 0) idx = 0;
                if (idx >= labels.length) idx = labels.length - 1;
                if (idx != selectedIndex) {
                    selectedIndex = idx;
                    invalidate();
                    if (listener != null) listener.onSelected(idx);
                }
            }
            return true;
        }
    }

    public static class EinkSwitch extends View {
        public interface OnToggleListener {
            void onToggle(boolean checked);
        }

        private boolean checked;
        private final OnToggleListener listener;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final float strokePx;

        public EinkSwitch(Context ctx, boolean checked, OnToggleListener listener) {
            super(ctx);
            this.checked = checked;
            this.listener = listener;
            this.strokePx = Math.max(1.5f, ctx.getResources().getDisplayMetrics().density * 1.8f);
        }

        public void setChecked(boolean c) {
            this.checked = c;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            float half = strokePx / 2f;
            rect.set(half, half, w - half, h - half);
            float r = h / 2f;

            if (checked) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.BLACK);
                canvas.drawRoundRect(rect, r, r, paint);

                float thumbR = (h - strokePx * 4f) / 2f;
                paint.setColor(Color.WHITE);
                canvas.drawCircle(w - r, r, thumbR, paint);
            } else {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.WHITE);
                canvas.drawRoundRect(rect, r, r, paint);

                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(strokePx);
                paint.setColor(Color.BLACK);
                canvas.drawRoundRect(rect, r, r, paint);

                paint.setStyle(Paint.Style.FILL);
                float thumbR = (h - strokePx * 5.2f) / 2f;
                paint.setColor(Color.BLACK);
                canvas.drawCircle(r, r, thumbR, paint);
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (event.getAction() == MotionEvent.ACTION_UP) {
                checked = !checked;
                invalidate();
                if (listener != null) listener.onToggle(checked);
            }
            return true;
        }
    }

    public static class IconView extends View {
        public static final int ICON_BACK = 0;
        public static final int ICON_SEARCH = 1;
        public static final int ICON_BOOKMARK = 2;
        public static final int ICON_BOOKMARK_FILLED = 3;
        public static final int ICON_CHAPTERS = 4;
        public static final int ICON_TEXT_AA = 5;
        public static final int ICON_JUMP = 6;
        public static final int ICON_MINUS = 7;
        public static final int ICON_PLUS = 8;
        public static final int ICON_TRASH = 9;

        private int iconType;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final float d;

        public IconView(Context ctx, int iconType) {
            super(ctx);
            this.iconType = iconType;
            this.d = ctx.getResources().getDisplayMetrics().density;
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        public void setIconType(int iconType) {
            this.iconType = iconType;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            paint.setColor(Color.BLACK);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.0f * d);

            if (iconType == ICON_BACK) {
                canvas.drawLine(cx - 8 * d, cy, cx + 8 * d, cy, paint);
                canvas.drawLine(cx - 8 * d, cy, cx - 2 * d, cy - 6 * d, paint);
                canvas.drawLine(cx - 8 * d, cy, cx - 2 * d, cy + 6 * d, paint);
            } else if (iconType == ICON_SEARCH) {
                canvas.drawCircle(cx - 2 * d, cy - 2 * d, 6.5f * d, paint);
                canvas.drawLine(cx + 2.8f * d, cy + 2.8f * d, cx + 8 * d, cy + 8 * d, paint);
            } else if (iconType == ICON_BOOKMARK || iconType == ICON_BOOKMARK_FILLED) {
                path.reset();
                path.moveTo(cx - 6.5f * d, cy - 9 * d);
                path.lineTo(cx + 6.5f * d, cy - 9 * d);
                path.lineTo(cx + 6.5f * d, cy + 9 * d);
                path.lineTo(cx, cy + 4.5f * d);
                path.lineTo(cx - 6.5f * d, cy + 9 * d);
                path.close();
                if (iconType == ICON_BOOKMARK_FILLED) {
                    paint.setStyle(Paint.Style.FILL_AND_STROKE);
                }
                canvas.drawPath(path, paint);
            } else if (iconType == ICON_CHAPTERS) {
                float x1 = cx - 9 * d;
                float x2 = cx - 4 * d;
                float x3 = cx + 9 * d;
                float[] ys = new float[] { cy - 6 * d, cy, cy + 6 * d };
                for (int i = 0; i < ys.length; i++) {
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(x1, ys[i], 1.3f * d, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    canvas.drawLine(x2, ys[i], x3, ys[i], paint);
                }
            } else if (iconType == ICON_TEXT_AA) {
                paint.setStyle(Paint.Style.FILL);
                paint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL));
                paint.setTextSize(17 * getResources().getDisplayMetrics().scaledDensity);
                paint.setTextAlign(Paint.Align.CENTER);
                Paint.FontMetrics fm = paint.getFontMetrics();
                canvas.drawText("Aa", cx, cy - (fm.ascent + fm.descent) / 2f, paint);
            } else if (iconType == ICON_JUMP) {
                canvas.drawLine(cx - 10 * d, cy, cx + 10 * d, cy, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.WHITE);
                canvas.drawCircle(cx, cy, 3.6f * d, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(Color.BLACK);
                canvas.drawCircle(cx, cy, 3.6f * d, paint);
            } else if (iconType == ICON_MINUS) {
                canvas.drawLine(cx - 6.5f * d, cy, cx + 6.5f * d, cy, paint);
            } else if (iconType == ICON_PLUS) {
                canvas.drawLine(cx - 6.5f * d, cy, cx + 6.5f * d, cy, paint);
                canvas.drawLine(cx, cy - 6.5f * d, cx, cy + 6.5f * d, paint);
            } else if (iconType == ICON_TRASH) {
                canvas.drawLine(cx - 6 * d, cy - 5 * d, cx + 6 * d, cy - 5 * d, paint);
                canvas.drawLine(cx - 2 * d, cy - 7 * d, cx + 2 * d, cy - 7 * d, paint);
                canvas.drawRect(cx - 4.5f * d, cy - 5 * d, cx + 4.5f * d, cy + 7 * d, paint);
            }
        }
    }

    public static TextView makeLabel(Context ctx, String text, float sp, boolean bold, int color) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        if (bold) {
            tv.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        } else {
            tv.setTypeface(Typeface.SANS_SERIF);
        }
        return tv;
    }
}
