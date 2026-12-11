package com.androiddiary.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

final class DiaryStore extends SQLiteOpenHelper {
    private static final String TABLE = "entries";
    private static final String[] COLUMNS = {"id", "title", "body", "mood", "created_at"};

    record Entry(long id, String title, String body, String mood, long createdAt) {}

    DiaryStore(Context context) {
        super(context, "diary.db", null, 1);
    }

    @Override
    public void onCreate(SQLiteDatabase database) {
        database.execSQL("CREATE TABLE entries ("
                + "id INTEGER PRIMARY KEY, title TEXT NOT NULL, body TEXT NOT NULL, "
                + "mood TEXT NOT NULL, created_at INTEGER NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase database, int oldVersion, int newVersion) {
        throw new SQLiteException("No diary migration from " + oldVersion + " to " + newVersion);
    }

    List<Entry> list(String keyword) {
        boolean matching = !keyword.isEmpty();
        String selection = matching ? "title LIKE ? ESCAPE '!' OR body LIKE ? ESCAPE '!'" : null;
        String pattern = "%" + keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        String[] args = matching ? new String[]{pattern, pattern} : null;
        List<Entry> entries = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().query(TABLE, COLUMNS, selection, args,
                null, null, "created_at DESC, id DESC")) {
            while (cursor.moveToNext()) {
                entries.add(readEntry(cursor));
            }
        }
        return entries;
    }

    Entry find(long id) {
        try (Cursor cursor = getReadableDatabase().query(TABLE, COLUMNS, "id = ?",
                new String[]{Long.toString(id)}, null, null, null)) {
            return cursor.moveToFirst() ? readEntry(cursor) : null;
        }
    }

    void save(Entry entry) {
        ContentValues values = valuesFor(entry);
        SQLiteDatabase database = getWritableDatabase();
        if (entry.id() == 0) {
            database.insertOrThrow(TABLE, null, values);
        } else if (database.update(TABLE, values, "id = ?", new String[]{Long.toString(entry.id())}) == 0) {
            throw new SQLiteException("Diary entry is missing");
        }
    }

    int importEntries(List<Entry> entries) {
        SQLiteDatabase database = getWritableDatabase();
        int added = 0;
        database.beginTransaction();
        try {
            for (Entry entry : entries) {
                // External files have no diary creation timestamp. Match their text across imports.
                String selection = "title = ? AND body = ? AND mood = ?";
                String[] args = {entry.title(), entry.body(), entry.mood()};
                if (entry.createdAt() > 0) {
                    selection += " AND created_at = ?";
                    args = new String[]{entry.title(), entry.body(), entry.mood(), Long.toString(entry.createdAt())};
                }
                try (Cursor duplicate = database.query(TABLE, new String[]{"id"}, selection,
                        args, null, null, null, "1")) {
                    if (duplicate.moveToFirst()) continue;
                }
                ContentValues values = valuesFor(entry);
                if (entry.createdAt() == 0) values.put("created_at", System.currentTimeMillis());
                database.insertOrThrow(TABLE, null, values);
                added++;
            }
            database.setTransactionSuccessful();
            return added;
        } finally {
            database.endTransaction();
        }
    }

    private static ContentValues valuesFor(Entry entry) {
        ContentValues values = new ContentValues();
        values.put("title", entry.title());
        values.put("body", entry.body());
        values.put("mood", entry.mood());
        values.put("created_at", entry.createdAt());
        return values;
    }

    void delete(long id) {
        getWritableDatabase().delete(TABLE, "id = ?", new String[]{Long.toString(id)});
    }

    private Entry readEntry(Cursor cursor) {
        return new Entry(cursor.getLong(0), cursor.getString(1), cursor.getString(2),
                cursor.getString(3), cursor.getLong(4));
    }
}
