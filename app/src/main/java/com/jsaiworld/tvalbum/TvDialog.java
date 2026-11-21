package com.jsaiworld.tvalbum;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * 电视端自绘对话框。
 *
 * 系统 AlertDialog 在 Sony TV 的 DeviceDefault 主题下会：列表项看不出选中/焦点、
 * 文字与背景撞色、EditText 白底白字。这里全部用代码画，保证深色底 + 橙高亮 +
 * 遥控器焦点可见。
 */
public final class TvDialog {

    public interface OnPick { void onPick(int index); }
    public interface OnInput { void onInput(String value); }

    private TvDialog() {}

    private static int dp(Context c, float v) {
        return UI.dp(c, v);
    }

    /** 单选列表（主菜单 / 设置项 / 三选一都走这里） */
    public static void pick(Context c, String title, String[] items, int checked, final OnPick cb) {
        final Dialog d = new Dialog(c);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout panel = panel(c);
        panel.addView(titleView(c, title));

        TextView focusTarget = null;
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            final boolean on = (i == checked);
            final TextView row = new TextView(c);
            if (focusTarget == null || on) focusTarget = row;
            row.setText((on ? "●  " : "○  ") + items[i]);
            row.setTextSize(18);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12));
            row.setFocusable(true);
            row.setFocusableInTouchMode(true);
            styleRow(row, false, on);
            row.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override
                public void onFocusChange(View v, boolean has) {
                    styleRow(row, has, on);
                }
            });
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    d.dismiss();
                    cb.onPick(idx);
                }
            });

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(c, 8);
            panel.addView(row, lp);
        }

        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        d.setContentView(panel, plp);
        show(d, c, 720, focusTarget);
    }

    /** 纯文本（关于 / 版本记录），内容可滚动 */
    public static void message(Context c, String title, String body) {
        final Dialog d = new Dialog(c);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout panel = panel(c);
        panel.addView(titleView(c, title));

        TextView tv = new TextView(c);
        tv.setText(body);
        tv.setTextSize(15);
        tv.setTextColor(UI.TEXT);
        tv.setLineSpacing(dp(c, 5), 1f);

        ScrollView sv = new ScrollView(c);
        sv.addView(tv, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(sv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView ok = button(c, "关闭", true);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        LinearLayout btns = new LinearLayout(c);
        btns.setGravity(Gravity.END);
        btns.setPadding(0, dp(c, 14), 0, 0);
        btns.addView(ok, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        panel.addView(btns);

        int h = Math.min(dp(c, 620), (int) (c.getResources().getDisplayMetrics().heightPixels * 0.74f));
        d.setContentView(panel, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, h));
        show(d, c, 860, ok);
    }

    /** 单行文本输入（服务器地址） */
    public static void input(Context c, String title, String value, final OnInput cb) {
        final Dialog d = new Dialog(c);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout panel = panel(c);
        panel.addView(titleView(c, title));

        final EditText et = new EditText(c);
        et.setText(value);
        et.setSingleLine(true);
        et.setTextSize(18);
        et.setTextColor(UI.TEXT);
        et.setHintTextColor(UI.DIM);
        et.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        // 关键：自己画深色底 + 橙色描边，避免系统主题下的白底白字
        et.setBackground(UI.outline(UI.PANEL_LIGHT, UI.ACCENT, dp(c, 2), dp(c, 10)));
        et.setPadding(dp(c, 16), dp(c, 13), dp(c, 16), dp(c, 13));
        panel.addView(et, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView hint = new TextView(c);
        hint.setText("例：http://192.168.1.100:8898");
        hint.setTextSize(12);
        hint.setTextColor(UI.DIM);
        hint.setPadding(dp(c, 4), dp(c, 8), 0, 0);
        panel.addView(hint);

        TextView save = button(c, "保存", true);
        TextView cancel = button(c, "取消", false);

        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String s = et.getText().toString().trim();
                d.dismiss();
                if (s.length() > 0) cb.onInput(s);
            }
        });
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });

        LinearLayout btns = new LinearLayout(c);
        btns.setGravity(Gravity.END);
        btns.setPadding(0, dp(c, 14), 0, 0);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.rightMargin = dp(c, 10);
        btns.addView(cancel, blp);
        btns.addView(save, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        panel.addView(btns);

        d.setContentView(panel, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        show(d, c, 760, et);   // 打开即可直接输入
    }

    // ------------------------- 内部样式 -------------------------

    private static LinearLayout panel(Context c) {
        LinearLayout p = new LinearLayout(c);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setBackground(UI.outline(UI.PANEL, 0x33FFFFFF, dp(c, 1), dp(c, 20)));
        int pad = dp(c, 24);
        p.setPadding(pad, pad, pad, dp(c, 18));
        return p;
    }

    private static TextView titleView(Context c, String title) {
        TextView t = new TextView(c);
        t.setText(title);
        t.setTextSize(20);
        t.setTextColor(UI.TEXT);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setPadding(0, 0, 0, dp(c, 16));
        return t;
    }

    private static void styleRow(TextView t, boolean focused, boolean checked) {
        if (focused) {
            t.setTextColor(UI.ACCENT);
            t.setBackground(UI.outline(UI.ACCENT_DIM, UI.ACCENT, dp(t.getContext(), 2), dp(t.getContext(), 12)));
        } else {
            t.setTextColor(checked ? UI.ACCENT : UI.TEXT);
            t.setBackground(UI.rounded(0x00000000, dp(t.getContext(), 12)));
        }
    }

    private static TextView button(Context c, String text, final boolean primary) {
        final TextView tv = new TextView(c);
        tv.setText(text);
        tv.setTextSize(16);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(c, 26), dp(c, 11), dp(c, 26), dp(c, 11));
        tv.setFocusable(true);
        tv.setFocusableInTouchMode(true);
        styleButton(tv, false, primary);
        tv.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean has) {
                styleButton(tv, has, primary);
            }
        });
        return tv;
    }

    private static void styleButton(TextView t, boolean focused, boolean primary) {
        Context c = t.getContext();
        if (focused) {
            t.setTextColor(0xFF101822);
            t.setBackground(UI.rounded(UI.ACCENT, dp(c, 10)));
        } else {
            t.setTextColor(primary ? UI.ACCENT : UI.TEXT);
            t.setBackground(UI.outline(0x00000000, primary ? UI.ACCENT : 0x55FFFFFF, dp(c, 2), dp(c, 10)));
        }
    }

    private static void show(Dialog d, Context c, int widthDp, final View focusTarget) {
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            // 输入框弹出软键盘时不要平移窗口，否则对话框会被推出屏幕、按钮被裁掉
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            WindowManager.LayoutParams p = w.getAttributes();
            int screenW = c.getResources().getDisplayMetrics().widthPixels;
            // 内容宽度交给窗口统一控制（MATCH_PARENT），这里只决定窗口多宽
            p.width = Math.min(dp(c, widthDp), (int) (screenW * 0.86f));
            p.dimAmount = 0.62f;
            w.setAttributes(p);
        }
        d.show();
        // 首帧后把焦点交给默认项，遥控器立刻可用（否则要按一下方向键才亮）
        if (focusTarget != null) {
            focusTarget.post(new Runnable() {
                @Override
                public void run() {
                    focusTarget.requestFocus();
                }
            });
        }
    }
}
