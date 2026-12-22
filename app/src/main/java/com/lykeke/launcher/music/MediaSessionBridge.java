package com.lykeke.launcher.music;

import android.content.ComponentName;
import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.RequiresApi;

import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.MediaSessionAccess;
import com.lykeke.launcher.log.AppLog;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 系统媒体会话的接线层（API 21+，data 层实现细节）。
 *
 * <p>只干一件事：把 {@link MediaSessionManager} 的会话列表挂上回调，把
 * {@code PlaybackState} / {@code MediaMetadata} 转成 {@link MusicSessionTracker} 能判定的
 * 原始值。判定与状态写入都在 {@link MusicSessionTracker} 里，本类不含业务规则。
 *
 * <p><b>为什么单独一个类</b>：{@code android.media.session} 从 API 21 才有。本类只在
 * {@link MusicSessionTracker#start(Context, int)} 判定版本通过后被加载，API 19 车机上
 * 这个类永远不会被类加载器碰，也就不会因为系统里缺这些类而崩。
 *
 * <ol>
 *   <li><b>持有 {@code MEDIA_CONTENT_CONTROL}</b>（{@code signature|privileged}，平台签名即可）
 *       → {@code getActiveSessions(null)}，<b>不需要</b>通知使用权。走这条时界面上那句
 *       「请去打开通知使用权」也不再出现——那是假话。老车机上那个设置入口常常整个被裁掉，
 *       这条是唯一能读到的路。</li>
 *   <li><b>没有那条权限</b> → 原样走 {@link PlayingListener} 的通知使用权：
 * </ol>
 * 顺序由 {@link MediaSessionAccess#attemptOrder(boolean)} 给出：有特权时先试特权，
 * 失败再退回通知监听器；没有特权时序列里只有通知监听器那一项。
 *
 * <p><b>线程</b>：控制器回调统一投递到主线程的 {@link Handler}。
 *
 * 外部播放器的 {@code TransportControls}，只服务蓝牙来源态。删掉
 * {@code CloudPlaySource.BLUETOOTH} 之后它不再有生产调用方（本工程两种来源都由自己的
 * {@code ExoPlayback} 出声），连同 {@code activeController} 那个「挑一个控制器去 seek」
 * 的记账一并删除。本类现在只读：会话列表 → 曲目 / 播放态 / 时长 → {@link MusicSessionTracker}。
 */
@RequiresApi(api = Build.VERSION_CODES.LOLLIPOP)
final class MediaSessionBridge {

    private static final String TAG = "MediaSessionBridge";

    /** 已注册回调的控制器；会话列表一变就整体重建，避免漏注销。 */
    private static final Map<MediaSession.Token, ControllerCallback> bound =
            new HashMap<MediaSession.Token, ControllerCallback>();

    private static MediaSessionManager manager;
    private static ComponentName listener;
    private static Handler handler;
    private static MediaSessionManager.OnActiveSessionsChangedListener sessionsListener;
    private static boolean started;

    /**
     * 上一次真正生效的授权方式（{@link MediaSessionAccess#AUTH_*}）。
     *
     * <p>只用于两件事：诊断日志、以及 {@link #usingPrivilege()} 让上层知道
     * 「这次读会话用没用上平台签名」。它<b>不</b>参与任何业务判定。
     * 初值 {@link MediaSessionAccess#AUTH_NOTIFICATION_LISTENER}：那是加本功能之前唯一的状态。
     */
    private static volatile int auth = MediaSessionAccess.AUTH_NOTIFICATION_LISTENER;

    /**
     *
     * <p>仲裁要能识别「这个会话是我自己起的」——否则本机播放会跟蓝牙互相抢，
     * 而它们其实是同一个用户的两种意图。包名只有 {@link #start(Context)} 那一刻拿得到，
     * 因此存在这里，{@link #arbitrate(List)} 读它。
     */
    private static String selfPackage = "";

    private MediaSessionBridge() {
    }

    /** 开始跟踪；重复调用无副作用。 */
    static void start(Context context) {
        if (started) {
            return;
        }
        MediaSessionManager service =
                (MediaSessionManager) context.getSystemService(Context.MEDIA_SESSION_SERVICE);
        if (service == null) {
            AppLog.w(TAG, "本机没有媒体会话服务，歌词进度继续按时间估算");
            return;
        }
        manager = service;
        listener = new ComponentName(context, PlayingListener.class);
        selfPackage = context.getPackageName();
        handler = new Handler(Looper.getMainLooper());
        if (!attach(hasMediaControlPrivilege())) {
            clearReferences();
        }
    }

    /**
     * 本应用有没有 {@code MEDIA_CONTENT_CONTROL}。
     *
     * <p>问能力门而不是自己查权限：能力的判据只有 {@code IPlatformProbe} 一处，
     * 在这里再查一遍就会出现「探测页说没授权、实际却在用特权」的分叉。
     * 能力门没装好（拿不到实例）时按「没有」处理——退回通知监听器那条现有路径。
     */
    private static boolean hasMediaControlPrivilege() {
        try {
            return EffectiveGate.get().can(ICapabilityGate.FEATURE_MEDIA_CONTROL);
        } catch (RuntimeException broken) {
            // 能力门在极端情况下（类初始化失败）可能抛；宁可退回现状那条路也不崩桌面
            AppLog.w(TAG, "能力门不可用，按没有平台签名处理: " + broken.getClass().getSimpleName());
            return false;
        }
    }

    /** 停止跟踪并注销全部回调；可重复调用。 */
    static void stop() {
        detach();
        clearReferences();
    }

    /**
     * 按 {@link MediaSessionAccess#attemptOrder(boolean)} 给出的顺序逐个授权试一次，
     * 第一个成功的留下。
     *
     * 与加本功能之前走的是同一次调用、同一组参数、同一段异常处理，行为没有变化。
     *
     * @param privilege 本应用是否持有 {@code MEDIA_CONTENT_CONTROL}
     * @return true 表示某一条授权成功了（会话监听已挂上）
     */
    private static boolean attach(boolean privilege) {
        sessionsListener = new MediaSessionManager.OnActiveSessionsChangedListener() {
            @Override
            public void onActiveSessionsChanged(List<MediaController> controllers) {
                rebind(controllers);
            }
        };
        for (int mode : MediaSessionAccess.attemptOrder(privilege)) {
            if (tryAttach(mode)) {
                auth = mode;
                return true;
            }
        }
        return false;
    }

    /**
     * 用某一条授权试挂会话监听。
     *
     * <p><b>组件名按 {@link MediaSessionAccess#needsListenerComponent(int)} 决定传不传</b>：
     * 特权那一条传 {@code null}（{@code getActiveSessions} 的文档允许
     * {@code MEDIA_CONTENT_CONTROL} 持有者这么用）；通知监听器那一条传本应用
     * {@code PlayingListener}，与既有行为一致。
     *
     * @param mode {@link MediaSessionAccess#AUTH_*}
     * @return true 表示这条授权被系统接受了
     */
    private static boolean tryAttach(int mode) {
        ComponentName target = MediaSessionAccess.needsListenerComponent(mode) ? listener : null;
        try {
            manager.addOnActiveSessionsChangedListener(sessionsListener, target, handler);
            started = true;
            rebind(manager.getActiveSessions(target));
            return true;
        } catch (SecurityException denied) {
            AppLog.w(TAG, mode == MediaSessionAccess.AUTH_PRIVILEGED
                    ? "平台签名那条授权被系统拒绝，改走通知使用权"
                    : "没有通知使用权，读不到媒体会话，歌词进度继续按时间估算");
        } catch (RuntimeException broken) {
            // 个别车机 ROM 的媒体会话服务会直接抛，退化为估算，不能让桌面起不来
            AppLog.w(TAG, "媒体会话不可用: " + broken.getClass().getSimpleName());
        }
        detach();
        return false;
    }

    /**
     * 这次读会话走的是不是平台签名那条授权。
     *
     * <p>给界面决定「要不要还提示去打开通知使用权」用：特权那条不需要它，
     * 再写一句就是假话。没开始跟踪时按「否」——与加本功能之前的提示一致。
     */
    static boolean usingPrivilege() {
        return started && auth == MediaSessionAccess.AUTH_PRIVILEGED;
    }

    /** 注销会话监听与全部控制器回调；任何一步失败都不能把调用方带崩。 */
    private static void detach() {
        if (manager != null && sessionsListener != null) {
            try {
                manager.removeOnActiveSessionsChangedListener(sessionsListener);
            } catch (RuntimeException gone) {
                AppLog.w(TAG, "注销会话监听失败: " + gone.getClass().getSimpleName());
            }
        }
        releaseAll();
        started = false;
    }

    /** 释放引用；下一次 {@link #start} 从零开始。 */
    private static void clearReferences() {
        manager = null;
        listener = null;
        handler = null;
        sessionsListener = null;
        selfPackage = "";
        started = false;
        // 授权方式跟着回落：下一次 start 会重新按当时的能力门结论选一遍
        auth = MediaSessionAccess.AUTH_NOTIFICATION_LISTENER;
    }

    /** 会话列表变化：整体重挂回调，不跟踪单个会话的增删。 */
    private static void rebind(List<MediaController> controllers) {
        releaseAll();
        if (controllers == null) {
            return;
        }
        for (MediaController controller : controllers) {
            if (controller == null) {
                continue;
            }
            ControllerCallback callback = new ControllerCallback(controller);
            bound.put(controller.getSessionToken(), callback);
            controller.registerCallback(callback, handler);
            callback.sync();    // 有的播放器只在变化时才通知，补读一次当前状态
        }
        // 那时每个会话的播放态与元数据都已落到 tracker，仲裁读到的事实才是新的。
        arbitrate(controllers);
    }

    /**
     *
     * <p><b>为什么在这里翻译</b>：{@code android.media.session} 只有 API 21+ 才有类，
     * 而 {@link SessionArbiter} 与 {@link SessionCandidate} 必须能在 JVM 上单测，
     * 因此「读 MediaController」这一步只能留在本类（data 层）。
     *
     * <p><b>「前台」「有焦点」怎么取</b>：
     * <ul>
     *   <li>前台：本类<b>不</b>去问 UsageStats（那要授权、且是另一条探测链）。
     *       这里统一按 false 传——打分因此不依赖它，「前台 +20」这一维在
     *       本机暂时不生效，也不影响其余四维的正确性。空着比瞎猜好。</li>
     *   <li>音频焦点：{@code MediaController} 不公开焦点状态，同样按 false 传。
     *       权重保留，等有可信来源再接。</li>
     * </ul>
     * 这样做的后果是「在放 + 活跃」成了主导维度，恰好与车机上的实际使用一致；
     * 两个维度空着也<b>不会让判定变错</b>，只是少了一次加分。
     *
     * @param controllers 系统给的会话列表；可为 null
     */
    private static void arbitrate(List<MediaController> controllers) {
        if (controllers == null) {
            return;
        }
        java.util.List<SessionCandidate> candidates =
                new java.util.ArrayList<SessionCandidate>(controllers.size());
        long now = android.os.SystemClock.elapsedRealtime();
        for (MediaController controller : controllers) {
            if (controller == null) {
                continue;
            }
            String pkg;
            boolean playing;
            try {
                pkg = controller.getPackageName();
                PlaybackState state = controller.getPlaybackState();
                playing = state != null && state.getState() == PlaybackState.STATE_PLAYING;
            } catch (RuntimeException gone) {
                continue;       // 会话刚销毁：跳过，不打断整轮仲裁
            }
            candidates.add(new SessionCandidate(pkg, playing, false,
                    pkg != null && pkg.equals(selfPackage), now, false));
        }
        MusicSessionTracker.arbitrate(candidates, now);
    }

    /** 先摘表再注销：回调里也可能改这张表，遍历期间不能让它变。 */
    private static void releaseAll() {
        ControllerCallback[] all = bound.values().toArray(new ControllerCallback[0]);
        bound.clear();
        for (ControllerCallback callback : all) {
            callback.release();
        }
    }

    /** 单个媒体控制器的回调：只把曲目、播放态与位置转给 {@link MusicSessionTracker}。 */
    private static final class ControllerCallback extends MediaController.Callback {

        private final MediaController controller;

        ControllerCallback(MediaController controller) {
            this.controller = controller;
        }

        /** 挂上回调后补读一次当前曲目与状态。 */
        void sync() {
            onMetadataChanged(controller.getMetadata());
        }

        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            if (state == null) {
                MusicSessionTracker.applyPlaybackState(PlaybackState.STATE_NONE, 0L);
                return;
            }
            MusicSessionTracker.applyPlaybackState(state.getState(), state.getPosition());
        }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            // 先认曲目再认位置：切歌时曲目会作废旧位置，顺序反了会留下上一首的进度
            MusicSessionTracker.applySessionTrack(controller.getPackageName(),
                    text(metadata, MediaMetadata.METADATA_KEY_TITLE),
                    text(metadata, MediaMetadata.METADATA_KEY_ARTIST),
                    text(metadata, MediaMetadata.METADATA_KEY_ALBUM),
                    NowPlaying.realPlaying());
            // 时长必须紧跟曲目之后写入：applySessionTrack 在切歌时会清掉它，
            // 顺序反了就会出现「新曲目带着上一首的时长」
            MusicSessionTracker.applyDuration(durationOf(metadata));
            PlaybackState state = controller.getPlaybackState();
            if (state != null) {
                MusicSessionTracker.applyPlaybackState(state.getState(), state.getPosition());
            }
        }

        @Override
        public void onSessionDestroyed() {
            MusicSessionTracker.onSessionGone(controller.getPackageName());
            bound.remove(controller.getSessionToken());
            release();
        }

        void release() {
            try {
                controller.unregisterCallback(this);
            } catch (RuntimeException gone) {
                AppLog.w(TAG, "注销控制器回调失败: " + gone.getClass().getSimpleName());
            }
        }

        /**
         *
         * <p>{@code METADATA_KEY_DURATION} 单位是毫秒，播放器没填时 {@code getLong} 返回 0，
         * 统一折成 0 → 由 {@code MusicSessionTracker.applyDuration} 判成「没有」。
         */
        private static long durationOf(MediaMetadata metadata) {
            return metadata == null ? 0L : metadata.getLong(MediaMetadata.METADATA_KEY_DURATION);
        }

        private static String text(MediaMetadata metadata, String key) {
            if (metadata == null) {
                return null;
            }
            CharSequence value = metadata.getText(key);
            if (value == null) {
                return null;
            }
            String text = value.toString().trim();
            return text.isEmpty() ? null : text;
        }
    }
}
