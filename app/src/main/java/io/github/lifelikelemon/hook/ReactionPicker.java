/*
 * QAuxiliary - An Xposed module for QQ/TIM
 * Copyright (C) 2019-2026 QAuxiliary developers
 * https://github.com/cinit/QAuxiliary
 *
 * This software is an opensource software: you can redistribute it
 * and/or modify it under the terms of the General Public License
 * as published by the Free Software Foundation; either
 * version 3 of the License, or any later version as published
 * by QAuxiliary contributors.
 *
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the General Public License for more details.
 *
 * You should have received a copy of the General Public License
 * along with this software.
 * If not, see
 * <https://github.com/cinit/QAuxiliary/blob/master/LICENSE.md>.
 */

package io.github.lifelikelemon.hook;

import static io.github.qauxv.util.xpcompat.XposedHelpers.*;

import android.app.*;
import android.content.*;
import android.graphics.drawable.Drawable;
import android.icu.lang.*;
import android.text.*;
import android.view.*;
import android.widget.*;

import io.github.qauxv.util.xpcompat.*;

import java.util.*;

final class ReactionPicker {
    static final String UI = "com.tencent.qqnt.aio.menu.emoreply.ui.AIOEmoReply";
    static Class<?> faces;

    // QQ's reaction API takes the decimal Unicode code point, not the gallery index.
    static void sendEmoji(Activity activity, Object record, Item item, boolean add)
            throws Exception {
        ClassLoader loader = record.getClass().getClassLoader();
        Class<?> api = findClass("com.tencent.qqnt.aio.adapter.api.IAIOEmoReplyApi", loader);
        Class<?> callback =
                findClass(
                        "com.tencent.qqnt.kernel.nativeinterface.ISetMsgEmojiLikesCallback",
                        loader);
        Class<?> route = findClass("com.tencent.mobileqq.qroute.QRoute", loader);
        Object service = route.getMethod("api", Class.class).invoke(null, api);
        Context app = activity.getApplicationContext();
        android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        java.util.concurrent.atomic.AtomicBoolean done =
                new java.util.concurrent.atomic.AtomicBoolean();
        Runnable timeout =
                () -> {
                    if (!done.get()) toast(app, "未收到 QQ 回调，请先检查原消息");
                };
        Object listener =
                java.lang.reflect.Proxy.newProxyInstance(
                        callback.getClassLoader(),
                        new Class<?>[] {callback},
                        (proxy, method, args) -> {
                            switch (method.getName()) {
                                case "equals":
                                    return proxy == args[0];
                                case "hashCode":
                                    return System.identityHashCode(proxy);
                                case "toString":
                                    return "EmojiReactionCallback";
                                case "onSetMsgEmojiLikes":
                                    if (!done.compareAndSet(false, true)) return null;
                                    main.removeCallbacks(timeout);
                                    int result = (int) args[0];
                                    String text =
                                            result == 0
                                                    ? (add ? "QQ 已接受回应" : "QQ 已接受取消回应")
                                                    : "QQ 返回错误码 " + result;
                                    main.post(() -> toast(app, item.name + " · " + text));
                                    break;
                            }
                            return null;
                        });
        Class<?> message = findClass("com.tencent.qqnt.kernel.nativeinterface.MsgRecord", loader);
        api.getMethod("setEmojiLikes", message, String.class, int.class, boolean.class, callback)
                .invoke(service, record, Integer.toString(item.id), 2, add, listener);
        if (!done.get()) main.postDelayed(timeout, 12000);
    }

    static boolean reacted(Object record, int id) {
        Object list = getObjectField(record, "emojiLikesList");
        if (list instanceof List)
            for (Object entry : (List<?>) list) {
                if (entry != null
                        && ((Number) callMethod(entry, "getEmojiType")).intValue() == 2
                        && Integer.toString(id).equals(callMethod(entry, "getEmojiId")))
                    return (boolean) callMethod(entry, "getIsClicked");
            }
        return false;
    }

    private static Activity activity(Context context) {
        for (int i = 0; context instanceof ContextWrapper && i < 16; i++) {
            if (context instanceof Activity) return (Activity) context;
            context = ((ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    // Only the native adapter is extended. QQ owns the popup, its anchor and animations.
    private static final Map<Object, Catalog> catalogs =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final String TAG = "io.github.lifelikelemon.hook.cell";
    private static Class<?> info;

    static void install(
            ClassLoader loader, Context context, java.util.function.BooleanSupplier enabled) {
        Class<?> adapter = findClass(UI + "MoreAdapter", loader);

        Class<?> cellHolder = findClass(UI + "MoreAdapter$b", loader);
        info = findClass("com.tencent.mobileqq.emoticonview.SystemAndEmojiEmoticonInfo", loader);
        faces = findClass("com.tencent.mobileqq.emoticon.QQSysFaceUtil", loader);
        findAndHookMethod(
                adapter,
                "onBindViewHolder",
                findClass("androidx.recyclerview.widget.RecyclerView$ViewHolder", loader),
                int.class,
                new XC_MethodHook() {
                    protected void afterHookedMethod(MethodHookParam p) {
                        if (p.hasThrowable()) return;
                        try {
                            Object holder = p.args[0], owner = p.thisObject;
                            Catalog data = catalogs.get(owner);
                            if (cellHolder.isInstance(holder)) {
                                Object[] cells = (Object[]) getObjectField(holder, "r");
                                int start = (int) p.args[1] * cells.length;
                                for (int i = 0; i < cells.length; i++) {
                                    FrameLayout cell = (FrameLayout) cells[i];
                                    View old = cell.findViewWithTag(TAG);
                                    if (old != null) {
                                        cell.removeView(old);
                                        cell.getChildAt(0).setVisibility(View.VISIBLE);
                                    }
                                    if (data == null) continue;
                                    Item x = data.extra.get(start + i);
                                    if (x == null) continue;
                                    TextView t = new TextView(cell.getContext());
                                    t.setTag(TAG);
                                    t.setGravity(Gravity.CENTER);
                                    t.setIncludeFontPadding(false);
                                    t.setTextSize(x.type == 2 ? 24 : 10);
                                    t.setText(x.name);
                                    t.setContentDescription(x.name);
                                    if (x.type == 1) {
                                        Drawable face = drawable(x, t);
                                        if (face != null) {
                                            ImageView image = new ImageView(t.getContext());
                                            image.setTag(TAG);
                                            image.setContentDescription(x.name);
                                            image.setImageDrawable(face);
                                            bindCell(cell, image, owner, data, x);
                                            continue;
                                        }
                                    }
                                    bindCell(cell, t, owner, data, x);
                                }
                            }
                        } catch (Throwable e) {
                            log(e);
                        }
                    }
                });
        findAndHookMethod(
                adapter,
                "n0",
                List.class,
                new XC_MethodHook() {
                    protected void beforeHookedMethod(MethodHookParam p) {
                        Catalog current = catalogs.get(p.thisObject);
                        if (current != null && current.updating) return;
                        catalogs.remove(p.thisObject);
                        if (!enabled.getAsBoolean() || !(p.args[0] instanceof List)) return;
                        try {
                            int columns = getIntField(p.thisObject, "m");
                            if (columns < 1 || columns > 32) return;
                            List<?> initial = (List<?>) p.args[0];
                            if (initial.isEmpty()) return;
                            SharedPreferences preferences = prefs(context);
                            Catalog data = new Catalog();
                            ArrayList<Object> extended = data.extend(initial, columns, preferences);
                            catalogs.put(p.thisObject, data);
                            p.args[0] = extended;
                        } catch (Throwable e) {
                            log(e);
                        }
                    }
                });
        Class<?> recycler = findClass("androidx.recyclerview.widget.RecyclerView", loader);
        findAndHookMethod(
                findClass(UI + "PopupWindow", loader),
                "o",
                new XC_MethodHook() {
                    protected void afterHookedMethod(MethodHookParam p) {
                        if (p.hasThrowable() || !enabled.getAsBoolean()) return;
                        try {
                            PopupWindow window = (PopupWindow) callMethod(p.thisObject, "d");
                            if (!window.isShowing()
                                    || !(window.getContentView() instanceof FrameLayout)) return;
                            FrameLayout root = (FrameLayout) window.getContentView();
                            for (int i = 0; i < root.getChildCount(); i++) {
                                View list = root.getChildAt(i);
                                if (!recycler.isInstance(list)) continue;
                                Object owner = callMethod(list, "getAdapter");
                                if (!adapter.isInstance(owner)) continue;
                                SearchBar.attach(root, list, window, owner);
                                break;
                            }
                        } catch (Throwable e) {
                            log(e);
                        }
                    }
                });
    }

    private static class SearchBar extends LinearLayout {
        final PopupWindow window;
        final Object owner;
        final View list;
        final int previousMargin, originalMode, originalSoftInput;
        final boolean originalFocus;
        final EditText input;
        final TextView clear;
        boolean editing, detached;
        final Runnable filter = () -> apply(true);

        int dp(int n) {
            return Math.round(n * getResources().getDisplayMetrics().density);
        }

        static void attach(FrameLayout root, View list, PopupWindow window, Object owner) {
            for (int i = root.getChildCount() - 1; i >= 0; i--) {
                View child = root.getChildAt(i);
                if (child instanceof SearchBar) {
                    SearchBar old = (SearchBar) child;
                    if (!old.detached && old.owner == owner) return;
                    root.removeViewAt(i);
                }
            }
            SearchBar bar = new SearchBar(list, window, owner);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, bar.dp(46), Gravity.TOP);
            lp.setMargins(bar.dp(10), bar.dp(6), bar.dp(10), 0);
            root.addView(bar, lp);
            bar.margin(bar.previousMargin + bar.dp(54));
        }

        void margin(int top) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) list.getLayoutParams();
            lp.topMargin = top;
            list.setLayoutParams(lp);
        }

        SearchBar(View view, PopupWindow popup, Object adapter) {
            super(view.getContext());
            list = view;
            window = popup;
            owner = adapter;
            originalFocus = window.isFocusable();
            originalMode = window.getInputMethodMode();
            originalSoftInput = window.getSoftInputMode();
            previousMargin = ((FrameLayout.LayoutParams) list.getLayoutParams()).topMargin;
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            boolean night =
                    (getResources().getConfiguration().uiMode
                                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                            == android.content.res.Configuration.UI_MODE_NIGHT_YES;
            int ink = night ? 0xfff1f3f7 : 0xff181c24, sub = night ? 0xffbcc2cf : 0xff626b79;
            android.graphics.drawable.GradientDrawable bg =
                    new android.graphics.drawable.GradientDrawable();
            bg.setCornerRadius(dp(13));
            bg.setColor(night ? 0xff33363d : 0xffeef1f6);
            setBackground(bg);
            ImageView icon = new ImageView(getContext());
            icon.setImageResource(android.R.drawable.ic_menu_search);
            icon.setColorFilter(sub);
            icon.setPadding(dp(9), dp(10), dp(5), dp(10));
            icon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(icon, new LayoutParams(dp(38), -1));
            input = new EditText(getContext());
            input.setSingleLine();
            input.setBackground(null);
            input.setPadding(0, 0, 0, 0);
            input.setTextSize(15);
            input.setTextColor(ink);
            input.setHintTextColor(sub);
            input.setHint("搜索表情、编号或 Emoji");
            input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
            input.setFocusableInTouchMode(false);
            input.setFocusable(false);
            addView(input, new LayoutParams(0, -1, 1));
            clear = new TextView(getContext());
            clear.setGravity(Gravity.CENTER);
            clear.setText("×");
            clear.setTextSize(23);
            clear.setTextColor(sub);
            clear.setContentDescription("清空搜索");
            clear.setVisibility(GONE);
            addView(clear, new LayoutParams(dp(44), -1));
            clear.setOnClickListener(
                    v -> {
                        input.setText("");
                        begin();
                    });
            setOnClickListener(v -> begin());
            input.setOnClickListener(v -> begin());
            input.setOnEditorActionListener(
                    (v, id, event) -> {
                        finishInput();
                        return true;
                    });
            input.addTextChangedListener(
                    new TextWatcher() {
                        public void beforeTextChanged(CharSequence s, int a, int b, int d) {}

                        public void onTextChanged(CharSequence s, int a, int b, int d) {}

                        public void afterTextChanged(Editable s) {
                            clear.setVisibility(s.length() == 0 ? GONE : VISIBLE);
                            removeCallbacks(filter);
                            postDelayed(filter, 55);
                        }
                    });
        }

        void begin() {
            if (detached || !window.isShowing()) return;
            if (!editing) {
                editing = true;
                window.setInputMethodMode(PopupWindow.INPUT_METHOD_NEEDED);
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
                window.setFocusable(true);
                window.update();
                input.setFocusableInTouchMode(true);
            }
            input.requestFocus();
            input.postDelayed(
                    () -> {
                        if (!editing || detached) return;
                        android.view.inputmethod.InputMethodManager ime =
                                getContext()
                                        .getSystemService(
                                                android.view.inputmethod.InputMethodManager.class);
                        if (ime != null) ime.showSoftInput(input, 0);
                    },
                    100);
        }

        void finishInput() {
            if (!editing) return;
            editing = false;
            android.view.inputmethod.InputMethodManager ime =
                    getContext()
                            .getSystemService(android.view.inputmethod.InputMethodManager.class);
            if (ime != null && input.getWindowToken() != null)
                ime.hideSoftInputFromWindow(input.getWindowToken(), 0);
            input.clearFocus();
            input.setFocusable(false);
            window.setFocusable(originalFocus);
            window.setInputMethodMode(originalMode);
            window.setSoftInputMode(originalSoftInput);
            if (window.isShowing() && !detached) window.update();
        }

        void apply(boolean scroll) {
            if (detached || !window.isShowing()) return;
            Catalog data = catalogs.get(owner);
            if (data == null || data.updating) return;
            try {
                if (Boolean.TRUE.equals(callMethod(list, "isComputingLayout"))) {
                    postOnAnimation(filter);
                    return;
                }
                data.updating = true;
                List<Object> result = data.render(input.getText().toString(), prefs(getContext()));
                callMethod(owner, "n0", result);
                if (scroll) callMethod(list, "scrollToPosition", 0);
            } catch (Throwable e) {
                log(e);
            } finally {
                data.updating = false;
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            detached = true;
            removeCallbacks(filter);
            finishInput();
            margin(previousMargin);
            super.onDetachedFromWindow();
        }
    }

    private static Object callback(Object adapter) {
        return getObjectField(getObjectField(adapter, "o"), "a");
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("qauxv_custom_reactions", 0);
    }

    private static Drawable drawable(Item x, View v) {
        try {
            Drawable d = (Drawable) callStaticMethod(faces, "getFaceDrawable", x.code);
            if (d != null && d.getConstantState() != null)
                d = d.getConstantState().newDrawable(v.getResources()).mutate();
            return d;
        } catch (Throwable e) {
            return null;
        }
    }

    private static void bindCell(FrameLayout cell, View view, Object owner, Catalog data, Item x) {
        view.setOnClickListener(v -> open(owner, data, v, x));
        view.setOnLongClickListener(
                v -> {
                    toggle(v.getContext(), x);
                    ViewParent parent = v.getParent();
                    while (parent instanceof ViewGroup) {
                        ViewGroup group = (ViewGroup) parent;
                        for (int j = 0; j < group.getChildCount(); j++) {
                            if (group.getChildAt(j) instanceof SearchBar) {
                                SearchBar bar = (SearchBar) group.getChildAt(j);
                                bar.post(() -> bar.apply(false));
                                return true;
                            }
                        }
                        parent = group.getParent();
                    }
                    return true;
                });
        cell.getChildAt(0).setVisibility(View.INVISIBLE);
        cell.setVisibility(View.VISIBLE);
        int size = Math.round(32 * cell.getResources().getDisplayMetrics().density);
        cell.addView(view, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
    }

    private static LinkedHashSet<String> favorites(Context c) {
        LinkedHashSet<String> stars = new LinkedHashSet<>();
        for (String k : prefs(c).getString("stars", "").split(",")) if (!k.isEmpty()) stars.add(k);
        return stars;
    }

    private static void toggle(Context c, Item x) {
        Set<String> stars = favorites(c);
        boolean add = !stars.remove(x.key);
        if (add) stars.add(x.key);
        prefs(c).edit().putString("stars", TextUtils.join(",", stars)).apply();
        toast(c, add ? "已加入收藏" : "已移除收藏");
    }

    private static void open(Object owner, Catalog data, View view, Item item) {
        try {
            Object cb = callback(owner);
            Activity host = activity((Context) getObjectField(cb, "a"));
            if (host == null) host = activity(view.getContext());
            if (host == null || host.isFinishing() || host.isDestroyed()) return;
            Picker picker = new Picker(host, cb, getObjectField(cb, "b"), data);
            picker.confirm(item);
        } catch (Throwable e) {
            log(e);
            toast(view.getContext(), "打开回应失败");
        }
    }

    static void log(Throwable t) {
        XposedBridge.log("CustomEmojiReaction: " + t.getClass().getName());
    }

    static void toast(Context c, String s) {
        Toast.makeText(c, s, Toast.LENGTH_SHORT).show();
    }

    static boolean valid(int cp) {
        return cp > 0x7f
                && cp <= 0x10ffff
                && UCharacter.hasBinaryProperty(cp, UProperty.EMOJI)
                && !UCharacter.hasBinaryProperty(cp, UProperty.EMOJI_MODIFIER)
                && !(cp >= 0x1f1e6 && cp <= 0x1f1ff);
    }

    static class Item {
        int type, id, code;
        String name, key;

        Item(int t, int i, int c, String n) {
            type = t;
            id = i;
            code = c;
            name = n;
            key = t + "-" + i;
        }
    }

    static final class Catalog {
        final Set<Integer> mapped = new LinkedHashSet<>();
        final List<Item> qq = new ArrayList<>(), unicode = new ArrayList<>();
        final Map<Integer, Item> extra = new HashMap<>();
        Object blank;
        int columns;

        List<?> original;
        boolean updating;
        int insertAt;
        final List<Item> additional = new ArrayList<>();
        final Map<String, Item> index = new HashMap<>();

        ArrayList<Object> extend(List<?> nativeItems, int count, SharedPreferences preferences) {
            columns = count;
            load();
            original = new ArrayList<>(nativeItems);
            blank = newInstance(info, 7, 2, -1, "", false);
            String recent = (String) getStaticObjectField(info, "TITLE_OFTEN");
            Set<Integer> existing = new HashSet<>();
            boolean found = false;
            for (int i = 0; i < original.size(); i++) {
                Object obj = original.get(i);
                if (!info.isInstance(obj)) continue;
                int type = getIntField(obj, "emotionType");
                if (type == 1) existing.add(getIntField(obj, "code"));
                if (type != 3 || i % columns != 0) continue;
                if (found) {
                    insertAt = i;
                    found = false;
                    continue;
                }
                String title = (String) getObjectField(obj, "title");
                if (title != null
                        && (title.equals(recent)
                                || title.contains("最近使用")
                                || title.contains("最近回应"))) found = true;
            }
            if (found) insertAt = original.size();
            for (Item x : qq) {
                index.put(x.key, x);
                if (!existing.contains(x.code)) additional.add(x);
            }
            for (Item x : unicode) index.put(x.key, x);
            return render("", preferences);
        }

        ArrayList<Object> render(String text, SharedPreferences preferences) {
            extra.clear();
            ArrayList<Object> out = new ArrayList<>();
            String s = text.trim().replace("\uFE0F", "");
            if (!s.isEmpty()) {
                List<Item> results = new ArrayList<>();
                if (valid(s.codePointAt(0))) {
                    if (s.codePointCount(0, s.length()) == 1) {
                        int cp = s.codePointAt(0);
                        results.add(new Item(2, cp, cp, s));
                    }
                } else {
                    String hex = s.replaceFirst("(?i)^U\\+", "");
                    for (Item x : qq)
                        if (x.name.contains(s) || Integer.toString(x.id).equals(s)) results.add(x);
                    for (Item x : unicode)
                        if (Integer.toHexString(x.id).equalsIgnoreCase(hex)
                                || Integer.toString(x.id).equals(s)) results.add(x);
                }
                if (results.isEmpty()) header(out, "没有匹配的表情");
                else group(out, "搜索结果 · " + results.size(), results);
                return out;
            }
            out.addAll(original.subList(0, insertAt));
            pad(out);
            List<Item> saved = new ArrayList<>();
            for (String key : preferences.getString("stars", "").split(","))
                if (index.containsKey(key)) saved.add(index.get(key));
            Collections.reverse(saved);
            if (saved.isEmpty()) header(out, "我的收藏 · 长按扩展表情收藏");
            else group(out, "我的收藏", saved);
            out.addAll(original.subList(insertAt, original.size()));
            pad(out);
            group(out, "更多 QQ 表情", additional);
            group(out, "全部 Emoji", unicode);
            return out;
        }

        void header(List<Object> out, String name) {
            out.add(newInstance(info, 7, 3, -1, name, false));
            pad(out);
        }

        void pad(List<Object> out) {
            while (out.size() % columns != 0) out.add(blank);
        }

        void group(List<Object> out, String name, List<Item> items) {
            if (items.isEmpty()) return;
            header(out, name);
            for (Item item : items) {
                extra.put(out.size(), item);
                out.add(blank);
            }
            pad(out);
        }

        void load() {
            LinkedHashSet<Integer> ids = new LinkedHashSet<>();
            for (String method : new String[] {"getOrderList", "getFullFaceCodeList"}) {
                try {
                    for (Object o : (List<?>) callStaticMethod(faces, method))
                        if (o instanceof Integer) ids.add((Integer) o);
                } catch (Throwable e) {
                    log(e);
                }
            }
            for (int code : ids)
                try {
                    if (code < 0 || !(Boolean) callStaticMethod(faces, "isValidFaceId", code))
                        continue;
                    int id = (int) callStaticMethod(faces, "convertToServer", code);
                    if (id < 0 || (int) callStaticMethod(faces, "convertToLocal", id) != code)
                        continue;
                    String s = (String) callStaticMethod(faces, "getFaceDescription", code);
                    qq.add(new Item(1, id, code, s == null ? "" : s.replaceFirst("^/", "")));
                } catch (Throwable ignored) {
                }
            try {
                Class<?> constants =
                        findClass(
                                "com.tencent.mobileqq.text.EmotcationConstants",
                                faces.getClassLoader());
                int[] table = (int[]) getStaticObjectField(constants, "EMOJI_CODES");
                int count = getStaticIntField(constants, "VALID_EMOJI_COUNT");
                for (int i = 0; i < Math.min(count, table.length); i++) {
                    int cp = table[i];
                    if (valid(cp) && mapped.add(cp))
                        unicode.add(new Item(2, cp, cp, new String(Character.toChars(cp))));
                }
            } catch (Throwable e) {
                log(e);
            }
            for (int[] range :
                    new int[][] {
                        {0x1f600, 0x1f64f},
                        {0x1f900, 0x1faff},
                        {0x1f000, 0x1f5ff},
                        {0x1f650, 0x1f8ff},
                        {0x80, 0x32ff}
                    })
                for (int i = range[0]; i <= range[1]; i++)
                    if (valid(i) && !mapped.contains(i))
                        unicode.add(new Item(2, i, i, new String(Character.toChars(i))));
        }
    }

    static class Picker {
        final Activity c;
        final Object callback, record;
        final Set<Integer> mapped;

        Picker(Activity activity, Object cb, Object message, Catalog catalog) {
            c = activity;
            callback = cb;
            record = message;

            mapped = catalog.mapped;
        }

        void confirm(Item x) {
            String label =
                    x.type == 1
                            ? "QQ " + x.name + "  #" + x.id
                            : x.name + "  U+" + Integer.toHexString(x.id).toUpperCase(Locale.ROOT);
            boolean remove;
            try {
                remove = x.type == 2 && reacted(record, x.id);
            } catch (Throwable error) {
                log(error);
                toast(c, "读取回应状态失败");
                return;
            }
            if (x.type == 2 && !mapped.contains(x.id)) label += "\n试用表情，QQ 可能不支持或不显示。";
            new AlertDialog.Builder(c)
                    .setTitle(remove ? "取消这个回应？" : "用这个表情回应？")
                    .setMessage(label + "\n再次回应同一表情可能取消已有回应。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton(
                            remove ? "取消回应" : "回应",
                            (d, w) -> {
                                try {
                                    if (c.isDestroyed() || c.isFinishing())
                                        throw new IllegalStateException();
                                    if (x.type == 2) {
                                        if (reacted(record, x.id) != remove) {
                                            toast(c, "回应状态已变化，请重新选择");
                                            return;
                                        }
                                        sendEmoji(c, record, x, !remove);
                                    } else {
                                        callMethod(callback, "a", x.type, x.code);
                                    }

                                    if (x.type == 2) {
                                        Object popup = getObjectField(callback, "c");
                                        if (popup != null
                                                && getObjectField(callback, "b") == record)
                                            callMethod(popup, "b");
                                    }
                                } catch (Throwable e) {
                                    log(e);
                                    toast(c, "本地调用异常 · " + e.getClass().getSimpleName());
                                }
                            })
                    .show();
        }
    }
}
