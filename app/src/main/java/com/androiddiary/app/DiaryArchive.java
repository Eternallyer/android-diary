package com.androiddiary.app;

import android.content.Context;
import android.util.Xml;

import org.apache.poi.hwpf.HWPFDocument;
import org.json.JSONException;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

final class DiaryArchive {
    private static final String MANIFEST = "one-page-diary.json";
    private static final int VERSION = 1;
    private static final int MAX_FILES = 2048;
    private static final int MAX_FILE = 8 * 1024 * 1024;
    private static final int MAX_ARCHIVE = 32 * 1024 * 1024;
    static final int TITLE_LIMIT = 120;
    static final int BODY_LIMIT = 100_000;

    record Imported(List<DiaryStore.Entry> entries, int skipped) {}

    private static final class Budget {
        int remaining = MAX_ARCHIVE;

        void use(int bytes) throws IOException {
            remaining -= bytes;
            if (remaining < 0) throw new IOException("文件解压后过大");
        }
    }

    static File createBackup(Context context, List<DiaryStore.Entry> entries) throws IOException {
        File directory = ArchiveShareProvider.directory(context);
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("无法准备 ZIP");
        long expiry = System.currentTimeMillis() - 24 * 60 * 60 * 1000L;
        File[] stale = directory.listFiles(file -> file.getName().endsWith(".zip") && file.lastModified() < expiry);
        if (stale != null) {
            for (File file : stale) file.delete();
        }
        if (entries.size() >= MAX_FILES) throw new IOException("日记数量超出单个 ZIP 的容量");

        File output = File.createTempFile("one-page-diary-", ".zip", directory);
        Budget budget = new Budget();
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(output))) {
            JSONObject manifest = new JSONObject()
                    .put("format", "one-page-diary").put("version", VERSION).put("count", entries.size());
            writeEntry(zip, MANIFEST, manifest, budget);
            int index = 0;
            for (DiaryStore.Entry entry : entries) {
                JSONObject note = new JSONObject().put("title", entry.title()).put("body", entry.body())
                        .put("mood", entry.mood()).put("createdAt", entry.createdAt());
                writeEntry(zip, "entries/" + (++index) + ".json", note, budget);
            }
        } catch (JSONException | IOException error) {
            output.delete();
            throw new IOException("无法生成日记 ZIP", error);
        }
        if (output.length() > MAX_ARCHIVE) {
            output.delete();
            throw new IOException("生成的 ZIP 超过 32 MB");
        }
        return output;
    }

    private static void writeEntry(ZipOutputStream zip, String name, JSONObject json, Budget budget)
            throws IOException {
        byte[] bytes = json.toString().getBytes(StandardCharsets.UTF_8);
        budget.use(bytes.length);
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }

    static Imported read(Context context, InputStream source, String filename) throws IOException {
        String type = extension(filename);
        Budget budget = new Budget();
        if (type.equals("zip")) {
            File staged = File.createTempFile("diary-import-", ".zip", context.getCacheDir());
            try {
                try (OutputStream sink = new FileOutputStream(staged)) {
                    copy(source, sink, new Budget(), MAX_ARCHIVE);
                }
                try (ZipFile zip = openZip(staged)) {
                    return readZip(zip, budget);
                }
            } catch (ZipException error) {
                throw new IOException("ZIP 无法读取，请确认文件完整且未加密", error);
            } finally {
                staged.delete();
            }
        }
        if (!isDocument(type)) throw new IOException("请选择 ZIP、Word、TXT 或 Markdown 文件");
        DiaryStore.Entry entry = readDocument(filename, type, readBytes(source, budget), budget);
        if (entry == null) throw new IOException("文件中没有可导入的正文");
        return new Imported(Collections.singletonList(entry), 0);
    }

    private static ZipFile openZip(File file) throws IOException {
        try {
            return new ZipFile(file);
        } catch (ZipException error) {
            return new ZipFile(file, Charset.forName("GB18030"));
        }
    }

    private static Imported readZip(ZipFile zip, Budget budget) throws IOException {
        if (zip.size() > MAX_FILES) throw new IOException("ZIP 内的文件太多");
        ZipEntry manifest = zip.getEntry(MANIFEST);
        if (manifest != null) return readBackup(zip, manifest, budget);
        List<DiaryStore.Entry> notes = new ArrayList<>();
        int skipped = 0;
        Enumeration<? extends ZipEntry> files = zip.entries();
        while (files.hasMoreElements()) {
            ZipEntry file = files.nextElement();
            String name = file.getName();
            if (file.isDirectory() || name.startsWith("__MACOSX/") || leafName(name).startsWith(".")) continue;
            String type = extension(name);
            if (!isDocument(type)) {
                skipped++;
                continue;
            }
            try (InputStream input = zip.getInputStream(file)) {
                DiaryStore.Entry note = readDocument(name, type, readBytes(input, budget), budget);
                if (note == null) skipped++;
                else notes.add(note);
            }
        }
        if (notes.isEmpty()) throw new IOException("ZIP 中没有可导入的日记文件");
        return new Imported(notes, skipped);
    }

    private static Imported readBackup(ZipFile zip, ZipEntry manifest, Budget budget) throws IOException {
        try {
            JSONObject metadata = readJson(zip, manifest, budget);
            if (!metadata.getString("format").equals("one-page-diary") || metadata.getInt("version") != VERSION) {
                throw new IOException("此版本无法读取该日记备份");
            }
            int count = metadata.getInt("count");
            if (count < 0 || count != zip.size() - 1) throw new IOException("ZIP 的备份清单不完整");
            List<DiaryStore.Entry> notes = new ArrayList<>();
            for (int i = 1; i <= count; i++) {
                ZipEntry file = zip.getEntry("entries/" + i + ".json");
                if (file == null) throw new IOException("ZIP 中缺少日记文件");
                JSONObject note = readJson(zip, file, budget);
                String title = note.getString("title");
                String body = note.getString("body");
                String mood = note.getString("mood");
                long created = note.getLong("createdAt");
                if (title.length() > TITLE_LIMIT || body.length() > BODY_LIMIT || mood.length() > 20 || created <= 0) {
                    throw new IOException("ZIP 中的日记数据不符合格式");
                }
                notes.add(new DiaryStore.Entry(0, title, body, mood, created));
            }
            return new Imported(notes, 0);
        } catch (JSONException error) {
            throw new IOException("ZIP 中的日记数据无效", error);
        }
    }

    private static JSONObject readJson(ZipFile zip, ZipEntry entry, Budget budget) throws IOException, JSONException {
        try (InputStream input = zip.getInputStream(entry)) {
            return new JSONObject(new String(readBytes(input, budget), StandardCharsets.UTF_8));
        }
    }

    private static DiaryStore.Entry readDocument(String filename, String type, byte[] bytes, Budget budget)
            throws IOException {
        String body = switch (type) {
            case "docx" -> readDocx(bytes, budget);
            case "doc" -> readLegacyWord(bytes);
            default -> decodeText(bytes);
        };
        body = body.replace("\r\n", "\n").replace('\r', '\n').replace('\u0007', '\t');
        if (body.trim().isEmpty()) return null;
        if (body.length() > BODY_LIMIT) throw new IOException("有一篇正文超过 10 万字符");
        String leaf = leafName(filename);
        String title = leaf.substring(0, leaf.lastIndexOf('.')).trim();
        if (title.length() > TITLE_LIMIT) {
            int end = Character.isHighSurrogate(title.charAt(TITLE_LIMIT - 1)) ? TITLE_LIMIT - 1 : TITLE_LIMIT;
            title = title.substring(0, end);
        }
        return new DiaryStore.Entry(0, title, body, "", 0);
    }

    private static String readLegacyWord(byte[] bytes) throws IOException {
        try (HWPFDocument document = new HWPFDocument(new ByteArrayInputStream(bytes))) {
            return document.getRange().text();
        } catch (IOException | RuntimeException error) {
            throw new IOException("Word .doc 文件无法读取，请尝试另存为 .docx", error);
        }
    }

    private static String readDocx(byte[] bytes, Budget budget) throws IOException {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            int count = 0;
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                if (++count > MAX_FILES) throw new IOException("Word 文件内的组件太多");
                byte[] part = readBytes(zip, budget);
                if (entry.getName().equals("word/document.xml")) {
                    return readWordXml(new ByteArrayInputStream(part));
                }
            }
        }
        throw new IOException("Word .docx 文件缺少正文");
    }

    private static String readWordXml(InputStream input) throws IOException {
        StringBuilder body = new StringBuilder();
        XmlPullParser parser = Xml.newPullParser();
        try {
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true);
            parser.setInput(input, null);
            for (int event = parser.next(); event != XmlPullParser.END_DOCUMENT; event = parser.next()) {
                String namespace = parser.getNamespace();
                if (!"http://schemas.openxmlformats.org/wordprocessingml/2006/main".equals(namespace)
                        && !"http://purl.oclc.org/ooxml/wordprocessingml/main".equals(namespace)) continue;
                String tag = parser.getName();
                if (event == XmlPullParser.START_TAG) {
                    switch (tag) {
                        case "t" -> body.append(parser.nextText());
                        case "tab" -> body.append('\t');
                        case "br", "cr" -> body.append('\n');
                    }
                } else if (event == XmlPullParser.END_TAG && "p".equals(tag)) {
                    body.append('\n');
                }
                if (body.length() > BODY_LIMIT + 1) throw new IOException("Word 正文超过 10 万字符");
            }
        } catch (XmlPullParserException error) {
            throw new IOException("无法读取 Word 正文", error);
        }
        int length = body.length();
        if (length > 0 && body.charAt(length - 1) == '\n') body.setLength(length - 1);
        return body.toString();
    }

    private static String decodeText(byte[] bytes) throws IOException {
        Charset charset = StandardCharsets.UTF_8;
        if (bytes.length >= 2 && ((bytes[0] == (byte) 0xff && bytes[1] == (byte) 0xfe)
                || (bytes[0] == (byte) 0xfe && bytes[1] == (byte) 0xff))) charset = StandardCharsets.UTF_16;
        String text;
        try {
            text = charset.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException error) {
            text = Charset.forName("GB18030").newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        }
        return text.startsWith("\ufeff") ? text.substring(1) : text;
    }

    private static String leafName(String filename) {
        return filename.substring(Math.max(filename.lastIndexOf('/'), filename.lastIndexOf('\\')) + 1);
    }

    private static String extension(String filename) {
        String leaf = leafName(filename);
        int dot = leaf.lastIndexOf('.');
        return dot < 0 ? "" : leaf.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static boolean isDocument(String type) {
        return switch (type) {
            case "txt", "md", "markdown", "doc", "docx" -> true;
            default -> false;
        };
    }

    private static byte[] readBytes(InputStream input, Budget budget) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        copy(input, output, budget, MAX_FILE);
        return output.toByteArray();
    }

    private static void copy(InputStream input, OutputStream output, Budget budget, int limit) throws IOException {
        byte[] buffer = new byte[8192];
        int total = 0;
        for (int size; (size = input.read(buffer)) != -1; ) {
            total += size;
            if (total > limit) throw new IOException("文件超过单次导入容量");
            budget.use(size);
            output.write(buffer, 0, size);
        }
    }
}
