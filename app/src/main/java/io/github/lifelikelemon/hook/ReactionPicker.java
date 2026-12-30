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

    static void install(ClassLoader loader, java.util.function.BooleanSupplier enabled) {
        Class<?> adapter = findClass(UI + "MoreAdapter", loader);
        Class<?> titleHolder = findClass(UI + "MoreAdapter$d", loader);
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
                            if (titleHolder.isInstance(holder)) {
                                TextView title = (TextView) getObjectField(holder, "p");
                                if (title.getTag(0x7e0123fa) != null) {
                                    title.setOnClickListener(null);
                                    title.setClickable(false);
                                    title.setTag(0x7e0123fa, null);
                                }
                                if (data != null) {
                                    title.setTag(0x7e0123fa, Boolean.TRUE);
                                    title.setText(title.getText() + "    ·    搜索");
                                    title.setOnClickListener(v -> open(owner, data, v, null));
                                }
                            } else if (cellHolder.isInstance(holder)) {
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
                        catalogs.remove(p.thisObject);
                        if (!enabled.getAsBoolean() || !(p.args[0] instanceof List)) return;
                        try {
                            int columns = getIntField(p.thisObject, "m");
                            if (columns < 1 || columns > 32) return;
                            List<?> initial = (List<?>) p.args[0];
                            if (initial.isEmpty()) return;
                            SharedPreferences preferences = null;
                            try {
                                Object cb = callback(p.thisObject);
                                preferences = prefs((Context) getObjectField(cb, "a"));
                            } catch (Throwable ignored) {
                                // The first dataset may arrive before the selection callback.
                            }
                            Catalog data = new Catalog();
                            ArrayList<Object> extended = data.extend(initial, columns, preferences);
                            catalogs.put(p.thisObject, data);
                            p.args[0] = extended;
                        } catch (Throwable e) {
                            log(e);
                        }
                    }
                });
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
            if (item == null) picker.search();
            else picker.confirm(item);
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

        ArrayList<Object> extend(List<?> nativeItems, int count, SharedPreferences prefs) {
            columns = count;
            load();
            ArrayList<Object> out = new ArrayList<>(nativeItems);
            blank = newInstance(info, 7, 2, -1, "", false);
            pad(out);
            Map<String, Item> index = new HashMap<>();
            for (Item x : qq) index.put(x.key, x);
            for (Item x : unicode) index.put(x.key, x);
            List<Item> saved = new ArrayList<>();
            if (prefs != null)
                for (String key : prefs.getString("stars", "").split(","))
                    if (index.containsKey(key)) saved.add(index.get(key));
            Collections.reverse(saved);
            group(out, "我的收藏", saved);
            Set<Integer> existing = new HashSet<>();
            for (Object obj : nativeItems)
                if (info.isInstance(obj) && getIntField(obj, "emotionType") == 1)
                    existing.add(getIntField(obj, "code"));
            List<Item> other = new ArrayList<>();
            for (Item x : qq) if (!existing.contains(x.code)) other.add(x);
            group(out, "更多 QQ 表情", other);
            group(out, "全部 Emoji", unicode);
            return out;
        }

        void pad(List<Object> out) {
            while (out.size() % columns != 0) out.add(blank);
        }

        void group(List<Object> out, String name, List<Item> items) {
            if (items.isEmpty()) return;
            out.add(newInstance(info, 7, 3, -1, name, false));
            pad(out);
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

    static class Picker extends BaseAdapter {
        final Activity c;
        final Object callback, record;
        final Catalog data;
        final List<Item> rows = new ArrayList<>();
        final Set<Integer> mapped;
        AlertDialog dialog;
        EditText query;
        TextView status;
        GridView grid;

        Picker(Activity activity, Object cb, Object message, Catalog catalog) {
            c = activity;
            callback = cb;
            record = message;
            data = catalog;
            mapped = data.mapped;
        }

        int dp(int n) {
            return Math.round(n * c.getResources().getDisplayMetrics().density);
        }

        void search() {
            LinearLayout box = new LinearLayout(c);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(16), dp(10), dp(16), 0);
            query = new EditText(c);
            query.setTextSize(15);
            query.setSingleLine();
            query.setHint("表情名称、编号或粘贴 Emoji");
            query.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
            box.addView(query, new LinearLayout.LayoutParams(-1, dp(48)));
            status = new TextView(c);
            status.setTextSize(12);
            status.setPadding(dp(5), dp(4), 0, dp(6));
            box.addView(status);
            grid = new GridView(c);
            grid.setNumColumns(GridView.AUTO_FIT);
            grid.setColumnWidth(dp(48));
            grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
            grid.setAdapter(this);
            grid.setOnItemClickListener(
                    (p, v, i, id) -> {
                        if (i >= 0 && i < rows.size()) confirm(rows.get(i));
                    });
            grid.setOnItemLongClickListener(
                    (p, v, i, id) -> {
                        if (i >= 0 && i < rows.size()) {
                            toggle(c, rows.get(i));
                            refresh();
                        }
                        return true;
                    });
            box.addView(
                    grid,
                    new LinearLayout.LayoutParams(
                            -1,
                            Math.min(
                                    dp(208),
                                    c.getResources().getDisplayMetrics().heightPixels / 4)));
            query.addTextChangedListener(
                    new TextWatcher() {
                        public void beforeTextChanged(CharSequence s, int a, int b, int d) {}

                        public void onTextChanged(CharSequence s, int a, int b, int d) {}

                        public void afterTextChanged(Editable s) {
                            refresh();
                            grid.setSelection(0);
                        }
                    });
            refresh();
            dialog = new AlertDialog.Builder(c).setView(box).setNegativeButton("关闭", null).create();
            Window w = dialog.getWindow();
            w.clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
            w.setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                            | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            query.requestFocus();
            dialog.show();
        }

        void refresh() {
            rows.clear();
            String s = query.getText().toString().trim().replace("\uFE0F", "");
            if (!s.isEmpty() && valid(s.codePointAt(0))) {
                if (s.codePointCount(0, s.length()) == 1) {
                    int cp = s.codePointAt(0);
                    rows.add(new Item(2, cp, cp, s));
                }
            } else {
                String hex = s.replaceFirst("(?i)^U\\+", "");
                for (Item x : data.qq)
                    if (x.name.contains(s) || Integer.toString(x.id).equals(s)) rows.add(x);
                for (Item x : data.unicode)
                    if (s.isEmpty()
                            || Integer.toHexString(x.id).equalsIgnoreCase(hex)
                            || Integer.toString(x.id).equals(s)) rows.add(x);
            }
            if (s.isEmpty()) {
                List<String> keys = new ArrayList<>(favorites(c));
                if (!keys.isEmpty())
                    rows.sort((a, b) -> Integer.compare(keys.indexOf(b.key), keys.indexOf(a.key)));
            }
            status.setText(
                    rows.isEmpty()
                            ? "没有匹配的表情"
                            : s.isEmpty() ? "收藏优先 · 长按表情可收藏或移除" : "搜索结果 · " + rows.size());
            notifyDataSetChanged();
        }

        public int getCount() {
            return rows.size();
        }

        public Object getItem(int i) {
            return rows.get(i);
        }

        public long getItemId(int i) {
            return i;
        }

        public View getView(int i, View old, ViewGroup parent) {
            Item x = rows.get(i);
            TextView t = old instanceof TextView ? (TextView) old : new TextView(c);
            t.setGravity(Gravity.CENTER);
            t.setHeight(dp(50));
            t.setMaxLines(2);
            t.setTextSize(x.type == 1 ? 11 : 25);
            t.setContentDescription(x.name);
            Drawable face = x.type == 1 ? drawable(x, t) : null;
            if (face != null) face.setBounds(0, 0, dp(30), dp(30));
            t.setText(face != null ? "" : x.name);
            t.setPadding(0, face == null ? 0 : dp(9), 0, 0);
            t.setGravity(face == null ? Gravity.CENTER : Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            t.setCompoundDrawables(null, face, null, null);
            return t;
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
            AlertDialog confirmation =
                    new AlertDialog.Builder(c)
                            .setTitle(remove ? "取消这个回应？" : "用这个表情回应？")
                            .setMessage(label + "\n再次回应同一表情可能取消已有回应。")
                            .setNegativeButton("取消", null)
                            .setPositiveButton(
                                    remove ? "取消回应" : "回应",
                                    (d, w) -> {
                                        try {
                                            if ((dialog != null && !dialog.isShowing())
                                                    || c.isDestroyed()
                                                    || c.isFinishing())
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
                                            if (dialog != null) dialog.dismiss();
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
            if (dialog != null)
                dialog.setOnDismissListener(
                        ignored -> {
                            if (confirmation.isShowing()) confirmation.dismiss();
                        });
        }
    }
}
