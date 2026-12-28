package dev.blood.browser;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

// Only explicit saves enter the archive. Limit the payload to stay below
// Android's CursorWindow size even on devices with a small window.
final class Archive extends SQLiteOpenHelper {
    Archive(Context context) { super(context, "snapshots.db", null, 1); }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE pages(url TEXT PRIMARY KEY, title TEXT, saved INTEGER, page TEXT)");
    }
    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        throw new IllegalStateException("Unknown archive version");
    }
    void save(String url, String title, String json) throws IOException {
        if (json.getBytes(StandardCharsets.UTF_8).length > 512 * 1024)
            throw new IOException("This snapshot exceeds 512 KB.");
        getWritableDatabase().execSQL("INSERT OR REPLACE INTO pages VALUES (?,?,?,?)",
                new Object[]{url, title, System.currentTimeMillis(), json});
    }
    void delete(String url) { getWritableDatabase().delete("pages", "url=?", new String[]{url}); }
    String load(String url) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT page FROM pages WHERE url=?", new String[]{url})) {
            return c.moveToFirst() ? c.getString(0) : null;
        }
    }
    static class Item {
        final String url, title;
        final long date;
        Item(Cursor c) { url = c.getString(0); title = c.getString(1); date = c.getLong(2); }
    }
    ArrayList<Item> list() {
        ArrayList<Item> items = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT url,title,saved FROM pages ORDER BY saved DESC", null)) {
            while (c.moveToNext()) items.add(new Item(c));
        }
        return items;
    }
}
