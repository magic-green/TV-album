package com.jsaiworld.tvalbum;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 用户设置（持久化到 SharedPreferences "cfg"）。
 * 网格密度：dense(密) / normal(中) / loose(疏)，直接决定网格列数。
 * 手机相册式的密排：正方形图块铺满格子、不显示文件名，只靠列数控制疏密。
 */
public final class Settings {

    public static final String DENSE = "dense";
    public static final String NORMAL = "normal";
    public static final String LOOSE = "loose";

    /** 兼容旧版"缩略图大小"键，老用户升级后仍能得到相近的观感 */
    private static final String OLD_SMALL = "small";
    private static final String OLD_LARGE = "large";

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("cfg", Context.MODE_PRIVATE);
    }

    public static String density(Context c) {
        return prefs(c).getString("density", DENSE);
    }

    public static void setDensity(Context c, String v) {
        prefs(c).edit().putString("density", v).apply();
    }

    /** 网格列数：密 8 列 / 中 7 列 / 疏 5 列 */
    public static int columns(Context c) {
        String s = density(c);
        if (DENSE.equals(s)) return 8;
        if (LOOSE.equals(s)) return 5;
        if (OLD_SMALL.equals(s)) return 8;   // 旧「小」= 图更小 = 列更多
        if (OLD_LARGE.equals(s)) return 5;   // 旧「大」= 图更大 = 列更少
        if ("medium".equals(s)) return 7;
        return 7;
    }

    public static String densityLabel(String s) {
        if (DENSE.equals(s) || OLD_SMALL.equals(s)) return "密（8列）";
        if (LOOSE.equals(s) || OLD_LARGE.equals(s)) return "疏（5列）";
        return "中（7列）";
    }

    public static boolean autoPlay(Context c) {
        return prefs(c).getBoolean("autoPlay", false);
    }

    public static void setAutoPlay(Context c, boolean on) {
        prefs(c).edit().putBoolean("autoPlay", on).apply();
    }

    /** 自动放映的播放顺序：顺序 / 随机 */
    public static boolean shuffle(Context c) {
        return prefs(c).getBoolean("shuffle", false);
    }

    public static void setShuffle(Context c, boolean on) {
        prefs(c).edit().putBoolean("shuffle", on).apply();
    }

    public static String orderLabel(Context c) {
        return shuffle(c) ? "随机" : "顺序";
    }

    public static final int SLIDE_INTERVAL = 4000;
}
