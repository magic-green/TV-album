package com.jsaiworld.tvalbum;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 照片数据 + 网络加载（零第三方依赖，纯框架 API） */
public class Photos {

    public static class Item {
        public String id = "", name = "", folder = "", thumb = "", preview = "", zoom = "", full = "";
        public int w = 0, h = 0;
        public long size = 0;
        /** 服务端给的内容版本（mtime-size）。同名文件被覆盖时它会变，用来让缓存失效。 */
        public String rev = "";
    }

    public static final String DEF_BASE = "http://192.168.1.100:8898";
    public static String base = DEF_BASE;

    public static final List<Item> all = new ArrayList<>();
    public static final List<String> folders = new ArrayList<>();
    /** 当前筛选出来的列表 + 全屏查看时的游标 */
    public static List<Item> view = new ArrayList<>();
    public static int viewIndex = 0;

    public interface Callback {
        /**
         * @param err     非 null 表示失败
         * @param changed 索引内容是否与上一次不同（用来决定要不要重排网格）
         */
        void onDone(String err, boolean changed);
    }
    /** 图片加载完成回调（ok=false 表示失败） */
    public interface LoadCallback { void onReady(boolean ok); }

    private static final ExecutorService pool = Executors.newFixedThreadPool(6);
    public static final Handler main = new Handler(Looper.getMainLooper());
    /** 上一次成功加载的索引版本，用于判断"有没有变化"（省掉一次全表比对，也避免无谓重排） */
    private static String lastRev = "";

    private static final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(
            (int) (Runtime.getRuntime().maxMemory() / 1024 / 8)) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount() / 1024;
        }
    };

    public static HttpURLConnection open(String url) throws Exception {
        return open(url, true);
    }

    /**
     * @param useCache 图片（缩略图/预览图）可以走 HTTP 缓存，服务端给的是 immutable；
     *                 但**索引绝对不能缓存**，否则加了新照片也永远拿到旧列表。
     */
    public static HttpURLConnection open(String url, boolean useCache) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection(Proxy.NO_PROXY);
        c.setConnectTimeout(8000);
        c.setReadTimeout(40000);
        c.setUseCaches(useCache);
        if (!useCache) c.setRequestProperty("Cache-Control", "no-cache, no-store");
        c.connect();
        return c;
    }

    /**
     * 拉取索引。
     *
     * @param rescan true 时让服务端先扫一遍照片目录再返回（电视端「刷新相册」用），
     *               一次请求就能拿到刚新增的照片，不用等后台扫描周期。
     */
    public static void fetchIndex(final boolean rescan, final Callback cb) {
        pool.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    // 时间戳参数是双保险：个别系统的 HTTP 栈会无视 no-cache 复用旧响应
                    String url = base + "/api/index.json?t=" + System.currentTimeMillis()
                            + (rescan ? "&rescan=1" : "");
                    HttpURLConnection c = open(url, false);
                    InputStream is = new BufferedInputStream(c.getInputStream());
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
                    is.close();
                    c.disconnect();
                    // 1577 条 JSON 解析放在后台线程，不阻塞 UI（旧版在主线程解析，
                    // 启动时会多卡几百毫秒）
                    JSONObject root = new JSONObject(new String(bo.toByteArray(), "UTF-8"));
                    final JSONArray fs = root.optJSONArray("folders");
                    final JSONArray its = root.optJSONArray("items");
                    final String newRev = root.optString("rev", "");
                    final List<Item> parsed = new ArrayList<>();
                    final List<String> parsedFolders = new ArrayList<>();
                    if (fs != null) for (int i = 0; i < fs.length(); i++) parsedFolders.add(fs.optString(i));
                    if (its != null) {
                        for (int i = 0; i < its.length(); i++) {
                            try {
                                JSONObject o = its.getJSONObject(i);
                                Item it = new Item();
                                it.id = o.optString("id");
                                it.name = o.optString("name");
                                it.folder = o.optString("folder");
                                it.thumb = o.optString("thumb");
                                it.preview = o.optString("preview");
                                it.zoom = o.optString("zoom");
                                it.full = o.optString("full");
                                it.w = o.optInt("w");
                                it.h = o.optInt("h");
                                it.size = o.optLong("size");
                                it.rev = o.optString("rev", "");
                                parsed.add(it);
                            } catch (Exception ignore) {
                            }
                        }
                    }
                    final boolean changed = isDifferent(parsed, newRev);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            folders.clear();
                            folders.addAll(parsedFolders);
                            all.clear();
                            all.addAll(parsed);
                            if (!newRev.isEmpty()) lastRev = newRev;
                            cb.onDone(null, changed);
                        }
                    });
                } catch (final Exception e) {
                    final String fe = e.getClass().getSimpleName() + ": " + e.getMessage();
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            cb.onDone(fe, false);
                        }
                    });
                }
            }
        });
    }

    /** 新拉到的索引和内存里的那份是不是同一份内容 */
    private static boolean isDifferent(List<Item> parsed, String newRev) {
        if (all.isEmpty()) return !parsed.isEmpty();
        if (parsed.size() != all.size()) return true;
        if (!newRev.isEmpty() && newRev.equals(lastRev)) return false;   // 服务端说没变
        // 服务端没给 rev（旧版本）或 rev 变了：逐条比对 id + 内容版本
        for (int i = 0; i < parsed.size(); i++) {
            Item a = all.get(i), b = parsed.get(i);
            if (!a.id.equals(b.id)) return true;
            if (!a.rev.equals(b.rev) || a.size != b.size) return true;
        }
        return false;
    }

    /** 图片缓存键：带上内容版本，同名文件被覆盖后旧缓存自动失配，不会显示旧图 */
    private static String keyOf(String prefix, Item it) {
        return prefix + ":" + it.id + "@" + (it.rev == null ? "" : it.rev);
    }

    /** 网格缩略图 */
    public static void loadThumb(final ImageView iv, final Item it, final int target) {
        final String key = keyOf("t", it);
        Bitmap hit = cache.get(key);
        if (hit != null) {
            iv.setImageBitmap(hit);
            return;
        }
        iv.setImageBitmap(null);
        iv.setTag(key);
        pool.execute(new Runnable() {
            @Override
            public void run() {
                final Bitmap b = decode(base + it.thumb, target);
                if (b == null) return;
                cache.put(key, b);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (key.equals(iv.getTag())) iv.setImageBitmap(b);
                    }
                });
            }
        });
    }

    /** 全屏预览图（带回调：加载完成/失败都会回调一次） */
    public static void loadPreview(final ImageView iv, final Item it, final int target,
                                   final LoadCallback cb) {
        final String key = keyOf("p", it);
        Bitmap hit = cache.get(key);
        if (hit != null) {
            iv.setImageBitmap(hit);
            if (cb != null) cb.onReady(true);
            return;
        }
        iv.setImageBitmap(null);
        iv.setTag(key);
        pool.execute(new Runnable() {
            @Override
            public void run() {
                final Bitmap b = decode(base + it.preview, target);
                if (b != null) cache.put(key, b);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (key.equals(iv.getTag())) {
                            iv.setImageBitmap(b);
                            if (cb != null) cb.onReady(b != null);
                        } else if (cb != null) {
                            cb.onReady(false);
                        }
                    }
                });
            }
        });
    }

    /** 后台预加载（网格邻项 / 全屏相邻图），不更新 UI */
    public static void preload(final Item it, final int target) {
        if (it == null) return;
        final String key = keyOf("p", it);
        if (cache.get(key) != null) return;
        pool.execute(new Runnable() {
            @Override
            public void run() {
                Bitmap b = decode(base + it.preview, target);
                if (b != null) cache.put(key, b);
            }
        });
    }

    /** 查询预览图是否已在内存缓存（用于跳过"加载中"提示） */
    public static boolean peekPreview(Item it, int target) {
        return it != null && cache.get(keyOf("p", it)) != null;
    }

    /**
     * 100% 放大用的高清图（服务端 /z/，长边 3200）。
     * 用单独的缓存键，且不做降采样（target 传 99999）——放大模式要的是原始像素。
     */
    public static void loadZoom(final ImageView iv, final Item it, final LoadCallback cb) {
        final String key = keyOf("z", it);
        Bitmap hit = cache.get(key);
        if (hit != null) {
            iv.setImageBitmap(hit);
            if (cb != null) cb.onReady(true);
            return;
        }
        iv.setTag(key);
        pool.execute(new Runnable() {
            @Override
            public void run() {
                final Bitmap b = decode(base + it.zoom, 99999);
                if (b != null) cache.put(key, b);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (key.equals(iv.getTag())) {
                            iv.setImageBitmap(b);
                            if (cb != null) cb.onReady(b != null);
                        }
                    }
                });
            }
        });
    }

    /**
     * 单次下载解码：一次 HTTP 连接把整个文件读进内存，
     * 先在内存里量尺寸算 inSampleSize，再从字节数组解码。
     * 旧版对同一个 URL 开两次连接下载两遍，局域网也要多等一个来回。
     */
    public static Bitmap decode(String url, int target) {
        try {
            HttpURLConnection c = open(url);
            InputStream is = new BufferedInputStream(c.getInputStream());
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
            is.close();
            c.disconnect();
            byte[] data = bo.toByteArray();

            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (o.outWidth <= 0) return null;
            int sample = 1;
            while (o.outWidth / (sample * 2) >= target && o.outHeight / (sample * 2) >= target) sample *= 2;
            o.inJustDecodeBounds = false;
            o.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(data, 0, data.length, o);
        } catch (Exception e) {
            return null;
        }
    }
}
