package com.lykeke.launcher.desktop;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.ui.SoftGlassScheme;

import java.text.SimpleDateFormat;
import java.util.Locale;

/**
 *
 * <hr>
 * <p><b>补的是什么</b>：「点状态栏时间进入防烧屏屏保」——桌面长时间停在同一屏时
 * 让画面休息一会儿，同时靠<b>时钟缓慢游走</b>避免固定像素被长期点亮。
 *
 * <p><b>三件事各归各</b>：
 * <ol>
 *   <li><b>画什么</b>：黑底 + 一行时间。黑底取既有 {@code R.color.bg} 暗档，
 *       时间取既有主文字档（{@link SoftGlassScheme#ROLE_TEXT_PRIMARY}）——<b>一个色值都没新增</b>；
 *       亮度压低靠 {@link View#setAlpha}，那不是色值。</li>
 *   <li><b>怎么游走</b>：位置只是每分钟换一次，算式在
 *       {@link ScreensaverDrift}（纯函数、有单测）。本类不含任何坐标算术。</li>
 *   <li><b>怎么退出</b>：<b>只写在本类一处</b>——{@link #onKeyDown} 与 {@link #onTouchEvent}。
 *       任何一次按键或触摸都算一次退出意图，退出动作由宿主注入的 {@link Runnable} 收。</li>
 * </ol>
 *
 * <p><b>不常驻</b>：{@link #show()} 打开 {@code KEEP_SCREEN_ON}、{@link #hide()} 清掉；
 * 定时器也只在显示期间跑。切后台由宿主调 {@code hide()}（{@code LauncherActivity#onPause}），
 * 所以屏保不会在应用不在前台时继续点着屏幕。
 *
 * <p><b>为什么位置用 translation 而不是改 LayoutParams</b>：{@code setTranslationX/Y} 是
 * 布局之后的位移，改它不会触发第二轮布局；改 {@code LayoutParams} 每次都要重新走一遍
 * 测量与布局，而这件事一分钟才需要一次——两条路效果一样，前者在老车机上便宜得多。
 *
 * <p><b>为什么时间行按整分钟跳</b>：逐帧平滑移动等于开一个常驻动画回路，
 * 本工程动效红线与老车机的电耗都不允许（理由见 {@link ScreensaverDrift} 类注释）。
 *
 * <p>分层：只 {@code android.*} + {@code R} + {@code ui.SoftGlassScheme}，
 * 不 import {@code domain} / {@code data} / {@code net}，不读配置、不落盘、不联网。
 */
public class ScreensaverView extends FrameLayout {

    /**
     * 时间行的不透明度。
     *
     * <p>取 0.55：屏保的意义是「让屏幕休息」，纯白压黑底（21:1）在夜里刺眼；
     * 0.55 的白压黑底仍是 {@code #8C8C8C} 对黑，对比度约 5.3:1，看得清又不晃眼。
     * 用 alpha 而不是新建一支灰令牌——灰阶不在本工程色板里，加一支等于给全站开一个口子。
     */
    static final float CLOCK_ALPHA = 0.55f;

    /** 时间格式与桌面大字时钟同一份（同一屏同一件事只说一次，格式也必须一致）。 */
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.CHINA);

    private final TextView clockView;

    /** 只在显示期间跑的回调表；隐藏 / 摘窗时整表清空。 */
    private final Handler ticker = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            render();
            ticker.postDelayed(this, delayToNextMinute());
        }
    };

    /** 退出动作（宿主注入）；null 时按返回键只收起本层。 */
    private Runnable onExit;

    /** 本层是否正在显示。 */
    private boolean showing;

    public ScreensaverView(Context context) {
        this(context, null);
    }

    public ScreensaverView(Context context, AttributeSet attrs) {
        super(context, attrs);
        // 黑底走既有 bg 暗档：屏保不接日夜档（它存在的理由就是让屏幕休息）
        setBackgroundColor(getResources().getColor(R.color.bg));
        // 全屏铺满、自己拿焦点：任意键退出必须由本层收到，不能漏到桌面去。
        // **不设 focusableInTouchMode**：设了它，手指第一下只会抢走触摸态焦点、
        // performClick 被跳过，而屏保要求的正是「点一下就退」——那一下必须真的到 onTouchEvent。
        setFocusable(true);
        setClickable(true);
        clockView = new TextView(context);
        clockView.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_number_hero));
        clockView.setTypeface(clockView.getTypeface(), android.graphics.Typeface.BOLD);
        clockView.setGravity(Gravity.CENTER);
        clockView.setSingleLine(true);
        // 时间文字走既有主文字档（夜间档那一支，因黑底配白字是本屏唯一正确的搭配）
        clockView.setTextColor(SoftGlassScheme.color(getResources(),
                SoftGlassScheme.ROLE_TEXT_PRIMARY, DayNightHelper.MODE_NIGHT));
        clockView.setAlpha(CLOCK_ALPHA);
        LayoutParams params = new LayoutParams(LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        addView(clockView, params);
        setVisibility(GONE);
    }

    /**
     * 注入退出动作。
     *
     * @param action 任意键 / 触摸时执行；null 时只收起本层（由宿主的下一次显隐同步兜底）
     */
    void setOnExit(Runnable action) {
        this.onExit = action;
    }

    /** 本层是否正在显示。 */
    boolean isShowing() {
        return showing;
    }

    /**
     * 进入屏保：铺满显示、拿焦点、点着屏幕、开始走时。
     *
     * <p>可重复调用（幂等）：已在显示时不重复排定时器。
     */
    void show() {
        if (showing) {
            return;
        }
        showing = true;
        setVisibility(VISIBLE);
        setKeepScreenOn(true);          // 车机熄火前屏幕不许自己灭掉
        requestFocus();
        render();
        ticker.removeCallbacks(tick);
        ticker.postDelayed(tick, delayToNextMinute());
    }

    /**
     * 退出屏保：收起、释放焦点、清掉「点着屏幕」与定时器。
     *
     * <p>可重复调用。{@code KEEP_SCREEN_ON} 必须在这里清掉——忘了清，屏保关掉之后
     * 屏幕就再也不灭了。
     */
    void hide() {
        if (!showing) {
            setVisibility(GONE);
            return;
        }
        showing = false;
        ticker.removeCallbacks(tick);
        setKeepScreenOn(false);
        setVisibility(GONE);
    }

    /**
     * 任意键退出（<b>全工程唯一的按键退出点</b>）。
     *
     * <p>不看具体键码：屏保不是界面，它没有第二个功能，任何一次按键都只可能是
     * 「我要回去」。返回 true 吃掉这次按键，避免它同时触发桌面的菜单键一类的动作。
     */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (!showing) {
            return super.onKeyDown(keyCode, event);
        }
        requestExit();
        return true;
    }

    /**
     * 任意触摸退出（与 {@link #onKeyDown} 同一个出口，两处只有一份退出逻辑）。
     */
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!showing) {
            return super.onTouchEvent(event);
        }
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            requestExit();
        }
        return true;
    }

    /**
     * 退出动作的唯一出口：先收起本层，再把决定权交给喺主。
     *
     * （{@code LauncherInputRoute#handleKeyDown}）要在 Activity 层搦键退出屏保，
     * 与 {@link #onKeyDown} / {@link #onTouchEvent} 共用这一个出口，
     * 不再另写一份「收起 + 还焦点」。
     */
    void requestExit() {
        hide();
        Runnable action = onExit;
        if (action != null) {
            action.run();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (showing) {
            render();                   // 重新挂载可能换了尺寸：补一次位置
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        ticker.removeCallbacks(tick);   // 摘窗即停表，离开桌面后不空转
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (showing) {
            render();                   // 尺寸定了才知道游走范围
        }
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (showing) {
            applyDrift();
        }
    }

    /** 刷时间文字并重新落位（整分钟一次）。 */
    private void render() {
        clockView.setText(ClockFormat.format(timeFormat, System.currentTimeMillis()));
        applyDrift();
    }

    /**
     * 按当前分钟算一次漂移位置并落到时间行上。
     *
     * <p>算式全在 {@link ScreensaverDrift}；本方法只做「绝对坐标 → 相对居中位的位移」这一步换算。
     * 居中位由时间行的实测宽高与容器宽高得出，取不到尺寸时什么都不做（等下一次布局）。
     */
    private void applyDrift() {
        int width = getWidth();
        int height = getHeight();
        int textWidth = clockView.getWidth();
        int textHeight = clockView.getHeight();
        if (width <= 0 || height <= 0 || textWidth <= 0 || textHeight <= 0) {
            return;
        }
        int step = ScreensaverDrift.stepOf(minuteOfDay(System.currentTimeMillis()));
        int[] target = ScreensaverDrift.positionOf(step, width, height, textWidth, textHeight);
        clockView.setTranslationX(target[0] - (width - textWidth) / 2f);
        clockView.setTranslationY(target[1] - (height - textHeight) / 2f);
    }

    /**
     * 当前是今天的第几分钟。
     *
     * <p>按「从零点起的绝对分钟」算，不用 {@code Calendar}——后者要读时区表，
     * 而漂移只关心「每过一分钟换一步」，与日期无关。
     *
     * @param nowMs 当前时刻（毫秒）
     * @return 0 ~ 1439
     */
    static long minuteOfDay(long nowMs) {
        long millis = nowMs % ClockFormat.DAY_MS;
        if (millis < 0) {
            millis += ClockFormat.DAY_MS;
        }
        return millis / ClockFormat.MINUTE_MS;
    }

    /** 到下一个整分钟还剩多少毫秒；走 {@link ClockFormat} 那一份，不自己算时区对齐。 */
    private static long delayToNextMinute() {
        return ClockFormat.delayToNextMinute();
    }
}
