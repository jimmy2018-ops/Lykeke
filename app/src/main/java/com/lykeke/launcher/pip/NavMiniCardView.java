package com.lykeke.launcher.pip;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.PorterDuff;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.motion.FocusBreathMotion;
import com.lykeke.launcher.theme.IThemeApplier;
import com.lykeke.launcher.theme.ThemeApplier;
import com.lykeke.launcher.ui.CardGlassBackdrop;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.GlassArea;
import com.lykeke.launcher.ui.PageNightMode;

import java.util.Locale;

/**
 * 导航悬浮小窗内容（UI 层）：下一转弯图标 + 下一路名 + 剩余距离 + 关闭按钮。
 *
 * <p><b>无触摸屏也能走完</b>：整窗可获焦，方向键回调 {@link Listener#onMoveRequested}
 * 平移小窗，确认键回调 {@link Listener#onCloseRequested} 关闭小窗；触摸屏可直接拖窗身
 * （拖动由 {@link FloatWindowController} 在根视图上接管），或点右侧关闭按钮。
 *
 * 给它挂 {@code OnClickListener}——点卡片正中什么都不发生，用户以为小窗卡死。
 * 这里选「让它不可点」而不是「补一个点击动作」：{@link Listener} 的两个回调只有
 * 平移与关闭，<b>没有「打开导航 / 切到导航」这一档</b>，硬造一个「点了就关窗」的整卡动作
 * 比没反应更糟（误触即删）。整卡点击与拖动还互斥：clickable 的视图会在
 * {@code onTouchEvent} 里吃掉 ACTION_DOWN，父视图上的拖动监听根本收不到。
 * 关闭按钮的 48dp 触摸框（{@code nav_mini_close_hit}）是唯一保留的触摸出口。
 * {@code setFocusable} 与 {@link #onKeyDown} 的平移 / 确认按键一个都没动。
 *
 * <p><b>分层</b>：只渲染与收集按键，不做窗口坐标计算与落盘（那是
 * {@link FloatWindowController} 的事），不 import {@code android.os.Build}。
 */
public class NavMiniCardView extends LinearLayout {

    /** 方向键每次平移的步长（dp）。 */
    private static final int MOVE_STEP_DP = 24;

    /** 小窗操作出口。 */
    public interface Listener {
        /** 请求平移小窗（像素增量）。 */
        void onMoveRequested(int dx, int dy);

        /** 请求关闭小窗。 */
        void onCloseRequested();
    }

    private View cardBody;
    private ImageView ivTurnIcon;
    private ImageView ivCloseIcon;
    private TextView tvNextRoad;
    private TextView tvDistance;
    private Listener listener;
    private final IThemeApplier.Listener themeListener =
            colors -> applyDayNight(PageNightMode.isNight());

    public NavMiniCardView(Context context) {
        super(context);
        init(context);
    }

    public NavMiniCardView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(Context context) {
        LayoutInflater.from(context).inflate(R.layout.view_nav_mini_card, this, true);
        setFocusable(true);
        setFocusableInTouchMode(true);
        // 可点而无监听 = 点了没反应；且 clickable 会吃掉 ACTION_DOWN，把拖动一起废掉。
        // 触摸出口只有下面那个 48dp 的关闭钮。
        setClickable(false);
        cardBody = findViewById(R.id.nav_mini_card_body);
        ivTurnIcon = findViewById(R.id.nav_mini_turn_icon);
        ivCloseIcon = findViewById(R.id.nav_mini_close);
        tvNextRoad = findViewById(R.id.nav_mini_next_road);
        tvDistance = findViewById(R.id.nav_mini_distance);
        FocusBreathMotion.bind(this);
        applyDayNight(PageNightMode.isNight());
        final View close = findViewById(R.id.nav_mini_close_hit);
        final View closeIcon = ivCloseIcon;
        if (close != null) {
            // 按压态由这里转发给钮，按下时仍然亮一档（与改动前一致），返 false 让点击照常走完。
            if (closeIcon != null) {
                close.setOnTouchListener(new OnTouchListener() {
                    @Override
                    public boolean onTouch(View v, MotionEvent event) {
                        boolean down = event.getActionMasked() == MotionEvent.ACTION_DOWN;
                        closeIcon.setPressed(down);
                        return false;
                    }
                });
            }
            close.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    requestClose();
                }
            });
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        ThemeApplier.getInstance().addListener(themeListener);
        applyDayNight(PageNightMode.isNight());
    }

    @Override
    protected void onDetachedFromWindow() {
        ThemeApplier.getInstance().removeListener(themeListener);
        FocusBreathMotion.unbind(this);
        super.onDetachedFromWindow();
    }

    public void applyDayNight(boolean night) {
        Resources res = getResources();
        int mode = night ? DayNightHelper.MODE_NIGHT : DayNightHelper.MODE_DAY;
        if (cardBody != null) {
            cardBody.setBackground(CardGlassBackdrop.build(
                    res, night, GlassArea.fillAlpha(GlassArea.DOCK, mode), null, GlassArea.DOCK));
        }
        FocusBreathMotion.setFocusColor(this, SoftGlassCardLook.focusColor(res, mode));
        int primary = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        int secondary = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_SECONDARY, mode);
        if (tvNextRoad != null) {
            tvNextRoad.setTextColor(primary);
        }
        if (tvDistance != null) {
            tvDistance.setTextColor(secondary);
        }
        if (ivTurnIcon != null) {
            ivTurnIcon.setColorFilter(primary, PorterDuff.Mode.SRC_IN);
        }
        if (ivCloseIcon != null) {
            ivCloseIcon.setColorFilter(primary, PorterDuff.Mode.SRC_IN);
            int navFill = GlassArea.fillColor(res, GlassArea.NAV, mode,
                    GlassArea.fillAlpha(GlassArea.NAV, mode));
            ivCloseIcon.setBackground(CardGlassBackdrop.plate(
                    res, night, navFill, null, GlassArea.NAV));
        }
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** 用导航状态刷新小窗内容。 */
    public void update(NavBridgeSubscriber.NavState state) {
        if (state == null) {
            return;
        }
        if (tvNextRoad != null) {
            tvNextRoad.setText(state.nextRoad.isEmpty()
                    ? getResources().getString(R.string.nav_mini_road_unknown)
                    : state.nextRoad);
        }
        if (tvDistance != null) {
            tvDistance.setText(formatDistance(state.remainDist));
        }
        if (ivTurnIcon != null) {
            // 转向图标统一用自绘矢量（外部转向箭头 PNG 属厂商资源，不引用）；
            // 高德 iconType 到具体箭头的映射待图标库补齐，当前只区分「有引导」。
            ivTurnIcon.setImageResource(R.drawable.ic_nav_turn_big);
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        int step = moveStepPx();
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return requestMove(-step, 0);
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return requestMove(step, 0);
            case KeyEvent.KEYCODE_DPAD_UP:
                return requestMove(0, -step);
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return requestMove(0, step);
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                requestClose();
                return true;
            default:
                return super.onKeyDown(keyCode, event);
        }
    }

    private boolean requestMove(int dx, int dy) {
        if (listener != null) {
            listener.onMoveRequested(dx, dy);
        }
        return true;
    }

    private void requestClose() {
        if (listener != null) {
            listener.onCloseRequested();
        }
    }

    private int moveStepPx() {
        float density = getResources().getDisplayMetrics().density;
        return Math.max(1, (int) (MOVE_STEP_DP * density + 0.5f));
    }

    private String formatDistance(int meters) {
        if (meters <= 0) {
            return "-- m";
        }
        if (meters >= 1000) {
            return String.format(Locale.US, "%.1f km", meters / 1000f);
        }
        return meters + " m";
    }
}
