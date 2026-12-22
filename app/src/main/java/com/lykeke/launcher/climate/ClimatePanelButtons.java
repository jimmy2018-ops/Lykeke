package com.lykeke.launcher.climate;

import android.content.res.Resources;
import android.widget.Button;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.PageNightMode;

/**
 *
 * 追下去是<b>同一条链上的两处毛病</b>，根子都在「每枚按钮各自决定自己的底与字」：
 * <ol>
 *   <li><b>吹风按钮根本没进开关那条路</b>：{@code ClimatePanelView.paintToggle}
 *       只刷那几枚开关，吹风按钮的底一直停在 XML 里的 {@code @drawable/input}
 *       （深底 {@code #27273B}）。日间档别处都换成 {@code input_day}（浅底）了，
 *       它没换——底停在夜间档、字却按日间档重刷过 → 深底压深字，实测 1.93:1。</li>
 *   <li><b>开关的「亮底」配错字</b>：{@code applyEnabledFontColors} 按
 *       {@code isActivated()} 取字色，而全仓<b>没有任何一处</b>调过 {@code setActivated}，
 *       于是它永远是 false——每一枚开关都被刷成「关」的字色。亮底
 *       （{@code btn_primary} 绿底）上于是压着次文字（实测日间 3.32:1 / 夜间 1.34:1），
 *       而不是本该用的深墨 {@code R.color.bg}（8.28:1）。</li>
 * </ol>
 *
 * <p>两处都是「按钮的底与字要成对决定」这件事没有统一落点。
 * 本类把这件事收成一处：<b>先按角色定出「底 + 字」这一对，再一起刷到按钮上</b>，
 * 调用方不再各刷一半。
 *
 * <p><b>三个角色（{@link Role}）</b>：
 * <ul>
 *   <li>{@link Role#TOGGLE} —— 真开关（AC / 自动 / 同步 / 循环 / 前除霜 / 后除霜 /
 *       节能 / 最大制冷 / 下车策略 / 自动调温）：<b>开</b> = 强调底 + 深墨字，
 *       <b>关</b> = 当档底 + 当档字。</li>
 *   <li>{@link Role#MODE} —— <b>模式轮换</b>按钮（吹风）。它<b>不是开关</b>：
 *       点一下是在「吹面 / 吹面吹脚 / 吹脚 / 吹脚除霜 / 除霜」之间换一档，
 *       不是「开 / 关」。所以它<b>永远不画亮底</b>——画成亮底等于假装它是个开关，
 *       用户会以为按一下能关掉出风。它的底与字只跟<b>日夜档</b>走。</li>
 *   <li>{@link Role#ACTION} —— 普通动作按钮（总开关 / 退出钮 / 紧凑档切换钮 /
 *       步进钮 / 槽位钮）：底永远是当档底，字是当档主文字。</li>
 * </ul>
 *
 * <p><b>为什么「亮底」不跟档翻</b>：亮底是<b>有语义的底</b>（表示「这一路开着」），
 * 不是主题底；主题底跟档翻，语义底不跟（与 {@code ui/PageTextPalette} 那条
 * 「品牌色 / 语义色原样保留」同一口径）。
 *
 * <p><b>为什么亮底上压深墨</b>：{@code btn_primary} 是 {@code @color/accent}
 * （{@code #22C55E}），深墨 {@code @color/bg}（{@code #0F0F23}）压它是 8.28:1；
 * 次文字压它是 3.32:1（不达标）。亮底上的字必须是深墨，这一对由
 * {@code ClimatePanelButtonsTest} 里的 WCAG 断言守着。
 *
 * <p><b>用的都是既有令牌</b>：{@code input} / {@code input_day} 是全站那一对
 * 「按钮底按档换」（与 {@code ui/PageTextPalette} 的 {@code inputFill} 同一对），
 * {@code fg} / {@code text_primary_light} 是那一对「深底浅字 / 浅底深字」，
 * {@code bg} 是亮底上的深墨。本类<b>不新增任何颜色</b>。
 *
 * <p><b>分层</b>：只 import {@code android.content.res.Resources} /
 * {@code android.widget.Button} 与本包的 {@link R}、{@code ui} 包的
 * {@link PageNightMode}；不碰 domain / data / net。
 *
 * <p><b>幂等</b>：{@link #paint} 可以反复调。取色走 {@link PageNightMode#isNight()}
 * 与固定令牌，<b>不反查当前色</b>——所以档位来回翻不会把字色翻回假档
 * （与 {@code cluster/ClusterLyricPanel#applyLyricInk} 同一口径）。
 */
public final class ClimatePanelButtons {

    /** 面板按钮用的两组底：日间浅底 {@code input_day} / 夜间深底 {@code input}。 */
    private static final int[] FILL = {R.drawable.input_day, R.drawable.input};

    /** 面板按钮用的两组字：日间深字 {@code text_primary_light} / 夜间浅字 {@code fg}。 */
    private static final int[] INK = {R.color.text_primary_light, R.color.fg};

    /** 亮底上压的字：深墨（{@code @color/bg}）。两档共用（亮底不跟档翻）。 */
    private static final int ON_INK = R.color.bg;

    /** 亮底：{@code @drawable/btn_primary}（{@code @color/accent} 绿）。两档共用。 */
    private static final int ON_FILL = R.drawable.btn_primary;

    private ClimatePanelButtons() {
    }

    /** 按钮在面板里扮演的角色。 */
    public enum Role {
        /** 真开关：有开 / 关两态，亮底 = 开。 */
        TOGGLE,
        /** 模式轮换：不是开关，只跟日夜档走，永远不画亮底。 */
        MODE,
        /** 普通动作：只跟日夜档走。 */
        ACTION,
    }

    /**
     * 按角色把按钮的底与字刷成一对。
     *
     * @param button 目标按钮；为 null 时什么都不做
     * @param role   角色；为 null 时按 {@link Role#ACTION} 处理
     * @param on     仅 {@link Role#TOGGLE} 用：true = 开（亮底 + 深墨字）
     */
    public static void paint(Button button, Role role, boolean on) {
        if (button == null) {
            return;
        }
        Style style = style(role, on, PageNightMode.isNight());
        button.setBackgroundResource(style.fill);
        button.setTextColor(inkValue(button.getResources(), style.ink));
    }

    /**
     * 算出一枚按钮该用哪支底、哪支字（纯函数，不碰视图）。
     *
     * <p>抽成纯函数是为了能进 JVM 单测：{@link PageNightMode#isNight()} 要进程单例，
     * 纯 JVM 里造不出来；把「角色 + 开关态 + 档位」这三样传进来，
     * 就能在单测里逐档逐角色钉住读数。
     *
     * @param role  角色；null 按 {@link Role#ACTION} 处理
     * @param on    仅 {@link Role#TOGGLE} 用
     * @param night true 取夜间档
     * @return 目标底与字（两个都是资源 id）
     */
    public static Style style(Role role, boolean on, boolean night) {
        Role effective = role == null ? Role.ACTION : role;
        if (effective == Role.TOGGLE && on) {
            // 开态：亮底 + 深墨字。这一对不跟档翻（语义底 / 语义字）。
            return new Style(ON_FILL, ON_INK);
        }
        int tier = night ? 1 : 0;
        return new Style(FILL[tier], INK[tier]);
    }

    /**
     * 把字色资源 id 解析成颜色值。
     *
     * <p><b>为什么写成这样而不是直接 {@code res.getColor(style.ink)}</b>：
     * {@code setTextColor} 收的是<b>颜色值</b>，不是资源 id——把资源 id 直接塞进去
     * 会得到一个乱七八糟的颜色。而「资源 id → 颜色值」这一步若写成
     * {@code res.getColor(某个变量)}，就等于把「取色」这件事散到各处各自去猜。
     * 这里收在一处，且每个分支都写死它那一支令牌（不反查、不猜）。
     *
     * @param res    资源表
     * @param inkRes 字色资源 id（只可能是那三支之一）
     * @return ARGB
     */
    private static int inkValue(Resources res, int inkRes) {
        if (inkRes == ON_INK) {
            return res.getColor(R.color.bg);
        }
        if (inkRes == INK[1]) {
            return res.getColor(R.color.fg);
        }
        return res.getColor(R.color.text_primary_light);
    }

    /** 一枚按钮的目标「底 + 字」。两个字段都是资源 id。 */
    public static final class Style {

        /** 目标底（drawable 资源 id）。 */
        public final int fill;

        /** 目标字色（color 资源 id）。 */
        public final int ink;

        Style(int fill, int ink) {
            this.fill = fill;
            this.ink = ink;
        }
    }

    /**
     * 当档的按钮底资源 id（给单测与静态守卫用）。
     *
     * @param night true 取夜间档
     * @return 底资源 id
     */
    public static int fillResOf(boolean night) {
        return night ? FILL[1] : FILL[0];
    }

    /**
     * 当档的按钮字色资源 id（给单测与静态守卫用）。
     *
     * @param night true 取夜间档
     * @return 字色资源 id
     */
    public static int inkResOf(boolean night) {
        return night ? INK[1] : INK[0];
    }

    /**
     * 亮底上那支字的资源 id（给单测与静态守卫用）。
     *
     * @return 深墨字色资源 id
     */
    public static int onInkRes() {
        return ON_INK;
    }

    /**
     * 亮底的资源 id（给单测与静态守卫用）。
     *
     * @return 强调底资源 id
     */
    public static int onFillRes() {
        return ON_FILL;
    }
}
