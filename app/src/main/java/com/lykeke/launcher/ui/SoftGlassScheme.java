package com.lykeke.launcher.ui;

import android.content.Context;
import android.content.res.Resources;

import androidx.core.content.ContextCompat;

import com.lykeke.launcher.R;

/**
 * <b>纯黑白日夜双档</b>）。
 *
 * <p><b>本类存在的唯一理由</b>：界面代码只认识「语义角色」——页根底、卡片玻璃底、
 * 焦点框、主文字、危险态、制冷色……它不认识具体是哪个 {@code R.color.*}。
 * 于是「同一个角色取哪个令牌」这件事必须只有一处真相：<b>角色 × 档 → 资源 id</b>。
 * 本类就是那两张表。<b>界面代码不许再出现第二份</b>——每处自己写
 * {@code R.color.sg_accent_night} 或自己算一个色值，五处就会有五种写法，
 * 改一处色板就漏四处。
 *
 * 用户原话：「甚至 柔和玻璃样式的 dock 以及小组件，都是透明底或者透明度非常低的，
 * 领克主题色要么黑要么白，所以白天模式就是白，黑夜模式就是黑。」据此：
 * <ul>
 *   <li>主题面<b>纯黑白</b>：日间白底黑字、夜间黑底白字；
 *       旧强调蓝 {@code #3D8BFF} <b>退出主题用途</b>，只许留在状态位与功能位
 *       （制冷蓝 / 制热橙 / 状态四色）；</li>
 *   <li>卡片 / Dock / 小部件 fill 的 alpha <b>≤ 10%</b>（{@code 0x1A}），
 *       边界靠 1dp 发丝边交代；</li>
 *   <li>焦点 / 选中 / 强调改用<b>黑白墨色</b>，两档分别 ≥3:1。</li>
 * </ul>
 *
 * <p><b>取色入口一律带模式参数</b>：本类<b>没有</b>「不分档」的旁路。
 * {@link #colorRes(int, int)} 是唯一入口，{@link #color(Resources, int, int)} 与
 * {@link #color(Context, int, int)} 是它的两个包装。
 * 「有的界面跟档、有的界面不跟档」，屏幕上就是一半白一半黑。
 *
 * <p><b>未判定按日间</b>：{@code DayNightHelper.MODE_UNSET}（-1）与任何越界值
 * 一律走日间档（白底黑字）。冷启动第一帧因此就是白的，不会先黑再闪白
 * （派单 §2.1「不许先黑再闪白」）。
 *
 * <p><b>分层</b>：纯 UI 取色工具，不 import {@code domain} / {@code data} / {@code net}，
 * 不读存储、不落盘、不判系统版本、不持有 View。
 * 它只把「角色 + 档」翻译成「{@code R.color.*} 资源 id」与「ARGB 整数」。
 *
 * <p><b>为什么色值进 {@code colors.xml} 而不是写在这里</b>：色板是本工程唯一的
 * 颜色来源（{@code docs/设计令牌索引.md} §2）。本类只做<b>角色映射</b>，
 * 一个色值都不写——这样「新增颜色」仍由 {@code 仓库校验闸门} 守得住。
 */
public final class SoftGlassScheme {

    /** 卡片圆角（dp）：{@code 界面规范.md} §4 的唯一一档。 */
    private static final int CARD_RADIUS_DP = 20;

    private SoftGlassScheme() {
    }

    // ---------------- 角色 → 资源 id（两档各一张表） ----------------

    /**
     * 角色 + 档 → 色板资源 id。纯函数，可单测。
     *
     * <p><b>角色清单</b>：页根底 / 焦点框 / 焦点环底 /
     * 主文字 / 次文字 / 弱文字 / 强调色 / 强调底 / 分隔线 / 遮罩 /
     * 正常 / 警告 / 危险 / 离线 / 制冷 / 制热。
     *
     * 搬去了 {@link GlassArea}——它现在是<b>四个区域各一档</b>，
     * 「一个角色对应一支令牌」这张表装不下。
     *
     * <p><b>分档与不分档的分工</b>：前 10 个角色**分档**（日间 / 夜间各一支），
     * 后 6 个状态与冷暖角色**不分档**——它们是功能色，两档同值。
     * 但入口只有一个：{@code mode} 参数对它们无影响，不另开一条旁路。
     *
     * 圈复杂度 20，撞了 {@code 项目约定} §2 的上限 10。
     * 现在按<b>角色区间</b>分成三组（底与框 / 文字 / 状态与冷暖），
     * 每组一个自己的 {@code switch}，复杂度分别降到 9 / 6 / 7。
     * 分组结构与复杂度不变。
     *
     * @param role 角色常量之一
     * @param mode {@code DayNightHelper} 的 0 日 / 1 夜 / -1 未判定；未判定按日间
     * @return {@code R.color.*} 资源 id
     */
    public static int colorRes(int role, int mode) {
        if (role >= ROLE_PAGE_BG && role <= ROLE_FOCUS_HALO) {
            return baseRes(role, mode);
        }
        if (role >= ROLE_TEXT_PRIMARY && role <= ROLE_ACCENT_SOFT) {
            return textRes(role, mode);
        }
        if (role >= ROLE_STATUS_OK && role <= ROLE_CLIMATE_WARM) {
            return statusRes(role);
        }
        if (role == ROLE_DIVIDER || role == ROLE_SCRIM) {
            return baseRes(role, mode);
        }
        return night(mode) ? R.color.sg_text_primary_night : R.color.sg_text_primary_day;
    }

    /**
     * 底与框这一组角色（页根底 / 焦点框 / 焦点环底 / 分隔线 / 遮罩）。
     *
     * <p>拆出来的唯一理由是圈复杂度（19 分支的单个 switch 是 20）。
     * <b>分支与角色的对应关系与拆之前逐项相同</b>，只是每个分支取两档之一。
     *
     * 它们不再是「一个角色走一档」，而是<b>四个区域各一档</b>，
     * 统一由 {@link GlassArea} 解析。这样「玻璃值只有一处真相」在依赖图上也成立：
     * 本类不再持有任何玻璃角色，界面代码要玻璃只能问 {@code GlassArea}。
     *
     * @param role 本组内的角色常量
     * @param mode 日夜档（未判定按日间）
     * @return {@code R.color.*} 资源 id
     */
    private static int baseRes(int role, int mode) {
        boolean night = night(mode);
        switch (role) {
            case ROLE_PAGE_BG:
                return night ? R.color.sg_page_bg_night : R.color.sg_page_bg_day;
            case ROLE_FOCUS_RING:
                return night ? R.color.sg_focus_ring_night : R.color.sg_focus_ring_day;
            case ROLE_FOCUS_HALO:
                return night ? R.color.sg_focus_halo_night : R.color.sg_focus_halo_day;
            case ROLE_DIVIDER:
                return night ? R.color.sg_divider_night : R.color.sg_divider_day;
            case ROLE_SCRIM:
                return night ? R.color.sg_scrim_night : R.color.sg_scrim_day;
            default:
                return night ? R.color.sg_text_primary_night : R.color.sg_text_primary_day;
        }
    }

    /**
     * 文字这一组角色（主文字 / 次文字 / 弱文字 / 强调色 / 强调底）。
     *
     * @param role 本组内的角色常量
     * @param mode 日夜档（未判定按日间）
     * @return {@code R.color.*} 资源 id
     */
    private static int textRes(int role, int mode) {
        boolean night = night(mode);
        switch (role) {
            case ROLE_TEXT_PRIMARY:
                return night ? R.color.sg_text_primary_night : R.color.sg_text_primary_day;
            case ROLE_TEXT_SECONDARY:
                return night ? R.color.sg_text_secondary_night : R.color.sg_text_secondary_day;
            case ROLE_TEXT_MUTED:
                return night ? R.color.sg_text_muted_night : R.color.sg_text_muted_day;
            case ROLE_ACCENT:
                return night ? R.color.sg_accent_night : R.color.sg_accent_day;
            case ROLE_ACCENT_SOFT:
                return night ? R.color.sg_accent_soft_night : R.color.sg_accent_soft_day;
            default:
                return night ? R.color.sg_text_primary_night : R.color.sg_text_primary_day;
        }
    }

    /**
     * 状态与冷暖这一组角色（正常 / 警告 / 危险 / 离线 / 制冷 / 制热）。
     *
     * <p><b>这一组不分档</b>：状态色与冷暖色是<b>功能色</b>，表达的是
     * 「这一项是什么状态」「空调现在在制冷还是制热」，不是「这套界面长什么样」。
     * 改成随档翻色会出现「同一个状态两个颜色」，用户学不到任何东西。
     *
     * @param role 本组内的角色常量
     * @return {@code R.color.*} 资源 id
     */
    private static int statusRes(int role) {
        switch (role) {
            case ROLE_STATUS_OK:
                return R.color.sg_status_ok;
            case ROLE_STATUS_WARN:
                return R.color.sg_status_warn;
            case ROLE_STATUS_DANGER:
                return R.color.sg_status_danger;
            case ROLE_STATUS_OFFLINE:
                return R.color.sg_status_offline;
            case ROLE_CLIMATE_COLD:
                return R.color.sg_climate_cold;
            case ROLE_CLIMATE_WARM:
                return R.color.sg_climate_warm;
            default:
                return R.color.sg_text_primary_night;
        }
    }

    // ---------------- 角色常量 ----------------

    /**
     *
     * 那三个角色的问题是<b>一个角色只对应一档</b>，而玻璃现在要<b>四个区域各一档</b>——
     * 角色表这个形状装不下，于是整块搬去了 {@link GlassArea}。
     * 搬走之后本类剩下的 16 个角色仍按原样<b>连续编号</b>
     * （{@code colorRes} 按区间分组，编号一动分组就错位）。
     */
    /** 角色：页根底。 */
    public static final int ROLE_PAGE_BG = 0;
    /** 角色：焦点框。 */
    public static final int ROLE_FOCUS_RING = 1;
    /** 角色：焦点环内侧底。 */
    public static final int ROLE_FOCUS_HALO = 2;
    /** 角色：主文字。 */
    public static final int ROLE_TEXT_PRIMARY = 3;
    /** 角色：次文字。 */
    public static final int ROLE_TEXT_SECONDARY = 4;
    /** 角色：弱文字。 */
    public static final int ROLE_TEXT_MUTED = 5;
    /** 角色：强调色。 */
    public static final int ROLE_ACCENT = 6;
    /** 角色：强调底。 */
    public static final int ROLE_ACCENT_SOFT = 7;
    /** 角色：分隔线。 */
    public static final int ROLE_DIVIDER = 8;
    /** 角色：遮罩。 */
    public static final int ROLE_SCRIM = 9;
    /** 角色：正常态。 */
    public static final int ROLE_STATUS_OK = 10;
    /** 角色：警告态。 */
    public static final int ROLE_STATUS_WARN = 11;
    /** 角色：危险态。 */
    public static final int ROLE_STATUS_DANGER = 12;
    /** 角色：离线态。 */
    public static final int ROLE_STATUS_OFFLINE = 13;
    /** 角色：制冷色。 */
    public static final int ROLE_CLIMATE_COLD = 14;
    /** 角色：制热色。 */
    public static final int ROLE_CLIMATE_WARM = 15;

    // ---------------- 档位判定（未判定按日间） ----------------

    /**
     * 当前档是不是夜间档。
     *
     * <p><b>只有明确的 {@code MODE_NIGHT} 才算夜间</b>：{@code MODE_UNSET}（-1）、
     * 越界值一律按日间。这与 {@code daynight/DayNightHelper#isNightMode} 同一口径，
     * 但**不 import 那个类**——{@code ui} 包不引 {@code daynight} 包，
     * 免得 UI 层反向依赖调度层（{@code ToolboxWiring} 的分层红线就是这么写的）。
     *
     * @param mode 日夜档整数
     * @return true 表示夜间档
     */
    public static boolean night(int mode) {
        return mode == 1;
    }

    // ---------------- 直接取 ARGB ----------------

    /**
     * 角色 + 档 → ARGB 整数。纯函数，可单测。
     *
     * @param context 任意 Context；为 null 时返回 0（纯 JVM 路径不抛异常）
     * @param role    角色常量之一
     * @param mode    日夜档（未判定按日间）
     */
    public static int color(Context context, int role, int mode) {
        if (context == null) {
            return 0;
        }
        return ContextCompat.getColor(context, colorRes(role, mode));
    }

    /**
     * 角色 + 档 → ARGB 整数（走 {@link Resources} 版，便于自绘视图与单测注入资源表）。
     *
     * @param res  资源表；为 null 时返回 0
     * @param role 角色常量之一
     * @param mode 日夜档（未判定按日间）
     */
    public static int color(Resources res, int role, int mode) {
        if (res == null) {
            return 0;
        }
        return res.getColor(colorRes(role, mode));
    }

    // ---------------- 形状语言 ----------------

    /**
     * 卡片圆角（px）。
     *
     * <p>圆角与色值同属视觉路线（{@code 界面规范.md} §4）：
     * 20dp，与 {@code R.dimen.card_radius} 同档，不另立第二种。
     *
     * @param context 任意 Context；为 null 时返回 0
     */
    public static int cardRadiusPx(Context context) {
        if (context == null) {
            return 0;
        }
        float density = context.getResources().getDisplayMetrics().density;
        return Math.round(CARD_RADIUS_DP * density);
    }

    // ---------------- 形态资源（drawable） ----------------

    /**
     *
     * <p><b>为什么按档而不是一张不分档的 XML</b>：卡片底分日 / 夜两档
     * （日间白 10% / 夜间黑 10%），而 drawable 的 {@code <solid>} 只能写死一个色值。
     * 一份「不分档」的底就是不分档的旁路——切档时它不会变，屏幕上就会留一块上一档的底。
     * 因此日 / 夜各一张，切档时换引用。
     *
     * <p>返回的是<b>选择器</b>（常态 + 聚焦两态）：焦点框由平台在
     * {@code drawableStateChanged()} 里自己推给背景，本类不手动 {@code setState}。
     *
     * @param mode 日夜档（未判定按日间）
     * @return drawable 资源 id
     */
    public static int cardGlassRes(int mode) {
        return night(mode) ? R.drawable.bg_sg_card_a_night : R.drawable.bg_sg_card_a;
    }

    /**
     * 磨砂玻璃卡聚焦态的 drawable（按档；静态兜底用）。
     *
     * <p>与常态是**两张**而不是一张选择器：聚焦态要在玻璃三层之上再压一层
     * <b>反向</b>内侧底，单靠 {@code state_focused} 加描边描不出那块底。
     *
     * @param mode 日夜档（未判定按日间）
     * @return drawable 资源 id
     */
    public static int cardFocusedRes(int mode) {
        return night(mode)
                ? R.drawable.bg_sg_card_focused_a_night : R.drawable.bg_sg_card_focused_a;
    }

    /**
     *
     * <p><b>为什么这里给资源而不是色</b>：按钮底是<b>形状</b>（圆角 + 描边），
     * 只给一个色值画不出形状。既有那几支强调底 drawable 已经是这个形状，
     * 直接复用——不新增资源、不新增色值。
     *
     * @param mode 日夜档（未判定按日间）
     * @return drawable 资源 id
     */
    public static int accentSoftRes(int mode) {
        return night(mode) ? R.drawable.bg_sg_badge_capsule_a_night
                : R.drawable.bg_sg_badge_capsule_a;
    }

    /**
     * Dock SmartBar 底的 drawable（静态兜底；按档）。
     *
     * <p><b>它只是「静态那一版」</b>：Dock 实际用的底由 {@code DockBarView} 在代码里
     * 按当前高度现造（胶囊圆角必须跟着高度档走，写死圆角会变成切角）。
     * 这里保留的是一个与卡片同档质感的静态兜底。
     *
     * @param mode 日夜档（未判定按日间）
     * @return drawable 资源 id
     */
    public static int smartBarRes(int mode) {
        return night(mode) ? R.drawable.bg_sg_smartbar_a : R.drawable.bg_sg_smartbar_a;
    }

    /**
     * 空调横向快控条底的 drawable（按档）。
     *
     * 80% 不透明的深蓝黑）——既不中性也不近透明，两档都对不上。
     * 改为与桌面卡片 / Dock 胶囊同一档：白 10% / 黑 10% + 对应发丝边。
     *
     * @param mode 日夜档（未判定按日间）
     * @return drawable 资源 id
     */
    public static int hvacBarRes(int mode) {
        return night(mode)
                ? R.drawable.bg_sg_hvac_bar_a_night : R.drawable.bg_sg_hvac_bar_a;
    }

    /**
     * 胶囊徽章底的 drawable（按档）。
     *
     * {@code badge_bg_normal} = {@code #2638BDF8}，蓝 15%）——那是「蓝强调」体系
     * 的残留，实拍在日间档量到徽章底 (223,244,254)，明显偏蓝。
     * 改为与卡片同一档：黑 12% / 白 12% 的强调底 + 对应发丝边。
     *
     * @param mode 日夜档（未判定按日间）
     * @return drawable 资源 id
     */
    public static int badgeCapsuleRes(int mode) {
        return night(mode)
                ? R.drawable.bg_sg_badge_capsule_a_night : R.drawable.bg_sg_badge_capsule_a;
    }
}
