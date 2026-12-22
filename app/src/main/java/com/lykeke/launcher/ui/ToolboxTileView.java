package com.lykeke.launcher.ui;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.domain.ToolboxTiles;
import com.lykeke.launcher.motion.FocusBreathMotion;
import com.lykeke.launcher.motion.PressFeedbackMotion;

/**
 * 工具箱的单块磁贴（UI 层）：自绘圆角半透明底 + 图标 + 名字（18sp）+ 一句话状态（16sp），
 * 取得焦点时自绘 2dp 强调描边。
 *
 * <p><b>只渲染与转发</b>：本类不查能力门、不读存储、不认识任何业务。磁贴叫什么、说什么、
 * 画什么图标，全部由 {@link ToolboxTiles.Tile} 灌进来；按下之后做什么由
 * {@link #setOnActivate} 交给装配层。</p>
 *
 * <p><b>底与焦点描边都自绘</b>：不用背景 drawable 做两态——焦点描边要正好 2dp、
 * 且不能被背景圆角裁掉，所以半透明底与描边同在一个 {@link #onDraw} 里画，圆角只定义一处。
 * 描边画在<b>内侧</b>（外框内缩描边宽度的一半），旁边挨着 10dp 间距时不会被压掉。</p>
 *
 * <p><b>无触摸屏可用</b>：磁贴自身可获焦，方向键在磁贴之间遍历，确认键触发
 * {@link #setOnActivate} 的回调。方向键一律交还父容器，走系统焦点遍历——
 * 「下一格是谁」只有容器里的挂载顺序一处真相，磁贴不自己算坐标。</p>
 *
 * <p><b>动效复用现有层</b>：焦点呼吸 {@link FocusBreathMotion} 与按压反馈
 * {@link PressFeedbackMotion} 由构造函数挂一次；磁贴不做自己的入场动效，
 * 时长与曲线一律取自 {@code motion/MotionSpec}，本类不定义任何时长、位移或曲线。</p>
 *
 * <p><b>日夜两档靠回调自绘</b>：本工程不写系统 UiMode（见 {@code daynight/DayNightApplier}），
 * 所以没有 {@code values-night/} 可依赖。宿主把 {@code ThemeApplier} 算好的档推给
 * {@link #setDayNightMode(int)}，本类按档重设 Paint 与文字色——色值一律来自
 * {@link ToolboxTileColors}，本类<b>不写</b>任何 {@code if (night) R.color.x else R.color.y}。</p>
 */
public final class ToolboxTileView extends FrameLayout implements DayNightTarget {

    /** 焦点描边宽度：§4 红线「选中描边 2dp」，不许改。 */
    private static final float FOCUS_STROKE_DP = 2f;

    /** 常态描边：半像素极淡白，只用来交代磁贴边界，不与焦点描边抢。 */
    private static final float IDLE_STROKE_DP = 1f;

    /** 磁贴圆角：比卡片 16dp 小一档，密排在网格里不显笨。 */
    private static final float RADIUS_DP = 14f;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();

    private final float radiusPx;
    private final float focusStrokePx;
    private final float idleStrokePx;

    private final ImageView icon;
    private final TextView title;
    private final TextView status;
    private final LinearLayout content;

    /**
     * 四个颜色都不是 final：日夜切档要重设，构造时取的只是当日间档的初值。
     *
     * <p>取色一律走 {@link ToolboxTileColors}（唯一真相来源），本类不认识
     * {@code if (night) R.color.x else R.color.y} 这类分支。
     */
    private int colorFill;
    private int colorIdleStroke;
    private int colorFocus;

    private boolean flyLook;

    private Runnable onActivate;
    private boolean touchActivates = true;

    /**
     * 内容区是否仍垫深色面板；由装配层按块决定，默认不垫。
     *
     * <p>文字色已迁进日夜色板的块（天气 / 系统设置）与纯入口磁贴（内容只是一个深底按钮）
     * 不需要面板；只有内容区里嵌了业务代码运行期上色的块（歌词、探测明细、封面/HUD 状态）
     * 才继续垫——那些块的颜色里含在线绿、失败橙、告警红，撤掉面板就会糊在浅磁贴上。
     */
    private boolean keepContentSurface;

    /** 当前日夜档，默认日间（与 {@code ThemeApplier}「未收到通知前按日间」同一口径）。 */
    private int dayNightMode = DayNightHelper.MODE_DAY;

    public ToolboxTileView(Context context) {
        this(context, null);
    }

    public ToolboxTileView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public ToolboxTileView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        float density = getResources().getDisplayMetrics().density;
        radiusPx = RADIUS_DP * density;
        focusStrokePx = FOCUS_STROKE_DP * density;
        idleStrokePx = IDLE_STROKE_DP * density;

        inflate(context, R.layout.view_toolbox_tile, this);
        icon = findViewById(R.id.iv_toolbox_tile_icon);
        title = findViewById(R.id.tv_toolbox_tile_title);
        status = findViewById(R.id.tv_toolbox_tile_status);
        content = findViewById(R.id.ll_toolbox_tile_content);

        // 内边距在本层给一次：FrameLayout 会把 padding 让给子视图，子视图自己的边距不受影响
        int pad = getResources().getDimensionPixelSize(R.dimen.card_padding);
        setPadding(pad, pad, pad, pad);

        // 无触摸屏全靠焦点框定位，磁贴本身必须可获焦
        setFocusable(true);
        setFocusableInTouchMode(true);
        setWillNotDraw(false);
        strokePaint.setStyle(Paint.Style.STROKE);

        // 首帧必须有颜色：构造时就按日间档上一次色，不等宿主回调到才画
        setDayNightMode(dayNightMode);

        FocusBreathMotion.bind(this);
        PressFeedbackMotion.attach(this);
    }

    // ---------------- 日夜档（只换颜色，不改焦点顺序） ----------------

    /**
     * 切到指定日夜档：重设两个 {@link Paint} 的色 + 两个文字的色 + 重绘。
     *
     * <p><b>只改颜色</b>：不动焦点顺序、不动可获焦性、不动挂在 {@code content} 里的既有控件，
     * 所以切档不会把焦点踢走，方向键路径一个字都没变。
     *
     * <p>颜色全部来自 {@link ToolboxTileColors}（唯一真相来源）；非法档（-1、99）
     * 按日间处理，不抛异常。同一档重复调用是幂等的，不产生额外重绘代价以外的副作用。
     *
     * @param dayNightMode {@link DayNightHelper#MODE_DAY} 或 {@link DayNightHelper#MODE_NIGHT}
     */
    @Override
    public void setDayNightMode(int dayNightMode) {
        this.dayNightMode = dayNightMode;
        if (flyLook) {
            setSoftGlassLook(dayNightMode);
            return;
        }
        Resources res = getResources();
        colorFill = ToolboxTileColors.fillColor(res, dayNightMode);
        colorIdleStroke = ToolboxTileColors.idleStrokeColor(res, dayNightMode);
        colorFocus = ToolboxTileColors.focusStrokeColor(res, dayNightMode);
        if (title != null) {
            title.setTextColor(ToolboxTileColors.titleColor(res, dayNightMode));
        }
        if (status != null) {
            status.setTextColor(ToolboxTileColors.statusColor(res, dayNightMode));
        }
        // 图标资源里的占位色不该直接露到屏上（两档都是同一支「待着色」占位）。
        if (icon != null) {
            icon.setColorFilter(ToolboxTileColors.titleColor(res, dayNightMode));
        }
        applyContentSurface(res, dayNightMode);
        invalidate();
    }

    /**
     * 内容区的底：默认不垫，只有显式要求保留的块才在日间档垫深色面板。
     *
     * 天气与系统设置两块内容区不再需要面板。剩下的块里嵌着业务代码运行期上色的控件
     * （在线绿 / 失败橙 / 告警红），那层颜色不属本轮可迁范围，所以它们继续垫——
     * 逐块清单见 {@code ToolboxWiring} 的对照表。
     */
    private void applyContentSurface(Resources res, int dayNightMode) {
        if (content == null) {
            return;
        }
        int surface = keepContentSurface ? ToolboxTileColors.contentSurfaceRes(dayNightMode) : 0;
        if (surface == 0) {
            content.setBackgroundResource(0);
            content.setPadding(0, 0, 0, 0);
            return;
        }
        content.setBackgroundResource(surface);
        int gap = res.getDimensionPixelSize(R.dimen.card_spacing);
        content.setPadding(gap, gap, gap, gap);
    }

    /**
     * 是否保留内容区的深色面板。
     *
     * <p>装配层按块决定：文字色已迁进日夜色板的块传 {@code false}（面板撤掉），
     * 内容里嵌了业务语义色的块传 {@code true}。设置后立刻按当前档位重刷一次。
     *
     * @param keep true 表示日间档继续垫深色面板
     */
    public void setKeepContentSurface(boolean keep) {
        this.keepContentSurface = keep;
        applyContentSurface(getResources(), dayNightMode);
    }

    // ---------------- 绑定数据（只渲染，不落盘） ----------------
    /**
     * 绑定一块磁贴。
     *
     * @param tile    磁贴数据；为 null 时只清空内容，不抛异常
     * @param child   既有控件容器：装配层把现有视图搬进来后交出；为 null 表示纯展示磁贴
     */
    public void bind(ToolboxTiles.Tile tile, View child) {
        if (tile == null) {
            return;
        }
        title.setText(tile.titleRes);
        status.setText(tile.statusRes);
        icon.setImageResource(tile.iconRes);
        setContentDescription(getContext().getString(tile.titleRes));
        attachContent(child);
        invalidate();
    }

    /**
     * 把一块现成的视图挂进磁贴的内容区。
     *
     * <p>既有控件在 {@code activity_main.xml} 里已经建好、回调也已在 {@code MainActivity}
     * 绑好，这里只是把它从原位置搬进磁贴，<b>不改它的任何监听与状态</b>。
     * 已经是本磁贴的子视图时直接返回（幂等，不会把视图摘下来再插一遍）。
     *
     * @param view 现有控件容器；为 null 时忽略
     */
    public void attachContent(View view) {
        if (view == null || view == content || view.getParent() == content) {
            return;
        }
        if (view.getParent() instanceof ViewGroup) {
            ((ViewGroup) view.getParent()).removeView(view);
        }
        content.addView(view);
        content.setVisibility(VISIBLE);
    }

    /**
     * 确认键 / 点按时要执行的动作。
     *
     * @param action 由装配层给，通常是既有控件自己的 {@code performClick()}
     */
    public void setOnActivate(Runnable action) {
        this.onActivate = action;
    }

    /**
     * 触摸整块磁贴时是否也触发动作。
     *
     * <p>纯入口磁贴整块都是按钮，触摸哪都该进功能，保持默认 {@code true}。
     * 带输入控件的磁贴（音乐检索 / HUD）里，磁贴空白处的点按<b>不该</b>等于
     * 「按了搜索」——那种误触在行驶中代价很高，所以装配层会给它们置 false：
     * 触摸只走磁贴内的真实控件，确认键仍走 {@link #setOnActivate} 的动作。
     *
     * @param activates true 表示整块磁贴可触摸触发
     */
    public void setTouchActivates(boolean activates) {
        this.touchActivates = activates;
    }

    // ---------------- 绘制 ----------------

    /**
     *
     * <p><b>为什么工具箱磁贴也走玻璃</b>：工具箱是<b>界面层级</b>（一整页磁贴），
     * 不是操作控件。玻璃质感属于界面层级（界面规范.md §7），操作控件才用轻质感。
     *
     * 用户口径「白天模式就是白，黑夜模式就是黑」。
     *
     * @param mode 日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int mode) {
        this.flyLook = true;
        this.colorFill = GlassArea.fillOf(getResources(), GlassArea.MAIN, mode);
        this.colorIdleStroke = GlassArea.edgeColor(getResources(), GlassArea.MAIN, mode);
        this.colorFocus = SoftGlassCardLook.focusColor(getResources(), mode);
        // 呼吸环在绑定时取一次 focus_border（蓝 #38BDF8）之后就不换色了——
        // 派单 §2.4 明写「焦点、选中、当前项、进度条一律黑或白」。
        FocusBreathMotion.setFocusColor(this, this.colorFocus);
        Resources res = getResources();
        int primary = SoftGlassCardLook.textColor(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        if (title != null) {
            title.setTextColor(primary);
        }
        if (status != null) {
            status.setTextColor(SoftGlassCardLook.textColor(res, SoftGlassScheme.ROLE_TEXT_MUTED, mode));
        }
        //
        // 改前 21 支磁贴图标都是**实心彩色**（太阳 #F59E0B 橙、云 #B9C4D8 灰蓝、
        // 音符 #9BD0FF 淡蓝……），与 §8.6「图标 40dp **线性**」和
        // §1.4「全站仅剩状态四色与冷暖色」都不符——那批装饰性彩色正是
        // §1.4 要禁掉的东西。图标资源本轮已改成**线性描边 + 占位色**，
        // 这里把占位色整体刷成**主文字档**（日间纯黑 / 夜间纯白），
        // 与同一块磁贴上的标题文字**同一条色链**。
        //
        // **为什么用 setColorFilter 而不是 ImageViewCompat.setImageTintList**：
        // 后者自 API 21 起才可用，本工程 minSdk 19；
        // `setColorFilter` 自 API 1 起就有，且对 VectorDrawable 生效。
        if (icon != null) {
            icon.setColorFilter(primary);
        }
        //
        // 改前这里直接收尾——`applyContentSurface` 只在非 柔和玻璃 那一支被调，
        // 而工具箱所有磁贴走的就是这一支（`install()` 里 `setSoftGlassLook`）。
        // 后果：夜间档内容区仍垫日间那块浅底（`input_day` #F1F3F7），
        // 「未启动」1.66:1、「合成三车道条带并压到体积上限以内」1.66:1，
        // 日间那两行本来是 6.8 / 1.7（后者另有其因）。
        applyContentSurface(res, mode);
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        // 磁贴最小高度 ≥128dp 是无触摸屏车机的红线；内容更高的磁贴（HUD 预览、歌词列表）
        // 按内容的实际高度走，不许被这条下限砍掉——这里只抬下限，不设上限。
        int minHeight = getResources().getDimensionPixelSize(R.dimen.toolbox_tile_min_height);
        if (getMeasuredHeight() < minHeight) {
            setMeasuredDimension(getMeasuredWidth(), minHeight);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) {
            return;
        }
        float half = idleStrokePx / 2f;
        box.set(half, half, w - half, h - half);

        fillPaint.setColor(colorFill);
        canvas.drawRoundRect(box, radiusPx, radiusPx, fillPaint);

        boolean focused = isFocused();
        strokePaint.setStrokeWidth(focused ? focusStrokePx : idleStrokePx);
        strokePaint.setColor(focused ? colorFocus : colorIdleStroke);
        canvas.drawRoundRect(box, radiusPx, radiusPx, strokePaint);
    }

    // ---------------- 交互 ----------------

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled() || !touchActivates) {
            return false;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            performClick();          // 走标准点击入口：无障碍服务与单测都认这条路径
        }
        return true;
    }

    /**
     * 标准点击入口：触摸抬起与确认键都收敛到这里，
     * 无障碍服务（TalkBack）与 {@code performClick()} 因此拿到的是同一条路径。
     */
    @Override
    public boolean performClick() {
        super.performClick();
        dispatchActivate();
        return true;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (!isEnabled()) {
            return false;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            performClick();          // 确认键与触摸共用一条点击入口
            return true;
        }
        // 方向键交还父容器：走系统焦点遍历，顺序由容器里的挂载顺序决定，本类不自己算下一格
        return super.onKeyDown(keyCode, event);
    }

    private void dispatchActivate() {
        if (onActivate != null) {
            onActivate.run();
        }
    }
}
