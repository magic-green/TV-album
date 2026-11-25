package com.jsaiworld.tvalbum;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * TV-album —— 主界面：目录切换 + 照片网格（遥控器：上下左右 / OK / 返回 / 菜单）
 *
 * 关键设计（1.1.2）：选中状态只有一个权威来源 selectedPos。
 * 高亮只在 getView() 里按 pos == selectedPos 画，DPAD 由 dispatchKeyEvent 手动推进，
 * 不再依赖 GridView 的 selected / 子 View 的 focus 两套状态（那会导致两个橙框 + OK 开错图）。
 */
public class MainActivity extends Activity {

    private static final int PAGER_W = 46;   // 右侧翻页按钮宽度 dp（尽量少占地）
    private static final int PAGER_PAD = 6;  // 按钮列右内边距 dp
    private static final int GRID_PAD = 8;   // 网格左右内边距 dp
    private static final int GAP = 4;        // 格子间距 dp（手机相册式密排）

    private int thumbPx;                 // 正方形缩略图边长，随"网格密度"设置变化
    private int gridCols;                // 当前列数（随"网格密度"变化）
    private GridView grid;
    private PhotoAdapter adapter;
    private TextView status;
    private TextView sub;
    private TextView pageUp;
    private TextView pageDown;
    private LinearLayout tabsBar;
    private final List<TextView> tabViews = new ArrayList<>();
    private String current = "全部";
    private int cellW;
    private boolean loaded = false;
    /** 正在拉索引：避免 onResume 和菜单刷新同时打出两个请求 */
    private boolean refreshing = false;
    /** 上一次拉索引的时间，用来抑制"刚拉过又拉一次" */
    private long lastFetchAt = 0;
    /** 网格当前是否持有焦点：只有持有时才画橙色选中框 */
    private boolean gridFocused = true;
    /** 悬浮提示（"已到顶"），短暂显示后淡出 */
    private TextView hint;
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable hideHint = new Runnable() {
        @Override
        public void run() {
            if (hint == null) return;
            hint.animate().alpha(0f).setDuration(200).withEndAction(new Runnable() {
                @Override
                public void run() {
                    if (hint != null) hint.setVisibility(View.GONE);
                }
            }).start();
        }
    };

    /** 唯一的选中位置（可见格子里只有它高亮），OK 键也只认它 */
    private int selectedPos = 0;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        Photos.base = getSharedPreferences("cfg", MODE_PRIVATE).getString("base", Photos.DEF_BASE);

        DisplayMetrics dm = getResources().getDisplayMetrics();
        gridCols = Settings.columns(this);
        cellW = (dm.widthPixels - dp(GRID_PAD * 2) - pagerWidthPx()) / gridCols;
        thumbPx = cellW;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UI.BG);

        // ---- 顶部品牌栏：图标 + 标题 + 目录胶囊 + 数量 ----
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(UI.PANEL);
        header.setPadding(dp(18), dp(10), dp(18), dp(10));

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        header.addView(logo, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setPadding(dp(12), 0, dp(20), 0);
        TextView title = new TextView(this);
        title.setText(R.string.app_name);
        title.setTextColor(UI.TEXT);
        title.setTextSize(20);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        sub = new TextView(this);
        sub.setText(Photos.base);
        sub.setTextColor(UI.DIM);
        sub.setTextSize(11);
        titleBox.addView(title);
        titleBox.addView(sub);
        header.addView(titleBox, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        tabsBar = new LinearLayout(this);
        tabsBar.setOrientation(LinearLayout.HORIZONTAL);
        tabsBar.setGravity(Gravity.CENTER_VERTICAL);
        tabsBar.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(tabsBar);

        status = UI.pill(this, "…", 13, UI.DIM, UI.PANEL_LIGHT, dp(14), dp(6));
        header.addView(status, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        root.addView(header, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        View divider = new View(this);
        divider.setBackgroundColor(UI.ACCENT_DIM);
        root.addView(divider, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(2)));

        // ---- 照片网格（手机相册式密排：正方形图块铺满格子、不显示文件名）----
        grid = new GridView(this);
        grid.setNumColumns(gridCols);
        grid.setBackgroundColor(UI.BG);
        grid.setSelector(new ColorDrawable(Color.TRANSPARENT));
        grid.setHorizontalSpacing(dp(GAP));
        grid.setVerticalSpacing(dp(GAP));
        // 顶部留白用 margin 而不是 padding：clipToPadding=false 时顶部 padding 会让上一行
        // 的内容画进来（翻页后看起来"露出半行"），margin 则让网格边界就是内容边界
        grid.setPadding(dp(GRID_PAD), 0, dp(GRID_PAD), dp(GRID_PAD));
        // 选中项会有描边，允许它画进 padding 区，避免首行被裁掉上边缘
        grid.setClipToPadding(false);
        grid.setFocusable(true);
        grid.setFocusableInTouchMode(false);
        adapter = new PhotoAdapter();
        grid.setAdapter(adapter);
        // 焦点离开网格（去了目录栏或翻页列）时不要留下橙色框，否则像是两处同时选中
        grid.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean has) {
                if (gridFocused == has) return;
                gridFocused = has;
                // 只改可见格子的描边，绝不 notifyDataSetChanged（那会让 GridView 重排、跳回顶部）
                paintHighlight();
            }
        });

        // ---- 网格 + 右侧翻页按钮列 ----
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        glp.topMargin = dp(20);
        body.addView(grid, glp);

        LinearLayout pager = new LinearLayout(this);
        pager.setOrientation(LinearLayout.VERTICAL);
        pager.setBackgroundColor(UI.BG);
        pager.setPadding(0, dp(20), dp(PAGER_PAD), dp(16));

        pageUp = pagerButton("▲", "上页");
        pageDown = pagerButton("▼", "下页");
        LinearLayout.LayoutParams up = new LinearLayout.LayoutParams(dp(PAGER_W), 0, 1f);
        pager.addView(pageUp, up);
        LinearLayout.LayoutParams down = new LinearLayout.LayoutParams(dp(PAGER_W), 0, 1f);
        down.topMargin = dp(10);
        pager.addView(pageDown, down);

        body.addView(pager, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));

        root.addView(body, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // ---- 底部按键提示：分档胶囊 ----
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(UI.PANEL);
        bar.setPadding(dp(18), dp(8), dp(18), dp(8));
        String[] hints = {"↑↓ 目录/照片", "OK 查看", "←→ 移动", "返回 上级", "MENU 设置"};
        for (String text : hints) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            bar.addView(UI.pill(this, text, 12, UI.DIM, UI.PANEL_LIGHT, dp(10), dp(5)), lp);
        }
        TextView ver = UI.pill(this, "v" + versionName(), 11, UI.ACCENT, Color.TRANSPARENT, dp(6), dp(4));
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        vlp.gravity = Gravity.END;
        bar.addView(ver, vlp);
        root.addView(bar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // ---- 外层容器：内容 + 悬浮提示（"已到顶"/"已到底"）----
        FrameLayout shell = new FrameLayout(this);
        shell.addView(root, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        hint = UI.pill(this, "", 16, 0xFF000000, UI.ACCENT, dp(26), dp(11));
        hint.setVisibility(View.GONE);
        hint.setAlpha(0f);
        hint.setTranslationZ(dp(20));
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        hlp.gravity = Gravity.CENTER;
        shell.addView(hint, hlp);

        setContentView(shell);
        reload();
    }
    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    private TextView findTab(String name) {
        for (TextView t : tabViews) {
            if (name != null && name.equals(t.getText().toString())) return t;
        }
        return tabViews.isEmpty() ? null : tabViews.get(0);
    }

    private void openViewer(int pos) {
        if (pos < 0 || pos >= Photos.view.size()) {
            android.util.Log.i("TVAlbum", "openViewer out of range pos=" + pos + " size=" + Photos.view.size());
            return;
        }
        Photos.viewIndex = pos;
        android.util.Log.i("TVAlbum", "openViewer pos=" + pos + " -> " + Photos.view.get(pos).name);
        startActivity(new Intent(MainActivity.this, ViewerActivity.class));
    }

    // =================================================================
    // 光标移动 —— 只有 selectedPos 是权威来源
    //
    // 「一跳出屏幕就乱跳」的两层根因（v2.2.1 修复）：
    //  1) 以前每按一次方向键都调 adapter.notifyDataSetChanged() 来重画高亮。
    //     数据变更会让 GridView 走 handleDataChanged，把内容同步回它自己的
    //     内部选中位置（我们从不把方向键交出去，它一直是 0），于是
    //     「重排回顶部」和「我们要往下滚」每帧互相拉扯 —— 结果就是乱跳。
    //     → 现在高亮只遍历可见子 View 直接改描边，一次布局都不触发。
    //  2) 滚动本身是相对的、会漂移：smoothScrollToPositionFromTop 异步（布局前读到旧值），
    //     scrollListBy(像素) 实测会「只滚一半」（目标 231px 只走 117px），
    //     残余偏移越积越歪。→ 现在一律用 setSelectionFromTop 按【行号】绝对定位，
    //     不依赖上一帧状态，不可能累积误差，偶发不同步也会自愈。
    // =================================================================

    /** 只重画可见格子的选中框，不触发任何重新布局 */
    private void paintHighlight() {
        for (int i = 0; i < grid.getChildCount(); i++) {
            View c = grid.getChildAt(i);
            Object tag = c.getTag();
            if (tag instanceof ViewHolder) {
                setHighlighted(c, gridFocused && ((ViewHolder) tag).pos == selectedPos);
            }
        }
    }

    private void refreshSelection() {
        ensureVisible(selectedPos);
        paintHighlight();
        // 滚动是异步的（要等一次 layout）：布局完成后再校一次，
        // 连按方向键时也能保证光标最终一定在窗口里
        grid.removeCallbacks(reconcile);
        grid.post(reconcile);
    }

    /** 布局后的兜底校正：光标如果还在窗口外，再滚一次 */
    private final Runnable reconcile = new Runnable() {
        @Override
        public void run() {
            if (Photos.view.isEmpty()) return;
            int first = grid.getFirstVisiblePosition();
            int last = grid.getLastVisiblePosition();
            if (first < 0 || last < 0) return;
            if (selectedPos < first || selectedPos > last) ensureVisible(selectedPos);
            paintHighlight();
        }
    };

    /** 当前窗口横跨几行（用真实可见项算，不猜屏幕高度） */
    private int windowRows() {
        int first = grid.getFirstVisiblePosition();
        int last = grid.getLastVisiblePosition();
        if (first < 0 || last < 0) return 1;
        return Math.max(1, (last / gridCols) - (first / gridCols) + 1);
    }

    /** 把第 topRow 行精确顶到网格顶部（绝对定位，不累积误差） */
    private void scrollToTopRow(int topRow) {
        int n = Photos.view.size();
        if (n == 0) return;
        int maxRow = (n - 1) / gridCols;
        int r = Math.max(0, Math.min(topRow, maxRow));
        grid.setSelectionFromTop(r * gridCols, 0);
    }

    /**
     * 光标在窗口内就一动不动；越界时只滚「刚好让它露出来的最少行数」。
     *
     * 之前这里有两代写法都不稳：
     *  · smoothScrollToPositionFromTop —— 异步，布局前读到的可见范围是旧值，增量随机漂移；
     *  · scrollListBy(像素) —— 本该同步，实测有时只走了一半（滚 117 而目标 231），
     *    残下的偏移会越积越歪，表现出来就是"一跳出屏幕就乱跳"。
     * 现在一律用 setSelectionFromTop 按【行号】绝对定位：目标行 = 当前首行 + 需要滚的行数，
     * 每次都是绝对量，不依赖上一帧状态，因此不可能累积误差，出问题也会自愈。
     */
    private void ensureVisible(int pos) {
        int n = Photos.view.size();
        if (n == 0 || pos < 0 || pos >= n) return;
        if (grid.getChildCount() == 0) return;

        int first = grid.getFirstVisiblePosition();
        int last = grid.getLastVisiblePosition();
        if (first < 0 || last < 0) return;
        if (pos >= first && pos <= last) return;   // 在窗口内：不滚，光标自由移动

        int topRow = first / gridCols;
        int row = pos / gridCols;
        int newTopRow = (pos > last)
                ? topRow + (row - last / gridCols)     // 光标落到窗口最后一行
                : row;                                 // 光标落到窗口第一行
        if (newTopRow != topRow) scrollToTopRow(newTopRow);
    }

    private int pagerWidthPx() {
        return dp(PAGER_W) + dp(PAGER_PAD);
    }

    /**
     * 翻一屏：窗口整体滚一屏，光标落在新窗口的第一行。
     * 已经在首页/末页时不再变灰，只弹一个「已到顶 / 已到底」的提示。
     */
    private void pageStep(int dir) {
        int n = Photos.view.size();
        if (n == 0 || grid.getChildCount() == 0) return;

        int rows = windowRows();
        int maxRow = (n - 1) / gridCols;
        int topRow = Math.max(0, grid.getFirstVisiblePosition()) / gridCols;
        int lastTopRow = Math.max(0, maxRow - rows + 1);

        if (dir < 0) {
            if (topRow <= 0) { hint("已到顶"); return; }
            topRow = Math.max(0, topRow - rows);
        } else {
            if (topRow >= lastTopRow) { hint("已到底"); return; }
            topRow = Math.min(lastTopRow, topRow + rows);
        }

        scrollToTopRow(topRow);
        selectedPos = Math.min(topRow * gridCols, n - 1);
        grid.removeCallbacks(reconcile);
        grid.post(reconcile);
    }

    /** 屏幕中部弹一个短提示，1.1 秒后淡出（不用 Toast：TV 上样式太丑） */
    private void hint(String text) {
        if (hint == null) return;
        ui.removeCallbacks(hideHint);
        hint.animate().cancel();
        hint.setText(text);
        hint.setVisibility(View.VISIBLE);
        hint.setAlpha(1f);
        ui.postDelayed(hideHint, 1100);
    }

    private TextView pagerButton(String arrow, String label) {
        final TextView tv = new TextView(this);
        // 窄按钮：箭头大一点、文字小一点，一列只占 PAGER_W
        android.text.SpannableStringBuilder sb =
                new android.text.SpannableStringBuilder(arrow + "\n" + label);
        sb.setSpan(new android.text.style.AbsoluteSizeSpan(22, true),
                0, arrow.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new android.text.style.AbsoluteSizeSpan(12, true),
                arrow.length() + 1, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        tv.setText(sb);
        tv.setGravity(Gravity.CENTER);
        tv.setFocusable(true);
        tv.setFocusableInTouchMode(true);
        tv.setTag("pager");
        stylePager(tv, false);
        tv.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean has) {
                stylePager((TextView) v, has);
            }
        });
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pageStep(v == pageUp ? -1 : 1);
            }
        });
        return tv;
    }

    private void stylePager(TextView t, boolean focused) {
        t.setTextColor(focused ? UI.ACCENT : UI.DIM);
        t.setBackground(UI.outline(focused ? UI.ACCENT_DIM : UI.PANEL_LIGHT,
                focused ? UI.ACCENT : 0x00000000, focused ? dp(2) : 0, dp(10)));
    }

    /**
     * 遥控器按键：这是唯一推进选中位置的地方。
     * 焦点在目录标签时交给默认逻辑（左右切标签 / 下进网格 / OK 选目录）；
     * 焦点在网格时，上下左右手动算新位置，OK 打开 selectedPos。
     */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int kc = event.getKeyCode();
        int act = event.getAction();
        View f = getCurrentFocus();
        boolean onPager = (f == pageUp || f == pageDown);
        boolean onTab = !onPager && (f instanceof TextView);

        if (kc == KeyEvent.KEYCODE_MENU) {
            return super.dispatchKeyEvent(event);
        }

        if (onPager) {
            // 按钮列：LEFT 回网格；OK 翻页；UP/DOWN 交给系统在上下按钮间移动
            if (kc == KeyEvent.KEYCODE_DPAD_LEFT && act == KeyEvent.ACTION_DOWN && loaded) {
                grid.requestFocus();
                refreshSelection();
                return true;
            }
            if (kc == KeyEvent.KEYCODE_DPAD_CENTER || kc == KeyEvent.KEYCODE_ENTER) {
                if (act == KeyEvent.ACTION_UP) pageStep(f == pageUp ? -1 : 1);
                return true;
            }
            return super.dispatchKeyEvent(event);
        }

        if (onTab) {
            // 目录栏：DOWN 进网格；其余交给默认（左右移动 tab、OK 触发 tab.onClick）
            if (kc == KeyEvent.KEYCODE_DPAD_DOWN && act == KeyEvent.ACTION_UP && loaded) {
                android.util.Log.i("TVAlbum", "DOWN on tab -> grid, sel=" + selectedPos);
                grid.requestFocus();
                refreshSelection();
                return true;
            }
            return super.dispatchKeyEvent(event);
        }

        if (!loaded || Photos.view.isEmpty()) {
            return super.dispatchKeyEvent(event);
        }

        int size = Photos.view.size();
        switch (kc) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (act == KeyEvent.ACTION_DOWN) {
                    int col = selectedPos % gridCols;
                    if (col > 0) { selectedPos--; refreshSelection(); }
                    return true;
                }
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (act == KeyEvent.ACTION_DOWN) {
                    int col = selectedPos % gridCols;
                    if (col < gridCols - 1 && selectedPos + 1 < size) {
                        selectedPos++;
                        refreshSelection();
                    } else if (pageUp != null) {
                        pageUp.requestFocus();   // 已在最右列，再往右进入翻页按钮
                    }
                    return true;
                }
                break;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (act == KeyEvent.ACTION_DOWN) {
                    if (selectedPos < gridCols) {
                        TextView tab = findTab(current);
                        if (tab != null) { tab.requestFocus(); return true; }
                    } else {
                        selectedPos -= gridCols; refreshSelection();
                    }
                    return true;
                }
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (act == KeyEvent.ACTION_DOWN) {
                    if (selectedPos + gridCols < size) { selectedPos += gridCols; refreshSelection(); }
                    return true;
                }
                break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (act == KeyEvent.ACTION_UP) {
                    android.util.Log.i("TVAlbum", "OK -> selectedPos=" + selectedPos
                            + " -> " + Photos.view.get(Math.min(selectedPos, size - 1)).name);
                    openViewer(selectedPos);
                    return true;
                }
                if (act == KeyEvent.ACTION_DOWN) return true;
                break;
            default:
                break;
        }
        return super.dispatchKeyEvent(event);
    }

    private void reload() {
        loaded = false;
        refreshing = true;
        lastFetchAt = System.currentTimeMillis();
        status.setText("正在连接 …");
        grid.setVisibility(View.GONE);
        Photos.fetchIndex(false, new Photos.Callback() {
            @Override
            public void onDone(String err, boolean changed) {
                refreshing = false;
                lastFetchAt = System.currentTimeMillis();
                if (err != null) {
                    status.setText("连接失败：" + err + "   按 OK 重试");
                    grid.setVisibility(View.VISIBLE);
                    adapter.notifyDataSetChanged();
                    return;
                }
                loaded = true;
                applyFilter("全部");
            }
        });
    }

    /**
     * 静默刷新索引：不闪屏、不丢当前位置。
     *
     * 回到界面（onResume）和菜单「刷新相册」都走这里。服务端索引本身会自动更新，
     * 这里负责把新列表拉过来；内容没变时什么都不做，所以反复进出看图页也不会
     * 让网格跳回顶部。rescan=true 时让服务端先扫一遍目录，按了就能看到刚加的照片。
     */
    private void quietRefresh(final boolean rescan, final boolean showHint) {
        if (refreshing || !loaded) return;
        refreshing = true;
        lastFetchAt = System.currentTimeMillis();
        if (showHint) hint(rescan ? "正在扫描照片目录 …" : "正在刷新 …");
        Photos.fetchIndex(rescan, new Photos.Callback() {
            @Override
            public void onDone(String err, boolean changed) {
                refreshing = false;
                lastFetchAt = System.currentTimeMillis();
                if (err != null) {
                    if (showHint) hint("刷新失败：" + err);
                    return;
                }
                if (!changed) {
                    if (showHint) hint("已是最新 · 共 " + Photos.all.size() + " 张");
                    return;
                }
                applyDataChanged();
                hint("相册已更新 · 共 " + Photos.all.size() + " 张");
            }
        });
    }

    /** 索引内容变了：重建当前目录的列表，尽量留在原来那张照片上 */
    private void applyDataChanged() {
        String keepId = (selectedPos >= 0 && selectedPos < Photos.view.size())
                ? Photos.view.get(selectedPos).id : null;
        rebuildView(current);
        if (Photos.view.isEmpty() && !"全部".equals(current)) {
            // 原来这个目录被删空了，退回"全部"
            rebuildView("全部");
        }
        if (Photos.view.isEmpty()) {
            // 一张都没有了（比如照片根目录被清空）：回退到空网格，别留着旧图
            selectedPos = 0;
            grid.setVisibility(View.VISIBLE);
            status.setText("共 0 张");
            adapter.notifyDataSetChanged();
            return;
        }
        int idx = keepId == null ? -1 : indexOfId(Photos.view, keepId);
        selectedPos = idx >= 0 ? idx : Math.min(selectedPos, Photos.view.size() - 1);
        grid.setVisibility(View.VISIBLE);
        status.setText("共 " + Photos.view.size() + " 张");
        adapter.notifyDataSetChanged();
        // notifyDataSetChanged 会让 GridView 先把内部选中位同步回 0，所以必须紧跟一次
        // 按行号的绝对定位（见 ensureVisible 的说明），否则每次刷新都会跳回顶部
        final int topRow = selectedPos / gridCols;
        grid.setSelectionFromTop(topRow * gridCols, 0);
        grid.post(new Runnable() {
            @Override
            public void run() {
                grid.setSelectionFromTop(topRow * gridCols, 0);
                paintHighlight();
            }
        });
    }

    private static int indexOfId(List<Photos.Item> list, String id) {
        for (int i = 0; i < list.size(); i++) {
            if (id.equals(list.get(i).id)) return i;
        }
        return -1;
    }

    /** 目录胶囊：选中=橙色淡底，聚焦=橙色描边，二者可叠加。 */
    private void styleTab(TextView t, boolean focused, boolean selected) {
        int fill = selected ? UI.ACCENT_DIM : (focused ? UI.PANEL_LIGHT : 0x00000000);
        int stroke = focused ? UI.ACCENT : 0x00000000;
        t.setTextColor((focused || selected) ? UI.ACCENT : UI.TEXT);
        t.setBackground(UI.outline(fill, stroke, focused ? dp(2) : 0, dp(999)));
    }

    private void rebuildTabs(String selected) {
        tabsBar.removeAllViews();
        tabViews.clear();
        List<String> names = new ArrayList<>();
        names.add("全部");
        names.addAll(Photos.folders);
        for (final String n : names) {
            TextView tv = new TextView(this);
            tv.setText(n);
            tv.setTextSize(14);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(dp(16), dp(7), dp(16), dp(7));
            tv.setFocusable(true);
            tv.setFocusableInTouchMode(true);
            styleTab(tv, false, n.equals(selected));
            tv.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override
                public void onFocusChange(View view, boolean has) {
                    TextView t = (TextView) view;
                    boolean sel = current != null && current.equals(t.getText().toString());
                    styleTab(t, has, sel);
                }
            });
            tv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    applyFilter(n);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            tabViews.add(tv);
            tabsBar.addView(tv, lp);
        }
    }

    /** 只按目录重建 Photos.view 和目录栏，不动选中位置与滚动（刷新复用） */
    private void rebuildView(String folder) {
        current = folder;
        Photos.view.clear();
        for (Photos.Item it : Photos.all) {
            if ("全部".equals(folder) || folder.equals(it.folder)) Photos.view.add(it);
        }
        rebuildTabs(folder);
    }

    private void applyFilter(String folder) {
        rebuildView(folder);
        selectedPos = 0;
        grid.setVisibility(View.VISIBLE);
        status.setText("共 " + Photos.view.size() + " 张");
        // 这里是真的换数据：必须 notifyDataSetChanged，并且把网格拉回顶部
        adapter.notifyDataSetChanged();
        grid.setSelection(0);
        // 首帧还没布局时 requestFocus 会失败，焦点会被系统丢给翻页按钮 —— 布局后再抢一次
        grid.post(new Runnable() {
            @Override
            public void run() {
                if (Photos.view.isEmpty()) return;
                grid.requestFocus();
                paintHighlight();
                ensureVisible(selectedPos);
            }
        });
    }

    /**
     * 每次回到相册界面都把索引对一遍 —— 这是"PC 上新增照片电视看不到"的客户端一半解法。
     * 以前只在 onCreate 拉一次，App 不重启就永远是那份旧列表。
     * 5 秒内刚拉过就跳过：进出全屏看图会频繁触发 onResume。
     */
    @Override
    protected void onResume() {
        super.onResume();
        if (loaded && !refreshing && System.currentTimeMillis() - lastFetchAt > 5000) {
            quietRefresh(false, false);
        }
    }

    /** 兜底：窗口重新拿到焦点但没有任何 view 聚焦时，交回网格 */
    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has && loaded && !Photos.view.isEmpty() && getCurrentFocus() == null) {
            grid.requestFocus();
            refreshSelection();
        }
    }

    /** 两级返回：网格 → 目录栏 → 退出 */
    @Override
    public void onBackPressed() {
        View f = getCurrentFocus();
        if (f == pageUp || f == pageDown) {
            grid.requestFocus();
            refreshSelection();
            return;
        }
        boolean onTab = (f instanceof TextView);
        if (!onTab && loaded) {
            TextView tab = findTab(current);
            if (tab != null) {
                android.util.Log.i("TVAlbum", "BACK -> folder tabs (" + current + ")");
                tab.requestFocus();
                return;
            }
        }
        android.util.Log.i("TVAlbum", "BACK -> exit app");
        super.onBackPressed();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            showMainMenu();
            return true;
        }
        if ((keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER)
                && !loaded && event.getAction() == KeyEvent.ACTION_UP) {
            reload();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void showMainMenu() {
        TvDialog.pick(this, getString(R.string.app_name) + "  v" + versionName(),
                new String[]{"刷新相册", "基本设置", "服务器设置", "关于 / 版本记录"}, -1,
                new TvDialog.OnPick() {
                    @Override
                    public void onPick(int w) {
                        if (w == 0) {
                            if (!loaded) reload();
                            else quietRefresh(true, true);   // 让服务端先扫一遍目录
                        } else if (w == 1) showSettingsDialog();
                        else if (w == 2) showServerDialog();
                        else showAboutDialog();
                    }
                });
    }

    /** 基本设置：网格密度 + 自动放映 + 播放顺序 */
    private void showSettingsDialog() {
        String[] items = {
                "网格密度　" + Settings.densityLabel(Settings.density(this)),
                "自动放映　" + (Settings.autoPlay(this) ? "开" : "暂停"),
                "播放顺序　" + Settings.orderLabel(this)};
        TvDialog.pick(this, "基本设置", items, -1, new TvDialog.OnPick() {
            @Override
            public void onPick(int w) {
                if (w == 0) showDensityDialog();
                else if (w == 1) showAutoPlayDialog();
                else showOrderDialog();
            }
        });
    }

    private void showDensityDialog() {
        String cur = Settings.density(this);
        int checked = Settings.DENSE.equals(cur) ? 0 : (Settings.LOOSE.equals(cur) ? 2 : 1);
        TvDialog.pick(this, "网格密度",
                new String[]{Settings.densityLabel(Settings.DENSE),
                        Settings.densityLabel(Settings.NORMAL),
                        Settings.densityLabel(Settings.LOOSE)},
                checked, new TvDialog.OnPick() {
                    @Override
                    public void onPick(int w) {
                        Settings.setDensity(MainActivity.this,
                                w == 0 ? Settings.DENSE : (w == 2 ? Settings.LOOSE : Settings.NORMAL));
                        applyGridSize();   // 重建网格（列数与图块边长变化）
                    }
                });
    }

    private void showAutoPlayDialog() {
        TvDialog.pick(this, "自动放映（全屏看图时）",
                new String[]{"开 — 每 4 秒自动下一张", "暂停 — 手动切换"},
                Settings.autoPlay(this) ? 0 : 1, new TvDialog.OnPick() {
                    @Override
                    public void onPick(int w) {
                        Settings.setAutoPlay(MainActivity.this, w == 0);
                    }
                });
    }

    /** 幻灯片播放顺序：顺序 / 随机 */
    private void showOrderDialog() {
        TvDialog.pick(this, "播放顺序（自动放映时）",
                new String[]{"顺序 — 按网格顺序播放", "随机 — 每次随机挑一张"},
                Settings.shuffle(this) ? 1 : 0, new TvDialog.OnPick() {
                    @Override
                    public void onPick(int w) {
                        Settings.setShuffle(MainActivity.this, w == 1);
                    }
                });
    }

    /** 网格密度变了：重算边长与列数，重建当前网格 */
    private void applyGridSize() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        gridCols = Settings.columns(this);
        cellW = (dm.widthPixels - dp(GRID_PAD * 2) - pagerWidthPx()) / gridCols;
        thumbPx = cellW;
        grid.setNumColumns(gridCols);
        if (loaded) {
            selectedPos = 0;
            // 列数变了等于换了整套布局：重建视图并回到顶部
            adapter.notifyDataSetChanged();
            grid.setSelection(0);
            grid.post(new Runnable() {
                @Override
                public void run() {
                    paintHighlight();
                }
            });
        }
    }

    private void showAboutDialog() {
        String msg = "版本  v" + versionName() + "\n"
                + "照片来源  " + Photos.base + "\n\n"
                + "变更记录\n"
                + "2.3.0\n"
                + " · 新增照片不再需要重启 App：回到相册界面会自动同步，菜单新增「刷新相册」\n"
                + " · 索引不再走 HTTP 缓存，同名覆盖的照片也会显示新图\n"
                + "2.2.1\n"
                + " · 修复光标一跳出屏幕就乱跳：滚动改为按行号绝对定位，不再累积误差\n"
                + " · 高亮不再触发整表重绘，光标在窗口内可自由上下左右移动\n"
                + " · 上页/下页不再变灰，到顶到底时弹提示\n"
                + "2.2.0\n"
                + " · 电视桌面改用大横幅（banner），不再是桌面小图标\n"
                + " · 中文名：大屏相册\n"
                + " · 网格改为手机相册式密排：不显示文件名、图块铺满格子、间距收紧\n"
                + " · 网格密度可调：密（8列）/ 中（7列）/ 疏（5列）\n"
                + " · 右侧上下页按钮改窄，少占屏幕\n"
                + " · 修复光标只能停在第一行：现在网格是个大窗口，光标可自由上下移动，\n"
                + "   到边缘才整行滚动\n"
                + "2.1.0\n"
                + " · 图标放大，电视桌面更醒目\n"
                + " · 网格去掉横/竖角标\n"
                + " · 右侧新增上页/下页大按钮，一键翻一屏\n"
                + " · 对话框全部重绘：选中项与焦点清晰，输入框不再白底白字\n"
                + " · 新增播放顺序：顺序 / 随机\n"
                + "2.0.0\n"
                + " · 品牌重塑 TV-album：新图标 / 首页与全屏 UI 重做 / 开源工程化\n"
                + "1.3.1\n"
                + " · 修正关于页 v1.3.0 描述文字（列数固定5，仅图块大小变化）\n"
                + "1.3.0\n"
                + " · 网格增加一排：固定5列，中档图块缩至75%（约3排）\n"
                + " · 基本设置：缩略图大小（小/中/大）、自动放映开关\n"
                + "1.2.0\n"
                + " · 全屏 OK 进入 100% 放大，方向键平移，两级返回\n"
                + " · 多图窗口改正方形，横幅竖幅一眼可辨\n"
                + "1.1.2\n"
                + " · 彻底修复双橙框：选中状态改为唯一来源，OK 与高亮始终一致\n"
                + "1.1.1\n"
                + " · 修复 OK 打开的照片与边框提示不一致\n"
                + " · 返回键两级：先回目录选择，再按退出\n"
                + "1.1.0\n"
                + " · 选中照片放大 + 橙色边框高亮\n"
                + " · 遥控器按键全面适配\n"
                + " · 加载提速：图片单次下载 + 相邻预加载\n"
                + "1.0\n"
                + " · 首版：目录标签 / 网格 / 全屏看图 / 幻灯片";
        TvDialog.message(this, "关于", msg);
    }

    private void showServerDialog() {
        TvDialog.input(this, "图片服务器地址", Photos.base, new TvDialog.OnInput() {
            @Override
            public void onInput(String v) {
                Photos.base = v.endsWith("/") ? v.substring(0, v.length() - 1) : v;
                getSharedPreferences("cfg", MODE_PRIVATE).edit().putString("base", Photos.base).apply();
                sub.setText(Photos.base);
                reload();
            }
        });
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    private GradientDrawable focusBorder() {
        return UI.outline(0x00000000, UI.ACCENT, dp(3), dp(8));
    }

    /** 高亮：橙色圆角描边。密排下不放大，否则会压到相邻格子 */
    private void setHighlighted(View cell, boolean on) {
        if (cell == null) return;
        cell.animate().cancel();
        cell.setScaleX(1f);
        cell.setScaleY(1f);
        cell.setTranslationZ(on ? dp(6) : 0);
        Object tag = cell.getTag();
        if (tag instanceof ViewHolder) {
            ((ViewHolder) tag).ring.setBackground(on ? focusBorder() : null);
        }
    }

    /** 网格适配器：高亮只由 pos == selectedPos 决定，保证可见格子里只有一个橙框 */
    private class PhotoAdapter extends BaseAdapter {
        @Override
        public int getCount() { return Photos.view.size(); }

        @Override
        public Object getItem(int i) { return Photos.view.get(i); }

        @Override
        public long getItemId(int i) { return i; }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            ViewHolder vh;
            View v = convert;
            if (v == null) {
                vh = new ViewHolder();
                // 手机相册式单元格：正方形图块铺满，没有文件名、没有内边距
                FrameLayout cell = new FrameLayout(MainActivity.this);

                vh.box = new FrameLayout(MainActivity.this);
                vh.box.setBackground(UI.rounded(0xFF0B0E13, dp(6)));
                UI.clipRound(vh.box);
                vh.iv = new ImageView(MainActivity.this);
                // 手机相册式：正方形格子里居中裁切铺满，整面墙才齐整；
                // 完整构图留给全屏页看
                vh.iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                vh.box.addView(vh.iv, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
                cell.addView(vh.box, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

                // 选中描边单独一层盖在图片上：cell 没有内边距，画在背景上会被图块完全盖住
                vh.ring = new View(MainActivity.this);
                cell.addView(vh.ring, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

                cell.setTag(vh);
                v = cell;
            } else {
                vh = (ViewHolder) v.getTag();
            }

            // 必须显式给正方形尺寸：GridView 给子 view 的高度是无约束的，
            // 只写 MATCH_PARENT 会让格子高度跟着图片原始比例走，排出来参差不齐
            AbsListView.LayoutParams clp = (AbsListView.LayoutParams) v.getLayoutParams();
            if (clp == null || clp.width != thumbPx || clp.height != thumbPx) {
                v.setLayoutParams(new AbsListView.LayoutParams(thumbPx, thumbPx));
            }

            Photos.Item it = Photos.view.get(pos);
            vh.pos = pos;
            // 唯一高亮来源：网格持有焦点时，可见格子中只有 selectedPos 那一格是橙色
            setHighlighted(v, gridFocused && pos == selectedPos);
            // CENTER_CROP 只用到图片中心的方块，短边必须够大才不会糊
            Photos.loadThumb(vh.iv, it, thumbPx * 3 / 2);
            return v;
        }
    }

    private static class ViewHolder {
        FrameLayout box;
        ImageView iv;
        View ring;
        int pos;
    }
}
