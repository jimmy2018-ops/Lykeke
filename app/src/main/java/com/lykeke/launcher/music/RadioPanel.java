package com.lykeke.launcher.music;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.radio.RadioAvailability;
import com.lykeke.launcher.radio.RadioResult;
import com.lykeke.launcher.radio.RadioSnapshot;

/**
 * 收音机读数面板（UI 表现层，音乐页在收音机态下显示的那一块）。
 *
 * <p><b>为什么单独一个类</b>：收音机态要显示的东西与「歌」完全不同——没有封面、
 * 没有歌词、没有进度条，只有「波段 / 频率 / 状态」三行加一句按键提示。
 * 塞进 {@link MusicPageView} 会让那个已到 500 行门槛的类再背一套版式与按键，
 * 而它与歌曲渲染没有任何交集。
 *
 * <p><b>两套输入都通</b>（{@code 项目约定.md} §1：四类车机都有触摸屏，但方向键必须能走完）：
 * <ul>
 *   <li><b>上下键</b> = 调频一格；</li>
 *   <li><b>左右键</b> = 切波段（FM ⇄ AM）；</li>
 *   <li><b>确认 / 回车</b> = 播放或暂停；</li>
 *   <li><b>长按下键 / Tab</b> = 把焦点交给操作条（搜台、扫描、收藏、存台跳转都长在那边）；</li>
 *   <li>触摸：三行各自可点——波段行切波段、频率行上移一格、状态行播暂停。</li>
 * </ul>
 *
 * <p><b>为什么要有「长按下键」这一条出路</b>：本面板要独占方向键（那是旋钮调频的全部入口），
 * 又挡着后代焦点，于是若不给出路，进了收音机态就再也移不到来源片与操作条——
 * 「进得去、出不来」。长按是车机上很常见的第二功能手势，且不占用任何一个物理键。
 * 同时接 Tab（键盘语义里的「下一个」），两条路任取其一。
 *
 * <p><b>不消费未处理的键</b>：凡本面板不认的键一律返回 false，交给上层焦点导航——
 * 否则方向键会被这一块吞掉，用户到不了来源片与播放三键
 *
 * <p><b>零新增颜色 / drawable</b>：底与字色全部复用既有 {@code bg_chip_normal} /
 * {@code fg} / {@code muted_fg}，不新增令牌（{@code 项目约定.md} §3 红线）。
 */
final class RadioPanel extends LinearLayout {

    /** 面板单行高（dp）：车规触控区 ≥44dp。 */
    private static final int ROW_HEIGHT_DP = 48;
    /** 行间距（dp）：8 的倍数（V1 栅格）。 */
    private static final int ROW_GAP_DP = 8;
    /** 左右内边距（dp）。 */
    private static final int PAD_DP = 16;
    /** 标签列宽（dp）。 */
    private static final int LABEL_WIDTH_DP = 72;
    /** 值字号（sp）。 */
    private static final float VALUE_SP = 20f;
    /** 标签字号（sp）。 */
    private static final float LABEL_SP = 15f;
    /** 提示行高（dp）。 */
    private static final int HINT_HEIGHT_DP = 32;

    private final TextView bandValue;
    private final TextView frequencyValue;
    private final TextView statusValue;
    private final TextView hint;
    private RadioHost host;
    /**
     *
     * <p>与等级分开记：连接中等级必然是 {@code LEVEL_IDLE}，而「绑不上」也是 IDLE，
     * 光看等级分不出「还在等」与「等过了没成」。这个字段由 {@code RadioSection}
     * 按 {@code onRadioConnecting} 回调置位，只表达「此刻在等」。
     */
    private boolean connecting;

    RadioPanel(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setPadding(dp(PAD_DP), 0, dp(PAD_DP), 0);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);

        bandValue = addRow(context, R.string.music_radio_band);
        frequencyValue = addRow(context, R.string.music_radio_frequency);
        statusValue = addRow(context, R.string.music_radio_status);

        hint = new TextView(context);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        hint.setTextColor(getResources().getColor(R.color.muted_fg));
        hint.setPadding(0, dp(ROW_GAP_DP), 0, 0);
        hint.setText(R.string.music_radio_hint_keys);
        addView(hint, new LayoutParams(LayoutParams.MATCH_PARENT, dp(HINT_HEIGHT_DP)));
    }

    /** 挂上数据出口并刷一次。 */
    void bind(RadioHost newHost) {
        this.host = newHost;
        refresh();
    }

    /**
     * 按当前等级重刷三行文字。
     *
     * <p>不可用时不留空：状态行换成 {@link RadioAvailability#hintOf(int)} 那句解释，
     * 提示行换成「该做什么」——用户看到的应该是原因与处置，不是三个破折号。
     */
    void refresh() {
        RadioHost current = host;
        if (current == null) {
            return;
        }
        // 连接中优先：等级此刻必然是 IDLE，走下面的分支会显示「正在连接…」这句
        // RadioAvailability 的通用提示，与连接态专用的那句重复且少了「车机收音机」四个字。
        if (connecting) {
            showConnecting(true);
            return;
        }
        int level = current.level();
        if (!RadioAvailability.canControl(level)) {
            bandValue.setText("");
            frequencyValue.setText("");
            statusValue.setText(RadioAvailability.hintOf(level));
            String advice = RadioAvailability.adviceOf(level);
            hint.setText(advice.isEmpty()
                    ? getContext().getString(R.string.music_radio_hint_keys) : advice);
            return;
        }
        RadioSnapshot snapshot = current.snapshot();
        bandValue.setText(snapshot.bandName());
        frequencyValue.setText(snapshot.frequencyText());
        statusValue.setText(snapshot.statusText());
        hint.setText(R.string.music_radio_hint_keys);
    }

    /**
     * 面板自己持焦点时的按键处理。
     *
     * <p><b>只在面板持焦点时生效</b>——这是本类与「页面级 dispatchKeyEvent 拦截」的关键区别。
     * 页面级拦截会在事件到达焦点视图之前就吞掉方向键，收音机态下用户就再也移不到
     * 来源片，等于「进得去、出不来」。放在 {@code onKeyDown} 里，
     * 焦点不在面板时这个方法根本不会被调到，方向键照旧走焦点导航。
     *
     * @param keyCode 键码
     * @param event   事件（判长按要用它；键码码本身不够）
     * @return true 表示本面板消费了该键
     */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (isEscapeKey(keyCode, event)) {
            handOffFocus();
            return true;
        }
        if (handleKey(keyCode)) {
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    /**
     * 这个键是不是「交出焦点」那条出路。
     *
     * <p>两条：①Tab——键盘语义里的「下一个控制」，车机外接键盘与部分方控会发；
     * ②长按下键——车机旋钮上最顺手的第二功能，且不占物理键。
     * 短文按 DOWN 仍然是调频，两条不冲突。
     *
     * @param keyCode 键码
     * @param event   事件；null 时按「不是长按」处理
     */
    private boolean isEscapeKey(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_TAB) {
            return true;
        }
        return keyCode == KeyEvent.KEYCODE_DPAD_DOWN && event != null && event.isLongPress();
    }

    /** 把焦点交给操作条；没有操作条时什么都不做（不让焦点凭空消失）。 */
    private void handOffFocus() {
        if (host != null) {
            host.focusActions();
        }
    }

    /**
     *
     * <p><b>为什么不显示旧频道号</b>：连接期手里没有线缆，{@link #refresh()} 读到的是
     * {@code RadioSnapshot.unavailable()}，三行会变成空串——看着像面板坏了。
     * 显式说「正在连接」既解释了为什么是空的，也让用户知道这只是在等。
     *
     * <p>按键在连接期一律不消费（{@link #handleKey} 早已因没有会话而失败并弹提示，
     * 但更干净的做法是让方向键照常走焦点导航）。本方法与 {@link #connecting} 配合，
     * 后者的判据只看这一个字段，不再问等级——连接中等级必然是 IDLE，
     * 而 IDLE 与「绑不上」在等级上是同一个值，分不开。
     *
     * @param value true 表示正在连接
     */
    void showConnecting(boolean value) {
        connecting = value;
        if (!value) {
            refresh();
            return;
        }
        bandValue.setText("");
        frequencyValue.setText("");
        statusValue.setText(R.string.music_radio_connecting);
        hint.setText(R.string.music_radio_hint_keys);
    }

    /**
     * 按键入口；不认的键一律返回 false 交给上层焦点导航。
     *
     * <p>连接期一个键都不认：那时还没有会话，调任何方法都只会得到「收音机未连接」，
     * 弹一串失败提示比不响应更让人困惑。方向键照常走焦点导航，用户仍能移到别处。
     *
     * @param keyCode {@link KeyEvent} 键码
     * @return true 表示本面板已消费该键
     */
    boolean handleKey(int keyCode) {
        if (connecting) {
            return false;
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                return apply(host == null ? null : host.step(1));
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return apply(host == null ? null : host.step(-1));
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return apply(host == null ? null : host.cycleBand(-1));
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return apply(host == null ? null : host.cycleBand(1));
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                return apply(host == null ? null : host.togglePlay());
            default:
                return false;
        }
    }

    /**
     * 收下一次操作的结果：成功就刷新，失败弹一句人话。
     *
     * @param result 结果；null 表示面板没挂数据源（当成功处理，只做刷新）
     * @return 恒为 true——按键已被本面板认领，不该再往别处冒泡
     */
    private boolean apply(RadioResult result) {
        if (result != null && !result.ok) {
            toast(getContext().getString(R.string.music_radio_failed, result.reason));
            return true;
        }
        refresh();
        return true;
    }

    /** 造一行「标签 + 值」；返回值那个 TextView 供刷新用。 */
    private TextView addRow(Context context, int labelRes) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.bg_chip_normal);
        row.setPadding(dp(16), 0, dp(16), 0);

        TextView label = new TextView(context);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, LABEL_SP);
        label.setTextColor(getResources().getColor(R.color.muted_fg));
        label.setText(labelRes);
        row.addView(label, new LayoutParams(dp(LABEL_WIDTH_DP), LayoutParams.WRAP_CONTENT));

        TextView value = new TextView(context);
        value.setTextSize(TypedValue.COMPLEX_UNIT_SP, VALUE_SP);
        value.setTextColor(getResources().getColor(R.color.fg));
        row.addView(value, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        bindRowAction(row, labelRes);
        LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, dp(ROW_HEIGHT_DP));
        lp.topMargin = getChildCount() == 0 ? 0 : dp(ROW_GAP_DP);
        addView(row, lp);
        return value;
    }

    /**
     * 给一行挂上与它那一行语义一致的点按动作。
     *
     * <p>按标签资源分派而不是给每行存一个 id：三行的动作各自不同，
     * 而导航层面它们共用同一块可点区域，只有「点这一行代表什么」这一个区别。
     */
    private void bindRowAction(LinearLayout row, int labelRes) {
        final int action = labelRes == R.string.music_radio_band ? ACTION_BAND
                : labelRes == R.string.music_radio_frequency ? ACTION_STEP_UP : ACTION_TOGGLE;
        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                onRowTapped(action);
            }
        });
    }

    /** 行点按的三个动作码。 */
    private static final int ACTION_BAND = 0;
    private static final int ACTION_STEP_UP = 1;
    private static final int ACTION_TOGGLE = 2;

    /** 行被点按：翻成一次与键盘同源的操作。 */
    private void onRowTapped(int action) {
        if (host == null) {
            return;
        }
        if (action == ACTION_BAND) {
            apply(host.cycleBand(1));
        } else if (action == ACTION_STEP_UP) {
            apply(host.step(1));
        } else {
            apply(host.togglePlay());
        }
    }

    /** dp → px（四舍五入，避免老车机上小 dp 值被截成 0）。 */
    private int dp(int value) {
        float density = getResources().getDisplayMetrics().density;
        return (int) (value * density + 0.5f);
    }

    /** 提示一句；车机上 Toast 也可能因窗口令牌失效抛异常，绝不让它把面板带崩。 */
    private void toast(String text) {
        try {
            Toast.makeText(getContext(), text, Toast.LENGTH_SHORT).show();
        } catch (RuntimeException ignored) {
            // 静默：提示失败不影响操作本身
        }
    }
}
