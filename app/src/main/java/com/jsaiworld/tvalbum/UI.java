package com.jsaiworld.tvalbum;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.TextView;

/** 品牌视觉常量与可复用绘制工具（首页 / 全屏页共用）。 */
public final class UI {
    public static final int BG = 0xFF000000;
    public static final int PANEL = 0xFF0E1620;
    public static final int PANEL_LIGHT = 0xFF162231;
    public static final int CARD = 0xFF151E2A;
    public static final int ACCENT = 0xFFFF8A3D;
    public static final int ACCENT_DIM = 0x33FF8A3D;
    public static final int TEXT = 0xFFE6EDF6;
    public static final int DIM = 0xFF93A0B2;
    public static final int CYAN = 0xFF5AC8E8;

    private UI() {}

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics()));
    }

    public static GradientDrawable rounded(int fill, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(fill);
        d.setCornerRadius(radiusPx);
        return d;
    }

    public static GradientDrawable outline(int fill, int strokeColor, float widthPx, float radiusPx) {
        GradientDrawable d = rounded(fill, radiusPx);
        d.setStroke((int) widthPx, strokeColor);
        return d;
    }

    /** 按 view 自身 background 的圆角裁切内容（用于圆角图片卡片）。 */
    public static void clipRound(View v) {
        v.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        v.setClipToOutline(true);
    }

    /** 生成一个胶囊标签。 */
    public static TextView pill(Context c, String text, float sp, int color, int bg, float padH, float padV) {
        TextView tv = new TextView(c);
        tv.setText(text);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        tv.setBackground(rounded(bg, dp(c, 999)));
        tv.setPadding((int) padH, (int) padV, (int) padH, (int) padV);
        tv.setGravity(Gravity.CENTER);
        return tv;
    }
}
