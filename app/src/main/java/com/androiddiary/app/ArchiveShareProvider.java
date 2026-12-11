package com.androiddiary.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

public final class ArchiveShareProvider extends ContentProvider {
    static File directory(Context context) {
        return new File(context.getCacheDir(), "diary-exports");
    }

    static Uri uri(Context context, File archive, String name) {
        return new Uri.Builder()
                .scheme("content").authority(context.getPackageName() + ".archives")
                .appendPath(archive.getName()).appendPath(name).build();
    }

    @Override public boolean onCreate() { return true; }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("Read-only archive");
        return ParcelFileDescriptor.open(archiveFor(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
        File archive;
        try {
            archive = archiveFor(uri);
        } catch (FileNotFoundException error) {
            return null;
        }
        String[] columns = projection == null
                ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor result = new MatrixCursor(columns, 1);
        MatrixCursor.RowBuilder row = result.newRow();
        for (String column : columns) {
            switch (column) {
                case OpenableColumns.DISPLAY_NAME -> row.add(uri.getLastPathSegment());
                case OpenableColumns.SIZE -> row.add(archive.length());
                default -> row.add(null);
            }
        }
        return result;
    }

    private File archiveFor(Uri uri) throws FileNotFoundException {
        if (uri.getPathSegments().size() != 2) throw new FileNotFoundException("Unknown archive");
        String token = uri.getPathSegments().get(0);
        if (!token.matches("one-page-diary-[0-9]+\\.zip")) throw new FileNotFoundException("Unknown archive");
        File file = new File(directory(getContext()), token);
        if (!file.isFile()) throw new FileNotFoundException("Archive expired");
        return file;
    }

    @Override public String getType(Uri uri) { return "application/zip"; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) {
        throw new UnsupportedOperationException();
    }
}
