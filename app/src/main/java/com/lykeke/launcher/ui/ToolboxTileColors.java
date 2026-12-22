package com.lykeke.launcher.ui;

import android.content.res.Resources;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;

/**
 * 工具箱页的日夜取色（UI 表现层）：<b>颜色映射的唯一真相来源</b>。
 *
 * <p><b>只出颜色，不碰 View</b>：本类是纯函数集合，不持状态、不认识任何 View、不读存储。
 * 磁贴自绘要 ARGB 整数（交给 {@code Paint}），标题与状态要 ARGB 整数
 * （{@code setTextColor}），页面裸文字也走同一组取色——十六块磁贴各自写一遍
 * {@code if (night) R.color.x else R.color.y} 就是十六份会走样的真相。</p>
 *
 * <p><b>两档色值全部复用既有色板</b>（{@code res/values/colors.xml}），
 * 照桌面卡片 {@code desktop/WeatherCardView} 同一套口径，本类不新建任何颜色：</p>
 *
 * <table>
 *   <tr><th>用途</th><th>日间档</th><th>夜间档</th></tr>
 *   <tr><td>磁贴底</td><td>{@code card_bg_light_alpha} #E6FFFFFF</td><td>{@code card_bg_night_alpha} #E61A202C</td></tr>
 *   <tr><td>常态描边</td><td>{@code bg_card_stroke_light} #40000000</td><td>{@code glass_edge} #1AFFFFFF</td></tr>
 *   <tr><td>焦点描边</td><td>{@code accent_blue} #FF3B82F6</td><td>{@code focus_border} #FF38BDF8</td></tr>
 *   <tr><td>主文字</td><td>{@code text_primary_light} #FF1A1A1A</td><td>{@code fg_night} #FFE2E8F0</td></tr>
 *   <tr><td>次文字</td><td>{@code text_muted_light} #FF8A8A8A</td><td>{@code muted_fg_night} #FF64748B</td></tr>
 * </table>
 *
 * <p><b>为什么走回调取值、不建 {@code values-night/}</b>：{@code UiModeManager#setNightMode}
 * 需要 {@code MODIFY_DAY_NIGHT_MODE}（signature|privileged 级），本工程不依赖平台签名，
 * 系统 UiMode 只读不写（见 {@code daynight/DayNightApplier} 类注释）。资源限定符
 * {@code -night} 因此永远不会被激活，加了就是死资源。日夜档一律由
 * {@code ThemeApplier} 回调推下来，界面按档取色。</p>
 *
 * <p><b>非法档按日间处理</b>：除了 {@link DayNightHelper#MODE_NIGHT} 之外的任何值
 * （含 {@code MODE_UNSET} = -1、越界的 99）都走日间档，不抛异常——日夜档在启动瞬间
 * 可能还没判定出来，界面不能因此崩在首帧上。</p>
 *
 * <p><b>焦点描边不许削弱</b>（{@code docs/新版式设计方向.md} §9 红线 2：2dp）。
 * 磁贴底是 90% 半透明，实际颜色 = 磁贴底叠在页面底（{@code ThemeColors} 的
 * day #F2F3F5 / night #0A0D14）之上，估算如下：</p>
 *
 * <table>
 *   <tr><th>档</th><th>磁贴实际底色</th><th>焦点描边</th><th>对比度</th></tr>
 *   <tr><td>日间</td><td>#FEFEFE</td><td>{@code accent_blue} #FF3B82F6</td><td>约 3.65 : 1</td></tr>
 *   <tr><td>夜间</td><td>#181E2A</td><td>{@code focus_border} #FF38BDF8</td><td>约 7.79 : 1</td></tr>
 * </table>
 *
 * <p>两档都高于 WCAG 1.4.11 对非文本控件的 3:1 下限，且夜间档高于日间档——
 * 夜间车灯干扰下焦点反而更好认。描边宽度 2dp 由
 * {@code ToolboxTileView#FOCUS_STROKE_DP} 一处定义，本类只管颜色，不碰宽度。</p>
 */
public final class ToolboxTileColors {

    private ToolboxTileColors() {
    }

    // ---------------- 映射：日夜档 → 颜色资源（唯一一处 if/else） ----------------

    /** 磁贴底色（半透明，叠在页面底上）：日间浅、夜间深。 */
    public static int fillColorRes(int dayNightMode) {
        return isNight(dayNightMode) ? R.color.card_bg_night_alpha : R.color.card_bg_light_alpha;
    }

    /**
     * 常态描边（1dp 交代边界）：日间深灰线、夜间内发光。
     *
     * 叠在深磁贴上就是一圈青硬框——与卡片被点名的丑是同一个来源，本轮改为内发光
     * {@code glass_edge}（白 10%），与桌面卡片的边逐像素同族。只改这一档颜色，
     * 磁贴尺寸、底色调、布局一律不动（那些属 P2）。
     */
    public static int idleStrokeColorRes(int dayNightMode) {
        return isNight(dayNightMode) ? R.color.glass_edge : R.color.bg_card_stroke_light;
    }

    /**
     * 焦点描边（2dp）：**墨色**——日间纯黑 / 夜间纯白（§6.2）。
     *
     *
     * <p>改前这一支取的是两支蓝：日间 {@code card_stroke_focused_light}（#FF0284C7）/
     * 夜间 {@code focus_border}（#FF38BDF8）。§6.2 明写「焦点框色 =
     * {@code sg_focus_ring_*}（日间纯黑 / 夜间纯白），**不用**旧的
     * {@code focus_border}（{@code #38BDF8} 蓝）」——这一条一直没跟上，
     *
     * <p><b>取色只走 {@link SoftGlassScheme} 一处</b>（{@code ROLE_FOCUS_RING}），
     * 本类不自己写 {@code if (night) R.color.x else R.color.y}——
     * 焦点色是全站一个角色，三十几处自绘焦点框都该指向同一支令牌。
     */
    public static int focusStrokeColorRes(int dayNightMode) {
        return SoftGlassScheme.colorRes(SoftGlassScheme.ROLE_FOCUS_RING,
                isNight(dayNightMode) ? 1 : 0);
    }

    /** 主文字（磁贴标题 / 页面标题 / 主要读数）。 */
    public static int titleColorRes(int dayNightMode) {
        return isNight(dayNightMode) ? R.color.fg_night : R.color.text_primary_light;
    }

    /** 次文字（磁贴状态 / 行内说明 / 脚注）。 */
    public static int statusColorRes(int dayNightMode) {
        return isNight(dayNightMode) ? R.color.muted_fg_night : R.color.text_muted_light;
    }

    /**
     * 磁贴内容区正文文字（天气读数 / 系统设置标签…）：日间深字压浅磁贴，夜间浅字压深磁贴。
     *
     * <p><b>语义色不在此列</b>：内容区里的「在线绿 {@code accent} / 失败橙 {@code warn} /
     * 告警红」是业务代码运行期刷上去的状态色，本类一个字都不碰——它们表达的是状态，
     * 不是配色档位。</p>
     */
    public static int contentTextColorRes(int dayNightMode) {
        return isNight(dayNightMode) ? R.color.fg_night : R.color.text_primary_light;
    }

    /** 内容区里的次文字（温度/AQI 明细、占位说明）：比正文低一档对比度。 */
    public static int contentMutedTextColorRes(int dayNightMode) {
        return isNight(dayNightMode) ? R.color.muted_fg_night : R.color.text_muted_light;
    }

    /**
     * 工具箱里那些<b>由业务代码在运行期上色</b>的状态行（HUD 车道图提示 / 结果行）该用的色。
     *
     * {@code tvHud} 上的是 {@code R.color.muted_fg}（#B4C0CE，深底浅字那一套），
     * 而这行的容器是按档垫的：日间 {@code input_day}（#F1F3F7 浅底）、夜间
     * ——日间档两次都是这个数，与档无关，就是这个色压错了面。
     *
     * <p>取法按「这一行压着的面」定：日间那面是浅底，用本类已有的
     * {@link #contentMutedTextColorRes}（{@code text_muted_light} #4B5563 → 6.8:1）；
     * 夜间那面是深底，保留 {@code muted_fg}（#B4C0CE 压 #27273B 约 7.9:1，本来就够）。
     *
     * <p><b>零新增色值</b>：两支都是既有令牌，本方法只做「哪一档用哪一支」的翻译。
     *
     * @param dayNightMode {@code 0} 日间 / {@code 1} 夜间
     * @return 该档的状态行文字色令牌
     */
    public static int runtimeStatusTextColorRes(int dayNightMode) {
        return isNight(dayNightMode) ? R.color.muted_fg : R.color.text_muted_light;
    }

    /**
     * 磁贴内容区垫的面板 drawable；{@code 0} 表示不垫。
     *
     * <p><b>两档都垫，但两档不是同一个底</b>：这些块（歌词明细、车辆信号探测明细、
     * 封面 / HUD 的状态行）的文字色由业务代码在运行期写死，含在线绿、失败橙、告警红
     * 这类语义色，不属本层可迁范围。撤掉面板它们就会糊在磁贴底上，所以继续垫；
     * 但底必须跟着档位走——日间档磁贴是浅玻璃白，再垫深色块就是一张卡里黑白混杂，
     * 那正是用户说的「颜色不统一」。</p>
     *
     * <p>日间档用 {@code drawable/input_day}（浅灰 10dp 圆角），夜间档用
     * {@code drawable/input}（深底 10dp 圆角）。两个 drawable 圆角一致，切档不跳形状。</p>
     *
     * @param dayNightMode {@code 0} 日间 / {@code 1} 夜间
     * @return 背景 drawable 资源 id；0 表示清空背景
     */
    public static int contentSurfaceRes(int dayNightMode) {
        return isNight(dayNightMode) ? R.drawable.input : R.drawable.input_day;
    }

    // ---------------- 取色：资源 id → ARGB（唯一一处解析） ----------------

    /** @param res 取色资源；为 null 时返回 0（纯 JVM 演示态不抛异常） */
    public static int fillColor(Resources res, int dayNightMode) {
        return color(res, fillColorRes(dayNightMode));
    }

    /** @param res 取色资源；为 null 时返回 0 */
    public static int idleStrokeColor(Resources res, int dayNightMode) {
        return color(res, idleStrokeColorRes(dayNightMode));
    }

    /** @param res 取色资源；为 null 时返回 0 */
    public static int focusStrokeColor(Resources res, int dayNightMode) {
        return color(res, focusStrokeColorRes(dayNightMode));
    }

    /** @param res 取色资源；为 null 时返回 0 */
    public static int titleColor(Resources res, int dayNightMode) {
        return color(res, titleColorRes(dayNightMode));
    }

    /** @param res 取色资源；为 null 时返回 0 */
    public static int statusColor(Resources res, int dayNightMode) {
        return color(res, statusColorRes(dayNightMode));
    }

    // ---------------- 内部 ----------------

    /** 只有明确的夜间档走夜间；-1（未判定）、99 之类的非法值一律按日间。 */
    /** 档位判定：夜间档返回 true；{@code MODE_UNSET} 等非法值一律按日间。 */
    public static boolean isNight(int dayNightMode) {
        return DayNightHelper.isNightMode(dayNightMode);
    }

    private static int color(Resources res, int colorRes) {
        return res == null ? 0 : res.getColor(colorRes);
    }
}
