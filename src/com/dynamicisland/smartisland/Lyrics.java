package com.dynamicisland.smartisland;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 歌词：多源匹配 + 本地评分 + 磁盘缓存。
 *
 * 为什么不是「一个接口走到底」：
 *  - lrclib 的 /api/get 要求 歌名 + 歌手 + 时长 完全对齐，第三方播放器给的
 *    metadata 里带 "(feat. xxx)"、"- Remastered"、时长偏差一两秒都会 404；
 *  - 有些歌（尤其华语）只在网易云有，有些只在 lrclib 有。
 * 所以改成：拿纯歌名去各源「宽搜」，再在本地按 标题/歌手/时长 打分挑最像的一条。
 */
public class Lyrics {

    private static final String TAG = "SmartIslandLyrics";

    /** 当前歌曲的歌词（null = 无） */
    public static volatile String[] lines = null;
    public static volatile long[] times = null;
    /** 当前歌曲标识，用于判断是否需要重新拉取 */
    public static volatile String key = null;
    /** 0=空闲 1=匹配中 2=已拿到 3=确认没有 */
    public static volatile int status = 0;

    private static final Handler h = new Handler(Looper.getMainLooper());
    private static final Pattern TIME = Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?\\]");

    private static Context app;
    private static SettingsStore prefs;
    private static File dir;
    private static Runnable pending;
    private static String pendingKey;
    /** 失败的歌 60 秒内不再重试，避免播放器每次状态回调都发一遍请求 */
    private static String failKey;
    private static long failAt;
    /** 解析结果的内存缓存：同一首歌来回切换时直接上屏，不再出现「匹配中」 */
    private static final java.util.LinkedHashMap<String, Parsed> mem =
            new java.util.LinkedHashMap<String, Parsed>(8, 0.75f, true) {
                @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, Parsed> e) {
                    return size() > 6;
                }
            };

    public static void attach(Context c) {
        if (app == null) {
            app = c.getApplicationContext();
            prefs = new SettingsStore(app);
            dir = new File(app.getFilesDir(), "lrc");
            if (!dir.exists()) dir.mkdirs();
        }
    }

    /**
     * 切歌时调用；相同歌曲忽略。
     * 先同步查内存 / 磁盘缓存 —— 命中就立刻上屏，不闪「正在匹配」；
     * 只有真的没有缓存时，才防抖 350ms 后走网络。
     */
    public static void request(final String title, final String artist, final String album,
                               final long durationMs) {
        if (title == null || title.trim().isEmpty()) return;
        if (prefs != null && !prefs.lyricsEnabled()) return;
        final String k = (title + "\u0001" + (artist == null ? "" : artist)).toLowerCase();
        if (k.equals(key)) return;
        if (k.equals(pendingKey) && pending != null) return;
        if (k.equals(failKey) && System.currentTimeMillis() - failAt < 60000) return;

        Parsed hit = cached(k, durationMs);
        if (hit != null) {
            if (pending != null) { h.removeCallbacks(pending); pending = null; pendingKey = null; }
            key = k;
            lines = hit.lines;
            times = hit.times;
            status = 2;
            IslandController.get().notifyChanged();
            return;
        }

        if (pending != null) h.removeCallbacks(pending);
        pendingKey = k;
        pending = new Runnable() {
            @Override public void run() {
                pending = null;
                pendingKey = null;
                if (k.equals(key) && status == 2) return;
                if (prefs == null || !prefs.lyricsEnabled()) return;
                key = k;
                Lyrics.lines = null;
                Lyrics.times = null;
                status = 1;
                IslandController.get().notifyChanged();
                background(k, title, artist, album, durationMs);
            }
        };
        h.postDelayed(pending, 350);
    }

    /** 同步取缓存：内存 → 磁盘，命中即解析 */
    private static Parsed cached(String k, long durationMs) {
        synchronized (mem) {
            Parsed p = mem.get(k);
            if (p != null && p.lines != null && p.lines.length > 0) return p;
        }
        String lrc = readCache(k);
        if (lrc == null || lrc.isEmpty()) return null;
        Parsed p = parse(lrc, durationMs);
        if (p == null || p.lines == null || p.lines.length == 0) return null;
        synchronized (mem) { mem.put(k, p); }
        return p;
    }

    /** 无歌可播时清空 */
    public static void clear() {
        if (pending != null) {
            h.removeCallbacks(pending);
            pending = null;
            pendingKey = null;
        }
        key = null;
        lines = null;
        times = null;
        status = 0;
        failKey = null;
        failAt = 0;
    }

    /** 演示模式：内置一段原创短句，方便在没有任何播放器时看到完整效果 */
    public static void useDemo(long durationMs) {
        String[] ls = {
                "夜色把窗台慢慢染蓝",
                "风把没说完的话吹散",
                "我把心事折成小船",
                "顺着月光 漂到你身边",
                "如果你也刚好没睡",
                "就一起听完这一遍"
        };
        long start = 6000, step = 9000;
        long[] tm = new long[ls.length];
        for (int i = 0; i < ls.length; i++) tm[i] = start + i * step;
        key = "\u0000demo";
        lines = ls;
        times = tm;
        status = 2;
        failKey = null;
        failAt = 0;
    }

    private static void background(final String k, final String title, final String artist,
                                   final String album, final long durationMs) {
        new Thread(new Runnable() {
            @Override public void run() {
                String lrc = readCache(k);
                if (lrc == null && prefs.onlineLyrics()) lrc = fetch(k, title, artist, album, durationMs);
                if (lrc == null) {
                    publish(k, null, null);
                    scheduleRetry(k, title, artist, album, durationMs);
                    return;
                }
                final Parsed p = parse(lrc, durationMs);
                if (p == null || p.lines.length == 0) {
                    publish(k, null, null);
                    scheduleRetry(k, title, artist, album, durationMs);
                    return;
                }
                publish(k, p.lines, p.times);
            }
        }, "lyrics").start();
    }

    /** 失败后 45 秒静默重试一次：不把状态改回「加载中」，界面就不会闪 */
    private static void scheduleRetry(final String k, final String title, final String artist,
                                      final String album, final long durationMs) {
        h.postDelayed(new Runnable() {
            @Override public void run() {
                if (!k.equals(key) || status != 3) return;
                if (prefs == null || !prefs.onlineLyrics()) return;
                failKey = null;
                failAt = 0;
                background(k, title, artist, album, durationMs);
            }
        }, 45000);
    }

    private static void publish(final String k, final String[] ls, final long[] ts) {
        // 先写状态字段（volatile），再通知重绘：即使主线程一时间忙，
        // 下一帧绘制也能直接拿到歌词，不会出现「已经拿到却还显示暂无歌词」。
        if (!k.equals(key)) return;
        lines = ls;
        times = ts;
        if (ls == null) {
            status = 3;
            // 关键：不清 key。清了的话播放器下一次状态回调会重新走一遍
            // 「加载中 → 失败」，表现就是歌词动不动闪一下「加载」。
            failKey = k;
            failAt = System.currentTimeMillis();
        } else {
            status = 2;
            failKey = null;
            failAt = 0;
            Parsed p = new Parsed();
            p.lines = ls;
            p.times = ts;
            synchronized (mem) { mem.put(k, p); }
        }
        h.post(new Runnable() {
            @Override public void run() {
                IslandController.get().notifyChanged();
            }
        });
    }

    // ================= 网络 =================

    private static String fetch(String k, String title, String artist, String album, long durationMs) {
        String lrc = null;
        try {
            lrc = fromLrclib(title, artist, durationMs);
            if (lrc != null) Log.i(TAG, "hit lrclib: " + title);
        } catch (Throwable t) {
            Log.w(TAG, "lrclib " + t.getClass().getSimpleName());
        }
        if (lrc == null) {
            try {
                lrc = fromNetease(title, artist, durationMs);
                if (lrc != null) Log.i(TAG, "hit netease: " + title);
            } catch (Throwable t) {
                Log.w(TAG, "netease " + t.getClass().getSimpleName());
            }
        }
        if (lrc != null) writeCache(k, lrc);
        return lrc;
    }

    /** lrclib：宽搜纯歌名 → 本地打分挑最像的一条 */
    private static String fromLrclib(String title, String artist, long durationMs) {
        String q = queryTitle(title);
        JSONArray arr = lrclibSearch(q);
        if ((arr == null || arr.length() == 0) && artist != null && !artist.isEmpty()) {
            arr = lrclibSearch(q + " " + artist);
        }
        if (arr == null) return null;

        String best = null;
        double bestScore = 0;
        for (int i = 0; i < arr.length() && i < 20; i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String s = o.optString("syncedLyrics", "");
            if (s == null || s.trim().isEmpty() || "null".equals(s)) continue;
            double sc = score(o.optString("trackName", ""), o.optString("artistName", ""),
                    (long) o.optDouble("duration", 0), title, artist, durationMs);
            if (sc > bestScore) { bestScore = sc; best = s; }
        }
        Log.i(TAG, "lrclib q=" + q + " n=" + arr.length() + " best=" + bestScore);
        return bestScore >= 58 ? best : null;
    }

    private static JSONArray lrclibSearch(String q) {
        try {
            String body = http("https://lrclib.net/api/search?q=" + enc(q), null);
            if (body == null || body.isEmpty()) return null;
            return new JSONArray(body);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 网易云：中文歌覆盖最好；搜索接口对部分无版权歌仍能给出 id */
    private static String fromNetease(String title, String artist, long durationMs)
            throws Exception {
        String q = queryTitle(title) + (artist == null || artist.isEmpty() ? "" : " " + artist);
        String body = http("https://music.163.com/api/search/get?s=" + enc(q)
                + "&type=1&limit=10", "https://music.163.com/");
        if (body == null || body.isEmpty()) return null;
        JSONObject root = new JSONObject(body);
        JSONObject r = root.optJSONObject("result");
        if (r == null) return null;
        JSONArray songs = r.optJSONArray("songs");
        if (songs == null || songs.length() == 0) return null;

        long bestId = 0;
        double bestScore = 0;
        for (int i = 0; i < songs.length(); i++) {
            JSONObject o = songs.optJSONObject(i);
            if (o == null) continue;
            StringBuilder ar = new StringBuilder();
            JSONArray artists = o.optJSONArray("artists");
            if (artists != null) {
                for (int j = 0; j < artists.length(); j++) {
                    JSONObject a = artists.optJSONObject(j);
                    if (a == null) continue;
                    if (ar.length() > 0) ar.append('/');
                    ar.append(a.optString("name", ""));
                }
            }
            double sc = score(o.optString("name", ""), ar.toString(),
                    o.optLong("duration", 0) / 1000L, title, artist, durationMs);
            if (sc > bestScore) { bestScore = sc; bestId = o.optLong("id", 0); }
        }
        Log.i(TAG, "netease n=" + songs.length() + " best=" + bestScore + " id=" + bestId);
        if (bestId == 0 || bestScore < 58) return null;

        String lb = http("https://music.163.com/api/song/lyric?id=" + bestId
                + "&lv=-1&kv=-1&tv=-1", "https://music.163.com/");
        if (lb == null || lb.isEmpty()) return null;
        JSONObject lo = new JSONObject(lb);
        JSONObject lrcObj = lo.optJSONObject("lrc");
        String s = lrcObj == null ? null : lrcObj.optString("lyric", null);
        if (s == null || s.trim().isEmpty() || "null".equals(s)) return null;
        return s;
    }

    // ================= 匹配打分 =================

    /**
     * 标题 0~100 + 歌手 0~42 + 时长 0~32，60 分以上才认为「是这首歌」。
     * 时长差太远会倒扣，用来排除同名翻唱 / 现场版。
     */
    private static double score(String candTitle, String candArtist, long candDurS,
                                String wantTitle, String wantArtist, long wantDurMs) {
        String a = norm(candTitle), b = norm(wantTitle);
        if (a.isEmpty() || b.isEmpty()) return 0;

        double s;
        if (a.equals(b)) s = 100;
        else if (a.contains(b) || b.contains(a)) s = 70;
        else s = 48.0 * lcs(a, b) / Math.max(1, Math.max(a.length(), b.length()));

        if (wantArtist != null && !wantArtist.trim().isEmpty()) {
            String x = norm(candArtist), y = norm(wantArtist);
            if (!x.isEmpty() && (x.contains(y) || y.contains(x))) s += 42;
            else s += 14 * overlap(x, y);
        } else {
            s += 20;
        }

        if (wantDurMs > 20000 && candDurS > 0) {
            long d = Math.abs(candDurS - wantDurMs / 1000L);
            if (d <= 3) s += 32;
            else if (d <= 8) s += 18;
            else if (d <= 20) s += 5;
            else if (d > 60) s -= 25;
        }
        return s;
    }

    /** 归一化：去括号内容、去 feat/remaster 等尾巴、去标点、小写 */
    private static String norm(String s) {
        if (s == null) return "";
        String t = s.toLowerCase();
        t = t.replaceAll("[\\(\\)\\[\\]\\{\\}（）【】]", " ");
        t = t.replaceAll("(?i)\\b(feat|ft|featuring|prod|remaster(ed)?|live|version|edit|mix|acoustic|demo)\\b.*$", " ");
        t = t.replaceAll("[\\p{Punct}\\s·•・、，。！？：；“”‘’…—-]+", "");
        return t.trim();
    }

    /** 送去搜索的歌名：只去掉括号与破折号尾巴，保留原始大小写与空格 */
    private static String queryTitle(String title) {
        if (title == null) return "";
        String t = title.replaceAll("[\\(\\)\\[\\]（）【】]", " ");
        t = t.replaceAll("(?i)\\s*[-–—]\\s*(remaster(ed)?|live|acoustic|demo|version|edit).*$", " ");
        t = t.replaceAll("(?i)\\b(feat\\.?|ft\\.?|featuring)\\s+.*$", " ");
        return t.replaceAll("\\s+", " ").trim();
    }

    private static int lcs(String a, String b) {
        int n = a.length(), m = b.length();
        if (n == 0 || m == 0) return 0;
        if (n * m > 40000) {   // 太长就退化成前缀比较，避免卡线程
            int i = 0;
            while (i < n && i < m && a.charAt(i) == b.charAt(i)) i++;
            return i;
        }
        int[] prev = new int[m + 1];
        int[] cur = new int[m + 1];
        int best = 0;
        for (int i = 1; i <= n; i++) {
            for (int j = 1; j <= m; j++) {
                cur[j] = a.charAt(i - 1) == b.charAt(j - 1) ? prev[j - 1] + 1 : 0;
                if (cur[j] > best) best = cur[j];
            }
            int[] tmp = prev; prev = cur; cur = tmp;
            java.util.Arrays.fill(cur, 0);
        }
        return best;
    }

    private static double overlap(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) return 0;
        String[] ta = a.split("[/&,]");
        String[] tb = b.split("[/&,]");
        int hit = 0;
        for (String x : ta) {
            for (String y : tb) {
                if (x.isEmpty() || y.isEmpty()) continue;
                if (x.contains(y) || y.contains(x)) { hit++; break; }
            }
        }
        return ta.length == 0 ? 0 : Math.min(1.0, hit / (double) ta.length);
    }

    private static String http(String url, String referer) throws Exception {
        HttpURLConnection cn = (HttpURLConnection) new URL(url).openConnection();
        cn.setConnectTimeout(4500);
        cn.setReadTimeout(6000);
        cn.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile");
        cn.setRequestProperty("Accept", "application/json, text/plain, */*");
        if (referer != null) cn.setRequestProperty("Referer", referer);
        try {
            int code = cn.getResponseCode();
            if (code != 200) return "";
            InputStream in = cn.getInputStream();
            BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String s;
            while ((s = r.readLine()) != null) sb.append(s).append('\n');
            r.close();
            return sb.toString();
        } finally {
            try { cn.disconnect(); } catch (Throwable ignored) {}
        }
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (Throwable t) { return s; }
    }

    // ================= 解析 =================

    public static class Parsed {
        public String[] lines;
        public long[] times;
    }

    public static Parsed parse(String raw, long durationMs) {
        List<long[]> ts = new ArrayList<>();
        List<String> tx = new ArrayList<>();
        String[] rows = raw.replace("\r", "").split("\n");
        for (String row : rows) {
            if (row == null) continue;
            String line = row.trim();
            if (line.isEmpty()) continue;
            Matcher m = TIME.matcher(line);
            int lastEnd = -1;
            long t = -1;
            while (m.find()) {
                t = toMs(m);
                lastEnd = m.end();
            }
            if (lastEnd < 0) continue;         // 没有时间标签 → 认为是纯文本歌词，走下面兜底
            String text = line.substring(lastEnd).trim();
            if (text.isEmpty()) continue;
            ts.add(new long[]{t});
            tx.add(text);
        }

        if (tx.size() >= 2 && ts.size() == tx.size()) {
            List<Integer> idx = new ArrayList<>();
            for (int i = 0; i < ts.size(); i++) idx.add(i);
            Collections.sort(idx, new Comparator<Integer>() {
                @Override public int compare(Integer a, Integer b) {
                    return Long.compare(ts.get(a)[0], ts.get(b)[0]);
                }
            });
            String[] ls = new String[idx.size()];
            long[] tm = new long[idx.size()];
            for (int i = 0; i < idx.size(); i++) {
                ls[i] = tx.get(idx.get(i));
                tm[i] = ts.get(idx.get(i))[0];
            }
            Parsed p = new Parsed();
            p.lines = ls;
            p.times = tm;
            return p;
        }

        // 纯文本歌词：按总时长平均分配，仍然能滚动
        List<String> plain = new ArrayList<>();
        for (String row : rows) {
            String line = row == null ? "" : row.trim();
            if (line.isEmpty()) continue;
            if (TIME.matcher(line).find()) continue;
            plain.add(line);
        }
        if (plain.size() < 2) return null;
        long dur = durationMs > 30000 ? durationMs : Math.max(60000, plain.size() * 4000L);
        String[] ls = plain.toArray(new String[0]);
        long[] tm = new long[ls.length];
        for (int i = 0; i < ls.length; i++) tm[i] = (long) (dur * (i / (double) ls.length));
        Parsed p = new Parsed();
        p.lines = ls;
        p.times = tm;
        return p;
    }

    private static long toMs(Matcher m) {
        try {
            long min = Long.parseLong(m.group(1));
            long sec = Long.parseLong(m.group(2));
            String f = m.group(3);
            long ms = 0;
            if (f != null) {
                if (f.length() == 1) ms = Long.parseLong(f) * 100;
                else if (f.length() == 2) ms = Long.parseLong(f) * 10;
                else ms = Long.parseLong(f);
            }
            return min * 60000 + sec * 1000 + ms;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 与 {@link #indexAt} 相同，但不做 120ms 预判：滚动动画需要严格的换句时刻 */
    public static int indexAtExact(long posMs) {
        long[] tm = times;
        if (tm == null || tm.length == 0) return -1;
        int lo = 0, hi = tm.length - 1, ans = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (tm[mid] <= posMs) { ans = mid; lo = mid + 1; }
            else hi = mid - 1;
        }
        return ans;
    }

    /** 当前应高亮的行；返回 -1 表示还没到第一句 */
    public static int indexAt(long posMs) {
        long[] tm = times;
        if (tm == null || tm.length == 0) return -1;
        int lo = 0, hi = tm.length - 1, ans = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (tm[mid] <= posMs + 120) { ans = mid; lo = mid + 1; }
            else hi = mid - 1;
        }
        return ans;
    }

    /** 行间插值：0~1，用于让歌词平滑上移而不是硬跳 */
    public static float progressToNext(long posMs) {
        long[] tm = times;
        int i = indexAt(posMs);
        if (tm == null || i < 0 || i + 1 >= tm.length) return 1f;
        long a = tm[i], b = tm[i + 1];
        if (b <= a) return 1f;
        float f = (posMs - a) / (float) (b - a);
        return f < 0f ? 0f : (f > 1f ? 1f : f);
    }

    // ================= 缓存 =================

    private static File cacheFile(String k) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(k.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return new File(dir, sb.toString() + ".lrc");
        } catch (Throwable t) {
            return new File(dir, "last.lrc");
        }
    }

    private static String readCache(String k) {
        try {
            File f = cacheFile(k);
            if (!f.exists() || f.length() == 0 || f.length() > 200 * 1024) return null;
            byte[] buf = new byte[(int) f.length()];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            int n = in.read(buf);
            in.close();
            return n <= 0 ? null : new String(buf, 0, n, "UTF-8");
        } catch (Throwable t) { return null; }
    }

    private static void writeCache(String k, String lrc) {
        try {
            File f = cacheFile(k);
            FileOutputStream out = new FileOutputStream(f);
            out.write(lrc.getBytes("UTF-8"));
            out.close();
        } catch (Throwable ignored) {}
    }
}
