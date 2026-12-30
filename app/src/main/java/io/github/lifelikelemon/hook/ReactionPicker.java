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

    // QQ may call dismiss() even if its own expandable view was never initialized.
    // Keep the marker after closing until the same host panel next opens.
    private static final Map<Object, java.lang.ref.WeakReference<Dialog>> replacements =
            new WeakHashMap<>();

    static void install(ClassLoader loader, java.util.function.BooleanSupplier enabled) {
        Class<?> panel = findClass(UI + "MorePanel", loader);
        Class<?> cb = findClass(UI + "MorePanel$b", loader);
        faces = findClass("com.tencent.mobileqq.emoticon.QQSysFaceUtil", loader);
        findAndHookMethod(
                panel,
                "isShowing",
                new XC_MethodHook() {
                    protected void beforeHookedMethod(MethodHookParam p) {
                        java.lang.ref.WeakReference<Dialog> ref = replacements.get(p.thisObject);
                        if (ref == null) return;
                        Dialog current = ref.get();
                        p.setResult(current != null && current.isShowing());
                    }
                });
        findAndHookMethod(
                panel,
                "dismiss",
                new XC_MethodHook() {
                    protected void beforeHookedMethod(MethodHookParam p) {
                        java.lang.ref.WeakReference<Dialog> ref = replacements.get(p.thisObject);
                        if (ref == null) return;
                        p.setResult(null);
                        Dialog current = ref.get();
                        if (current != null && current.isShowing()) current.dismiss();
                    }
                });
        findAndHookMethod(
                panel,
                "a",
                Context.class,
                findClass("com.tencent.qqnt.kernel.nativeinterface.MsgRecord", loader),
                View.class,
                View.class,
                String.class,
                findClass("com.tencent.qqnt.aio.adapter.api.IAIOEmoReplyMorePanel$Source", loader),
                int.class,
                findClass("com.tencent.qqnt.aio.emoreply.j", loader),
                new XC_MethodHook() {
                    protected void beforeHookedMethod(MethodHookParam p) {
                        java.lang.ref.WeakReference<Dialog> old = replacements.remove(p.thisObject);
                        Dialog previous = old == null ? null : old.get();
                        if (previous != null && previous.isShowing()) previous.dismiss();
                        if (!enabled.getAsBoolean()
                                || android.os.Looper.myLooper()
                                        != android.os.Looper.getMainLooper()) return;
                        Picker picker = null;
                        try {
                            Activity host = activity((Context) p.args[0]);
                            for (int i = 2; host == null && i <= 3; i++) {
                                if (p.args[i] instanceof View)
                                    host = activity(((View) p.args[i]).getContext());
                            }
                            Object record = p.args[1];
                            if (host == null
                                    || host.isFinishing()
                                    || host.isDestroyed()
                                    || record == null) return;
                            Object callback = newInstance(cb, host, record, null, p.args[7]);
                            picker = new Picker(host, callback, record);
                            picker.show();
                            if (!picker.dialog.isShowing()) return;
                            replacements.put(
                                    p.thisObject, new java.lang.ref.WeakReference<>(picker.dialog));
                            p.setResult(null);
                        } catch (Throwable e) {
                            if (picker != null
                                    && picker.dialog != null
                                    && picker.dialog.isShowing()) picker.dialog.dismiss();
                            log(e);
                        }
                    }
                });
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

    static class Picker extends BaseAdapter {
        final Object callback, record;
        final Set<Integer> mapped = new LinkedHashSet<>();
        CheckBox experimental;
        final Activity c;
        final SharedPreferences prefs;
        final ArrayList<Item> qq = new ArrayList<>(),
                unicode = new ArrayList<>(),
                rows = new ArrayList<>();
        final LinkedHashSet<String> stars = new LinkedHashSet<>();
        int tab;
        EditText query;
        TextView status;
        Dialog dialog;
        TextView[] buttons = new TextView[3];
        private int surface, inset, ink, muted, accent, selection;
        private TextView clear;
        private GridView grid;

        private android.graphics.drawable.GradientDrawable background(int color, int radius) {
            android.graphics.drawable.GradientDrawable shape =
                    new android.graphics.drawable.GradientDrawable();
            shape.setColor(color);
            shape.setCornerRadius(dp(radius));
            return shape;
        }

        private TextView text(String value, int size, int color) {
            TextView t = new TextView(c);
            t.setText(value);
            t.setTextSize(size);
            t.setTextColor(color);
            t.setGravity(Gravity.CENTER);
            t.setIncludeFontPadding(false);
            return t;
        }

        private void colors() {
            boolean dark =
                    (c.getResources().getConfiguration().uiMode
                                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                            == android.content.res.Configuration.UI_MODE_NIGHT_YES;
            surface = dark ? 0xff191b20 : 0xffffffff;
            inset = dark ? 0xff282b32 : 0xfff2f4f7;
            ink = dark ? 0xfff1f3f7 : 0xff161922;
            muted = dark ? 0xffadb3c0 : 0xff626c7b;
            accent = dark ? 0xff6fc9ff : 0xff006db8;
            selection = dark ? 0xff153a54 : 0xffe4f3ff;
        }

        Picker(Activity activity, Object cb, Object record) {
            this.record = record;
            callback = cb;
            c = activity;
            prefs = c.getSharedPreferences("qauxv_custom_reactions", 0);
            for (String k : prefs.getString("stars", "").split(",")) if (!k.isEmpty()) stars.add(k);
            if (!stars.isEmpty()) tab = 2;
        }

        int dp(int n) {
            return Math.round(n * c.getResources().getDisplayMetrics().density);
        }

        void show() {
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
            colors();
            dialog = new Dialog(c, android.R.style.Theme_Material_Light_Dialog_NoActionBar);
            dialog.setCanceledOnTouchOutside(true);
            Window window = dialog.getWindow();
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
            window.setGravity(Gravity.BOTTOM);
            window.setDimAmount(0.30f);
            window.setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                            | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            LinearLayout box = new LinearLayout(c);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(12), dp(8), dp(12), dp(10));
            android.graphics.drawable.GradientDrawable panel = background(surface, 0);
            float r = dp(22);
            panel.setCornerRadii(new float[] {r, r, r, r, 0, 0, 0, 0});
            box.setBackground(panel);
            LinearLayout tabs = new LinearLayout(c);
            tabs.setGravity(Gravity.CENTER_VERTICAL);
            box.addView(tabs, new LinearLayout.LayoutParams(-1, dp(48)));
            for (int i = 0; i < 3; i++) {
                final int index = i;
                TextView b = buttons[i] = text(new String[] {"QQ 表情", "Emoji", "收藏"}[i], 15, muted);
                tabs.addView(b, new LinearLayout.LayoutParams(0, dp(40), 1));
                b.setOnClickListener(
                        v -> {
                            tab = index;
                            query.setText("");
                            grid.setSelection(0);
                        });
            }
            TextView close = text("×", 25, muted);
            close.setContentDescription("关闭自选回应");
            close.setOnClickListener(v -> dialog.dismiss());
            tabs.addView(close, new LinearLayout.LayoutParams(dp(48), dp(48)));
            LinearLayout search = new LinearLayout(c);
            search.setGravity(Gravity.CENTER_VERTICAL);
            search.setBackground(background(inset, 12));
            search.setPadding(dp(12), 0, dp(2), 0);
            box.addView(search, new LinearLayout.LayoutParams(-1, dp(42)));
            query = new EditText(c);
            query.setBackground(null);
            query.setPadding(0, 0, 0, 0);
            query.setSingleLine();
            query.setTextSize(14);
            query.setTextColor(ink);
            query.setHintTextColor(muted);
            query.setHint("搜索名称、编号或粘贴 Emoji");
            query.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
            search.addView(query, new LinearLayout.LayoutParams(0, -1, 1));
            clear = text("×", 22, muted);
            clear.setContentDescription("清空搜索");
            clear.setOnClickListener(v -> query.setText(""));
            search.addView(clear, new LinearLayout.LayoutParams(dp(42), -1));
            LinearLayout tools = new LinearLayout(c);
            tools.setGravity(Gravity.CENTER_VERTICAL);
            status = text("", 12, muted);
            status.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            status.setPadding(dp(5), 0, 0, 0);
            tools.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
            experimental = new CheckBox(c);
            experimental.setText("更多 Emoji");
            experimental.setTextSize(13);
            experimental.setTextColor(ink);
            experimental.setButtonTintList(android.content.res.ColorStateList.valueOf(accent));
            experimental.setChecked(prefs.getBoolean("more", mapped.isEmpty()));
            experimental.setOnCheckedChangeListener(
                    (b, checked) -> {
                        prefs.edit().putBoolean("more", checked).apply();
                        refresh();
                        grid.setSelection(0);
                    });
            tools.addView(experimental, new LinearLayout.LayoutParams(-2, dp(42)));
            box.addView(tools, new LinearLayout.LayoutParams(-1, dp(42)));
            grid = new GridView(c);
            grid.setNumColumns(GridView.AUTO_FIT);
            grid.setColumnWidth(dp(48));
            grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
            grid.setSelector(new android.graphics.drawable.ColorDrawable(0));
            grid.setVerticalSpacing(dp(3));
            grid.setHorizontalSpacing(dp(2));
            grid.setAdapter(this);
            box.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
            grid.setOnItemLongClickListener(
                    (p, v, i, id) -> {
                        if (i >= rows.size()) return true;
                        String key = rows.get(i).key;
                        boolean add = !stars.remove(key);
                        if (add) stars.add(key);
                        prefs.edit().putString("stars", TextUtils.join(",", stars)).apply();
                        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                        refresh();
                        status.setText(add ? "已加入收藏" : "已从收藏移除");
                        return true;
                    });
            grid.setOnItemClickListener(
                    (p, v, i, id) -> {
                        if (i < rows.size()) confirm(rows.get(i));
                    });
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
            int h = c.getResources().getDisplayMetrics().heightPixels;
            int width = Math.min(dp(560), c.getResources().getDisplayMetrics().widthPixels);
            int height = Math.min(dp(530), Math.min(h - dp(18), Math.max(dp(324), h * 61 / 100)));
            dialog.setContentView(box, new ViewGroup.LayoutParams(-1, -1));
            window.setLayout(width, height);
            dialog.show();
        }

        void refresh() {
            rows.clear();
            String s = query.getText().toString().trim().replace("\uFE0F", "");
            clear.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
            experimental.setVisibility(tab == 1 && s.isEmpty() ? View.VISIBLE : View.GONE);
            for (int i = 0; i < 3; i++) {
                boolean active = tab == i;
                buttons[i].setSelected(active);
                buttons[i].setBackground(active ? background(selection, 12) : null);
                buttons[i].setTextColor(active ? accent : muted);
                buttons[i].setTypeface(null, active ? 1 : 0);
            }
            if (!s.isEmpty() && valid(s.codePointAt(0))) {
                if (s.codePointCount(0, s.length()) == 1) {
                    int cp = s.codePointAt(0);
                    rows.add(new Item(2, cp, cp, s));
                }
            } else if (s.isEmpty() && tab == 2) {
                Map<String, Item> index = new HashMap<>();
                for (Item x : qq) index.put(x.key, x);
                for (Item x : unicode) index.put(x.key, x);
                for (String key : stars) if (index.containsKey(key)) rows.add(index.get(key));
                Collections.reverse(rows);
            } else {
                if (tab == 0 || !s.isEmpty())
                    for (Item x : qq)
                        if (x.name.contains(s) || Integer.toString(x.id).equals(s)) rows.add(x);
                if (tab == 1 || !s.isEmpty()) {
                    String hex = s.replaceFirst("(?i)^U\\+", "");
                    for (Item x : unicode) {
                        if (s.isEmpty()
                                ? (experimental.isChecked() || mapped.contains(x.id))
                                : Integer.toHexString(x.id).equalsIgnoreCase(hex)
                                        || Integer.toString(x.id).equals(s)) rows.add(x);
                    }
                }
            }
            if (rows.isEmpty()) {
                status.setText(s.isEmpty() ? "长按表情加入收藏" : "没有匹配项，请尝试名称、编号或单个 Emoji");
            } else if (!s.isEmpty()) status.setText("搜索结果 · " + rows.size());
            else status.setText(tab == 2 ? "长按移除收藏" : "长按收藏 · " + rows.size());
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
            TextView t = old instanceof TextView ? (TextView) old : text("", 26, ink);
            t.setHeight(dp(49));
            t.setMaxLines(2);
            t.setEllipsize(TextUtils.TruncateAt.END);
            boolean star = stars.contains(x.key);
            int base = star && tab != 2 ? selection : 0;
            t.setBackground(
                    new android.graphics.drawable.RippleDrawable(
                            android.content.res.ColorStateList.valueOf(0x442aafff),
                            background(base, 12),
                            background(0xffffffff, 12)));
            Drawable d = null;
            if (x.type == 1)
                try {
                    d = (Drawable) callStaticMethod(faces, "getFaceDrawable", x.code);
                    if (d != null) {
                        if (d.getConstantState() != null)
                            d = d.getConstantState().newDrawable(c.getResources()).mutate();
                        d.setBounds(0, 0, dp(32), dp(32));
                    }
                } catch (Throwable ignored) {
                }
            String name = x.name.isEmpty() ? "#" + x.id : x.name;
            t.setContentDescription(name + (star ? "，已收藏" : ""));
            t.setTextSize(x.type == 1 ? 11 : 26);
            t.setText(d == null ? name : "");
            int top = d == null ? 0 : (dp(49) - dp(32)) / 2;
            t.setPadding(0, top, 0, 0);
            t.setGravity(d == null ? Gravity.CENTER : Gravity.CENTER_HORIZONTAL | Gravity.TOP);
            t.setCompoundDrawables(null, d, null, null);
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
                                            if (!dialog.isShowing()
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
                                            dialog.dismiss();
                                        } catch (Throwable e) {
                                            log(e);
                                            toast(c, "本地调用异常 · " + e.getClass().getSimpleName());
                                        }
                                    })
                            .show();
            dialog.setOnDismissListener(
                    ignored -> {
                        if (confirmation.isShowing()) confirmation.dismiss();
                    });
        }
    }
}
