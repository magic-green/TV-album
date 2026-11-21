package com.jsaiworld.tvalbum;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 全屏看图：
 *  - 全屏模式（FIT_CENTER）：← → 切图，OK 进入 100% 放大，返回退出到多图网格
 *  - 100% 放大模式（1:1 像素）：上下左右平移看局部，返回回到全屏
 */
public class ViewerActivity extends Activity {

    private static final int MODE_FIT = 0;
    private static final int MODE_ZOOM = 1;
    private static final int PAN_STEP = 160;   // 每次方向键平移像素

    private ImageView iv;
    private TextView caption;
    private TextView loading;
    private TextView hint;
    private int index;
    private int target;
    private int mode = MODE_FIT;

    // 放大模式：图片尺寸 + 当前平移偏移（图片左上角相对屏幕左上角）
    private int imgW, imgH, screenW, screenH;
    private float panX, panY;

    // 自动放映
    private final Handler h = new Handler();
    private final java.util.Random rnd = new java.util.Random();
    private boolean autoPlay = false;
    private final Runnable slide = new Runnable() {
        @Override
        public void run() {
            if (!autoPlay || mode != MODE_FIT || isFinishing()) return;
            nextSlide();
            h.postDelayed(this, Settings.SLIDE_INTERVAL);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        index = Photos.viewIndex;
        autoPlay = Settings.autoPlay(this);

        DisplayMetrics dm = getResources().getDisplayMetrics();
        screenW = dm.widthPixels;
        screenH = dm.heightPixels;
        target = Math.max(screenW, screenH);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(UI.BG);

        iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        root.addView(iv, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // 加载提示做成居中胶囊，不遮挡整屏
        loading = UI.pill(this, "加载中 …", 16, UI.TEXT, 0xCC0E1620, dp(20), dp(10));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        root.addView(loading, lp);

        // 右上角按键提示（内容随模式切换）
        hint = UI.pill(this, "", 12, UI.DIM, 0xCC0E1620, dp(14), dp(7));
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        hp.gravity = Gravity.TOP | Gravity.END;
        hp.topMargin = dp(18);
        hp.rightMargin = dp(20);
        root.addView(hint, hp);

        // 底部信息条：橙色竖条 + 说明文字
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.HORIZONTAL);
        info.setGravity(Gravity.CENTER_VERTICAL);
        info.setBackground(UI.rounded(0xD90E1620, dp(12)));
        info.setPadding(dp(14), dp(9), dp(20), dp(9));

        View accentBar = new View(this);
        accentBar.setBackgroundColor(UI.ACCENT);
        info.addView(accentBar, new LinearLayout.LayoutParams(dp(3), dp(22)));

        caption = new TextView(this);
        caption.setTextColor(UI.TEXT);
        caption.setTextSize(14);
        caption.setPadding(dp(12), 0, 0, 0);
        info.addView(caption, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        ip.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        ip.bottomMargin = dp(22);
        root.addView(info, ip);

        setContentView(root);
        android.util.Log.i("TVAlbum", "ViewerActivity.onCreate index=" + index + " total=" + Photos.view.size());
        showFit();
    }

    /** 全屏适配模式：显示预览图（长边1600），FIT_CENTER 完整铺进屏幕 */
    private void showFit() {
        mode = MODE_FIT;
        if (Photos.view.isEmpty()) {
            loading.setText("没有照片");
            return;
        }
        if (index < 0) index = 0;
        if (index >= Photos.view.size()) index = 0;
        Photos.Item it = Photos.view.get(index);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        boolean cached = Photos.peekPreview(it, target);
        loading.setVisibility(View.VISIBLE);
        if (!cached) {
            loading.setText("加载中 …");
            // 先拿网格缩略图占位：大图从 PC 拉取要几秒，全黑很难看
            Photos.loadThumb(iv, it, target);
        }
        caption.setText(cap(it));
        updateHint();
        Photos.loadPreview(iv, it, target, new Photos.LoadCallback() {
            @Override
            public void onReady(boolean ok) {
                if (mode != MODE_FIT) return;   // 期间已切到放大模式，忽略旧回调
                if (ok) loading.setVisibility(View.GONE);
                else loading.setText("加载失败");
                // 放映节奏从"图真正看得见"开始算，否则大图还没下载完就被切走了
                if (autoPlay && Photos.view.size() > 1) {
                    h.removeCallbacks(slide);
                    h.postDelayed(slide, Settings.SLIDE_INTERVAL);
                }
            }
        });
        // 预加载左右相邻图：切图直接命中内存缓存
        int n = Photos.view.size();
        Photos.preload(Photos.view.get((index + 1) % n), target);
        Photos.preload(Photos.view.get((index - 1 + n) % n), target);

        // 自动放映：等加载完成后开始计时（见上），这里只留一个兜底，
        // 防止网络卡死时 onReady 永不回来导致放映卡住
        h.removeCallbacks(slide);
        if (autoPlay && n > 1) h.postDelayed(slide, Settings.SLIDE_INTERVAL + 8000);
    }

    /** 底部信息：文件名/目录/尺寸/序号 + 橙色高亮的状态后缀。 */
    private CharSequence cap(Photos.Item it) {
        String head = it.name + "    " + it.folder
                + (it.w > 0 ? "    " + it.w + "×" + it.h : "")
                + "    " + (index + 1) + "/" + Photos.view.size();
        String tail = mode == MODE_ZOOM ? "[100% 放大 · 方向键平移]"
                : (autoPlay ? (Settings.shuffle(this) ? "[自动放映 · 随机]" : "[自动放映中]") : "");
        if (tail.isEmpty()) return head;
        SpannableString ss = new SpannableString(head + "    " + tail);
        int start = head.length() + 4;
        ss.setSpan(new ForegroundColorSpan(UI.ACCENT), start, ss.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        ss.setSpan(new StyleSpan(Typeface.BOLD), start, ss.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return ss;
    }

    /** 右上角提示随模式变化。 */
    private void updateHint() {
        if (mode == MODE_ZOOM) {
            hint.setText("方向键 平移    OK / 返回 回全屏");
        } else {
            hint.setText(autoPlay ? "← → 切图    OK 放大    自动放映中"
                    : "← → 切图    OK 放大    返回 网格");
        }
    }

    /** 进入 100% 放大：加载高清图（长边3200），1:1 像素显示，初始居中 */
    private void enterZoom() {
        if (Photos.view.isEmpty()) return;
        mode = MODE_ZOOM;
        h.removeCallbacks(slide);   // 放大模式暂停自动放映
        final Photos.Item it = Photos.view.get(index);
        loading.setVisibility(View.VISIBLE);
        loading.setText("加载高清中 …");
        caption.setText(cap(it));
        updateHint();
        Photos.loadZoom(iv, it, new Photos.LoadCallback() {
            @Override
            public void onReady(boolean ok) {
                if (mode != MODE_ZOOM) return;
                if (!ok) {
                    loading.setText("高清图加载失败");
                    return;
                }
                loading.setVisibility(View.GONE);
                iv.setScaleType(ImageView.ScaleType.MATRIX);
                BitmapDrawable d = (BitmapDrawable) iv.getDrawable();
                if (d == null || d.getBitmap() == null) return;
                Bitmap bm = d.getBitmap();
                imgW = bm.getWidth();
                imgH = bm.getHeight();
                // 初始显示图片中心
                panX = (screenW - imgW) / 2f;
                panY = (screenH - imgH) / 2f;
                clampPan();
                applyMatrix();
                android.util.Log.i("TVAlbum", "ZOOM 100% img=" + imgW + "x" + imgH
                        + " screen=" + screenW + "x" + screenH + " pan=" + panX + "," + panY);
            }
        });
    }

    private void applyMatrix() {
        Matrix m = new Matrix();
        m.setTranslate(panX, panY);
        iv.setImageMatrix(m);
    }

    /** 限制平移范围：图片始终至少有 1 像素留在屏幕里 */
    private void clampPan() {
        float margin = dp(40);
        float minX = screenW - imgW - margin;
        float minY = screenH - imgH - margin;
        float maxX = margin;
        float maxY = margin;
        if (imgW <= screenW) panX = (screenW - imgW) / 2f;
        else if (panX < minX) panX = minX;
        else if (panX > maxX) panX = maxX;
        if (imgH <= screenH) panY = (screenH - imgH) / 2f;
        else if (panY < minY) panY = minY;
        else if (panY > maxY) panY = maxY;
    }

    private void pan(float dx, float dy) {
        panX += dx;
        panY += dy;
        clampPan();
        applyMatrix();
    }

    private void step(int d) {
        if (Photos.view.isEmpty()) return;
        index = (index + d + Photos.view.size()) % Photos.view.size();
        showFit();
    }

    /** 自动放映的下一张：顺序按网格走，随机则换一张不同的 */
    private void nextSlide() {
        int n = Photos.view.size();
        if (n <= 1) return;
        if (Settings.shuffle(this)) {
            int next = index;
            while (next == index) next = rnd.nextInt(n);
            index = next;
            showFit();
        } else {
            step(1);
        }
    }

    /**
     * 用 dispatchKeyEvent（Activity 层最优先）处理按键，避免 onKeyDown 被子 view 吞掉。
     * 所有按键只在 ACTION_DOWN 响应一次（长按 repeat 忽略），BACK 交给 onBackPressed。
     */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int kc = event.getKeyCode();
        if (event.getAction() != KeyEvent.ACTION_DOWN) {
            // UP / MULTIPLE 不再处理；但 BACK 的 UP 必须放行给系统触发 onBackPressed
            if (kc == KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event);
            return true;
        }
        if (mode == MODE_ZOOM) {
            switch (kc) {
                case KeyEvent.KEYCODE_DPAD_LEFT:  pan(PAN_STEP, 0); return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT: pan(-PAN_STEP, 0); return true;
                case KeyEvent.KEYCODE_DPAD_UP:    pan(0, PAN_STEP); return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:  pan(0, -PAN_STEP); return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                    showFit();   // 放大模式再按 OK 回到全屏（可选便利）
                    return true;
                default:
                    return super.dispatchKeyEvent(event);
            }
        }
        // 全屏模式
        switch (kc) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_UP:
                step(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_DOWN:
                step(1);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                android.util.Log.i("TVAlbum", "Viewer OK -> enterZoom");
                enterZoom();   // 全屏 → 100% 放大
                return true;
            default:
                return super.dispatchKeyEvent(event);
        }
    }

    @Override
    public void onBackPressed() {
        if (mode == MODE_ZOOM) {
            showFit();   // 第一次返回：放大 → 全屏
        } else {
            finish();    // 第二次返回：全屏 → 多图网格
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        h.removeCallbacks(slide);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
