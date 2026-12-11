package com.androiddiary.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.function.Consumer;

final class DiaryFiles {
    private static final int SAVE_ZIP = 101;
    private static final int IMPORT_FILE = 102;
    private static final DateTimeFormatter BACKUP_NAME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT);

    private final Activity activity;
    private final Context context;
    private final Runnable refresh;
    private File pendingArchive;
    private ProgressDialog progress;

    DiaryFiles(Activity activity, Runnable refresh, Bundle state) {
        this.activity = activity;
        this.context = activity.getApplicationContext();
        this.refresh = refresh;
        if (state != null) {
            String filename = state.getString("pendingDiaryArchive", "");
            if (filename.matches("one-page-diary-[0-9]+\\.zip")) {
                pendingArchive = new File(ArchiveShareProvider.directory(context), filename);
            }
        }
    }

    void saveState(Bundle state) {
        if (pendingArchive != null) state.putString("pendingDiaryArchive", pendingArchive.getName());
    }

    void close() {
        if (progress != null) progress.dismiss();
    }

    void showOptions() {
        String[] options = {"保存 ZIP 到本地", "保存到百度网盘", "导入 ZIP 或 Word"};
        new AlertDialog.Builder(activity).setTitle("日记文件").setItems(options, (dialog, which) -> {
            switch (which) {
                case 0 -> prepareBackup(this::chooseDestination);
                case 1 -> showCloudOptions();
                case 2 -> chooseImport();
            }
        }).setNegativeButton("取消", null).show();
    }

    private void showCloudOptions() {
        new AlertDialog.Builder(activity).setTitle("保存到百度网盘")
                .setMessage("如果分享面板中有百度网盘，可选择它并在网盘内确认上传。也可先保存 ZIP 到「下载」，再打开百度网盘选择「上传」。")
                .setPositiveButton("打开分享面板", (dialog, which) -> prepareBackup(this::share))
                .setNeutralButton("先保存到本地", (dialog, which) -> prepareBackup(this::chooseDestination))
                .setNegativeButton("取消", null).show();
    }

    private void prepareBackup(Consumer<File> ready) {
        run("正在生成 ZIP…", () -> {
            try (DiaryStore store = new DiaryStore(context)) {
                return DiaryArchive.createBackup(context, store.list(""));
            }
        }, ready);
    }

    private void chooseDestination(File archive) {
        pendingArchive = archive;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip")
                .putExtra(Intent.EXTRA_TITLE, backupName());
        try {
            activity.startActivityForResult(intent, SAVE_ZIP);
        } catch (ActivityNotFoundException error) {
            pendingArchive = null;
            archive.delete();
            showError("设备没有可用的文件保存工具");
        }
    }

    private void share(File archive) {
        Uri uri = ArchiveShareProvider.uri(context, archive, backupName());
        Intent intent = new Intent(Intent.ACTION_SEND).setType("application/zip")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(ClipData.newUri(context.getContentResolver(), "日记 ZIP", uri));
        try {
            activity.startActivity(Intent.createChooser(intent, "发送日记 ZIP"));
        } catch (ActivityNotFoundException error) {
            showError("设备没有可用的分享应用，可先保存 ZIP 到本地");
        }
    }

    private void chooseImport() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try {
            activity.startActivityForResult(intent, IMPORT_FILE);
        } catch (ActivityNotFoundException error) {
            showError("设备没有可用的文件选择工具");
        }
    }

    void receive(int request, int result, Intent data) {
        Uri uri = result == Activity.RESULT_OK && data != null ? data.getData() : null;
        if (request == SAVE_ZIP) {
            File archive = pendingArchive;
            pendingArchive = null;
            if (archive == null) return;
            if (uri == null) archive.delete();
            else saveTo(uri, archive);
        } else if (request == IMPORT_FILE && uri != null) {
            importFrom(uri);
        }
    }

    private void saveTo(Uri uri, File archive) {
        run("正在保存 ZIP…", () -> {
            try (InputStream input = new FileInputStream(archive);
                 OutputStream output = context.getContentResolver().openOutputStream(uri, "wt")) {
                if (output == null) throw new IOException("无法打开所选位置");
                byte[] buffer = new byte[8192];
                for (int size; (size = input.read(buffer)) != -1; ) output.write(buffer, 0, size);
            } catch (IOException error) {
                throw new IOException("ZIP 保存失败，请重试", error);
            } finally {
                archive.delete();
            }
            return null;
        }, ignored -> Toast.makeText(activity, "日记 ZIP 已保存", Toast.LENGTH_SHORT).show());
    }

    private record ImportSummary(int added, int duplicates, int skipped) {}

    private void importFrom(Uri uri) {
        run("正在导入日记…", () -> {
            ContentResolver resolver = context.getContentResolver();
            String name = uri.getLastPathSegment();
            try (Cursor cursor = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (cursor != null && cursor.moveToFirst() && cursor.getString(0) != null) name = cursor.getString(0);
            }
            try (InputStream input = resolver.openInputStream(uri); DiaryStore store = new DiaryStore(context)) {
                if (input == null || name == null) throw new IOException("无法打开所选择的文件");
                DiaryArchive.Imported imported = DiaryArchive.read(context, input, name);
                int added = store.importEntries(imported.entries());
                return new ImportSummary(added, imported.entries().size() - added, imported.skipped());
            }
        }, result -> {
            refresh.run();
            String summary = "新增 " + result.added() + " 篇";
            if (result.duplicates() > 0) summary += "\n已跳过 " + result.duplicates() + " 篇重复日记";
            if (result.skipped() > 0) summary += "\n已跳过 " + result.skipped() + " 个空白或不支持的文件";
            new AlertDialog.Builder(activity).setTitle("导入完成").setMessage(summary)
                    .setPositiveButton("确定", null).show();
        });
    }

    private static String backupName() {
        return "one-page-diary-" + LocalDateTime.now().format(BACKUP_NAME) + ".zip";
    }

    private interface FileTask<T> {
        T execute() throws IOException;
    }

    private <T> void run(String status, FileTask<T> task, Consumer<T> done) {
        progress = ProgressDialog.show(activity, null, status, true, false);
        new Thread(() -> {
            try {
                T result = task.execute();
                finish(() -> done.accept(result));
            } catch (IOException error) {
                finish(() -> showError(error.getMessage()));
            } catch (RuntimeException error) {
                finish(() -> showError("文件操作失败，请确认文件格式和可用空间后重试"));
            }
        }, "diary-file-operation").start();
    }

    private void finish(Runnable update) {
        activity.runOnUiThread(() -> {
            if (activity.isDestroyed() || activity.isFinishing()) return;
            progress.dismiss();
            progress = null;
            update.run();
        });
    }

    private void showError(String message) {
        new AlertDialog.Builder(activity).setTitle("文件操作未完成").setMessage(message)
                .setPositiveButton("确定", null).show();
    }
}
