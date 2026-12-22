package com.lykeke.launcher.music;

import android.app.Notification;
import android.content.Context;
import android.os.Build;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import com.lykeke.launcher.data.VendorTargetRegistry;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 监听系统通知，从音乐应用的通知里取出当前播放的歌。
 *
 * <p>原理：每个音乐 App 在播放时都会发一条前台服务通知，
 * 通知的 {@code extras} 里有标准的媒体字段
 * （{@code android.title} / {@code android.text} / {@code android.subText}）。
 * 这套字段从 API 19 就有，不依赖任何私有接口。
 *
 * <p>这是「手机会话桥」的一半 —— 另一半是把信息投到仪表盘 / HUD。
 *
 * <p>注意：通知监听权限需要用户在系统设置里手动开
 * （「通知使用权」），App 不能自动授予。{@link #enabled} 能查到当前状态，
 * 拿不到权限时界面要提示用户去开。
 */
public class PlayingListener extends NotificationListenerService {

    private static final String TAG = "PlayingListener";

    /** 监听到新歌时的回调。 */
    public interface Callback {
        void onPlaying(NowPlaying now);
    }

    /**
     * 已注册的回调列表。
     *
     * <p>为什么是列表而不是单槽：桌面与工具箱两个宿主都要听播放信息，
     * 单槽会让后注册的覆盖先注册的，被覆盖的那方从此收不到更新。
     * 各宿主在自己的 onCreate 注册、onDestroy 注销即可，互不影响。
     */
    private static final List<Callback> callbacks = new CopyOnWriteArrayList<Callback>();

    private static volatile NowPlaying current = NowPlaying.empty();

    /** 常见音乐应用的包名，用于过滤无关通知。 */
    private static final Set<String> MUSIC_PACKAGES = new HashSet<String>();

    static {
        String[] pkgs = {
                // QQ 音乐
                "com.tencent.qqmusic", "com.tencent.qqmusiccar",
                // 网易云
                "com.netease.cloudmusic", "com.netease.cloudmusic.car",
                // 酷狗 / 酷我
                "com.kugou.android", "com.kugou.android.auto",
                "cn.kuwo.player", "cn.kuwo.timewidget",
                // 虾米（已停服，保留给老车机）
                "com.xiami.fm",
                // 系统和车机自带播放器
                "com.android.music", "com.android.mediacenter",
                "com.ecarx.music", VendorTargetRegistry.PKG_VENDOR_A_WEBVIEW,
                // 而「外部音乐」已经能切到它——切过去却没信息，比不切更糟。
                BluetoothMusic.BT_PHONE_PACKAGE,
        };
        for (String p : pkgs) {
            MUSIC_PACKAGES.add(p);
        }
    }

    /** 注册回调；传 null 或重复注册都忽略。 */
    public static void addCallback(Callback cb) {
        if (cb != null && !callbacks.contains(cb)) {
            callbacks.add(cb);
        }
    }

    /** 注销回调；宿主销毁时必须调，否则静态列表会一直引用着它。 */
    public static void removeCallback(Callback cb) {
        callbacks.remove(cb);
    }

    /**
     * 分发给所有已注册回调。
     *
     * <p>抽成一处是因为「通知到来」和「通知被移除」都要广播一遍，
     * 分发逻辑只该写一次。包级可见，供单测直接验证分发语义。
     */
    static void dispatch(NowPlaying now) {
        for (Callback cb : callbacks) {
            cb.onPlaying(now);
        }
    }

    /** 最近一次解析到的播放信息。 */
    public static NowPlaying current() {
        return current;
    }

    /** 通知监听权限是否已开启。 */
    public static boolean enabled(Context ctx) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.JELLY_BEAN_MR2) {
            return false;
        }
        try {
            String flat = android.provider.Settings.Secure.getString(
                    ctx.getContentResolver(), "enabled_notification_listeners");
            if (flat == null || flat.isEmpty()) {
                return false;
            }
            String pkg = ctx.getPackageName();
            return flat.contains(pkg);
        } catch (Exception e) {
            Log.w(TAG, "查询通知监听状态失败: " + e.getMessage());
            return false;
        }
    }

    @Override
    public void onListenerConnected() {
        Log.i(TAG, "通知监听已连接");
    }

    @Override
    public void onListenerDisconnected() {
        Log.i(TAG, "通知监听已断开");
        current = NowPlaying.empty();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        NowPlaying now = parse(sbn);
        if (now == null) {
            return;
        }
        NowPlaying prev = current;
        // 同一首歌的进度更新会反复触发，只在内容变化时上报
        if (!now.sameAs(prev)) {
            if (prev.isValid()) {
                // 切歌：上一首的真实位置立刻作废。会话元数据可能比通知晚到，
                // 这里不清就会拿上一首的进度去对这首歌的歌词。
                NowPlaying.clearRealPosition();
            }
            current = now;
            dispatch(now);
            Log.i(TAG, "新歌: " + now);
        }
    }

    /**
     * 媒体会话报来的曲目信息（{@link MusicSessionTracker} 调用）。
     *
     * <p>与通知路径是同一个事实的两条来源，谁先到用谁：
     * <ul>
     *   <li>通知已经报了同一首歌：歌名/歌手/专辑以通知为准，不拿会话里的字段去覆盖，
     *       否则两条通道每次刷新都会互相改字，界面跟着抖；只有播放态变了才重发一次。</li>
     *   <li>通知还没到（或已清空）：用会话的曲目先顶上，歌词不必等通知。</li>
     * </ul>
     *
     * <p>包名仍按音乐应用名单过滤，与通知路径共用同一份名单，不另立标准。
     *
     * @param now 会话里的曲目；null、无效或非音乐应用一律忽略
     * @return true 表示已采纳；false 表示被过滤掉，调用方不该据此改任何状态
     */
    static boolean acceptSession(NowPlaying now) {
        if (!acceptable(now)) {
            return false;
        }
        // 每条元数据回调都会互相覆盖，界面每秒抖一次（见 music/SessionArbiter）。
        if (!MusicSessionTracker.shouldAdopt(now.pkg, false)) {
            return false;
        }
        NowPlaying prev = current;
        boolean sameTrack = prev.isValid() && eq(prev.title, now.title)
                && eq(prev.artist, now.artist);
        if (sameTrack && eqPlaying(prev.playing, now.playing)) {
            return true;    // 同曲同态，不重复上报
        }
        current = sameTrack
                ? new NowPlaying(prev.pkg, prev.title, prev.artist, prev.album,
                        now.playing, prev.whenMs)
                : now;
        dispatch(current);
        return true;
    }

    /** 这条会话曲目该不该采纳：非音乐应用、无效曲目都挡在门外。 */
    static boolean acceptable(NowPlaying now) {
        return now != null && isMusicPackage(now.pkg) && now.isValid();
    }

    private static boolean eqPlaying(Boolean a, Boolean b) {
        return a == null ? b == null : a.equals(b);
    }

    private static boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        // 音乐通知被移除（App 被杀或停止播放）时清空状态
        if (sbn == null) {
            return;
        }
        if (isMusicPackage(sbn.getPackageName())) {
            NowPlaying prev = current;
            if (prev.pkg != null && prev.pkg.equals(sbn.getPackageName())) {
                // 通知没了，位置也不再属于任何在播的曲目，一并作废
                NowPlaying.clearRealPosition();
                current = NowPlaying.empty();
                dispatch(NowPlaying.empty());
            }
        }
    }

    /**
     * 只处理音乐应用的通知，避免每条通知都解析一遍。
     *
     * 用单测钉住它，比注释靠谱。除单测外无人调用。
     */
    static boolean isMusicPackage(String pkg) {
        return pkg != null && MUSIC_PACKAGES.contains(pkg);
    }

    /**
     * 从通知里解析媒体信息。
     *
     * @return 有效信息返回 {@link NowPlaying}，否则 null
     */
    private static NowPlaying parse(StatusBarNotification sbn) {
        if (sbn == null) {
            return null;
        }
        String pkg = sbn.getPackageName();
        if (!isMusicPackage(pkg)) {
            return null;
        }
        Notification n = sbn.getNotification();
        if (n == null || n.extras == null) {
            return null;
        }

        // 这三个 key 是 Notification.extras 的标准字段，API 19 起可用
        CharSequence t = n.extras.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence tx = n.extras.getCharSequence(Notification.EXTRA_TEXT);
        CharSequence sub = n.extras.getCharSequence(Notification.EXTRA_SUB_TEXT);

        String title = t == null ? null : t.toString().trim();
        String text = tx == null ? null : tx.toString().trim();
        String subText = sub == null ? null : sub.toString().trim();

        // 通知正在前台显示说明播放中
        Boolean playing = (n.flags & Notification.FLAG_ONGOING_EVENT) != 0
                ? Boolean.TRUE : null;

        return build(pkg, title, text, subText, playing, n.when);
    }

    /**
     * 组装一条记录，并做有效性校验。
     *
     * <p>从 {@link #parse} 里拆出来，是因为这一段不依赖任何 Android 类，
     * 可以在桌面 JVM 上直接测 —— 校验歌名/歌手的取舍、播放状态推导
     * 都是值得单独覆盖的逻辑。
     *
     * @return 有效返回 {@link NowPlaying}，无效返回 null
     */
    static NowPlaying build(String pkg, String title, String text, String subText,
                            Boolean playing, long whenMs) {
        if (!isMusicPackage(pkg)) {
            return null;
        }
        // 通知文本经常带前后空白（尤其是从模板渲染出来的），统一去掉
        title = trim(title);
        text = trim(text);
        subText = trim(subText);

        NowPlaying now = new NowPlaying(pkg, title, text, subText, playing, whenMs);
        return now.isValid() ? now : null;
    }

    private static String trim(String s) {
        return s == null ? null : s.trim();
    }

    /** 供测试与探测代码查询的包名集合。 */
    static Set<String> knownMusicPackages() {
        return MUSIC_PACKAGES;
    }
}
