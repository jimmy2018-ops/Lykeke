package com.lykeke.launcher.ui;

import android.content.res.Resources;
import android.view.View;
import android.widget.TextView;

/**
 *
 * <p><b>本类存在的唯一理由</b>：桌面上的每一块表面（天气 / 胎压 / 音乐 / 组合 / 车辆 /
 * 导航 / 时钟 / 里程 / 能量 / 小部件壳 / 空调格 / 工具箱磁贴 / 浮窗壳）都要做三件事——
 * ①切到 柔和玻璃 玻璃外观 ②把文字色换成 柔和玻璃 三档 ③把强调色换成 柔和玻璃 那一支。
 * 每处各写一遍就是几十份会走样的真相；本类把那三件事收成一处，各处各调一次。
 *
 * 所以白天模式就是白，黑夜模式就是黑。」据此：
 * <ul>
 *   <li>主题面<b>纯黑白</b>：日间白底黑字、夜间黑底白字；</li>
 *   <li>卡片 / Dock / 小部件 fill 的 alpha <b>≤ 10%</b>，边界靠 1dp 发丝边；</li>
 *   <li>焦点 / 选中 / 强调改用<b>黑白墨色</b>。</li>
 * </ul>
 * 因此本类<b>所有取色入口都带一个 {@code mode} 参数</b>，
 * 「单一深色体系」的结论已随本轮全部作废。
 *
 * <p><b>颜色从哪来</b>：一律经 {@link SoftGlassScheme} 的角色映射取，本类不写任何色值。
 *
 * <p><b>分层</b>：纯 UI 上色工具，不 import {@code domain} / {@code data} / {@code net}，
 * 不读存储、不落盘、不判系统版本。
 */
public final class SoftGlassCardLook {

    private SoftGlassCardLook() {
    }

    /**
     * 把一张桌面卡片切到 柔和玻璃 玻璃外观（按档）。
     *
     * <p><b>为什么 {@code PagePanelStyle.applyGlassBackground} 那一段要跳过</b>：
     * 那条路做的是「真模糊」（截桌面快照再糊），成本在 IMX6 老车机上极高，
     * 而 柔和玻璃 的磨砂质感靠<b>近透明底 + 顶高光 + 发丝边</b>三层静态结构表达——
     * 本轮的 drawable 已经把这三层画好了，不需要再贴一层真模糊底。
     * 玻璃开关（{@code blur_enabled}）仍然管别的页面与浮层，不受本轮影响。
     *
     * @param card   卡片的内容根（背景设在它身上）；为 null 时只切外观
     * @param chrome 卡片底缓存；为 null 时不动背景
     * @param mode   日夜档（未判定按日间）
     */
    public static void applySoftGlassLook(View card, CardChrome chrome, int mode) {
        if (chrome == null) {
            return;
        }
        chrome.setSoftGlassLook(mode);
        // 标记这块底是 柔和玻璃 静态玻璃：真模糊（截桌面快照再糊）会把那三层结构整块盖掉，
        // 盖掉后卡片就变成一片糊白（实测：夜间胎压卡）。标上之后真模糊对它是空操作。
        PagePanelStyle.markSoftGlassSurface(card);
    }

    /**
     * 给一个 {@link TextView} 刷 柔和玻璃 文字色（按档）。
     *
     * @param view 目标视图；为 null 时忽略（布局缺件不崩）
     * @param res  资源表
     * @param role {@link SoftGlassScheme#ROLE_TEXT_PRIMARY} / {@code ROLE_TEXT_SECONDARY} /
     *             {@code ROLE_TEXT_MUTED}
     * @param mode 日夜档（未判定按日间）
     */
    public static void applyText(TextView view, Resources res, int role, int mode) {
        if (view != null) {
            view.setTextColor(SoftGlassScheme.color(res, role, mode));
        }
    }

    /**
     * 柔和玻璃 三档文字色之一（主 / 次 / 弱），供自绘视图取 ARGB（按档）。
     *
     * @param res  资源表
     * @param role {@link SoftGlassScheme} 的文字角色常量
     * @param mode 日夜档（未判定按日间）
     * @return ARGB 整数
     */
    public static int textColor(Resources res, int role, int mode) {
        return SoftGlassScheme.color(res, role, mode);
    }

    /**
     * 柔和玻璃 强调色（选中态 / 进度 / 当前项）（按档）。
     *
     * 蓝只允许留在状态位与功能位。
     *
     * @param res  资源表
     * @param mode 日夜档（未判定按日间）
     * @return ARGB 整数
     */
    public static int accentColor(Resources res, int mode) {
        return SoftGlassScheme.color(res, SoftGlassScheme.ROLE_ACCENT, mode);
    }

    /**
     * 柔和玻璃 焦点框色（2dp 描边）（按档）。
     *
     * @param res  资源表
     * @param mode 日夜档（未判定按日间）
     * @return ARGB 整数
     */
    public static int focusColor(Resources res, int mode) {
        return SoftGlassScheme.color(res, SoftGlassScheme.ROLE_FOCUS_RING, mode);
    }

    /**
     * 柔和玻璃 焦点环内侧底色（与描边叠在一起，保证在壁纸上焦点框也看得见）（按档）。
     *
     * @param res  资源表
     * @param mode 日夜档（未判定按日间）
     * @return ARGB 整数
     */
    public static int focusHaloColor(Resources res, int mode) {
        return SoftGlassScheme.color(res, SoftGlassScheme.ROLE_FOCUS_HALO, mode);
    }

    /**
     * 柔和玻璃 状态色：正常 / 警告 / 危险 / 离线。
     *
     * <p><b>状态色是功能色</b>：它表达的是「这一项是什么状态」，
     * 不是「这套界面长什么样」。改了它就会出现「同一个状态两个颜色」，
     * 用户学不到任何东西。四支值见 colors.xml 的 {@code sg_status_*}，
     * <b>两档同值</b>，因此本方法不接模式参数。
     *
     * @param res  资源表
     * @param role {@link SoftGlassScheme#ROLE_STATUS_OK} / {@code ROLE_STATUS_WARN} /
     *             {@code ROLE_STATUS_DANGER} / {@code ROLE_STATUS_OFFLINE}
     * @return ARGB 整数
     */
    public static int statusColor(Resources res, int role) {
        return SoftGlassScheme.color(res, role, SoftGlassScheme.night(0) ? 1 : 0);
    }

    /**
     * 柔和玻璃 空调冷暖色。
     *
     * <p><b>功能指示色，两档同值</b>：制冷蓝 / 制热橙表达的是「空调在干什么」，
     * 不是「这套界面长什么样」，因此不随档翻色。
     *
     * @param res   资源表
     * @param cold  true 取制冷色，false 取制热色
     * @return ARGB 整数
     */
    public static int climateColor(Resources res, boolean cold) {
        return SoftGlassScheme.color(res, cold ? SoftGlassScheme.ROLE_CLIMATE_COLD : SoftGlassScheme.ROLE_CLIMATE_WARM,
                SoftGlassScheme.night(0) ? 1 : 0);
    }
}
