package com.lykeke.launcher.desktop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.core.content.ContextCompat;

import com.lykeke.launcher.R;
import com.lykeke.launcher.motion.FocusBreathMotion;
import com.lykeke.launcher.motion.PressFeedbackMotion;

/**
 * 右上角悬浮返回按钮（ui 层）：点一下返回上一层，长按回桌面主屏。
 *
 * <p><b>为什么需要它</b>：桌面把实体 BACK 键吞了（否则一按就退回系统原始桌面，
 * 用户会以为应用崩了），所以浮层 / 全屏页里必须有一个「看得见的返回」。
 * 触摸用户点它，旋钮用户把焦点挪过来按确认键，两套输入都能走完。
 *
 * <p><b>长按 = 回桌面</b>：单击是逐层退，退到底就停在桌面；想一步到家就是长按。
 * 这与 Dock「主页」动作、实体 HOME 键落到同一个出口
 * （{@link INavBarController#goHome()}），不是第三种「回桌面」。
 *
 * 亮蓝实心圆 + 一条白色箭头，悬浮在壁纸右上角——那个观感正是「调试 overlay / 悬浮窗」
 * 的典型样子（与悬浮球、诊断角标同一套视觉），用户会怀疑屏幕上多了一块不属于界面的东西。
 * 本轮的画法对齐全站既有令牌：
 * <ul>
 *   <li>底是 {@code bg_drawer_panel} 同族的深色玻璃（{@code card} 实色），
 *       不是亮蓝实心圆——它是<b>界面的一部分</b>，不是浮在上面的调试层；</li>
 *   <li>描边用 {@code card_border_glow_night}（既有 20% 白），不是蓝；</li>
 *   <li>箭头用 {@code fg}（主文字色），与 Dock 图标、按钮文字同一个色；</li>
 *   <li>只有<b>获得焦点</b>时才用 {@code focus_border} 描一圈，与全站焦点态一致。</li>
 * </ul>
 * 于是远看它就是一枚深色圆角按钮，不是一圈刺眼的蓝。
 *
 * <p><b>全部自绘</b>：一个圆底 + 一个左向箭头，不用位图、不引第三方图标库。
 * 图形由 {@link #buildArrow(Path, float, float, float)} 按控件尺寸现算，
 * 三档分辨率下都不糊；颜色只读既有色板令牌，不新增任何色值。
 *
 * <p><b>长按只归系统管</b>：计时与触发全部交给 {@link View} 自带的
 * {@code OnLongClickListener}（阈值即系统 {@code getLongPressTimeout()}），
 * 本类不自排计时器——两套计时必然在某个时间窗里各触发一次。
 *
 * <p>分层：只做「画自己 + 收事件 + 报动作」，动作出口由宿主注册；
 * 本类不 import domain / data，不落盘、不判系统版本。
 */
public class BackButton extends View {

    /** 按钮直径（dp）：与 Dock 一格同档（48dp），车规触控下限。 */
    private static final int SIZE_DP = 48;

    /** 圆底直径占控件边长的比例：留一圈透明余量，按着好按、看着不挤。 */
    private static final float PLATE_RATIO = 0.82f;

    /** 箭头宽 / 高相对圆底直径的比例。 */
    private static final float ARROW_WIDTH_RATIO = 0.42f;
    private static final float ARROW_HEIGHT_RATIO = 0.38f;

    /** 箭头线宽相对箭头高度的比例：粗一点，车机上远看也认得出。 */
    private static final float ARROW_STROKE_RATIO = 0.28f;

    /** 玻璃底常态 / 按下两档透明度：常态接近实心，按下加深一档（不再靠亮蓝吸引注意）。 */
    private static final int PLATE_ALPHA_NORMAL = 0xE6;
    private static final int PLATE_ALPHA_PRESSED = 0xFF;

    /** 描边宽（dp）：1dp 发丝线，与既有卡片描边同档。 */
    private static final float STROKE_DP = 1f;

    /** 动作出口，由宿主实现。 */
    public interface OnNavAction {

        /** 单击：返回上一层。 */
        void onBack();

        /** 长按：回桌面主屏。 */
        void onHome();
    }

    private final Paint platePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrowPath = new Path();
    private final RectF plateRect = new RectF();

    private int strokeColorNormal;
    /** 焦点描边色（全站焦点环同一支，跟日夜档）。 */
    private int strokeColorFocused;

    private OnNavAction listener;

    /** 本次按下是否已经走过长按：走过就不再补一次单击（否则「长按回桌面」会先返一层）。 */
    private boolean longPressFired;

    public BackButton(Context context) {
        this(context, null);
    }

    /**
     * XML 膨胀用的构造函数：{@code activity_launcher.xml} 里声明了本控件，
     * 而 {@link android.view.LayoutInflater} 只认 {@code (Context, AttributeSet)} 这一个签名
     *
     * @param context 上下文
     * @param attrs   XML 属性集，可为 null（代码里 new 的时候）
     */
    public BackButton(Context context, AttributeSet attrs) {
        super(context, attrs);
        float density = getResources().getDisplayMetrics().density;
        platePaint.setStyle(Paint.Style.FILL);
        platePaint.setColor(ContextCompat.getColor(context, R.color.card));
        platePaint.setAlpha(PLATE_ALPHA_NORMAL);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(STROKE_DP * density);
        strokeColorNormal = ContextCompat.getColor(context, R.color.card_border_glow_night);
        strokeColorFocused = ContextCompat.getColor(context, R.color.focus_border);
        strokePaint.setColor(strokeColorNormal);
        arrowPaint.setStyle(Paint.Style.STROKE);
        arrowPaint.setStrokeCap(Paint.Cap.ROUND);
        arrowPaint.setStrokeJoin(Paint.Join.ROUND);
        arrowPaint.setStrokeWidth(ARROW_STROKE_RATIO * ARROW_HEIGHT_RATIO * SIZE_DP * density);
        arrowPaint.setColor(ContextCompat.getColor(context, R.color.fg));
        setClickable(true);
        setFocusable(true);
        setContentDescription(context.getString(R.string.back_button_desc));
        PressFeedbackMotion.attach(this);
        FocusBreathMotion.bind(this, PLATE_RATIO * SIZE_DP * density / 2f);
        setOnLongClickListener(v -> handleLongPress());
    }

    /** 按钮边长（像素）：布局层按它给宽高，与自绘几何同一个来源。 */
    public static int sizePx(Context context) {
        if (context == null) {
            return 0;
        }
        return Math.round(SIZE_DP * context.getResources().getDisplayMetrics().density);
    }

    /**
     * 挂动作出口。
     *
     * @param listener 宿主实现，传 null 表示不响应（按钮仍会画出来，但点了没动作）
     */
    public void setOnNavAction(OnNavAction listener) {
        this.listener = listener;
    }

    // ---------------- 点击与长按 ----------------

    /** 单击：返回上一层。长按已在本笔手势里发生过时不再重复。 */
    @Override
    public boolean performClick() {
        super.performClick();
        if (longPressFired || listener == null) {
            return true;                    // 长按已经回桌面：不补「先返一层」
        }
        listener.onBack();
        return true;
    }

    /** 长按到点：回桌面。返回 true 表示已消费，不再冒泡给父容器。 */
    private boolean handleLongPress() {
        longPressFired = true;
        if (listener == null) {
            return true;                    // 没挂出口也吃掉，避免长按穿透到桌面空白（会弹壁纸页）
        }
        listener.onHome();
        return true;
    }

    /**
     * 按下 / 抬起只改透明度。
     *
     * <p>返回 {@code super.onTouchEvent(event)}：点击与长按的判定仍是系统那一套，
     * 本类只旁听状态做视觉反馈，不另写一套状态机。
     */
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            longPressFired = false;
        }
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_UP
                || action == MotionEvent.ACTION_CANCEL) {
            invalidate();                   // 按下 / 抬起 / 焦点三态共用 onDraw 里的透明度
        }
        return super.onTouchEvent(event);
    }

    @Override
    protected void onFocusChanged(boolean gainFocus, int direction, Rect previouslyFocusedRect) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
        invalidate();
    }

    // ---------------- 绘制 ----------------

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float width = getWidth();
        float height = getHeight();
        if (width <= 0f || height <= 0f) {
            return;
        }
        //
        // 试过两版都不行：
        //   ① 底取 ROLE_PAGE_BG、箭头取 ROLE_TEXT_PRIMARY —— 实测两档下都撞成同一个灰
        //      （日间底 #FFF / 箭头 #FFF；夜间底 #666 / 箭头 #666），箭头完全看不见；
        //   ② 底改 ROLE_CARD_GLASS —— 仍然撞色（实拍 .gbtmp/bbz.png 还是空心环）。
        //
        // 根因：这一页的「档」与按钮取的「角色」不在同一套语义里，指望角色表自动给出一对
        // 有反差的颜色是不可靠的。返回键只有一颗，**直接按档给一对确定的黑白**：
        // 日间＝白底黑箭头，夜间＝黑底白箭头，与用户「白天是白、黑夜是黑」的口径一致，
        // 且永远保证 21:1 的对比度。边与焦点环仍走角色表（它们本来就该跟着整站走）。
        int mode = com.lykeke.launcher.ui.PageNightMode.mode();
        android.content.res.Resources res = getResources();
        boolean night = mode == 1;
        int plate = night ? 0xFF000000 : 0xFFFFFFFF;
        int ink = night ? 0xFFFFFFFF : 0xFF000000;
        int edge = com.lykeke.launcher.ui.GlassArea.edgeColor(res,
                com.lykeke.launcher.ui.GlassArea.MAIN, mode);
        int focus = com.lykeke.launcher.ui.SoftGlassScheme.color(res,
                com.lykeke.launcher.ui.SoftGlassScheme.ROLE_FOCUS_RING, mode);
        platePaint.setColor(plate);
        arrowPaint.setColor(ink);
        strokeColorNormal = edge;
        strokeColorFocused = focus;

        float cx = width / 2f;
        float cy = height / 2f;
        float diameter = Math.min(width, height) * PLATE_RATIO;
        float radius = diameter / 2f;
        boolean active = isFocused() || isPressed();
        platePaint.setAlpha(active ? PLATE_ALPHA_PRESSED : PLATE_ALPHA_NORMAL);
        plateRect.set(cx - radius, cy - radius, cx + radius, cy + radius);
        canvas.drawOval(plateRect, platePaint);
        // 焦点态换成全站焦点环：这是唯一一处让按钮「亮」起来的地方
        strokePaint.setColor(isFocused() ? strokeColorFocused : strokeColorNormal);
        canvas.drawOval(plateRect, strokePaint);
        buildArrow(arrowPath, cx, cy, diameter);
        canvas.drawPath(arrowPath, arrowPaint);
    }

    /**
     * 画一个左向箭头：一横 + 一个角。
     *
     * <p>几何只依赖圆底直径与圆心，因此控件被拉伸（横屏窄档、异形屏）时箭头仍然居中、
     * 不会跟着变形。
     *
     * @param path     复用的 Path（内部先 reset）
     * @param cx       圆心 X
     * @param cy       圆心 Y
     * @param diameter 圆底直径
     */
    static void buildArrow(Path path, float cx, float cy, float diameter) {
        path.reset();
        float halfWidth = diameter * ARROW_WIDTH_RATIO / 2f;
        float halfHeight = diameter * ARROW_HEIGHT_RATIO / 2f;
        float tipX = cx - halfWidth;
        float tailX = cx + halfWidth;
        path.moveTo(tailX, cy);                                     // 横杠
        path.lineTo(tipX, cy);
        path.moveTo(tipX + halfHeight * 0.72f, cy - halfHeight);     // 上撇
        path.lineTo(tipX, cy);
        path.lineTo(tipX + halfHeight * 0.72f, cy + halfHeight);     // 下撇
    }
}
