package com.nookreader.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;

public class ReaderActivity extends Activity {

    public static final String ACTION_OPEN_BOOK = "com.nookreader.app.OPEN_BOOK";
    public static final String ACTION_PROGRESS_UPDATED = "com.nookreader.app.ACTION_PROGRESS_UPDATED";
    public static final String EXTRA_BOOK_PATH = "book_path";
    public static final String EXTRA_BOOK_TITLE = "book_title";
    public static final String EXTRA_START_PAGE = "start_page";
    public static final String EXTRA_START_CHAPTER = "start_chapter";

    private static final int NOOK_KEY_TOP_LEFT = 92;
    private static final int NOOK_KEY_BOTTOM_LEFT = 93;
    private static final int NOOK_KEY_TOP_RIGHT = 94;
    private static final int NOOK_KEY_BOTTOM_RIGHT = 95;

    private static final int OVERLAY_NONE = 0;
    private static final int OVERLAY_MENU = 1;
    private static final int OVERLAY_SETTINGS = 2;
    private static final int OVERLAY_TOC = 3;
    private static final int OVERLAY_DIALOG = 4;

    private FrameLayout rootLayout;
    private ReaderView readerView;
    private View overlayView;
    private int currentOverlay = OVERLAY_NONE;
    private ScrollView activeTocScroll;

    private BookStore store;
    private BookModels.ReaderSettings settings;
    private BookModels.Book book;
    private BookModels.BookState bookState = new BookModels.BookState();
    private ArrayList<BookModels.Page> pages = new ArrayList<BookModels.Page>();

    private int currentPageIndex = 0;
    private int pageTurnsSinceClean = 0;
    private int pendingStartPage = -1;
    private int pendingStartChapter = -1;
    private String pendingTitleOverride = null;

    private final Handler handler = new Handler();
    private volatile int paginateGeneration = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        store = new BookStore(this);
        settings = store.loadSettings();

        rootLayout = new FrameLayout(this);
        rootLayout.setBackgroundColor(Color.WHITE);

        readerView = new ReaderView(this);
        readerView.setTapListener(new ReaderView.ReaderTapListener() {
            @Override
            public void onPrevPage() { turnPage(-1); }

            @Override
            public void onNextPage() { turnPage(1); }

            @Override
            public void onCenterTap() { showReaderMenu(); }
        });
        rootLayout.addView(readerView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.FILL_PARENT));

        setContentView(rootLayout);

        readerView.post(new Runnable() {
            @Override
            public void run() {
                handleIncomingIntent(getIntent(), true);
            }
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        closeOverlay();
        handleIncomingIntent(intent, false);
    }

    @Override
    protected void onPause() {
        super.onPause();
        persistCurrentState();
        broadcastProgress();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (currentOverlay != OVERLAY_NONE) {
                closeOverlay();
                return true;
            }
            finishWithResult();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            if (currentOverlay == OVERLAY_MENU) closeOverlay();
            else showReaderMenu();
            return true;
        }

        boolean isNext = (keyCode == NOOK_KEY_TOP_LEFT || keyCode == NOOK_KEY_TOP_RIGHT
                || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                || keyCode == KeyEvent.KEYCODE_PAGE_DOWN);
        boolean isPrev = (keyCode == NOOK_KEY_BOTTOM_LEFT || keyCode == NOOK_KEY_BOTTOM_RIGHT
                || keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                || keyCode == KeyEvent.KEYCODE_PAGE_UP);

        if (isNext || isPrev) {
            if (currentOverlay == OVERLAY_NONE) {
                turnPage(isNext ? 1 : -1);
                return true;
            } else if (currentOverlay == OVERLAY_TOC && activeTocScroll != null) {
                int step = Math.max(200, activeTocScroll.getHeight() - dp(48));
                activeTocScroll.scrollBy(0, isNext ? step : -step);
                EpdHelper.requestRefresh(rootLayout, false, true);
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    private void handleIncomingIntent(Intent intent, boolean allowFallbackLast) {
        pendingStartPage = -1;
        pendingStartChapter = -1;
        pendingTitleOverride = null;

        File bookFile = null;
        if (intent != null) {
            String action = intent.getAction();
            if (ACTION_OPEN_BOOK.equals(action)) {
                String path = intent.getStringExtra(EXTRA_BOOK_PATH);
                pendingTitleOverride = intent.getStringExtra(EXTRA_BOOK_TITLE);
                pendingStartPage = intent.getIntExtra(EXTRA_START_PAGE, -1);
                pendingStartChapter = intent.getIntExtra(EXTRA_START_CHAPTER, -1);
                if (path != null && path.length() > 0) {
                    bookFile = new File(path);
                }
            } else if (Intent.ACTION_VIEW.equals(action) && intent.getData() != null) {
                bookFile = resolveUriToFile(intent.getData());
            }
        }

        if (bookFile == null && allowFallbackLast) {
            String last = store.getLastBookPath();
            if (last != null && !last.equals("__DEMO__")) {
                File f = new File(last);
                if (f.exists() && f.canRead()) {
                    bookFile = f;
                }
            }
        }

        if (bookFile != null && bookFile.exists()) {
            loadBookFromFile(bookFile);
        } else {
            loadBook(BookParser.createDemoBook());
        }
    }

    private File resolveUriToFile(Uri uri) {
        if ("file".equalsIgnoreCase(uri.getScheme())) {
            return new File(uri.getPath());
        }
        if ("content".equalsIgnoreCase(uri.getScheme())) {
            InputStream in = null;
            FileOutputStream fos = null;
            try {
                File cache = new File(getCacheDir(), "opened_book.epub");
                String lastSeg = uri.getLastPathSegment();
                if (lastSeg != null && lastSeg.toLowerCase().endsWith(".fb2")) {
                    cache = new File(getCacheDir(), "opened_book.fb2");
                } else if (lastSeg != null && lastSeg.toLowerCase().endsWith(".zip")) {
                    cache = new File(getCacheDir(), "opened_book.fb2.zip");
                }
                in = getContentResolver().openInputStream(uri);
                fos = new FileOutputStream(cache);
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    fos.write(buf, 0, n);
                }
                return cache;
            } catch (Exception e) {
                return null;
            } finally {
                if (in != null) { try { in.close(); } catch (Exception ignored) {} }
                if (fos != null) { try { fos.close(); } catch (Exception ignored) {} }
            }
        }
        return null;
    }

    private void loadBookFromFile(final File file) {
        readerView.setStatusMessage("Открытие книги…");
        EpdHelper.requestRefresh(readerView, false, true);

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final BookModels.Book parsed = BookParser.parseFile(file);
                    if (pendingTitleOverride != null && pendingTitleOverride.length() > 0) {
                        parsed.title = pendingTitleOverride;
                    }
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            store.setLastBookPath(file.getAbsolutePath());
                            loadBook(parsed);
                        }
                    });
                } catch (final Exception e) {
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(ReaderActivity.this, "Ошибка чтения: " + e.getMessage(), Toast.LENGTH_LONG).show();
                            loadBook(BookParser.createDemoBook());
                        }
                    });
                }
            }
        }).start();
    }

    private void loadBook(BookModels.Book newBook) {
        this.book = newBook;
        this.bookState = store.loadState(newBook.path);
        repaginate(bookState.charOffset, true);
    }

    private void repaginate(final int targetCharOffset, final boolean applyPendingJump) {
        if (book == null) return;
        final int gen = ++paginateGeneration;
        final int w = readerView.getWidth() > 0 ? readerView.getWidth() : getResources().getDisplayMetrics().widthPixels;
        final int h = readerView.getHeight() > 0 ? readerView.getHeight() : getResources().getDisplayMetrics().heightPixels;
        final float d = getResources().getDisplayMetrics().density;
        final float sd = getResources().getDisplayMetrics().scaledDensity;
        final BookModels.ReaderSettings snap = settings.copy();
        final BookModels.Book bookRef = book;

        if (pages.size() == 0) {
            readerView.setStatusMessage("Подготовка страниц…");
        }

        new Thread(new Runnable() {
            @Override
            public void run() {
                final ArrayList<BookModels.Page> result = Paginator.paginate(
                        bookRef, snap, w, h, d, sd,
                        new Paginator.CancelCheck() {
                            @Override
                            public boolean isCancelled() {
                                return gen != paginateGeneration;
                            }
                        });
                if (gen != paginateGeneration) return;
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (gen != paginateGeneration) return;
                        pages = result;
                        int pageIdx = Paginator.findPageByCharOffset(pages, targetCharOffset);
                        if (applyPendingJump) {
                            if (pendingStartPage >= 0 && pendingStartPage < pages.size()) {
                                pageIdx = pendingStartPage;
                            } else if (pendingStartChapter >= 0 && pendingStartChapter < bookRef.chapters.size()) {
                                pageIdx = bookRef.chapters.get(pendingStartChapter).startPage;
                            }
                            pendingStartPage = -1;
                            pendingStartChapter = -1;
                        }
                        if (pageIdx < 0) pageIdx = 0;
                        if (pageIdx >= pages.size()) pageIdx = Math.max(0, pages.size() - 1);
                        currentPageIndex = pageIdx;
                        bookState.totalPages = pages.size();
                        syncBookmarksAndNotesPages();
                        renderCurrentPage(false);
                        persistCurrentState();
                    }
                });
            }
        }).start();
    }

    private void syncBookmarksAndNotesPages() {
        for (int i = 0; i < bookState.bookmarks.size(); i++) {
            BookModels.Bookmark bm = bookState.bookmarks.get(i);
            bm.page = Paginator.findPageByCharOffset(pages, bm.charOffset);
        }
        for (int i = 0; i < bookState.notes.size(); i++) {
            BookModels.Note nt = bookState.notes.get(i);
            nt.page = Paginator.findPageByCharOffset(pages, nt.charOffset);
        }
    }

    private void turnPage(int delta) {
        if (pages.size() == 0) return;
        int next = currentPageIndex + delta;
        if (next < 0) next = 0;
        if (next >= pages.size()) next = pages.size() - 1;
        if (next == currentPageIndex) return;

        currentPageIndex = next;
        pageTurnsSinceClean++;
        boolean fullClean = (settings.fullRefreshEvery <= 1)
                || (pageTurnsSinceClean >= settings.fullRefreshEvery);
        if (fullClean) pageTurnsSinceClean = 0;

        renderCurrentPage(fullClean);
        persistCurrentState();
    }

    private void jumpToPage(int pageIdx) {
        if (pages.size() == 0) return;
        if (pageIdx < 0) pageIdx = 0;
        if (pageIdx >= pages.size()) pageIdx = pages.size() - 1;
        currentPageIndex = pageIdx;
        pageTurnsSinceClean = 0;
        renderCurrentPage(true);
        persistCurrentState();
    }

    private void renderCurrentPage(boolean fullClean) {
        if (pages.size() == 0) return;
        BookModels.Page p = pages.get(currentPageIndex);
        readerView.setPageData(book, p, settings, currentPageIndex + 1, pages.size());
        EpdHelper.requestRefresh(rootLayout, fullClean, false);
    }

    private int getCurrentCharOffset() {
        if (pages.size() > 0 && currentPageIndex >= 0 && currentPageIndex < pages.size()) {
            return pages.get(currentPageIndex).startCharOffset;
        }
        return bookState.charOffset;
    }

    private boolean isCurrentPageBookmarked() {
        for (int i = 0; i < bookState.bookmarks.size(); i++) {
            if (bookState.bookmarks.get(i).page == currentPageIndex) return true;
        }
        return false;
    }

    private void toggleBookmarkOnCurrentPage() {
        for (int i = 0; i < bookState.bookmarks.size(); i++) {
            if (bookState.bookmarks.get(i).page == currentPageIndex) {
                bookState.bookmarks.remove(i);
                persistCurrentState();
                return;
            }
        }
        if (pages.size() == 0) return;
        BookModels.Page p = pages.get(currentPageIndex);
        BookModels.Bookmark bm = new BookModels.Bookmark();
        bm.charOffset = p.startCharOffset;
        bm.page = currentPageIndex;
        bm.chapterTitle = book.getChapterTitle(p.chapterIndex);
        bm.snippet = p.getSnippet();
        bm.timestamp = System.currentTimeMillis();
        bookState.bookmarks.add(bm);
        persistCurrentState();
    }

    private void persistCurrentState() {
        if (book == null || store == null) return;
        bookState.page = currentPageIndex;
        bookState.totalPages = pages.size();
        bookState.charOffset = getCurrentCharOffset();
        store.saveState(book.path, bookState);
    }

    private void broadcastProgress() {
        if (book == null || book.isDemo || pages.size() == 0) return;
        Intent bi = new Intent(ACTION_PROGRESS_UPDATED);
        bi.putExtra("path", book.path);
        bi.putExtra("page", currentPageIndex);
        bi.putExtra("total_pages", pages.size());
        int pct = Math.round(((currentPageIndex + 1) / (float) pages.size()) * 100f);
        bi.putExtra("progress_percent", pct);
        sendBroadcast(bi);
    }

    private void finishWithResult() {
        persistCurrentState();
        broadcastProgress();
        Intent data = new Intent();
        if (book != null) {
            data.putExtra(EXTRA_BOOK_PATH, book.path);
            data.putExtra("page", currentPageIndex);
            data.putExtra("total_pages", pages.size());
        }
        setResult(RESULT_OK, data);
        finish();
    }

    private void closeOverlay() {
        if (overlayView != null) {
            rootLayout.removeView(overlayView);
            overlayView = null;
        }
        activeTocScroll = null;
        currentOverlay = OVERLAY_NONE;
        EpdHelper.requestRefresh(rootLayout, true, false);
    }

    private void replaceOverlay(View view, int kind) {
        if (overlayView != null) {
            rootLayout.removeView(overlayView);
        }
        overlayView = view;
        currentOverlay = kind;
        rootLayout.addView(overlayView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.FILL_PARENT));
        EpdHelper.requestRefresh(rootLayout, false, false);
    }

    private void showReaderMenu() {
        FrameLayout layer = new FrameLayout(this);
        layer.setBackgroundColor(Color.TRANSPARENT);
        layer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { closeOverlay(); }
        });

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.VERTICAL);
        topBar.setBackgroundColor(Color.WHITE);
        topBar.setClickable(true);

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        topRow.setPadding(dp(8), dp(8), dp(8), dp(8));

        UiWidgets.IconView backIcon = new UiWidgets.IconView(this, UiWidgets.IconView.ICON_BACK);
        backIcon.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (book != null && book.isDemo) showFilePickerOverlay();
                else finishWithResult();
            }
        });
        topRow.addView(backIcon, new LinearLayout.LayoutParams(dp(44), dp(44)));

        TextView titleTv = UiWidgets.makeLabel(this, book != null ? book.title : "Книга", 20f, true, Color.BLACK);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = dp(6);
        titleLp.rightMargin = dp(6);
        topRow.addView(titleTv, titleLp);

        UiWidgets.IconView searchIcon = new UiWidgets.IconView(this, UiWidgets.IconView.ICON_SEARCH);
        searchIcon.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { showSearchOverlay(); }
        });
        topRow.addView(searchIcon, new LinearLayout.LayoutParams(dp(44), dp(44)));

        final UiWidgets.IconView bmIcon = new UiWidgets.IconView(
                this, isCurrentPageBookmarked() ? UiWidgets.IconView.ICON_BOOKMARK_FILLED : UiWidgets.IconView.ICON_BOOKMARK);
        bmIcon.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleBookmarkOnCurrentPage();
                bmIcon.setIconType(isCurrentPageBookmarked()
                        ? UiWidgets.IconView.ICON_BOOKMARK_FILLED
                        : UiWidgets.IconView.ICON_BOOKMARK);
                EpdHelper.requestRefresh(rootLayout, false, true);
            }
        });
        topRow.addView(bmIcon, new LinearLayout.LayoutParams(dp(44), dp(44)));

        topBar.addView(topRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, dp(60)));

        View divider = new View(this);
        divider.setBackgroundColor(Color.BLACK);
        topBar.addView(divider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.FILL_PARENT, dp(1.5f)));

        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        layer.addView(topBar, topLp);

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackgroundDrawable(UiWidgets.sheetBackground(this));
        sheet.setPadding(dp(12), dp(2), dp(12), dp(22));
        sheet.setClickable(true);
        sheet.addView(UiWidgets.makeDragHandle(this));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setWeightSum(4f);

        actions.addView(makeMenuAction(UiWidgets.IconView.ICON_CHAPTERS, "Главы", new View.OnClickListener() {
            @Override
            public void onClick(View v) { showTocOverlay(0); }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        actions.addView(makeMenuAction(UiWidgets.IconView.ICON_TEXT_AA, "Текст", new View.OnClickListener() {
            @Override
            public void onClick(View v) { showSettingsSheet(); }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        actions.addView(makeMenuAction(UiWidgets.IconView.ICON_BOOKMARK, "Закладки", new View.OnClickListener() {
            @Override
            public void onClick(View v) { showTocOverlay(1); }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        actions.addView(makeMenuAction(UiWidgets.IconView.ICON_JUMP, "Переход", new View.OnClickListener() {
            @Override
            public void onClick(View v) { showJumpOverlay(); }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        sheet.addView(actions, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams bottomLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        layer.addView(sheet, bottomLp);

        replaceOverlay(layer, OVERLAY_MENU);
    }

    private View makeMenuAction(int iconType, String label, View.OnClickListener listener) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(4), dp(4), dp(4), dp(4));
        col.setOnClickListener(listener);

        FrameLayout pill = new FrameLayout(this);
        pill.setBackgroundDrawable(UiWidgets.pillBackground(this, Color.WHITE, Color.BLACK, 1.5f, 23f));
        UiWidgets.IconView iv = new UiWidgets.IconView(this, iconType);
        pill.addView(iv, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));
        col.addView(pill, new LinearLayout.LayoutParams(dp(74), dp(46)));

        TextView tv = UiWidgets.makeLabel(this, label, 13f, true, Color.BLACK);
        tv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tvLp.topMargin = dp(8);
        col.addView(tv, tvLp);
        return col;
    }

    private void showSettingsSheet() {
        FrameLayout layer = new FrameLayout(this);
        layer.setBackgroundColor(Color.TRANSPARENT);
        layer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { closeOverlay(); }
        });

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackgroundDrawable(UiWidgets.sheetBackground(this));
        sheet.setPadding(dp(22), dp(2), dp(22), dp(20));
        sheet.setClickable(true);
        sheet.addView(UiWidgets.makeDragHandle(this));

        LinearLayout sizeControl = new LinearLayout(this);
        sizeControl.setOrientation(LinearLayout.HORIZONTAL);
        sizeControl.setGravity(Gravity.CENTER_VERTICAL);

        final TextView sizeValue = UiWidgets.makeLabel(this, String.valueOf(settings.fontSizeSp), 22f, true, Color.BLACK);
        sizeValue.setGravity(Gravity.CENTER);

        FrameLayout minusBtn = makeCircleIconBtn(UiWidgets.IconView.ICON_MINUS, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (settings.fontSizeSp > 14) {
                    settings.fontSizeSp -= 2;
                    sizeValue.setText(String.valueOf(settings.fontSizeSp));
                    applySettingsLive();
                }
            }
        });
        FrameLayout plusBtn = makeCircleIconBtn(UiWidgets.IconView.ICON_PLUS, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (settings.fontSizeSp < 40) {
                    settings.fontSizeSp += 2;
                    sizeValue.setText(String.valueOf(settings.fontSizeSp));
                    applySettingsLive();
                }
            }
        });

        sizeControl.addView(minusBtn, new LinearLayout.LayoutParams(dp(46), dp(46)));
        sizeControl.addView(sizeValue, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        sizeControl.addView(plusBtn, new LinearLayout.LayoutParams(dp(46), dp(46)));
        sheet.addView(makeSettingsRow("Размер", sizeControl, 46));

        UiWidgets.SegmentedToggle fontToggle = new UiWidgets.SegmentedToggle(
                this, new String[] { "Serif", "Sans", "Mono" }, settings.fontFamily,
                new UiWidgets.SegmentedToggle.OnSelectListener() {
                    @Override
                    public void onSelected(int index) {
                        settings.fontFamily = index;
                        applySettingsLive();
                    }
                });
        sheet.addView(makeSettingsRow("Шрифт", fontToggle, 44));

        UiWidgets.SegmentedToggle spacingToggle = new UiWidgets.SegmentedToggle(
                this, new String[] { "Узкий", "Средний", "Широкий" }, settings.lineSpacing,
                new UiWidgets.SegmentedToggle.OnSelectListener() {
                    @Override
                    public void onSelected(int index) {
                        settings.lineSpacing = index;
                        applySettingsLive();
                    }
                });
        sheet.addView(makeSettingsRow("Интервал", spacingToggle, 44));

        UiWidgets.SegmentedToggle marginToggle = new UiWidgets.SegmentedToggle(
                this, new String[] { "Узкие", "Средние", "Широкие" }, settings.margins,
                new UiWidgets.SegmentedToggle.OnSelectListener() {
                    @Override
                    public void onSelected(int index) {
                        settings.margins = index;
                        applySettingsLive();
                    }
                });
        sheet.addView(makeSettingsRow("Поля", marginToggle, 44));

        UiWidgets.EinkSwitch justifySwitch = new UiWidgets.EinkSwitch(
                this, settings.justify, new UiWidgets.EinkSwitch.OnToggleListener() {
                    @Override
                    public void onToggle(boolean checked) {
                        settings.justify = checked;
                        applySettingsLive();
                    }
                });
        sheet.addView(makeSwitchRow("По ширине", justifySwitch));

        UiWidgets.EinkSwitch hyphenSwitch = new UiWidgets.EinkSwitch(
                this, settings.hyphenate, new UiWidgets.EinkSwitch.OnToggleListener() {
                    @Override
                    public void onToggle(boolean checked) {
                        settings.hyphenate = checked;
                        applySettingsLive();
                    }
                });
        sheet.addView(makeSwitchRow("Переносы", hyphenSwitch));

        int refreshIdx = 1;
        if (settings.fullRefreshEvery == BookModels.REFRESH_1) refreshIdx = 0;
        else if (settings.fullRefreshEvery == BookModels.REFRESH_10) refreshIdx = 2;
        UiWidgets.SegmentedToggle refreshToggle = new UiWidgets.SegmentedToggle(
                this, new String[] { "1 стр.", "5 стр.", "10 стр." }, refreshIdx,
                new UiWidgets.SegmentedToggle.OnSelectListener() {
                    @Override
                    public void onSelected(int index) {
                        settings.fullRefreshEvery = (index == 0) ? 1 : (index == 2 ? 10 : 5);
                        store.saveSettings(settings);
                        EpdHelper.requestRefresh(rootLayout, false, true);
                    }
                });
        sheet.addView(makeSettingsRow("Очистка", refreshToggle, 44));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        layer.addView(sheet, lp);

        replaceOverlay(layer, OVERLAY_SETTINGS);
    }

    private void applySettingsLive() {
        store.saveSettings(settings);
        repaginate(getCurrentCharOffset(), false);
    }

    private FrameLayout makeCircleIconBtn(int iconType, View.OnClickListener l) {
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundDrawable(UiWidgets.pillBackground(this, Color.WHITE, Color.BLACK, 1.5f, 23f));
        UiWidgets.IconView iv = new UiWidgets.IconView(this, iconType);
        f.addView(iv, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
        f.setOnClickListener(l);
        return f;
    }

    private LinearLayout makeSettingsRow(String label, View control, int controlHeightDp) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(10);
        rowLp.bottomMargin = dp(4);
        row.setLayoutParams(rowLp);

        TextView tv = UiWidgets.makeLabel(this, label, 15.5f, false, Color.BLACK);
        row.addView(tv, new LinearLayout.LayoutParams(dp(112), ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(control, new LinearLayout.LayoutParams(0, dp(controlHeightDp), 1f));
        return row;
    }

    private LinearLayout makeSwitchRow(String label, View sw) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, dp(46));
        rowLp.topMargin = dp(6);
        row.setLayoutParams(rowLp);

        TextView tv = UiWidgets.makeLabel(this, label, 15.5f, false, Color.BLACK);
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(sw, new LinearLayout.LayoutParams(dp(56), dp(32)));
        return row;
    }

    private void showTocOverlay(final int initialTab) {
        final LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setBackgroundColor(Color.WHITE);
        screen.setClickable(true);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(8), dp(12), dp(16), dp(8));

        UiWidgets.IconView backBtn = new UiWidgets.IconView(this, UiWidgets.IconView.ICON_BACK);
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { closeOverlay(); }
        });
        header.addView(backBtn, new LinearLayout.LayoutParams(dp(46), dp(46)));

        TextView heading = UiWidgets.makeLabel(this, "Оглавление", 24f, true, Color.BLACK);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.leftMargin = dp(6);
        header.addView(heading, hLp);
        screen.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final LinearLayout tabsRow = new LinearLayout(this);
        tabsRow.setOrientation(LinearLayout.HORIZONTAL);
        tabsRow.setWeightSum(3f);

        final ScrollView scroll = new ScrollView(this);
        scroll.setVerticalFadingEdgeEnabled(false);
        activeTocScroll = scroll;

        final LinearLayout listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        listContainer.setPadding(dp(12), dp(12), dp(12), dp(24));
        scroll.addView(listContainer, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final String[] tabTitles = new String[] { "Главы", "Закладки", "Заметки" };
        final int[] activeTab = new int[] { initialTab };

        final Runnable[] renderTabs = new Runnable[1];
        renderTabs[0] = new Runnable() {
            @Override
            public void run() {
                tabsRow.removeAllViews();
                for (int i = 0; i < 3; i++) {
                    final int tabIdx = i;
                    boolean selected = (activeTab[0] == i);

                    LinearLayout tab = new LinearLayout(ReaderActivity.this);
                    tab.setOrientation(LinearLayout.VERTICAL);
                    tab.setGravity(Gravity.CENTER_HORIZONTAL);
                    tab.setPadding(0, dp(10), 0, 0);
                    tab.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            activeTab[0] = tabIdx;
                            renderTabs[0].run();
                            populateTocList(listContainer, tabIdx, renderTabs[0]);
                            scroll.scrollTo(0, 0);
                            EpdHelper.requestRefresh(rootLayout, false, false);
                        }
                    });

                    TextView label = UiWidgets.makeLabel(ReaderActivity.this, tabTitles[i], 15.5f, selected, Color.BLACK);
                    label.setGravity(Gravity.CENTER);
                    tab.addView(label, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                    View underline = new View(ReaderActivity.this);
                    LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(dp(58), dp(4));
                    uLp.topMargin = dp(10);
                    underline.setLayoutParams(uLp);
                    if (selected) {
                        underline.setBackgroundDrawable(UiWidgets.pillBackground(
                                ReaderActivity.this, Color.BLACK, Color.BLACK, 0, 2));
                    } else {
                        underline.setBackgroundColor(Color.TRANSPARENT);
                    }
                    tab.addView(underline);
                    tabsRow.addView(tab, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                }
            }
        };

        renderTabs[0].run();
        screen.addView(tabsRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View line = new View(this);
        line.setBackgroundColor(Color.rgb(200, 200, 200));
        screen.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.FILL_PARENT, dp(1.5f)));

        populateTocList(listContainer, initialTab, renderTabs[0]);
        screen.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, 0, 1f));

        replaceOverlay(screen, OVERLAY_TOC);
    }

    private void populateTocList(final LinearLayout container, int tabIdx, final Runnable refreshTab) {
        container.removeAllViews();
        int curChapter = (pages.size() > 0 && currentPageIndex < pages.size())
                ? pages.get(currentPageIndex).chapterIndex : 0;

        if (tabIdx == 0) {
            for (int i = 0; i < book.chapters.size(); i++) {
                final BookModels.Chapter ch = book.chapters.get(i);
                boolean isCurrent = (ch.index == curChapter);

                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(20), dp(14), dp(20), dp(14));
                if (isCurrent) {
                    row.setBackgroundDrawable(UiWidgets.pillBackground(this, Color.BLACK, Color.BLACK, 0, 28));
                }
                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        closeOverlay();
                        jumpToPage(ch.startPage);
                    }
                });

                int textColor = isCurrent ? Color.WHITE : Color.BLACK;
                TextView num = UiWidgets.makeLabel(this, String.valueOf(ch.index + 1), 16.5f, isCurrent, textColor);
                row.addView(num, new LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.WRAP_CONTENT));

                TextView title = UiWidgets.makeLabel(this, ch.title, 16.5f, isCurrent, textColor);
                title.setSingleLine(true);
                title.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView pageTv = UiWidgets.makeLabel(this, String.valueOf(ch.startPage + 1), 15.5f, isCurrent, textColor);
                pageTv.setGravity(Gravity.RIGHT);
                LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(dp(54), ViewGroup.LayoutParams.WRAP_CONTENT);
                pLp.leftMargin = dp(8);
                row.addView(pageTv, pLp);

                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.FILL_PARENT, dp(56));
                rowLp.topMargin = dp(4);
                rowLp.bottomMargin = dp(4);
                container.addView(row, rowLp);
            }
        } else if (tabIdx == 1) {
            if (bookState.bookmarks.size() == 0) {
                container.addView(makeEmptyState("Закладок пока нет.\nНажмите на иконку флажка в меню ридера."));
            } else {
                for (int i = 0; i < bookState.bookmarks.size(); i++) {
                    final int idx = i;
                    final BookModels.Bookmark bm = bookState.bookmarks.get(i);
                    LinearLayout card = makeListItemCard(
                            "Стр. " + (bm.page + 1) + " · " + bm.chapterTitle,
                            bm.snippet,
                            new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    closeOverlay();
                                    jumpToPage(bm.page);
                                }
                            },
                            new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    bookState.bookmarks.remove(idx);
                                    persistCurrentState();
                                    populateTocList(container, 1, refreshTab);
                                    EpdHelper.requestRefresh(rootLayout, false, false);
                                }
                            });
                    container.addView(card);
                }
            }
        } else {
            TextView addBtn = UiWidgets.makeLabel(this, "+ Добавить заметку на стр. " + (currentPageIndex + 1), 15.5f, true, Color.WHITE);
            addBtn.setGravity(Gravity.CENTER);
            addBtn.setPadding(dp(16), dp(14), dp(16), dp(14));
            addBtn.setBackgroundDrawable(UiWidgets.pillBackground(this, Color.BLACK, Color.BLACK, 0, 24));
            addBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) { showAddNoteOverlay(); }
            });
            LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            btnLp.bottomMargin = dp(12);
            container.addView(addBtn, btnLp);

            if (bookState.notes.size() == 0) {
                container.addView(makeEmptyState("Заметок пока нет."));
            } else {
                for (int i = 0; i < bookState.notes.size(); i++) {
                    final int idx = i;
                    final BookModels.Note nt = bookState.notes.get(i);
                    LinearLayout card = makeListItemCard(
                            "Стр. " + (nt.page + 1) + " · " + nt.chapterTitle,
                            nt.text,
                            new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    closeOverlay();
                                    jumpToPage(nt.page);
                                }
                            },
                            new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    bookState.notes.remove(idx);
                                    persistCurrentState();
                                    populateTocList(container, 2, refreshTab);
                                    EpdHelper.requestRefresh(rootLayout, false, false);
                                }
                            });
                    container.addView(card);
                }
            }
        }
    }

    private LinearLayout makeListItemCard(String title, String subtitle,
                                          View.OnClickListener openClick,
                                          View.OnClickListener deleteClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(12), dp(10), dp(12));
        row.setBackgroundDrawable(UiWidgets.pillBackground(this, Color.WHITE, Color.BLACK, 1.5f, 18));
        row.setOnClickListener(openClick);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(UiWidgets.makeLabel(this, title, 15f, true, Color.BLACK));
        if (subtitle != null && subtitle.length() > 0) {
            TextView sub = UiWidgets.makeLabel(this, subtitle, 14f, false, Color.BLACK);
            sub.setMaxLines(2);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = dp(4);
            texts.addView(sub, sLp);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        UiWidgets.IconView trash = new UiWidgets.IconView(this, UiWidgets.IconView.ICON_TRASH);
        trash.setOnClickListener(deleteClick);
        row.addView(trash, new LinearLayout.LayoutParams(dp(42), dp(42)));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(5);
        lp.bottomMargin = dp(5);
        row.setLayoutParams(lp);
        return row;
    }

    private TextView makeEmptyState(String msg) {
        TextView tv = UiWidgets.makeLabel(this, msg, 15.5f, false, Color.rgb(90, 90, 90));
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(24), dp(40), dp(24), dp(24));
        return tv;
    }

    private void showJumpOverlay() {
        final int total = Math.max(1, pages.size());
        final int[] targetPage = new int[] { currentPageIndex };

        FrameLayout layer = new FrameLayout(this);
        layer.setBackgroundColor(Color.argb(110, 0, 0, 0));
        layer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { closeOverlay(); }
        });

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundDrawable(UiWidgets.pillBackground(this, Color.WHITE, Color.BLACK, 2f, 22));
        card.setPadding(dp(22), dp(20), dp(22), dp(20));
        card.setClickable(true);

        card.addView(UiWidgets.makeLabel(this, "Переход к странице", 19f, true, Color.BLACK));

        final TextView pageDisplay = UiWidgets.makeLabel(this, (currentPageIndex + 1) + " из " + total, 17f, true, Color.BLACK);
        pageDisplay.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams pdLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pdLp.topMargin = dp(12);
        card.addView(pageDisplay, pdLp);

        final SeekBar seek = new SeekBar(this);
        seek.setMax(Math.max(1, total - 1));
        seek.setProgress(currentPageIndex);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                targetPage[0] = progress;
                pageDisplay.setText((progress + 1) + " из " + total);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        LinearLayout.LayoutParams skLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        skLp.topMargin = dp(10);
        skLp.bottomMargin = dp(12);
        card.addView(seek, skLp);

        LinearLayout steps = new LinearLayout(this);
        steps.setOrientation(LinearLayout.HORIZONTAL);
        steps.setWeightSum(4f);
        int[] deltas = new int[] { -10, -1, 1, 10 };
        String[] dLabels = new String[] { "-10", "-1", "+1", "+10" };
        for (int i = 0; i < 4; i++) {
            final int delta = deltas[i];
            TextView b = UiWidgets.makeLabel(this, dLabels[i], 14.5f, true, Color.BLACK);
            b.setGravity(Gravity.CENTER);
            b.setBackgroundDrawable(UiWidgets.pillBackground(this, Color.WHITE, Color.BLACK, 1.5f, 20));
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    int np = targetPage[0] + delta;
                    if (np < 0) np = 0;
                    if (np >= total) np = total - 1;
                    targetPage[0] = np;
                    seek.setProgress(np);
                }
            });
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            blp.leftMargin = dp(3);
            blp.rightMargin = dp(3);
            steps.addView(b, blp);
        }
        card.addView(steps);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnRowLp.topMargin = dp(18);
        btns.setLayoutParams(btnRowLp);

        TextView cancel = makePillButton("Отмена", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) { closeOverlay(); }
        });
        TextView go = makePillButton("Перейти", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeOverlay();
                jumpToPage(targetPage[0]);
            }
        });
        LinearLayout.LayoutParams lpL = new LinearLayout.LayoutParams(0, dp(46), 1f);
        lpL.rightMargin = dp(6);
        LinearLayout.LayoutParams lpR = new LinearLayout.LayoutParams(0, dp(46), 1f);
        lpR.leftMargin = dp(6);
        btns.addView(cancel, lpL);
        btns.addView(go, lpR);
        card.addView(btns);

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                dp(460), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        layer.addView(card, cardLp);

        replaceOverlay(layer, OVERLAY_DIALOG);
    }

    private void showSearchOverlay() {
        final LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setBackgroundColor(Color.WHITE);
        screen.setClickable(true);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(8), dp(10), dp(12), dp(10));

        UiWidgets.IconView back = new UiWidgets.IconView(this, UiWidgets.IconView.ICON_BACK);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { closeOverlay(); }
        });
        top.addView(back, new LinearLayout.LayoutParams(dp(44), dp(44)));

        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("Поиск по книге…");
        input.setTextColor(Color.BLACK);
        input.setBackgroundDrawable(UiWidgets.pillBackground(this, Color.WHITE, Color.BLACK, 1.5f, 22));
        input.setPadding(dp(16), dp(8), dp(16), dp(8));
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        top.addView(input, new LinearLayout.LayoutParams(0, dp(44), 1f));

        final LinearLayout results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        results.setPadding(dp(16), dp(8), dp(16), dp(24));

        TextView findBtn = makePillButton("Найти", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runSearch(input.getText().toString().trim(), results);
            }
        });
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(dp(92), dp(44));
        fLp.leftMargin = dp(8);
        top.addView(findBtn, fLp);

        screen.addView(top);
        View div = new View(this);
        div.setBackgroundColor(Color.BLACK);
        screen.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.FILL_PARENT, dp(1.5f)));

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalFadingEdgeEnabled(false);
        scroll.addView(results);
        screen.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, 0, 1f));

        results.addView(makeEmptyState("Введите слово или фразу."));
        replaceOverlay(screen, OVERLAY_DIALOG);
    }

    private void runSearch(String query, LinearLayout results) {
        results.removeAllViews();
        if (query == null || query.length() < 2) {
            results.addView(makeEmptyState("Введите минимум 2 символа."));
            EpdHelper.requestRefresh(rootLayout, false, false);
            return;
        }
        String q = query.toLowerCase();
        int count = 0;
        for (int i = 0; i < book.blocks.size() && count < 40; i++) {
            BookModels.Block b = book.blocks.get(i);
            if (b.text == null || b.text.length() == 0) continue;
            String low = b.text.toLowerCase();
            int pos = low.indexOf(q);
            if (pos >= 0) {
                int s = Math.max(0, pos - 28);
                int e = Math.min(b.text.length(), pos + q.length() + 44);
                String snip = (s > 0 ? "…" : "") + b.text.substring(s, e) + (e < b.text.length() ? "…" : "");
                final int page = Paginator.findPageByCharOffset(pages, b.charOffset);
                String head = "Стр. " + (page + 1) + " · " + book.getChapterTitle(b.chapterIndex);

                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(14), dp(12), dp(14), dp(12));
                row.setBackgroundDrawable(UiWidgets.pillBackground(this, Color.WHITE, Color.BLACK, 1.5f, 16));
                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        closeOverlay();
                        jumpToPage(page);
                    }
                });
                row.addView(UiWidgets.makeLabel(this, head, 14f, true, Color.BLACK));
                TextView snipTv = UiWidgets.makeLabel(this, snip, 14.5f, false, Color.BLACK);
                row.addView(snipTv);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = dp(6);
                results.addView(row, rlp);
                count++;
            }
        }
        if (count == 0) {
            results.addView(makeEmptyState("Ничего не найдено."));
        }
        EpdHelper.requestRefresh(rootLayout, false, false);
    }

    private void showAddNoteOverlay() {
        FrameLayout layer = new FrameLayout(this);
        layer.setBackgroundColor(Color.argb(110, 0, 0, 0));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundDrawable(UiWidgets.pillBackground(this, Color.WHITE, Color.BLACK, 2f, 22));
        card.setPadding(dp(20), dp(18), dp(20), dp(18));
        card.setClickable(true);

        card.addView(UiWidgets.makeLabel(this, "Новая заметка (стр. " + (currentPageIndex + 1) + ")", 18f, true, Color.BLACK));

        final EditText input = new EditText(this);
        input.setHint("Текст заметки…");
        input.setTextColor(Color.BLACK);
        input.setMinLines(3);
        input.setGravity(Gravity.TOP | Gravity.LEFT);
        input.setBackgroundDrawable(UiWidgets.pillBackground(this, Color.WHITE, Color.BLACK, 1.5f, 14));
        input.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, dp(120));
        iLp.topMargin = dp(12);
        card.addView(input, iLp);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brLp.topMargin = dp(14);
        btns.setLayoutParams(brLp);

        TextView cancel = makePillButton("Отмена", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) { showTocOverlay(2); }
        });
        TextView save = makePillButton("Сохранить", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String txt = input.getText().toString().trim();
                if (txt.length() > 0 && pages.size() > 0) {
                    BookModels.Page p = pages.get(currentPageIndex);
                    BookModels.Note nt = new BookModels.Note();
                    nt.charOffset = p.startCharOffset;
                    nt.page = currentPageIndex;
                    nt.chapterTitle = book.getChapterTitle(p.chapterIndex);
                    nt.text = txt;
                    nt.timestamp = System.currentTimeMillis();
                    bookState.notes.add(nt);
                    persistCurrentState();
                }
                showTocOverlay(2);
            }
        });
        LinearLayout.LayoutParams lpL = new LinearLayout.LayoutParams(0, dp(46), 1f);
        lpL.rightMargin = dp(6);
        LinearLayout.LayoutParams lpR = new LinearLayout.LayoutParams(0, dp(46), 1f);
        lpR.leftMargin = dp(6);
        btns.addView(cancel, lpL);
        btns.addView(save, lpR);
        card.addView(btns);

        layer.addView(card, new FrameLayout.LayoutParams(
                dp(460), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        replaceOverlay(layer, OVERLAY_DIALOG);
    }

    private void showFilePickerOverlay() {
        File startDir = new File("/media/My Files");
        if (!startDir.exists() || !startDir.isDirectory()) {
            startDir = Environment.getExternalStorageDirectory();
        }
        renderFilePickerDir(startDir);
    }

    private void renderFilePickerDir(final File dir) {
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setBackgroundColor(Color.WHITE);
        screen.setClickable(true);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(8), dp(10), dp(16), dp(10));

        UiWidgets.IconView back = new UiWidgets.IconView(this, UiWidgets.IconView.ICON_BACK);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { closeOverlay(); }
        });
        header.addView(back, new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView title = UiWidgets.makeLabel(this, "Открыть книгу", 20f, true, Color.BLACK);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        screen.addView(header);

        TextView pathTv = UiWidgets.makeLabel(this, dir.getAbsolutePath(), 12.5f, false, Color.rgb(80, 80, 80));
        pathTv.setPadding(dp(18), 0, dp(18), dp(8));
        screen.addView(pathTv);

        View div = new View(this);
        div.setBackgroundColor(Color.BLACK);
        screen.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.FILL_PARENT, dp(1.5f)));

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalFadingEdgeEnabled(false);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(14), dp(10), dp(14), dp(24));
        scroll.addView(list);

        File parent = dir.getParentFile();
        if (parent != null && parent.canRead()) {
            final File pRef = parent;
            list.addView(makeFileRow(".. (наверх)", false, new View.OnClickListener() {
                @Override
                public void onClick(View v) { renderFilePickerDir(pRef); }
            }));
        }

        File[] files = dir.listFiles();
        int shown = 0;
        if (files != null) {
            Arrays.sort(files, new Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                    return a.getName().compareToIgnoreCase(b.getName());
                }
            });
            for (int i = 0; i < files.length; i++) {
                final File f = files[i];
                if (f.isHidden()) continue;
                String low = f.getName().toLowerCase();
                boolean supportedBook = low.endsWith(".fb2") || low.endsWith(".fb2.zip")
                        || low.endsWith(".epub") || low.endsWith(".zip");
                if (f.isDirectory()) {
                    list.addView(makeFileRow("[Папка] " + f.getName(), false, new View.OnClickListener() {
                        @Override
                        public void onClick(View v) { renderFilePickerDir(f); }
                    }));
                    shown++;
                } else if (supportedBook) {
                    list.addView(makeFileRow(f.getName(), true, new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            closeOverlay();
                            loadBookFromFile(f);
                        }
                    }));
                    shown++;
                }
            }
        }
        if (shown == 0) {
            list.addView(makeEmptyState("В этой папке нет файлов .fb2 / .epub / .zip"));
        }

        screen.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, 0, 1f));
        replaceOverlay(screen, OVERLAY_DIALOG);
    }

    private View makeFileRow(String name, boolean isBook, View.OnClickListener listener) {
        TextView tv = UiWidgets.makeLabel(this, name, 15.5f, isBook, Color.BLACK);
        tv.setPadding(dp(16), dp(14), dp(16), dp(14));
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setBackgroundDrawable(UiWidgets.pillBackground(
                this, Color.WHITE, isBook ? Color.BLACK : Color.rgb(190, 190, 190), 1.2f, 16));
        tv.setOnClickListener(listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        lp.bottomMargin = dp(4);
        tv.setLayoutParams(lp);
        return tv;
    }

    private TextView makePillButton(String text, boolean primary, View.OnClickListener listener) {
        TextView tv = UiWidgets.makeLabel(this, text, 15f, true, primary ? Color.WHITE : Color.BLACK);
        tv.setGravity(Gravity.CENTER);
        tv.setBackgroundDrawable(UiWidgets.pillBackground(
                this, primary ? Color.BLACK : Color.WHITE, Color.BLACK, primary ? 0f : 1.5f, 23f));
        tv.setOnClickListener(listener);
        return tv;
    }

    private int dp(float val) {
        return UiWidgets.dp(this, val);
    }
}
