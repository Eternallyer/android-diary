package com.androiddiary.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.SQLException;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final int PAPER = 0xfff8f5ee;
    private static final int CARD = 0xfffffdf8;
    private static final int INK = 0xff23362b;
    private static final int MUTED = 0xff5a665e;
    private static final int GREEN = 0xff3c5d4b;
    private static final int PALE_GREEN = 0xffe6ede1;
    private static final int BORDER = 0xffe2e5da;
    private static final int RED = 0xff963d35;
    private static final int MATCH = LinearLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("yyyy年M月d日  EEEE", Locale.SIMPLIFIED_CHINESE);
    private static final String[] MOODS = {"", "开心", "平静", "疲惫", "低落"};

    private DiaryStore store;
    private DiaryFiles files;
    private LinearLayout root;
    private LinearLayout entries;
    private ScrollView homeScroll;
    private String keyword = "";
    private int listScroll;
    private DiaryStore.Entry activeEntry;
    private EditText titleInput;
    private EditText bodyInput;
    private Button moodButton;
    private String mood;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new DiaryStore(this);
        files = new DiaryFiles(this, () -> {
            keyword = "";
            listScroll = 0;
            showHome();
        }, state);
        if (state != null) {
            keyword = state.getString("keyword", "");
            listScroll = state.getInt("listScroll");
            if (state.getBoolean("editing")) {
                long id = state.getLong("entryId");
                DiaryStore.Entry original = id == 0
                        ? new DiaryStore.Entry(0, "", "", "", state.getLong("createdAt"))
                        : store.find(id);
                if (original != null) {
                    showEditor(original);
                    titleInput.setText(state.getString("title", ""));
                    bodyInput.setText(state.getString("body", ""));
                    mood = state.getString("mood", "");
                    updateMood();
                    return;
                }
            }
        }
        showHome();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        files.saveState(state);
        state.putString("keyword", keyword);
        state.putInt("listScroll", activeEntry == null ? homeScroll.getScrollY() : listScroll);
        if (activeEntry != null) {
            state.putBoolean("editing", true);
            state.putLong("entryId", activeEntry.id());
            state.putLong("createdAt", activeEntry.createdAt());
            state.putString("title", titleInput.getText().toString());
            state.putString("body", bodyInput.getText().toString());
            state.putString("mood", mood);
        }
    }

    @Override
    protected void onDestroy() {
        files.close();
        store.close();
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        files.receive(requestCode, resultCode, data);
    }

    private void showHome() {
        activeEntry = null;
        setScreen();

        LinearLayout heading = column();
        heading.setPadding(dp(24), dp(22), dp(24), dp(12));
        root.addView(heading);
        heading.addView(label(formatDate(System.currentTimeMillis()), 13, GREEN, false));
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(titleRow);
        TextView title = label("一页日记", 34, INK, true);
        markHeading(title);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, WRAP, 1));
        titleRow.addView(button("日记文件", PALE_GREEN, GREEN, files::showOptions));

        EditText search = field("搜索标题或正文", 16, true, 120);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setText(keyword);
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        searchParams.topMargin = dp(16);
        heading.addView(search, searchParams);
        search.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            dismissKeyboard();
            return true;
        });

        homeScroll = new ScrollView(this);
        root.addView(homeScroll, new LinearLayout.LayoutParams(MATCH, 0, 1));
        entries = column();
        entries.setPadding(dp(24), dp(2), dp(24), dp(16));
        homeScroll.addView(entries);
        refreshEntries();
        homeScroll.post(() -> homeScroll.scrollTo(0, listScroll));

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                keyword = text.toString();
                listScroll = 0;
                homeScroll.scrollTo(0, 0);
                refreshEntries();
            }
            @Override public void afterTextChanged(Editable text) {}
        });

        LinearLayout footer = column();
        footer.setPadding(dp(24), dp(10), dp(24), dp(14));
        root.addView(footer);
        footer.addView(button("＋ 写日记", GREEN, Color.WHITE, () -> {
            keyword = "";
            listScroll = 0;
            showEditor(new DiaryStore.Entry(0, "", "", "", System.currentTimeMillis()));
        }), new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private void refreshEntries() {
        entries.removeAllViews();
        if (!keyword.trim().isEmpty()) {
            Button clear = button("清除搜索", PALE_GREEN, GREEN, () -> {
                keyword = "";
                listScroll = 0;
                dismissKeyboard();
                showHome();
            });
            entries.addView(clear);
        }

        List<DiaryStore.Entry> found;
        try {
            found = store.list(keyword.trim());
        } catch (SQLException error) {
            entries.addView(label("读取失败，请重新打开应用。", 16, RED, false));
            return;
        }

        if (found.isEmpty()) {
            LinearLayout empty = column();
            empty.setBackground(surface(CARD, 22, BORDER));
            empty.setPadding(dp(20), dp(28), dp(20), dp(28));
            empty.setGravity(Gravity.CENTER);
            TextView emptyTitle = label(keyword.trim().isEmpty() ? "还没有日记" : "没有找到日记", 20, INK, true);
            empty.addView(emptyTitle);
            if (keyword.trim().isEmpty()) {
                TextView hint = label("点下方的「写日记」，记录今天。", 14, MUTED, false);
                hint.setGravity(Gravity.CENTER);
                hint.setPadding(0, dp(8), 0, 0);
                empty.addView(hint);
            }
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
            params.topMargin = dp(8);
            entries.addView(empty, params);
            return;
        }

        TextView count = label("共 " + found.size() + " 篇", 13, GREEN, false);
        count.setPadding(dp(2), dp(8), 0, dp(12));
        entries.addView(count);
        for (DiaryStore.Entry entry : found) {
            addEntryCard(entry);
        }
    }

    private void addEntryCard(DiaryStore.Entry entry) {
        LinearLayout card = column();
        card.setBackground(ripple(CARD, 18, BORDER));
        card.setPadding(dp(16), dp(14), dp(16), dp(16));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.bottomMargin = dp(10);
        entries.addView(card, params);

        String metadata = formatDate(entry.createdAt());
        if (!entry.mood().isEmpty()) metadata += "  ·  " + entry.mood();
        card.addView(label(metadata, 12, GREEN, false));
        TextView name = label(entry.title().isEmpty() ? "无标题" : entry.title(), 21, INK, true);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setPadding(0, dp(5), 0, 0);
        card.addView(name);
        if (!entry.body().isEmpty()) {
            TextView excerpt = label(entry.body(), 15, MUTED, false);
            excerpt.setMaxLines(2);
            excerpt.setEllipsize(TextUtils.TruncateAt.END);
            excerpt.setPadding(0, dp(5), 0, 0);
            card.addView(excerpt);
        }
        card.setFocusable(true);
        card.setOnClickListener(view -> {
            listScroll = homeScroll.getScrollY();
            showEditor(entry);
        });
    }

    private void showEditor(DiaryStore.Entry entry) {
        dismissKeyboard();
        activeEntry = entry;
        mood = entry.mood();
        setScreen();
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(16), dp(8), dp(16), dp(6));
        root.addView(toolbar);
        toolbar.addView(button("‹ 返回", PAPER, GREEN, this::leaveEditor));
        TextView heading = label(entry.id() == 0 ? "写日记" : "编辑日记", 18, INK, true);
        heading.setGravity(Gravity.CENTER);
        markHeading(heading);
        toolbar.addView(heading, new LinearLayout.LayoutParams(0, WRAP, 1));
        toolbar.addView(button("保存", GREEN, Color.WHITE, this::saveEntry));

        ScrollView scroll = new ScrollView(this);
        root.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1));
        LinearLayout page = column();
        page.setPadding(dp(24), dp(12), dp(24), dp(20));
        scroll.addView(page);

        TextView date = label(formatDate(entry.createdAt()), 14, GREEN, false);
        date.setPadding(0, 0, 0, dp(10));
        page.addView(date);
        moodButton = button("", PALE_GREEN, GREEN, this::chooseMood);
        page.addView(moodButton);
        updateMood();

        titleInput = field("标题（可选）", 23, true, DiaryArchive.TITLE_LIMIT);
        titleInput.setTypeface(Typeface.SERIF, Typeface.BOLD);
        titleInput.setText(entry.title());
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        titleParams.topMargin = dp(16);
        titleParams.bottomMargin = dp(10);
        page.addView(titleInput, titleParams);

        bodyInput = field("写下今天发生的事……", 17, false, DiaryArchive.BODY_LIMIT);
        bodyInput.setMinHeight(dp(220));
        bodyInput.setLineSpacing(dp(4), 1f);
        bodyInput.setText(entry.body());
        titleInput.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        titleInput.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_NEXT) return false;
            bodyInput.requestFocus();
            return true;
        });
        page.addView(bodyInput, new LinearLayout.LayoutParams(MATCH, WRAP));

        if (entry.id() != 0) {
            LinearLayout.LayoutParams deleteParams = new LinearLayout.LayoutParams(WRAP, WRAP);
            deleteParams.topMargin = dp(12);
            page.addView(button("删除日记", PAPER, RED, this::confirmDelete), deleteParams);
        }
    }

    private void chooseMood() {
        String[] options = MOODS.clone();
        options[0] = "不记录";
        int checked = java.util.Arrays.asList(MOODS).indexOf(mood);
        new AlertDialog.Builder(this)
                .setTitle("今天的心情")
                .setSingleChoiceItems(options, checked, (dialog, which) -> {
                    mood = MOODS[which];
                    updateMood();
                    dialog.dismiss();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void updateMood() {
        moodButton.setText(mood.isEmpty() ? "＋ 记录心情" : "心情 · " + mood);
    }

    private void saveEntry() {
        String title = titleInput.getText().toString().trim();
        String body = bodyInput.getText().toString();
        if (title.isEmpty() && body.codePoints().allMatch(Character::isWhitespace)) {
            toast("请填写标题或正文");
            return;
        }
        try {
            store.save(new DiaryStore.Entry(activeEntry.id(), title, body, mood, activeEntry.createdAt()));
            dismissKeyboard();
            showHome();
            toast("日记已保存");
        } catch (SQLException error) {
            toast("保存失败，请重试");
        }
    }

    private void confirmDelete() {
        new AlertDialog.Builder(this)
                .setTitle("删除这篇日记？")
                .setMessage("删除后无法恢复。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (dialog, which) -> {
                    try {
                        store.delete(activeEntry.id());
                        dismissKeyboard();
                        showHome();
                        toast("日记已删除");
                    } catch (SQLException error) {
                        toast("删除失败，请重试");
                    }
                })
                .show();
    }

    private void leaveEditor() {
        boolean changed = !activeEntry.title().contentEquals(titleInput.getText())
                || !activeEntry.body().contentEquals(bodyInput.getText())
                || !activeEntry.mood().equals(mood);
        if (!changed) {
            dismissKeyboard();
            showHome();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("日记尚未保存")
                .setNegativeButton("继续写", null)
                .setNeutralButton("放弃修改", (dialog, which) -> {
                    dismissKeyboard();
                    showHome();
                })
                .setPositiveButton("保存", (dialog, which) -> saveEntry())
                .show();
    }

    @Override
    public void onBackPressed() {
        if (activeEntry != null) {
            leaveEditor();
        } else if (!keyword.isEmpty()) {
            keyword = "";
            listScroll = 0;
            showHome();
        } else {
            super.onBackPressed();
        }
    }

    private void setScreen() {
        root = column();
        root.setBackgroundColor(PAPER);
        root.setFocusableInTouchMode(true);
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                var edges = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                int bottom = Math.max(edges.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom);
                view.setPadding(edges.left, edges.top, edges.right, bottom);
                return insets;
            });
        }
        setContentView(root);
        root.requestFocus();
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private TextView label(String value, int size, int color, boolean heading) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        if (heading) text.setTypeface(Typeface.SERIF, Typeface.BOLD);
        return text;
    }

    private void markHeading(TextView view) {
        if (Build.VERSION.SDK_INT >= 28) view.setAccessibilityHeading(true);
    }

    private EditText field(String hint, int size, boolean singleLine, int limit) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setHintTextColor(MUTED);
        input.setTextSize(size);
        input.setTextColor(INK);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | (singleLine ? 0 : InputType.TYPE_TEXT_FLAG_MULTI_LINE));
        if (singleLine) input.setSingleLine();
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setBackground(surface(CARD, 16, BORDER));
        input.setPadding(dp(14), dp(12), dp(14), dp(12));
        input.setMinHeight(dp(48));
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        return input;
    }

    private Button button(String copy, int background, int foreground, Runnable action) {
        Button button = new Button(this);
        button.setText(copy);
        button.setTextSize(15);
        button.setTextColor(foreground);
        button.setAllCaps(false);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setMinWidth(dp(64));
        button.setMinimumWidth(dp(64));
        button.setPadding(dp(14), dp(8), dp(14), dp(8));
        button.setBackground(ripple(background, 15, background));
        button.setStateListAnimator(null);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    private GradientDrawable surface(int color, int rounding, int stroke) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(rounding));
        drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private RippleDrawable ripple(int color, int rounding, int stroke) {
        return new RippleDrawable(ColorStateList.valueOf(0x22637e6b), surface(color, rounding, stroke), null);
    }

    private String formatDate(long time) {
        return Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).format(DATE);
    }

    private void dismissKeyboard() {
        View focus = getCurrentFocus();
        if (focus != null) {
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(focus.getWindowToken(), 0);
            focus.clearFocus();
        }
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
