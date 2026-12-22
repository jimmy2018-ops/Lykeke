package com.lykeke.launcher.pip;

import android.annotation.TargetApi;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

/**
 *
 * <p><b>为什么必须是 SurfaceView</b>：虚拟屏要一个 {@code Surface} 往上画。
 * 普通 {@code View} 没有它，{@code TextureView} 是 API 14 起但每帧都要拷进纹理，
 * 在 IMX6 这种老硬件上代价太高。{@code SurfaceView} 让合成端直接把虚拟屏的图层
 * 贴到我们这块窗口上，中间不过 CPU。
 *
 * <p><b>圆角怎么做</b>：<b>不做裁剪</b>，画四块与底色同色的遮挡弧。
 * 理由写在 {@code pip/RoundClipGeometry} 的类注释里（API 19 上 {@code clipPath}
 * 会把帧率吃掉一半）。这里只负责把那份纯算术变成四次 {@code drawArc}。
 *
 * <p><b>触摸怎么出去</b>：本类只把「相对自己左上角的坐标 + 三档动作」交给
 * {@link Listener}，换算成虚拟屏坐标是 {@code pip/TouchMapping} 的活。
 * 本类不碰 {@code DisplayManager}、不判断版本、不落盘。
 *
 * <p><b>画的时候不 new</b>：{@code Paint} 与四个角的矩形数组都在构造期备好，
 * {@code onDraw} 里一个对象都不产生。
 */
public class VirtualDisplayView extends SurfaceView implements SurfaceHolder.Callback {

    /** 圆角半径（dp）：与卡片圆角同档，不新增 dimens。 */
    private static final int CORNER_RADIUS_DP = 12;

    /** 帧轮询间隔（毫秒）：判黑不需要每帧，半秒抽一帧足够发现「一直黑」。 */
    private static final long FRAME_POLL_INTERVAL_MS = 500L;

    /** 取帧所需的最低系统版本（{@code PixelCopy} 的 since）。 */
    private static final int FRAME_READER_API = 24;

    /** 视图出口。 */
    public interface Listener {
        /**
         * Surface 就绪（可以把虚拟屏画到这上面了）。
         *
         * @param holder 视图的 SurfaceHolder
         */
        void onSurfaceReady(SurfaceHolder holder);

        /**
         *
         * <p>调用方要做的只有一件事：把死 surface 从虚拟屏上摘掉
         * （{@code attachSurface(null)}），<b>屏要留着</b>。新的 surface 一就绪就会
         * 走 {@link #onSurfaceReady(SurfaceHolder)} 再接上。
         *
         * <p><b>为什么不能在这一档放屏</b>：窗口事务会让 {@code SurfaceView} 的 surface
         * 瞬时销毁再重建（内嵌壳刚显示、转场、改分辨率都会触发）。若把它当成「用户退出内嵌」
         * 去 {@code release()}，屏建好不到一秒就被自家回调拆掉，自愈永远来不及跑。
         */
        default void onSurfaceLost() {
        }

        /**
         * Surface 被销毁且视图已经不在窗口上：调用方必须在此释放虚拟屏
         * （否则屏会一直画在一块死 surface 上）。
         */
        void onSurfaceGone();

        /**
         * 触摸事件。
         *
         * @param action {@link IVirtualDisplayController#ACTION_DOWN} 等三档
         * @param localX 相对本视图左上角的 x（像素）
         * @param localY 相对本视图左上角的 y（像素）
         */
        void onTouch(int action, float localX, float localY);
    }

    /**
     * 帧出口：读到一帧像素后交给宿主判黑 / 自愈。
     *
     * <p>数组只在回调期间有效，宿主必须同步消费（判黑是纯算术，不落地、不缓存）。
     */
    public interface FrameSink {

        /**
         * 拿到一帧像素。
         *
         * @param pixels      ARGB8888 打包色，行主序；仅在本回调内有效
         * @param width       宽（像素）
         * @param height      高（像素）
         * @param timestampMs 读到这一帧的时刻（毫秒）
         */
        void onFrame(int[] pixels, int width, int height, long timestampMs);
    }

    /** 遮挡弧的画笔：颜色由 {@link #setCornerColor(int)} 设，默认用主题底。 */
    private final Paint cornerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 每个角一个矩形，构造期备好，绘制时不 new（{@code drawArc} 只收 RectF）。 */
    private final RectF cornerBox = new RectF();
    private Listener listener;
    private int radiusPx;

    /** 帧出口；null 表示没人要帧。 */
    private FrameSink frameSink;
    /** 帧读取器；低版本或没装出口时为 null，表示本机取不到帧。 */
    private FrameSource frameReader;

    public VirtualDisplayView(Context context) {
        this(context, null);
    }

    public VirtualDisplayView(Context context, AttributeSet attrs) {
        super(context, attrs);
        radiusPx = Math.round(CORNER_RADIUS_DP * getResources().getDisplayMetrics().density);
        setFocusable(true);
        setFocusableInTouchMode(true);
        // 透明底 + 不铺黑：SurfaceView 默认是黑的，圆角外面那一圈要透出卡片底色
        setZOrderOnTop(false);
        getHolder().setFormat(PixelFormat.TRANSLUCENT);
        getHolder().addCallback(this);
    }

    /** 装配出口（宿主在这里接注入与释放）。 */
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /**
     * 装配帧出口：宿主在这里接判黑 / 自愈。
     *
     * <p>出口就位且 surface 已就绪时立刻开始取帧；已开始的换出口不重启轮询。
     *
     * @param frameSink 帧出口；null 表示不再要帧
     */
    public void setFrameSink(FrameSink frameSink) {
        this.frameSink = frameSink;
        FrameSource reader = frameReader;
        if (reader != null) {
            reader.setSink(frameSink);
        } else {
            startFrameWatch();
        }
    }

    /** 开帧轮询：低版本没有 {@code PixelCopy}，如实不开，不假装能取帧。 */
    private void startFrameWatch() {
        if (frameSink == null || frameReader != null) {
            return;
        }
        if (Build.VERSION.SDK_INT < FRAME_READER_API) {
            return;
        }
        FrameSource reader = new FrameReader(this, frameSink);
        frameReader = reader;
        reader.start();
    }

    /** 当前圆角半径（像素），供单测与诊断核对。 */
    public int cornerRadiusPx() {
        return radiusPx;
    }

    /** 遮挡弧的颜色：必须与卡片底色一致，否则圆角处会露出一圈异色。 */
    public void setCornerColor(int color) {
        cornerPaint.setColor(color);
        cornerPaint.setStyle(Paint.Style.FILL);
        invalidate();
    }

    // ---------------- 绘制 ----------------

    /**
     * 先让 SurfaceView 的正常绘制走完，再在<b>视图层</b>盖四块弧。
     *
     * <p>{@code SurfaceView} 的内容由合成端单独贴，不经过 {@code onDraw}；
     * 所以这里的 {@code super.onDraw} 只是让背景走完流程，四块弧则靠
     * {@code setWillNotDraw(false)} 保证会被调用到——
     * 本类在构造期没有动那个标志，{@code View} 默认会绘制背景，
     * 弧因此压在这块窗口之上，位置与屏幕上看到的一致。
     */
    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        int radius = RoundClipGeometry.radiusFor(width, height, radiusPx);
        if (!RoundClipGeometry.needsCorner(radius)) {
            return;
        }
        for (int corner = RoundClipGeometry.CORNER_TOP_LEFT;
             corner <= RoundClipGeometry.CORNER_BOTTOM_LEFT; corner++) {
            drawCorner(canvas, corner, width, height, radius);
        }
    }

    /** 画一块遮挡弧：弧矩形的圆心在画面的那个角上，扫 90°。 */
    private void drawCorner(Canvas canvas, int corner, int width, int height, int radius) {
        int[] box = RoundClipGeometry.cornerRect(corner, width, height, radius);
        cornerBox.set(box[0], box[1], box[2], box[3]);
        canvas.drawArc(cornerBox, RoundClipGeometry.startAngle(corner),
                RoundClipGeometry.CORNER_SWEEP, true, cornerPaint);
    }

    // ---------------- 触摸 ----------------

    /**
     * 把触摸按三档转给宿主。
     *
     * <p><b>为什么 ACTION_CANCEL 也算抬起</b>：被系统打断时（来电、切换应用）
     * 对方的界面必须收到「抬起」，否则那个按钮会一直停在按下态。
     * 本层没有「取消」这个动作（注入侧也无从表达），按抬起处理是唯一正确的收敛。
     *
     * <p>坐标用 {@code getX/getY}（相对本视图），不是 {@code getRawX/Y}（屏幕坐标）：
     * 屏幕坐标还要减去本视图在屏幕上的位置，那一步在宿主里做一次就够，
     * 本类只给最原始的事实。
     */
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (listener == null) {
            return super.onTouchEvent(event);
        }
        int action = toLayerAction(event.getActionMasked());
        if (action == 0) {
            return true;
        }
        listener.onTouch(action, event.getX(), event.getY());
        return true;
    }

    /** 平台触摸动作 → 本层三档；其它动作返回 0（忽略）。 */
    private static int toLayerAction(int motionAction) {
        switch (motionAction) {
            case MotionEvent.ACTION_DOWN:
                return IVirtualDisplayController.ACTION_DOWN;
            case MotionEvent.ACTION_MOVE:
                return IVirtualDisplayController.ACTION_MOVE;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                return IVirtualDisplayController.ACTION_UP;
            default:
                return 0;
        }
    }

    // ---------------- Surface 生命周期 ----------------

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        if (listener != null) {
            listener.onSurfaceReady(holder);
        }
        startFrameWatch();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        // 尺寸变化不改圆角：onDraw 每次按当前宽高重算，这里不重复算一遍
    }

    /**
     *
     * <p><b>判据只有 {@code isAttachedToWindow()}</b>，判定本身在
     * {@link PipSurfacePolicy#surfaceLostIsTransient(boolean)} 里，本方法只做分派：
     * <ul>
     *   <li>还挂着窗口 → {@link Listener#onSurfaceLost()}：摘 surface、屏留着（等新 surface 接上）；</li>
     *   <li>不在窗口上 → {@link Listener#onSurfaceGone()}：屏必须跟着放。</li>
     * </ul>
     * 两路都先停帧轮询：轮询打的是这块（可能已经死掉的）surface，留着只会每半秒报一次错。
     *
     * <p><b>为什么先前一律放屏是错的</b>：{@code SurfaceView} 的 surface 会因窗口事务被
     * 系统瞬时销毁再重建，把它当成「用户退出内嵌」会把刚建好的屏拆掉——屏活不过一秒，
     * 自愈一次都来不及跑。真车与模拟器同样会发生，不是环境差异。
     */
    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        stopFrameWatch();
        Listener current = listener;
        if (current == null) {
            return;
        }
        if (PipSurfacePolicy.surfaceLostIsTransient(isAttachedToWindow())) {
            current.onSurfaceLost();
        } else {
            current.onSurfaceGone();
        }
    }

    /**
     * 视图被移出窗口：这是「用户真的走了」，不是瞬时重建。
     *
     * <p>{@code surfaceDestroyed} 不一定会在摘视图之后再来一次（顺序由窗口事务决定），
     * 所以这里必须自己收尾：停帧轮询 + 通知宿主放屏。视图被移出窗口就等于承载面终结，
     * 不再重新入窗复用——真再入窗时会走完整的 {@code surfaceCreated}，那时按新 surface 接上。
     */
    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stopFrameWatch();
        Listener current = listener;
        if (current != null) {
            current.onSurfaceGone();
        }
    }

    /** 停帧轮询（幂等）：两路都要走到，且必须在回调之前。 */
    private void stopFrameWatch() {
        FrameSource reader = frameReader;
        frameReader = null;
        if (reader != null) {
            reader.stop();
        }
    }

    /**
     * 帧读取器出口（纯类型）：低版本也能装载本接口，
     * 让外层不因持有它而提前去解析高版本框架类。
     */
    private interface FrameSource {

        /** 开始轮询帧。 */
        void start();

        /** 停止轮询（幂等）。 */
        void stop();

        /** 换帧出口。 */
        void setSink(FrameSink sink);
    }

    /**
     *
     * <p><b>为什么整类标注 {@code @TargetApi(24)}</b>：{@code PixelCopy} 是 API 24 才有的框架类，
     * API 19 的 Dalvik 校验期解析不到它。关进嵌套类后，低版本车机上这个类连装载都不会发生
     * （与 {@code pip/EmbedWindowController} 的 {@code LaunchOptions} 同一做法）。
     *
     * <p><b>为什么用 {@code Bitmap} 目标而不是 {@code int[]}</b>：{@code int[]} 那套重载
     * 在 compileSdk 34 的 {@code android.jar} 里已经移除，只剩 {@code Bitmap} 目标；
     * 复制成功后用 {@code Bitmap#getPixels} 取回 {@code int[]} 喂判黑器。
     *
     * <p><b>轮询节奏</b>：不每帧都抄—— {@link #FRAME_POLL_INTERVAL_MS} 抽一帧。
     * 判黑要的是「持续黑屏」，半秒一帧足够，而每帧 GPU→CPU 拷贝在老车机上很贵。
     */
    @TargetApi(24)
    private static final class FrameReader implements FrameSource {

        private final VirtualDisplayView view;
        private FrameSink sink;
        private final Handler main = new Handler(Looper.getMainLooper());
        private Bitmap frame;
        private int[] pixels;
        private int width;
        private int height;
        private boolean running;

        FrameReader(VirtualDisplayView view, FrameSink sink) {
            this.view = view;
            this.sink = sink;
        }

        @Override
        public void start() {
            if (running) {
                return;
            }
            running = true;
            main.post(poll);
        }

        @Override
        public void stop() {
            running = false;
            main.removeCallbacks(poll);
        }

        @Override
        public void setSink(FrameSink newSink) {
            this.sink = newSink;
        }

        /** 发起一次拷贝；尺寸还没量出来就排下一次，不猜尺寸。 */
        private void requestFrame() {
            if (!running) {
                return;
            }
            int w = view.getWidth();
            int h = view.getHeight();
            if (w <= 0 || h <= 0) {
                scheduleNext();
                return;
            }
            if (frame == null || width != w || height != h) {
                if (!allocate(w, h)) {
                    stop();
                    return;
                }
            }
            try {
                PixelCopy.request(view, frame, copyListener, main);
            } catch (RuntimeException e) {
                stop();                 // 本机拒绝 / 取不到：如实停掉，不假装有帧
            }
        }

        /** 按当前视图尺寸备好位图与像素缓冲；OOM 等失败返回 false。 */
        private boolean allocate(int w, int h) {
            try {
                frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                pixels = new int[w * h];
                width = w;
                height = h;
                return true;
            } catch (RuntimeException e) {
                return false;
            }
        }

        private void scheduleNext() {
            if (running) {
                main.postDelayed(poll, FRAME_POLL_INTERVAL_MS);
            }
        }

        private final Runnable poll = new Runnable() {
            @Override
            public void run() {
                requestFrame();
            }
        };

        private final PixelCopy.OnPixelCopyFinishedListener copyListener =
                new PixelCopy.OnPixelCopyFinishedListener() {
                    @Override
                    public void onPixelCopyFinished(int status) {
                        if (status == PixelCopy.SUCCESS && sink != null && pixels != null) {
                            frame.getPixels(pixels, 0, width, 0, 0, width, height);
                            sink.onFrame(pixels, width, height, System.currentTimeMillis());
                        }
                        scheduleNext();
                    }
                };
    }
}
