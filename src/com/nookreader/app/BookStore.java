package com.nookreader.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.security.MessageDigest;

public class BookStore {

    private static final String PREFS_NAME = "nook_reader_prefs";

    private final Context context;
    private final SharedPreferences prefs;

    public BookStore(Context context) {
        this.context = context.getApplicationContext();
        this.prefs = this.context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public BookModels.ReaderSettings loadSettings() {
        BookModels.ReaderSettings s = new BookModels.ReaderSettings();
        s.fontSizeSp = prefs.getInt("font_size", 24);
        s.fontFamily = prefs.getInt("font_family", BookModels.FONT_SERIF);
        s.lineSpacing = prefs.getInt("line_spacing", BookModels.SPACING_MEDIUM);
        s.margins = prefs.getInt("margins", BookModels.MARGIN_MEDIUM);
        s.justify = prefs.getBoolean("justify", true);
        s.hyphenate = prefs.getBoolean("hyphenate", true);
        s.fullRefreshEvery = prefs.getInt("refresh_every", BookModels.REFRESH_5);
        return s;
    }

    public void saveSettings(BookModels.ReaderSettings s) {
        SharedPreferences.Editor e = prefs.edit();
        e.putInt("font_size", s.fontSizeSp);
        e.putInt("font_family", s.fontFamily);
        e.putInt("line_spacing", s.lineSpacing);
        e.putInt("margins", s.margins);
        e.putBoolean("justify", s.justify);
        e.putBoolean("hyphenate", s.hyphenate);
        e.putInt("refresh_every", s.fullRefreshEvery);
        e.commit();
    }

    public String getLastBookPath() {
        return prefs.getString("last_book_path", null);
    }

    public void setLastBookPath(String path) {
        SharedPreferences.Editor e = prefs.edit();
        if (path == null) {
            e.remove("last_book_path");
        } else {
            e.putString("last_book_path", path);
        }
        e.commit();
    }

    private File getStateFile(String bookKey) {
        File dir = new File(context.getFilesDir(), "book_states");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return new File(dir, hashKey(bookKey) + ".json");
    }

    private static String hashKey(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] digest = md.digest((input == null ? "demo" : input).getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < digest.length; i++) {
                int v = digest[i] & 0xFF;
                if (v < 16) sb.append('0');
                sb.append(Integer.toHexString(v));
            }
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf((input == null ? "demo" : input).hashCode());
        }
    }

    public BookModels.BookState loadState(String bookKey) {
        BookModels.BookState state = new BookModels.BookState();
        File f = getStateFile(bookKey);
        if (!f.exists()) return state;
        FileInputStream fis = null;
        try {
            fis = new FileInputStream(f);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            int n;
            while ((n = fis.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            JSONObject obj = new JSONObject(new String(bos.toByteArray(), "UTF-8"));
            state.charOffset = obj.optInt("charOffset", 0);
            state.page = obj.optInt("page", 0);
            state.totalPages = obj.optInt("totalPages", 0);

            JSONArray bms = obj.optJSONArray("bookmarks");
            if (bms != null) {
                for (int i = 0; i < bms.length(); i++) {
                    JSONObject b = bms.getJSONObject(i);
                    BookModels.Bookmark bm = new BookModels.Bookmark();
                    bm.charOffset = b.optInt("charOffset", 0);
                    bm.page = b.optInt("page", 0);
                    bm.chapterTitle = b.optString("chapterTitle", "");
                    bm.snippet = b.optString("snippet", "");
                    bm.timestamp = b.optLong("timestamp", 0L);
                    state.bookmarks.add(bm);
                }
            }

            JSONArray nts = obj.optJSONArray("notes");
            if (nts != null) {
                for (int i = 0; i < nts.length(); i++) {
                    JSONObject ntObj = nts.getJSONObject(i);
                    BookModels.Note nt = new BookModels.Note();
                    nt.charOffset = ntObj.optInt("charOffset", 0);
                    nt.page = ntObj.optInt("page", 0);
                    nt.chapterTitle = ntObj.optString("chapterTitle", "");
                    nt.text = ntObj.optString("text", "");
                    nt.timestamp = ntObj.optLong("timestamp", 0L);
                    state.notes.add(nt);
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (fis != null) {
                try { fis.close(); } catch (Exception ignored) {}
            }
        }
        return state;
    }

    public void saveState(String bookKey, BookModels.BookState state) {
        File f = getStateFile(bookKey);
        File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
        FileOutputStream fos = null;
        try {
            JSONObject obj = new JSONObject();
            obj.put("charOffset", state.charOffset);
            obj.put("page", state.page);
            obj.put("totalPages", state.totalPages);

            JSONArray bms = new JSONArray();
            for (int i = 0; i < state.bookmarks.size(); i++) {
                BookModels.Bookmark bm = state.bookmarks.get(i);
                JSONObject b = new JSONObject();
                b.put("charOffset", bm.charOffset);
                b.put("page", bm.page);
                b.put("chapterTitle", bm.chapterTitle == null ? "" : bm.chapterTitle);
                b.put("snippet", bm.snippet == null ? "" : bm.snippet);
                b.put("timestamp", bm.timestamp);
                bms.put(b);
            }
            obj.put("bookmarks", bms);

            JSONArray nts = new JSONArray();
            for (int i = 0; i < state.notes.size(); i++) {
                BookModels.Note nt = state.notes.get(i);
                JSONObject no = new JSONObject();
                no.put("charOffset", nt.charOffset);
                no.put("page", nt.page);
                no.put("chapterTitle", nt.chapterTitle == null ? "" : nt.chapterTitle);
                no.put("text", nt.text == null ? "" : nt.text);
                no.put("timestamp", nt.timestamp);
                nts.put(no);
            }
            obj.put("notes", nts);

            fos = new FileOutputStream(tmp);
            fos.write(obj.toString().getBytes("UTF-8"));
            fos.flush();
            fos.close();
            fos = null;
            if (f.exists()) f.delete();
            tmp.renameTo(f);
        } catch (Exception ignored) {
        } finally {
            if (fos != null) {
                try { fos.close(); } catch (Exception ignored) {}
            }
        }
    }
}
