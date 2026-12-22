package com.lykeke.launcher.floatball;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.OverlayPermission;
import com.lykeke.launcher.ui.PageNightMode;

/**
 *
 * <hr>
 * <p><b>这一格做三件事</b>，全部只有一份实现：
 * <ol>
 *   <li><b>照着当下的真实状态写字</b>——三档判据在 {@link FloatBallAccess}；
 *       本类只把结论落到控件上，不自己判版本、不自己读开关。</li>
 *   <li><b>按下去做那一档该做的事</b>——未授权去系统授权页；开着就关；关着就开。</li>
 *   <li><b>从系统设置回来重判一次</b>——用户可能就是刚去授权完按返回的。</li>
 * </ol>
 *
 * <p><b>为什么单独一个类</b>：这一格是「授权 + 开关 + 状态」三件套，塞进
 * {@code PageEntries}（那是一张纯登记表）会把「哪个按钮开哪一页」的单一职责搅浑；
 * 塞进 {@code FloatBallService}（已贴单文件门槛）更不行。与
 * {@code dockoverlay/DockHideSectionBinder} 同一处置。
 *
 * <p><b>分层</b>：只 import {@code domain}（权限查询）与自己的 {@code floatball} 包；
 * 不碰 {@code ui} / {@code data}，不自己开 {@code SharedPreferences}
 * （落盘全在 {@link FloatBallSwitch}）。
 *
 * <p><b>为什么「未授权」那一档按下去不先落盘「看过了」</b>：一次性提示的键属于
 * 桌面那条提示（{@code OneTimeHint.overlayPermission}），本格是<b>常驻入口</b>，
 * 用户进来就是要处理它，不该因为点过一次就把提示永久关掉。
 */
public final class FloatBallTileBinder {

    /** 状态行与动作按钮的控件 id（布局 activity_main.xml 里那两件）。 */
    static final int STATE_ID = R.id.tvFloatBallState;
    static final int ACTION_ID = R.id.btnFloatBall;

    private final Activity activity;
    private TextView state;
    private Button action;

    private FloatBallTileBinder(Activity activity) {
        this.activity = activity;
    }

    /**
     * 把那一格接上（幂等：重复调用只是重新取一次控件并重画）。
     *
     * @param activity 工具箱页；null 或布局里没有那一格时什么都不做
     * @return 接线对象；宿主缺席时返回 null
     */
    public static FloatBallTileBinder attach(Activity activity) {
        if (activity == null) {
            return null;
        }
        FloatBallTileBinder binder = new FloatBallTileBinder(activity);
        binder.state = (TextView) activity.findViewById(STATE_ID);
        binder.action = (Button) activity.findViewById(ACTION_ID);
        if (binder.state == null && binder.action == null) {
            return null;
        }
        binder.action.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                binder.onAction();
            }
        });
        binder.render();
        return binder;
    }

    /**
     * 按当下的真实状态重画这一格（宿主 {@code onResume} 也要调）。
     *
     * <p><b>为什么每次重画都重新问一次系统</b>：授权是用户在<b>系统设置</b>里改的，
     * 本进程收不到任何回调。缓存住就会有「用户已在设置里打开、回来还显示未授权」的分叉。
     * 代价是一次 {@code Settings.canDrawOverlays}，发生在页面可见时，可以忽略。
     */
    void render() {
        if (activity == null) {
            return;
        }
        int mode = FloatBallAccess.modeOf(OverlayPermission.canDrawOverlays(activity),
                FloatBallSwitch.isEnabled(activity));
        boolean pageAvailable = OverlayPermission.hasSettingsPage(activity);
        if (state != null) {
            state.setText(FloatBallAccess.stateLabelRes(mode, pageAvailable));
            // 未授权是「要处理的事」，用告警色点出来；其余两档是普通状态（弱文字）。
            // 令牌必须跟档：@color/warn 与 @color/muted_fg 是深底浅字那一套，
            // 日 / 夜两串令牌是 colors.xml 里既有的那一对，不新造颜色。
            state.setTextColor(activity.getResources().getColor(dayNightColor(mode)));
        }
        if (action != null) {
            action.setText(FloatBallAccess.actionLabelRes(mode));
            // 本机把授权页裁掉时，「去授权」按下去也没有页面可去——
            // 那时候改成给手动路径（状态行已经写着），按钮退回成可用/不可用两种诚实状态
            action.setEnabled(mode != FloatBallAccess.MODE_BLOCKED || pageAvailable);
        }
    }

    /**
     * 按下这一格：未授权 → 去授权；开着 → 关；关着 → 开。
     *
     * <p>三档各走一条既有的出口，本类不新写任何启停逻辑：
     * {@link FloatBallSwitch#apply} 与 {@link FloatBallPermissionPrompt#openGrantPage}。
     */
    void onAction() {
        if (activity == null) {
            return;
        }
        boolean permitted = OverlayPermission.canDrawOverlays(activity);
        int mode = FloatBallAccess.modeOf(permitted, FloatBallSwitch.isEnabled(activity));
        if (mode == FloatBallAccess.MODE_BLOCKED) {
            grantOrTellManualPath();
            return;
        }
        boolean turnOn = mode == FloatBallAccess.MODE_OFF;
        FloatBallSwitch.apply(activity, turnOn);
        toast(turnOn ? R.string.float_ball_turned_on : R.string.float_ball_turned_off);
        render();
    }

    /**
     * 当档的文字令牌：告警档走 {@code warn} / {@code warn_day}，其余走弱文字。
     *
     * <p>与 {@code floatball/OverlayPermissionRow#colorToken} 同一对令牌——
     * 两行并排，颜色口径必须一致，否则同一格里深浅不一。
     *
     * @param mode {@link FloatBallAccess#modeOf} 的返回值
     * @return {@code R.color} 资源 id
     */
    private int dayNightColor(int mode) {
        boolean day = !PageNightMode.isNight();
        if (mode == FloatBallAccess.MODE_BLOCKED) {
            return day ? R.color.warn_day : R.color.warn;
        }
        return day ? R.color.text_muted_light : R.color.muted_fg_night;
    }

    /**
     * 去授权页；本机没有这一页时先退到应用详情页，再退到「说清手动路径」。
     *
     * 用户得自己从设置首页里翻权限。{@link FloatBallPermissionPrompt#openGrantPage} 只认
     * 专页，而 {@code OverlayPermission.openGrantTarget} 认三级降级（专页 → 应用详情 →
     * 都没有）。这一格是页面上唯一的「去授权」按钮，必须走后者。
     */
    private void grantOrTellManualPath() {
        int target = OverlayPermission.grantTargetOf(activity);
        if (OverlayPermission.openGrantTarget(activity, target)) {
            return;
        }
        toast(R.string.float_ball_state_blocked_manual);
    }

    private void toast(int resId) {
        if (activity == null) {
            return;
        }
        Toast.makeText(activity.getApplicationContext(), resId, Toast.LENGTH_SHORT).show();
    }

    /**
     * 供宿主在 {@code onResume} 里调：从系统设置回来重判并重画，授权回来就自动拉起球。
     *
     * <p><b>为什么把「拉起」也放这里</b>：用户是<b>从本页</b>去授权的，回来第一件该发生的
     * 事就是球出现。桌面那边 {@code LauncherDeferredStart} 只在首帧跑一次，
     * 不会因为这次返回再跑——本页是这次交互的起点，由它收尾最短。
     *
     * @param context 任意 Context；null 时什么都不做
     */
    public static void refreshOnResume(Context context) {
        if (context == null) {
            return;
        }
        FloatBallSwitch.restartAfterGrant(context);
    }
}
