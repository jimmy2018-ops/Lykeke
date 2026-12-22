package com.lykeke.launcher.wallpaper;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.media.MediaPlayer;
import android.util.AttributeSet;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.widget.FrameLayout;

import java.io.File;
import java.io.IOException;

import com.lykeke.launcher.ui.WallpaperBlur;

/**
 * 壁纸四态自绘视图（对应 ARCHITECTURE.md 3.3 节 WallpaperView）。
 *
 * <p>四态渲染：
 * <ul>
 *   <li>STATIC —— 优先铺内置壁纸图片（后台线程解码、RGB_565 降采样、位图内存缓存）；
 *       图片未就绪/解码失败时回落纯 Canvas 自绘矢量风背景（多层渐变 + 几何线条）；</li>
 *   <li>VIDEO  —— 内部 MediaPlayer + SurfaceView 播放本地视频，静音（setVolume(0,0)）且循环；</li>
 *   <li>LIVE   —— ValueAnimator 驱动色相/位移的缓慢动画；</li>
 *   <li>CUSTOM —— 用户自选本地图片（P1-4），<b>整条复用 STATIC 管线</b>：同一个后台解码线程、
 *       同一份 RGB_565 + 降采样 + centerCrop + 位图缓存，只是解码入口换成
 *       {@link WallpaperBitmaps#decodeFile(java.io.File, int, int)}。</li>
 * </ul>
 *
 * <p>生命周期契约（防泄漏）：MediaPlayer 只在 {@link #onAttachedToWindow()} 创建、
 * 只在 {@link #onDetachedFromWindow()} 释放，二者严格配对；页面不可见（detach）时立即释放播放器。
 * 本类是 UI 表现层，不直接读写文件，只接收 domain 层派发过来的状态。
 *
 * <p><b>绘制委托</b>：矢量兜底与动态态线条的绘制细节在 {@link WallpaperBackdropPainter}，
 * 本类只管状态机、播放器与位图缓存三件事。这样拆开是为了让两个类都留出改动的行数余量。
 */
public class WallpaperView extends FrameLayout implements IWallpaperController.WallpaperListener {

    private static final long LIVE_PERIOD_MS = 6000L;

    /** 自选图解码失败时的回调（文件被删 / 损坏）：由宿主把壁纸态改回内置第 0 张。 */
    public interface CustomDecodeFallback {
        /** 主线程回调；{@code path} 是解码失败的那张自选图。 */
        void onCustomDecodeFailed(String path);
    }

    public interface BackdropReadyListener {
        /** 主线程回调；此刻 {@link #luminanceIn} 已能取到真实底亮度。 */
        void onBackdropBitmapReady();
    }

    private WallpaperBackdropPainter painter;
    private CustomDecodeFallback customDecodeFallback;
    private BackdropReadyListener backdropReadyListener;

    /** 静态 / 自选图那一帧的绘制矩形（centerCrop 结果，onDraw 里填）。 */
    private final RectF bitmapDstRect = new RectF();

    /** STATIC 态图片缓存：只在后台线程解码、只在 onDraw 读取、detach 时释放。 */
    private Bitmap staticBitmap;
    private boolean staticBitmapLoading;
    /** 解码失败标记：避免每帧重试图（例如内存长期吃紧时）白白 fork 线程。 */
    private boolean staticBitmapFailed;

    private SurfaceView videoSurface;
    private MediaPlayer mediaPlayer;
    /** 当前 {@link #mediaPlayer} 正在吃的那条路径（null 表示无播放器）。 */
    private String playingPath;
    private ValueAnimator liveAnimator;

    /**
     * Surface 生命周期回调提为成员字段：{@link #releaseVideo()} 必须靠这个引用
     * 才能把回调真正从 holder 上摘掉，否则匿名实现被 holder 强引用、又隐式持有
     * 本 View，removeView 之后整条 View 树都泄漏。
     */
    private final SurfaceHolder.Callback surfaceCallback = new SurfaceHolder.Callback() {
        @Override
        public void surfaceCreated(SurfaceHolder holder) {
            surfaceReady = true;
            maybeStartPlayback();
        }

        @Override
        public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        }

        @Override
        public void surfaceDestroyed(SurfaceHolder holder) {
            // 幂等：surfaceReady 置 false + 释放播放器，重复进入安全
            surfaceReady = false;
            releasePlayer();
        }
    };

    private WallpaperKind kind = WallpaperKind.STATIC;
    private int wallpaperIndex = 0;
    private String videoPath;
    /** CUSTOM 态的自选图路径（其它态为 null）。 */
    private String customPath;
    private float livePhase;

    private boolean surfaceReady;

    public WallpaperView(Context context) {
        super(context);
        init();
    }

    public WallpaperView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        setWillNotDraw(false);
        painter = new WallpaperBackdropPainter(this);
    }

    /**
     * 挂上「自选图解码失败」的回调（文件被删 / 损坏）。
     *
     * <p>由持有 domain 控制器的宿主装配：失败时调 {@code clearCustomWallpaper()} 回落内置第 0 张
     * 并落盘改正，不留黑屏。本类只报告事件，不自己改配置。
     */
    public void setCustomDecodeFallback(CustomDecodeFallback fallback) {
        this.customDecodeFallback = fallback;
    }

    /**
     *
     * <p>解码是异步的：宿主注册监听的那一刻位图往往还没有，所以必须有这条回调，
     * 否则压在壁纸上的字只能停在兜底色上直到下一次切壁纸。
     */
    public void setBackdropReadyListener(BackdropReadyListener listener) {
        this.backdropReadyListener = listener;
    }

    /**
     *
     * <p>壁纸按 centerCrop 绘制，本方法把视图坐标换算到位图坐标再取样，
     * 换算与「掐头去尾求均值」都在 {@link BackdropInk}，本类只负责读像素。
     * <b>只采这一块矩形</b>，绝不整图平均：风景壁纸的明暗差极大，整图平均会把
     * 「压着字的深树林」平均成中间灰，于是又选错色。
     *
     * @param left   区域左边界（本视图坐标）
     * @param top    区域上边界
     * @param right  区域右边界
     * @param bottom 区域下边界
     * @return 0~1 的相对亮度；<b>没有可用位图（视频 / 动态壁纸 / 首帧未解码）或区域非法时返回 NaN</b>，
     *         调用方据此走兜底而不是拿一个编出来的数字去选色
     */
    public double luminanceIn(int left, int top, int right, int bottom) {
        return BackdropInk.luminanceOf(staticBitmap, isImageKind(),
                getWidth(), getHeight(), left, top, right, bottom);
    }

    /**
     *
     * <p><b>为什么三个数一次取</b>：卡片底的自适应要同时知道三件事——
     * 「这块底有多亮」（文字兜底选色）、「明暗有多散」与「眼睛看到的平不平」
     * （两个口径判是不是花壁纸）。读像素、排序都是重活，读一次出三个数。
     *
     * @param left   区域左边界（本视图坐标）
     * @param top    区域上边界
     * @param right  区域右边界
     * @param bottom 区域下边界
     * @return {@code {平均亮度, 方差, 灰度标准差}}；<b>采不到时返回 {@code null}</b>
     *         （视频 / 动态壁纸、首帧未解码、区域非法）
     */
    /**
     *
     * <p><b>为什么采模糊的那张</b>：卡片实际压着的就是糊过的那块，
     * 亮度判据与卡面亮度都该按它算。模糊把高频细节抹平了，灰度 σ 很小，
     * 还没有模糊位图（视频 / 动态壁纸、位图未解码）时退回原壁纸位图。
     *
     * @return {@code {平均亮度, 灰度标准差}}；采不到时返回 {@code null}
     */
    public double[] meanAndGraySigmaIn(int left, int top, int right, int bottom) {
        Bitmap source = WallpaperBlur.current() != null ? WallpaperBlur.current() : staticBitmap;
        double[] measured = BackdropInk.meanVarianceAndSigmaOf(source, isImageKind(),
                getWidth(), getHeight(), left, top, right, bottom);
        return measured == null ? null : new double[]{measured[0], measured[2]};
    }

    /**
     *
     * <p><b>为什么必须采原图</b>：判「这块是不是花壁纸」靠的是高频细节。
     * 模糊把细节抹平了，拿模糊图判会把照片也判成纯色，
     * 照片下限就永远不触发，纯色壁纸与照片壁纸就分不开了。
     *
     * @return {@code {方差, 灰度标准差}}；采不到时返回 {@code null}
     */
    public double[] varianceAndGraySigmaIn(int left, int top, int right, int bottom) {
        double[] measured = BackdropInk.meanVarianceAndSigmaOf(staticBitmap, isImageKind(),
                getWidth(), getHeight(), left, top, right, bottom);
        return measured == null ? null : new double[]{measured[1], measured[2]};
    }

    /**
     *
     * <p>四件的来源**故意不同**，不能合成一次扫描：
     * <ul>
     *   <li><b>均值与灰度 σ</b>取<b>模糊图</b>——卡片实际压着的就是糊过的那块；</li>
     *   <li><b>方差与原图灰度 σ</b>取<b>原图</b>——判「这块是不是花壁纸」靠高频细节，
     *       模糊图会把照片也判成纯色。</li>
     * </ul>
     *
     * <p>只在换壁纸 / 位图就绪 / 布局完成时调，不在绘制路径上，两次扫描可接受。
     *
     * @return {@code {模糊均值, 模糊灰度σ, 原图方差, 原图灰度σ}}；两边都采不到时返回 {@code null}
     */
    public double[] backdropStatsIn(int left, int top, int right, int bottom) {
        double[] blurred = meanAndGraySigmaIn(left, top, right, bottom);
        double[] original = varianceAndGraySigmaIn(left, top, right, bottom);
        if (blurred == null && original == null) {
            return null;
        }
        return new double[]{
                blurred == null ? Double.NaN : blurred[0],
                blurred == null ? Double.NaN : blurred[1],
                original == null ? Double.NaN : original[0],
                original == null ? Double.NaN : original[1],
        };
    }

    // ---------------- 状态入口（由 domain 层回调驱动） ----------------

    @Override
    public void onWallpaperChanged(WallpaperKind newKind, int index, String payload) {
        WallpaperKind nextKind = newKind != null ? newKind : WallpaperKind.STATIC;
        int nextIndex = WallpaperController.clamp(index);
        String nextCustom = nextKind == WallpaperKind.CUSTOM ? payload : null;
        boolean sourceChanged = nextKind != this.kind || nextIndex != this.wallpaperIndex
                || (nextCustom == null ? this.customPath != null : !nextCustom.equals(this.customPath));
        if (sourceChanged) {
            releaseStaticBitmap();   // 换图 / 换态：旧缓存立即释放，避免同时驻留两张
        }
        this.kind = nextKind;
        this.wallpaperIndex = nextIndex;
        this.videoPath = nextKind == WallpaperKind.VIDEO ? payload : null;
        this.customPath = nextCustom;
        applyKind();
    }

    /** 直接设置当前壁纸态（未接 domain 时也可用，行为与回调一致）。 */
    public void setWallpaperState(WallpaperKind newKind, int index, String payload) {
        onWallpaperChanged(newKind, index, payload);
    }

    private void applyKind() {
        switch (kind) {
            case VIDEO:
                switchToVideo();
                break;
            case LIVE:
                switchToLive();
                break;
            case CUSTOM:
            case STATIC:
            default:
                // CUSTOM 与 STATIC 走同一条管线：后台解码 + RGB_565 + 降采样 + centerCrop + 位图缓存
                switchToStatic();
                break;
        }
    }

    private void switchToStatic() {
        stopLiveAnimator();
        releaseVideo();
        setVisibility(VISIBLE);
        invalidate();      // 位图解码在 onDraw 的首帧发起（此时宽高已知，降采样更准）
    }

    private void switchToLive() {
        releaseVideo();
        releaseStaticBitmap();      // 动态态不占位图内存
        setVisibility(VISIBLE);
        startLiveAnimator();
    }

    private void switchToVideo() {
        stopLiveAnimator();
        releaseStaticBitmap();      // 视频态不占位图内存
        ensureVideoSurface();
        startPlaybackForCurrentPath();
    }

    /**
     * 按当前 {@link #videoPath} 启动播放，**先换掉旧播放器**。
     *
     * 再改选一条小的——旧播放器仍挂在 {@link #mediaPlayer} 上，
     * 而 {@link #maybeStartPlayback()} 一看 `mediaPlayer != null` 就直接返回，
     * 于是新路径永远没被喂给任何播放器：桌面一直黑屏，
     * `dumpsys media.player` 里依旧写着上一条 7680×4320 的文件，
     * `numVideoFramesDecoded(0)`。
     *
     * <p>所以视频源一变就得把旧播放器释放掉再重新起（不动 Surface：
     * 同一条 surface 直接给新播放器 setDisplay，避免每次换视频都重建 SurfaceView）。
     */
    private void startPlaybackForCurrentPath() {
        if (videoPath == null) {
            releasePlayer();
            return;
        }
        if (mediaPlayer != null && !videoPath.equals(playingPath)) {
            releasePlayer();
        }
        maybeStartPlayback();
    }

    // ---------------- STATIC / CUSTOM 态：壁纸图片（后台解码 + 内存缓存） ----------------

    /** 首次进入 STATIC / CUSTOM 态时发起一次后台解码；已有缓存或正在加载则直接返回。 */
    private void requestStaticBitmap() {
        if (staticBitmap != null || staticBitmapLoading || staticBitmapFailed) {
            return;
        }
        staticBitmapLoading = true;
        final int index = wallpaperIndex;
        final String path = customPath;
        // 宽高一起给：centerCrop 要铺满，降采样后仍得盖住屏幕，否则放大就糊
        final int reqWidth = getWidth();
        final int reqHeight = getHeight();
        final Context appContext = getContext().getApplicationContext();
        Thread loader = new Thread(new Runnable() {
            @Override
            public void run() {
                final Bitmap bitmap = path != null
                        ? WallpaperBitmaps.decodeFile(new File(path), reqWidth, reqHeight)
                        : WallpaperBitmaps.decode(appContext, index, reqWidth, reqHeight);
                post(new Runnable() {
                    @Override
                    public void run() {
                        onStaticBitmapLoaded(index, path, bitmap);
                    }
                });
            }
        }, "wallpaper-decode");
        loader.setDaemon(true);
        loader.start();
    }

    /**
     * 解码回调（UI 线程）：过期结果就地回收，有效结果入缓存后重绘。
     *
     * <p>自选图解码失败（文件被删 / 损坏）时报告给宿主去回落内置第 0 张并落盘改正；
     * 内置图失败只置失败标记，交给矢量自绘兜底。
     */
    private void onStaticBitmapLoaded(int index, String path, Bitmap bitmap) {
        staticBitmapLoading = false;
        if (bitmap == null) {
            staticBitmapFailed = true;   // 解码失败：不反复重试
            if (path != null && kind == WallpaperKind.CUSTOM && path.equals(customPath)
                    && customDecodeFallback != null) {
                customDecodeFallback.onCustomDecodeFailed(path);
            }
            return;
        }
        boolean stale = !isAttachedToWindow() || index != wallpaperIndex
                || !isImageKind() || bitmap.isRecycled()
                || (path == null ? customPath != null : !path.equals(customPath));
        if (stale) {
            bitmap.recycle();
            return;
        }
        releaseStaticBitmap();
        staticBitmap = bitmap;
        invalidate();
        // 必须在通知底座之前做完——底座收到「位图就绪」后会重采样并把模糊底刷到卡片上。
        // 也是所有取块（卡片 / Dock / 浮层）唯一正确的视口。传屏幕宽高会让浮层的底整体偏移。
        WallpaperBlur.prepare(bitmap, getWidth(), getHeight());
        if (backdropReadyListener != null) {
            backdropReadyListener.onBackdropBitmapReady();
        }
    }

    /** STATIC 与 CUSTOM 都要铺图：两者的位图缓存、绘制路径完全共用。 */
    private boolean isImageKind() {
        return kind == WallpaperKind.STATIC || kind == WallpaperKind.CUSTOM;
    }

    private void releaseStaticBitmap() {
        Bitmap bitmap = staticBitmap;
        staticBitmap = null;
        staticBitmapLoading = false;
        staticBitmapFailed = false;
        if (bitmap != null && !bitmap.isRecycled()) {
            bitmap.recycle();
        }
        WallpaperBlur.clear();
    }

    /**
     * 居中裁切铺满（centerCrop）：等比放大到盖住整个视图，超出部分居中裁掉。
     * 绝不能按宽高各自拉伸（fitXY），否则 1080×600 的原图铺到 1024×600 的矮屏上会被压扁。
     *
     * @return false 表示没有可用位图，调用方回落自绘
     */
    private boolean drawStaticBitmap(Canvas canvas) {
        Bitmap bitmap = staticBitmap;
        if (bitmap == null || bitmap.isRecycled()) {
            return false;
        }
        int w = getWidth();
        int h = getHeight();
        int bw = bitmap.getWidth();
        int bh = bitmap.getHeight();
        if (w <= 0 || h <= 0 || bw <= 0 || bh <= 0) {
            return false;
        }
        WallpaperFit.Rect dst = WallpaperFit.centerCrop(bw, bh, w, h);
        bitmapDstRect.set(dst.left, dst.top, dst.right, dst.bottom);
        try {
            canvas.drawBitmap(bitmap, null, bitmapDstRect, null);
            return true;
        } catch (RuntimeException e) {
            return false;   // 位图已被回收等异常态：回落自绘
        }
    }

    // ---------------- VIDEO 态：SurfaceView + MediaPlayer ----------------

    private void ensureVideoSurface() {
        if (videoSurface != null) {
            return;
        }
        videoSurface = new SurfaceView(getContext());
        // SurfaceView 必须在 setDisplay 之前已经 attached；holder 回调里再启动播放
        videoSurface.getHolder().addCallback(surfaceCallback);
        addView(videoSurface);
    }

    private void maybeStartPlayback() {
        if (!surfaceReady || videoPath == null || mediaPlayer != null) {
            return;
        }
        startPlayer();
    }

    private void startPlayer() {
        MediaPlayer player = new MediaPlayer();
        try {
            player.setDataSource(videoPath);
        } catch (IOException e) {
            player.release();
            return;
        } catch (IllegalStateException e) {
            player.release();
            return;
        }
        player.setVolume(0f, 0f);           // 静音：车机壁纸绝不放音
        player.setLooping(true);            // 循环播放
        player.setDisplay(videoSurface.getHolder());
        player.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override
            public void onPrepared(MediaPlayer mp) {
                if (mp != mediaPlayer) {
                    // 异步准备期间已被 release/切换，丢弃这个过期播放器
                    mp.release();
                    return;
                }
                mp.start();
            }
        });
        try {
            // 老车机防护：异步准备，避免同步 prepare() 在主线程读大视频元数据卡首屏
            // 先把 mediaPlayer/playingPath 就位再 prepareAsync：onPrepared 里靠
            // {@code mp != mediaPlayer} 识别过期播放器，赋值晚于准备完成就会被当成过期丢掉。
            mediaPlayer = player;
            playingPath = videoPath;
            player.prepareAsync();
        } catch (IllegalStateException e) {
            mediaPlayer = null;
            playingPath = null;
            player.release();
            return;
        }
    }

    private void releasePlayer() {
        if (mediaPlayer == null) {
            playingPath = null;
            return;
        }
        MediaPlayer player = mediaPlayer;
        mediaPlayer = null;
        playingPath = null;
        try {
            player.setDisplay(null);
        } catch (IllegalStateException ignored) {
            // 已释放或未初始化：无需处理，继续 release
        }
        try {
            player.stop();
        } catch (IllegalStateException ignored) {
            // 未 prepare 完成时 stop 会抛，属正常路径
        }
        player.release();
    }

    private void releaseVideo() {
        releasePlayer();
        if (videoSurface != null) {
            // 必须真正摘除回调，否则 holder 强引用 callback、callback 隐式持有本 View 造成泄漏
            videoSurface.getHolder().removeCallback(surfaceCallback);
            removeView(videoSurface);
            videoSurface = null;
        }
        surfaceReady = false;
    }

    // ---------------- LIVE 态：ValueAnimator ----------------

    private void startLiveAnimator() {
        if (liveAnimator != null) {
            return;
        }
        liveAnimator = ValueAnimator.ofFloat(0f, 1f);
        liveAnimator.setDuration(LIVE_PERIOD_MS);
        liveAnimator.setRepeatCount(ValueAnimator.INFINITE);
        liveAnimator.setRepeatMode(ValueAnimator.RESTART);
        liveAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                livePhase = animation.getAnimatedFraction();
                invalidate();
            }
        });
        liveAnimator.start();
    }

    private void stopLiveAnimator() {
        if (liveAnimator != null) {
            liveAnimator.cancel();
            liveAnimator = null;
        }
        livePhase = 0f;
    }

    // ---------------- 生命周期（配对创建/释放，防泄漏） ----------------

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        applyKind();
    }

    @Override
    protected void onDetachedFromWindow() {
        // 页面不可见：立即释放播放器、动画与壁纸位图，绝不泄漏
        stopLiveAnimator();
        releaseVideo();
        releaseStaticBitmap();
        super.onDetachedFromWindow();
    }

    // ---------------- 绘制 ----------------

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        if (kind == WallpaperKind.VIDEO) {
            painter.drawVideoBackdrop(canvas, w, h);
            return;
        }
        if (isImageKind()) {
            if (drawStaticBitmap(canvas)) {
                return;
            }
            // 图片未加载完/加载失败：先画矢量兜底，解码完成后 invalidate 替换
            requestStaticBitmap();
            painter.drawStatic(canvas, w, h, wallpaperIndex);
            return;
        }
        painter.drawLive(canvas, w, h, livePhase, wallpaperIndex);
    }
}
