package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.Log;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.CardBackdropOpacity;
import com.lykeke.launcher.ui.CardGlassBackdrop;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.GlassRefraction;
import com.lykeke.launcher.ui.GlassRefractionStats;
import com.lykeke.launcher.ui.WallpaperBlur;

/**
 *
 * （<b>仅 debug 源集</b>，不进 release）。
 *
 * <p><b>为什么要这一页</b>：
 * 读作一条亮边）是<b>靠量像素</b>得出的，不是一个观感判断。本轮把渐变换成真位移之后，
 * 要证明「确实换了」，同样只能靠同屏量像素——单看一张图，谁也说不清
 * 「这道边缘是背景被弯折，还是我们又叠了一层亮色」。
 *
 * <p><b>这一页怎么排</b>：左「渐变模拟」（关掉折射层）、右「真位移折射」，
 * 两块卡片<b>压着完全相同的壁纸区域</b>、走同一个 {@code CardGlassBackdrop}、
 * 同一个 alpha、同一个日夜档。<b>唯一变量就是那一层有没有开</b>。
 * 于是两张图的像素差只可能来自折射本身。
 *
 * <p><b>怎么做到「不伪造」</b>：
 * <ul>
 *   <li>壁纸是<b>真的</b>出厂壁纸 {@code wallpaper_preset_0}，走生产同一条
 *       {@link WallpaperBlur#prepare} 预模糊链路；</li>
 *   <li>模糊底是<b>真的</b> {@link WallpaperBlur#region} 裁出来的那块；</li>
 *   <li>玻璃底是<b>真的</b> {@link CardGlassBackdrop#build}；</li>
 *   <li>日夜档走<b>真的</b> {@link SoftGlassScheme} 双档令牌。</li>
 * </ul>
 *
 * <p>启动：
 * <pre>
 * adb shell am start -n com.lykeke.launcher/.desktop.GlassRefractionProbeActivity --ez night false
 * adb shell am start -n com.lykeke.launcher/.desktop.GlassRefractionProbeActivity --ez night true
 * adb shell am start -n com.lykeke.launcher/.desktop.GlassRefractionProbeActivity --el budget 1000000
 * </pre>
 * 第三个参数把单帧预算调到 1ms，用来复现「自动退回渐变模拟」那条降级路径（验收第 4 条）。
 */
public class GlassRefractionProbeActivity extends Activity {

    /** 是否拍夜间档。 */
    private static final String EXTRA_NIGHT = "night";

    /** 单帧预算（纳秒）；不给就用 16ms。验收时传 1000000（1ms）复现降级。 */
    private static final String EXTRA_BUDGET = "budget";

    /** 打开逐帧打点（{@code --ez perf true}）。 */
    private static final String EXTRA_PERF = "perf";

    /** 采多少帧之后打一次统计。120 帧 ≈ 1650 条采样里的 2 秒，足够稳。 */
    private static final int PERF_FRAMES = 120;

    /** 逐帧统计的日志标签（脚本按它抓）。 */
    private static final String PERF_TAG = "R205Perf";

    /** 真正带玻璃底的那两块卡片（量像素要它们的矩形，不是外层带标签的列）。 */
    private final java.util.List<View> cardRects = new java.util.ArrayList<>();

    /** 卡片尺寸（dp）：与天气大卡同档，够宽才看得出边缘那一圈被弯折。 */
    private static final int CARD_WIDTH_DP = 380;

    /** 卡片高度（dp）。 */
    private static final int CARD_HEIGHT_DP = 200;

    /** 两块卡片之间的间距（dp）。 */
    private static final int GAP_DP = 16;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        GlassRefractionStats.reset();
        applyBudgetFromIntent();
        boolean night = getIntent() != null && getIntent().getBooleanExtra(EXTRA_NIGHT, false);
        FrameLayout root = backdropRoot(night);
        LinearLayout row = cardRow(night);
        root.addView(row, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        setContentView(root);
        logCardRectsWhenLaidOut(root);
        if (getIntent() != null && getIntent().getBooleanExtra(EXTRA_PERF, false)) {
            requestContinuousRedraw();
            startFrameMeter();
        }
    }

    /** 视图在<b>窗口</b>坐标系里的矩形，格式 {@code l,t,r,b}。 */
    private static String rectOf(View view) {
        if (view == null) {
            return "none";
        }
        int[] origin = new int[2];
        view.getLocationInWindow(origin);
        return origin[0] + "," + origin[1] + ","
                + (origin[0] + view.getWidth()) + "," + (origin[1] + view.getHeight());
    }

    /** 按 {@code --el budget} 调单帧预算（不给就保持出厂 16ms）。 */
    private void applyBudgetFromIntent() {
        long budget = getIntent() == null
                ? GlassRefraction.FRAME_BUDGET_NANOS
                : getIntent().getLongExtra(EXTRA_BUDGET, GlassRefraction.FRAME_BUDGET_NANOS);
        if (budget != GlassRefraction.FRAME_BUDGET_NANOS) {
            GlassRefractionStats.setBudgetNanos(budget);
        }
    }

    /**
     * 根容器：壁纸铺满（走生产同一条 {@link WallpaperBlur#prepare}），两块卡片压在上面。
     *
     * @param night 夜间档（没有壁纸时退回页根底色）
     * @return 根容器
     */
    private FrameLayout backdropRoot(boolean night) {
        Bitmap wallpaper = decodeWallpaper();
        FrameLayout root = new FrameLayout(this);
        if (wallpaper == null) {
            root.setBackgroundColor(SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_PAGE_BG,
                    night ? 1 : 0));
            return root;
        }
        WallpaperBlur.prepare(wallpaper);
        ImageView backdrop = new ImageView(this);
        backdrop.setImageBitmap(wallpaper);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(backdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return root;
    }

    /** 两块卡片横排：左渐变模拟、右真折射。 */
    private LinearLayout cardRow(boolean night) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        int width = dp(CARD_WIDTH_DP);
        int height = dp(CARD_HEIGHT_DP);
        row.addView(card("渐变模拟", night, width, height, false));
        row.addView(card("真位移折射", night, width, height, true));
        return row;
    }

    /**
     * 布局跑完后把两块卡片的<b>真实屏幕矩形</b>打进 logcat。
     *
     * <p>量像素的脚本必须用这个，不许自己按 dp 推算——
     * 脚本按「居中 380dp」硬算，而标签行与内边距让实际位置偏了 8px；
     * 折射带只有 16px 宽，偏 8px 就等于<b>一半的带子取到了带外</b>
     * （图本身是对的，量出来的数全错）。
     *
     * @param root 根容器
     */
    private void logCardRectsWhenLaidOut(FrameLayout root) {
        root.post(new Runnable() {
            @Override
            public void run() {
                StringBuilder line = new StringBuilder("R205RECT");
                for (View view : cardRects) {
                    line.append(' ').append(view.getTag()).append('=').append(rectOf(view));
                }
                Log.i(PERF_TAG, line.toString());
            }
        });
    }

    /**
     * 逐帧打点，把帧间隔的统计打进 logcat（验收第 3 条）。
     *
     * <p><b>为什么自己量而不是读 {@code dumpsys gfxinfo}</b>：API 19 的 gfxinfo
     * 不给分位数、甚至连 Total frames 都不打
     * 两项都读不到）。{@code Choreographer} 是 API 16 起就有的，三档车机都能用，
     * 而且它量的是<b>这台机器实际吐出帧的节奏</b>，正是要回答的那个问题。
     *
     * <p><b>为什么报分位数而不是平均帧率</b>：平均帧率会被偶发长帧抹平——
     * 车机上的体感由「第 95 百分位那一帧有多久」决定，不是由平均值决定。
     *
     * <p>采 {@link #PERF_FRAMES} 帧后打一行 {@code R205PERF}，样式固定便于脚本抓。
     */
    private void startFrameMeter() {
        final long[] intervals = new long[PERF_FRAMES];
        final int[] filled = {0};
        final long[] previous = {0L};
        Choreographer.getInstance().postFrameCallback(new Choreographer.FrameCallback() {
            @Override
            public void doFrame(long frameTimeNanos) {
                if (previous[0] != 0L && filled[0] < intervals.length) {
                    intervals[filled[0]++] = (frameTimeNanos - previous[0]) / 1_000_000L;
                }
                previous[0] = frameTimeNanos;
                if (filled[0] < intervals.length) {
                    Choreographer.getInstance().postFrameCallback(this);
                    return;
                }
                reportFrames(intervals, filled[0]);
            }
        });
    }

    /** 把帧间隔数组排个序，打中位数 / p90 / p95 / 最大值 / 等效帧率。 */
    private void reportFrames(long[] intervals, int count) {
        long[] sorted = new long[count];
        System.arraycopy(intervals, 0, sorted, 0, count);
        java.util.Arrays.sort(sorted);
        long median = sorted[count / 2];
        long p90 = sorted[(int) (count * 0.90)];
        long p95 = sorted[(int) (count * 0.95)];
        long worst = sorted[count - 1];
        Log.i(PERF_TAG, "R205PERF frames=" + count
                + " median=" + median + "ms p90=" + p90 + "ms p95=" + p95 + "ms"
                + " max=" + worst + "ms"
                + " fps(median)=" + (median > 0 ? 1000 / median : 0));
        //
        // （p50/p90/p99/max）。原来只有平均值，长尾看不见。
        com.lykeke.launcher.ui.GlassFrameMeter.reportDistribution();
    }

    /**
     * 让玻璃<b>真的</b>每帧重绘一次，否则量到的是空闲帧。
     *
     * <p><b>必须失效卡片本身，不能失效根容器</b>：
     * 硬件加速下每个 View 有各自的 RenderNode，{@code invalidate()} 只让<b>被调用的那个视图</b>
     * 及其父链重新录制显示列表，<b>不会</b>重录兄弟与子视图。
     * 原来这里失效的是根 {@code FrameLayout}，于是卡片那一层的显示列表被一路复用，
     * {@link com.lykeke.launcher.ui.GlassRefractionDrawable#draw} 只在第一帧跑过一次——
     * 既量不到「每帧玻璃成本」，也凑不出降级闸要的「连续 8 帧超预算」，
     * 结果是预算调到 1µs 也<b>一次都不降级</b>。
     *
     * <p>现在每帧失效 {@link #cardRects} 里的那两块卡（也就是真正带玻璃底的视图），
     * 玻璃的绘制成本因此被<b>持续压满</b>，量到的是最坏情况而不是空转值。
     */
    private void requestContinuousRedraw() {
        Choreographer.getInstance().postFrameCallback(new Choreographer.FrameCallback() {
            @Override
            public void doFrame(long frameTimeNanos) {
                if (isFinishing()) {
                    return;
                }
                for (View card : cardRects) {
                    card.invalidate();
                }
                Choreographer.getInstance().postFrameCallback(this);
            }
        });
    }

    /**
     * 一块卡片：标注 + 玻璃底。
     *
     * <p><b>「关掉折射」怎么做到</b>：不调 {@link CardGlassBackdrop#build} 而直接传一份
     * <b>不是</b> {@code WallpaperRegionDrawable} 的底——那样折射层自己会判不可用并返回 null，
     * 于是这一块退回
     * 两条分支走的是<b>同一份生产代码</b>，区别只在采样源合法与否。
     *
     * @param label   标注（截图时用来对账）
     * @param night   夜间档
     * @param width   卡片宽（px）
     * @param height  卡片高（px）
     * @param refract true 表示走真折射那一支
     * @return 一格
     */
    private View card(String label, boolean night, int width, int height, boolean refract) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(0, dp(GAP_DP), 0, 0);

        TextView tag = new TextView(this);
        tag.setText(label);
        tag.setTextSize(13f);
        tag.setTextColor(SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_PRIMARY,
                night ? 1 : 0));
        column.addView(tag);

        FrameLayout card = new FrameLayout(this);
        Drawable base = WallpaperBlur.region(width, height, 0, 0, width, height);
        Drawable glass;
        if (refract) {
            glass = CardGlassBackdrop.build(getResources(), night,
                    CardBackdropOpacity.ALPHA_PHOTO, base);
        } else {
            // 渐变模拟那一支：把采样源换成一份「不是区域位图」的底，
            // 折射层因此自己判不可用（见 CardGlassBackdrop.refraction）。
            glass = CardGlassBackdrop.build(getResources(), night,
                    CardBackdropOpacity.ALPHA_PHOTO, new PlainBaseDrawable(base));
        }
        card.setBackground(glass);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, height);
        params.rightMargin = dp(GAP_DP);
        column.addView(card, params);
        card.setTag(label);
        cardRects.add(card);
        return column;
    }

    /**
     * 解出出厂壁纸（与生产同一条资源）。
     *
     * <p>缩到 640×384（壁纸的 1/2）：{@link WallpaperBlur} 的默认档就是把源降采样到 1/2，
     * 这里照同口径喂进去，模糊结果与生产一致；整张原图喂进去反而会多一轮缩放。
     *
     * @return 壁纸位图；取不到时返回 null
     */
    private Bitmap decodeWallpaper() {
        try {
            Bitmap bitmap = BitmapFactory.decodeResource(
                    getResources(), R.drawable.wallpaper_preset_0);
            if (bitmap == null) {
                return null;
            }
            Bitmap scaled = Bitmap.createScaledBitmap(bitmap, 640, 384, true);
            if (scaled != bitmap) {
                bitmap.recycle();
            }
            return scaled;
        } catch (RuntimeException missing) {
            return null;
        }
    }

    /** dp → px（取证页固定 160dpi，1dp = 1px）。 */
    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /**
     * 「不是区域位图」的包装层：把一块真的模糊底<b>原样画出来</b>，
     * 但它不是 {@code WallpaperRegionDrawable}，于是折射层采不到源、自行退回渐变。
     *
     * <p>它不伪造任何像素——画的还是那张模糊壁纸的同一块，
     * 差别只在「折射能不能拿到采样源」这一件事上。
     *
     * <p><b>{@link #getConstantState()} 必须实现</b>：这个 drawable 会被放进
     * {@code LayerDrawable}，而 {@code LayerDrawable} 构造时逐层调
     * {@code child.getConstantState().newDrawable()}——拿到 null 就<b>当场 NPE</b>。
     *
     * {@code LayerDrawable$LayerState.<init>}），与 {@code WallpaperRegionDrawable}
     *
     */
    private static final class PlainBaseDrawable extends android.graphics.drawable.Drawable {

        private final Drawable inner;

        PlainBaseDrawable(Drawable inner) {
            this.inner = inner;
        }

        @Override
        public void draw(android.graphics.Canvas canvas) {
            if (inner == null) {
                return;
            }
            inner.setBounds(getBounds());
            inner.draw(canvas);
        }

        @Override
        public void setAlpha(int alpha) {
            if (inner != null) {
                inner.setAlpha(alpha);
            }
        }

        @Override
        public void setColorFilter(android.graphics.ColorFilter colorFilter) {
            if (inner != null) {
                inner.setColorFilter(colorFilter);
            }
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.OPAQUE;
        }

        @Override
        public ConstantState getConstantState() {
            return new PlainState(inner);
        }

        /** 只装「被包住的那份底」，重建时原样包回去。 */
        private static final class PlainState extends ConstantState {

            private final Drawable inner;

            PlainState(Drawable inner) {
                this.inner = inner;
            }

            @Override
            public Drawable newDrawable() {
                return new PlainBaseDrawable(inner);
            }

            @Override
            public int getChangingConfigurations() {
                return 0;
            }
        }
    }
}
