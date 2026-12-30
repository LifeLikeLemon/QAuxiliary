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

import java.lang.reflect.Method;
import java.util.*;

final class ReactionPicker {
    static final String UI = "com.tencent.qqnt.aio.menu.emoreply.ui.AIOEmoReply";
    static Class<?> faces;
    static Object emoji;
    static final ThreadLocal<Integer> selected = new ThreadLocal<>();
    static volatile Pending pending;

    static class Pending {
        final java.lang.ref.WeakReference<Object> record;
        final int cp;
        final long until = android.os.SystemClock.elapsedRealtime() + 4000;

        Pending(Object m, int id) {
            record = new java.lang.ref.WeakReference<>(m);
            cp = id;
        }
    }

    static void installConversion(ClassLoader l) {
        // Only the same message, same emoji and same reaction callback may use a raw Unicode ID.
        Class<?> adapter =
                findClass(
                        "com.tencent.mobileqq.aio.msglist.holder.component.msgtail.ui.AIOEmoReplyAdapter",
                        l);
        for (Method method : adapter.getDeclaredMethods()) {
            if (!method.getName().equals("X")
                    || method.getParameterTypes().length != 3
                    || method.getReturnType() != boolean.class) continue;
            XposedBridge.hookMethod(
                    method,
                    new XC_MethodHook() {
                        protected void beforeHookedMethod(MethodHookParam m) {
                            Pending p = pending;
                            if (p == null || android.os.SystemClock.elapsedRealtime() > p.until)
                                return;
                            Object b = m.args[0], msg = p.record.get();
                            if (msg != null
                                    && callMethod(b, "e") == msg
                                    && (int) callMethod(b, "c") == p.cp
                                    && (int) callMethod(b, "d") == 2) {
                                pending = null;
                                selected.set(p.cp);
                            }
                        }

                        protected void afterHookedMethod(MethodHookParam m) {
                            selected.remove();
                        }
                    });
        }
        findAndHookMethod(
                "com.tencent.qqnt.emotion.api.impl.AIOEmoticonApiImpl",
                l,
                "convertToServer",
                int.class,
                int.class,
                new XC_MethodHook() {
                    protected void afterHookedMethod(MethodHookParam m) {
                        Integer cp = selected.get();
                        if (cp != null
                                && cp.equals(m.args[0])
                                && (int) m.args[1] == 2
                                && !m.hasThrowable()
                                && (int) m.getResult() < 0) m.setResult(cp);
                    }
                });
    }

    static void open(Activity activity, Object msg) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        try {
            Object record = callMethod(msg, "getMsgRecord");
            ClassLoader l = msg.getClass().getClassLoader();
            faces = findClass("com.tencent.mobileqq.emoticon.QQSysFaceUtil", l);
            Class<?> cb = findClass(UI + "MorePanel$b", l);
            // QQ 9.3.50 accepts a null popup and listener and dispatches to the chat activity.
            Object callback = newInstance(cb, activity, record, null, null);
            new Picker(activity, callback).show();
        } catch (Throwable e) {
            log(e);
            toast(activity, "自选回应无法打开，请检查 QQ 版本");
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

    static class Picker extends BaseAdapter {
        final Object callback;
        final Activity c;
        final SharedPreferences prefs;
        final ArrayList<Item> qq = new ArrayList<>(),
                unicode = new ArrayList<>(),
                rows = new ArrayList<>();
        final LinkedHashSet<String> stars = new LinkedHashSet<>();
        int tab;
        EditText query;
        TextView status;
        AlertDialog dialog;
        Button[] buttons = new Button[3];

        Picker(Activity activity, Object cb) {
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
            for (int[] range :
                    new int[][] {
                        {0x1f600, 0x1f64f},
                        {0x1f900, 0x1faff},
                        {0x1f000, 0x1f5ff},
                        {0x1f650, 0x1f8ff},
                        {0x80, 0x32ff}
                    })
                for (int i = range[0]; i <= range[1]; i++)
                    if (valid(i)) unicode.add(new Item(2, i, i, new String(Character.toChars(i))));
            LinearLayout box = new LinearLayout(c);
            box.setOrientation(1);
            box.setPadding(dp(14), dp(6), dp(14), dp(6));
            LinearLayout tabs = new LinearLayout(c);
            box.addView(tabs);
            for (int i = 0; i < 3; i++) {
                final int k = i;
                Button b = buttons[i] = new Button(c);
                b.setAllCaps(false);
                b.setText(new String[] {"QQ 黄豆", "Emoji", "收藏"}[i]);
                tabs.addView(b, new LinearLayout.LayoutParams(0, dp(48), 1));
                b.setOnClickListener(
                        v -> {
                            tab = k;
                            query.setText("");
                            refresh();
                        });
            }
            query = new EditText(c);
            query.setSingleLine();
            query.setTextSize(15);
            query.setHint("名称、QQ 编号或粘贴一个 Emoji");
            box.addView(query);
            status = new TextView(c);
            status.setPadding(0, dp(5), 0, dp(6));
            box.addView(status);
            GridView grid = new GridView(c);
            grid.setNumColumns(4);
            grid.setAdapter(this);
            grid.setVerticalSpacing(dp(4));
            box.addView(
                    grid,
                    new LinearLayout.LayoutParams(
                            -1,
                            Math.min(
                                    dp(350),
                                    c.getResources().getDisplayMetrics().heightPixels / 2)));
            grid.setOnItemLongClickListener(
                    (p, v, i, id) -> {
                        String k = rows.get(i).key;
                        if (!stars.remove(k)) stars.add(k);
                        prefs.edit().putString("stars", TextUtils.join(",", stars)).apply();
                        refresh();
                        return true;
                    });
            grid.setOnItemClickListener((p, v, i, id) -> confirm(rows.get(i)));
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
            dialog =
                    new AlertDialog.Builder(c)
                            .setTitle("自选回应")
                            .setView(box)
                            .setNegativeButton("关闭", null)
                            .create();
            dialog.getWindow()
                    .setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            dialog.show();
        }

        void refresh() {
            rows.clear();
            String s = query.getText().toString().trim().replace("\uFE0F", "");
            for (int i = 0; i < 3; i++) buttons[i].setAlpha(tab == i ? 1f : 0.6f);
            if (!s.isEmpty() && valid(s.codePointAt(0))) {
                if (s.codePointCount(0, s.length()) == 1) {
                    int cp = s.codePointAt(0);
                    rows.add(new Item(2, cp, cp, s));
                }
            } else {
                if (tab != 1)
                    for (Item x : qq)
                        if ((tab != 2 || stars.contains(x.key))
                                && (x.name.contains(s) || ("" + x.id).equals(s))) rows.add(x);
                if (tab != 0)
                    for (Item x : unicode)
                        if ((tab != 2 || stars.contains(x.key))
                                && (s.isEmpty()
                                        || Integer.toHexString(x.id)
                                                .equalsIgnoreCase(s.replaceFirst("(?i)^U\\+", ""))))
                            rows.add(x);
            }
            status.setText(
                    rows.size() > 0
                            ? rows.size() + " 个 · 点按确认回应，长按收藏或移除"
                            : tab == 2 && s.isEmpty() ? "在黄豆或 Emoji 页长按即可收藏" : "无匹配项，暂不支持组合 Emoji");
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
            t.setHeight(dp(68));
            t.setTextSize(x.type == 1 ? 12 : 26);
            t.setMaxLines(2);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setBackgroundColor(stars.contains(x.key) ? 0x324096ff : 0);
            Drawable d = null;
            if (x.type == 1)
                try {
                    d = (Drawable) callStaticMethod(faces, "getFaceDrawable", x.code);
                    if (d != null) d.setBounds(0, 0, dp(30), dp(30));
                } catch (Throwable ignored) {
                }
            t.setCompoundDrawables(null, d, null, null);
            t.setText(x.name.isEmpty() ? "#" + x.id : x.name);
            return t;
        }

        void confirm(Item x) {
            String label =
                    x.type == 1
                            ? "QQ " + x.name + "  #" + x.id
                            : x.name + "  U+" + Integer.toHexString(x.id).toUpperCase(Locale.ROOT);
            new AlertDialog.Builder(c)
                    .setTitle("用这个表情回应？")
                    .setMessage(label + "\n再次回应同一表情可能取消已有回应。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton(
                            "回应",
                            (d, w) -> {
                                try {
                                    if (c.isDestroyed() || c.isFinishing())
                                        throw new IllegalStateException();
                                    int code = x.code;
                                    if (x.type == 2) {
                                        if (emoji == null)
                                            emoji =
                                                    callMethod(
                                                            callStaticMethod(
                                                                    findClass(
                                                                            "com.tencent.mobileqq.emoticon.QQSysAndEmojiResMgr",
                                                                            faces.getClassLoader()),
                                                                    "getInstance"),
                                                            "getResImpl",
                                                            2);
                                        code = (int) callMethod(emoji, "getLocalId", x.id);
                                        int mapped = (int) callMethod(emoji, "getServerId", code);
                                        if (mapped != x.id) {
                                            if (mapped >= 0 || code != x.id)
                                                throw new IllegalStateException();
                                            pending =
                                                    new Pending(
                                                            getObjectField(callback, "b"), x.id);
                                        }
                                    }
                                    dialog.dismiss();
                                    callMethod(callback, "a", x.type, code);
                                } catch (Throwable e) {
                                    log(e);
                                    toast(c, "回应未确认，请检查原消息和 QQ 版本");
                                }
                            })
                    .show();
        }
    }
}
