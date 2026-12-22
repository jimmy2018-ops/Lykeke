package com.lykeke.launcher.floatball;

import android.app.Activity;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.OverlayPermission;
import com.lykeke.launcher.domain.OverlayPermissionState;
import com.lykeke.launcher.ui.PageNightMode;

/**
 *
 * <hr>
 * <p><b>它补的是什么</b>：{@code desktop/FloatBallPermissionHintHost} 只在桌面弹<b>一次性</b>
 * 提示条，看完就没了；用户事后进设置想确认「到底授权了没有」，界面上没有一处写这件事。
 * 本类把 {@link OverlayPermissionState} 的三档结论落成设置页里的一行常驻文字。
 *
 * <p><b>与 {@link FloatBallTileBinder} 的分工</b>：那一格答「球该不该在屏上」
 * （授权 × 用户开关，按钮是启停 / 去授权），本类答「系统放不放行」（只看授权）。
 * 两行并排写，读的人不会再把「我自己关掉了球」误读成「系统不让我开」。
 *
 * <p><b>为什么这一行不带自己的按钮</b>：未授权时正下方那枚 {@code btnFloatBall} 本来就是
 * 所以动作只有一处（{@link FloatBallTileBinder#onAction}），本类只写字。
 * 本行文案里的「点『去授权』」指的就是那一枚，与它同一档判据。
 *
 * <p><b>分层</b>：只 import {@code domain}（三档判据）；不碰 {@code ui} / {@code data}，
 * 不自己开 {@code SharedPreferences}（本行不落盘任何状态）。
 */
public final class OverlayPermissionRow {

    /** 状态行的控件 id（布局 activity_main.xml 里那一行）。 */
    static final int STATE_ID = R.id.tvOverlayPermissionState;

    private final Activity activity;
    private final TextView state;

    private OverlayPermissionRow(Activity activity, TextView state) {
        this.activity = activity;
        this.state = state;
    }

    /**
     * 把这一行接上并立刻画一次（幂等：重复调用只是重新取一次控件并重画）。
     *
     * @param activity 工具箱页；null 或布局里没有这一行时返回 null
     * @return 接线对象；宿主缺席时 null
     */
    public static OverlayPermissionRow attach(Activity activity) {
        if (activity == null) {
            return null;
        }
        TextView state = (TextView) activity.findViewById(STATE_ID);
        if (state == null) {
            return null;
        }
        OverlayPermissionRow row = new OverlayPermissionRow(activity, state);
        row.render();
        return row;
    }

    /**
     * 按当下的真实状态重画这一行（宿主 {@code onResume} 也要调）。
     *
     * <p><b>为什么每次重画都重新问一次系统</b>：授权是用户在<b>系统设置</b>里改的，
     * 本进程收不到任何回调。缓存住就会有「用户已在设置里打开、回来还显示未授权」的分叉。
     * 代价是三次跨进程查询（授权一次 + 两个页面各一次），发生在页面可见时，可以忽略。
     */
    void render() {
        if (activity == null || state == null) {
            return;
        }
        int stateValue = OverlayPermission.stateOf(activity);
        int target = OverlayPermission.grantTargetOf(activity);
        state.setText(OverlayPermissionState.stateLabelRes(stateValue, target));
        // 未授权是「要处理的事」，用告警色点出来；已授权 / 无法判定是陈述，用弱文字。
        // 令牌必须跟档：@color/muted_fg(#B4C0CE) 与 @color/warn(#F59E0B) 是深底浅字那一套，
        state.setTextColor(activity.getResources().getColor(colorToken(stateValue)));
    }

    /**
     * 当档的文字令牌：告警档走 {@code warn} / {@code warn_day}，其余走弱文字。
     *
     * <p>日 / 夜两张表就是 {@code colors.xml} 里那两串既有令牌（早期迭代那一对），
     * 本类不新造颜色、也不算对比度——闸门 {@code check_contrast.py} 钉着这几个配对。
     *
     * @param stateValue {@link OverlayPermission#stateOf} 的返回值
     * @return {@code R.color} 资源 id
     */
    private int colorToken(int stateValue) {
        boolean day = !PageNightMode.isNight();
        if (stateValue == OverlayPermissionState.DENIED) {
            return day ? R.color.warn_day : R.color.warn;
        }
        return day ? R.color.text_muted_light : R.color.muted_fg_night;
    }
}
