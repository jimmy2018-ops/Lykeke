package com.lykeke.launcher.ui;

import android.content.Context;
import android.content.res.Resources;

import com.lykeke.launcher.R;

/**
 *
 * （{@code sg_main_glass_*}，白/黑 10%），卡片、Dock、顶条、导航带
 * <b>全都用这一档</b>——于是 Dock 看着跟卡片一样「平」，
 * 「主区 / 导航 / 顶栏 / 底栏各一档」的区域化质感做不出来。
 *
 * <p>本类把「哪个区域 → 取哪一支令牌、多厚」收成<b>一处</b>：
 * <ul>
 *   <li>每个表面<b>只声明自己属于哪个区</b>（{@link #MAIN} / {@link #TOP} /
 *       {@link #NAV} / {@link #DOCK}），不自己写 alpha、不自己挑令牌；</li>
 *   <li>阶梯（谁比谁厚）与钳位（全站上限）由本类<b>算一次</b>，各表面共用。</li>
 * </ul>
 * 于是「改一档玻璃」这件事<b>只可能改一处</b>——
 * 散在二十几个 drawable 与十几个 Java 文件里的 alpha 迟早会分叉。
 *
 * <p><b>四个区域与它们的归属</b>：
 * <table border="1">
 *   <caption>区域归属</caption>
 *   <tr><th>区</th><th>含义</th><th>承载的表面</th></tr>
 *   <tr><td>{@link #MAIN}</td><td>卡片与主体</td>
 *       <td>桌面卡片 / 页面板 / 小部件壳 / 浮窗壳 / 曲库行底 / 空态卡</td></tr>
 *   <tr><td>{@link #NAV}</td><td>导航带</td>
 *       <td>空调快控条 / 音乐竖轨按钮 / 分类页签</td></tr>
 *   <tr><td>{@link #TOP}</td><td>顶条</td>
 *       <td>安全模式横幅 / 一次性提示条</td></tr>
 *   <tr><td>{@link #DOCK}</td><td>底栏</td>
 *       <td>Dock 胶囊</td></tr>
 * </table>
 *
 * <p><b>阶梯为什么是这四档</b>（数值见 {@code 界面规范.md} §7「区域化玻璃」）：
 * <ul>
 *   <li><b>MAIN {@value #MAIN_MIN_FILL_ALPHA}~{@value #MAX_FILL_ALPHA}</b>
 *       <b>内容载体</b>——底越厚越不挡内容。
 *       <b>上限</b>取自 MIT 参考实现（{@code glasswork}）实测的卡片型取值
 *       （19.2% / 18.1%）之上的一档。
 *       改前的常数 10.2% 是「不像液态玻璃」的主因（见 §7.1.1）。</li>
 *   <li><b>NAV 0x4D</b>（30.2%）：导航带是<b>功能性</b>的一带
 *       （去哪 / 做什么），比内容载体厚一档，让人一眼分得清「这块是导航」。</li>
 *   <li><b>TOP 0x59</b>（34.9%）：顶条是<b>打断视线</b>的一带
 *       （安全模式横幅 = 屏幕被夺了权），必须比导航带更突出。</li>
 *   <li><b>DOCK 0x66</b>（40.0%）：Dock 压在<b>屏幕最下一条</b>，
 *       而壁纸的底部往往是最暗的一块（实测 12 张内置壁纸最暗块就在屏幕下部）；
 *       底最厚既符合「Dock 是基准」的既有口径，也让那条带上的字读得清。
 *       它还兼着一条可读性下限（32%），见 {@link #DOCK_MAX_FILL_ALPHA}。</li>
 * </ul>
 *
 * <p><b>Dock 必须比卡片沉——这是硬要求</b>，不只是「好看」：
 * {@code 仓库校验闸门} 与 {@code ui/GlassAreaTest} 都会断言
 * {@code fillAlpha(DOCK) > fillAlpha(MAIN)} 且 {@code edgeAlpha(DOCK) > edgeAlpha(MAIN)}。
 * 任何一次把 Dock 改薄（或把卡片改厚到追平 Dock）的提交都会让这两道闸门变红。
 *
 * RGB 一个字节都不差——日间全是白玻璃配黑边，夜间全是黑玻璃配白边。
 * <b>本类不引入任何彩色。</b>
 *
 * <p><b>分层</b>：纯 UI 取色工具，只 import {@code android.content.res} 与
 * {@code com.lykeke.launcher.R}；不 import {@code domain} / {@code data} / {@code net}，
 * 不读存储、不落盘、不判系统版本、不持有 View。
 */
public final class GlassArea {

    /** 区域：MAIN（卡片与主体）。桌面卡片 / 页面板 / 小部件 / 浮窗 / 行底。 */
    public static final int MAIN = 0;

    /** 区域：NAV（导航带）。空调快控条 / 音乐竖轨 / 分类页签。 */
    public static final int NAV = 1;

    /** 区域：TOP（顶条）。安全模式横幅 / 一次性提示条。 */
    public static final int TOP = 2;

    /** 区域：DOCK（底栏）。Dock 胶囊。 */
    public static final int DOCK = 3;

    /**
     *
     * 「现在看上去根本不像液态玻璃」，拿用户自己给的 MIT 参考实现
     * （{@code glasswork}，{@code Copyright (c) 2026 Kubai087}）逐参数核对之后，
     * 量到的最大差距是**玻璃本身太薄**：参考实测的卡片型取值是
     * <b>19.2% / 18.1%</b>（两块带底的面），而我们当时把 MAIN 钉成常数
     * <b>10.2%</b>——比参考薄一半。
     * 于是 MAIN 的取值改成「<b>按实测面亮度在 {@link #MAIN_MIN_FILL_ALPHA}~
     * {@link #MAX_FILL_ALPHA} 区间内分档</b>」，
     * 上限取略高于参考卡片型取值的一档。
     * 依据见 {@code 界面规范.md} §7.1.1 与 {@code 仓库校验闸门}。
     *
     * （51% 白底压在糊过的壁纸上，卡片成了一片牛奶）。
     * 用户原话是「液态玻璃质感是玻璃质感，不是模糊噢」——
     * 玻璃感由<b>边缘折射 + 高光 + 厚度</b>三层承担，不是靠把底涂厚。
     *
     * <p><b>为什么不是一道通钳</b>：每一区各有自己的上限
     * （{@link #MAX_FILL_ALPHA} / {@link #NAV_MAX_FILL_ALPHA} /
     * {@link #TOP_MAX_FILL_ALPHA} / {@link #DOCK_MAX_FILL_ALPHA}），
     * 依次递增——于是「把卡片加厚到追平 Dock」这条路从根上堵死。
     */
    public static final int MAX_FILL_ALPHA = 0x40;

    /**
     * NAV 区（导航带）玻璃底 alpha 的<b>上限</b>（30.2% = 77）。
     *
     * 「MAIN &lt; NAV &lt; TOP &lt; DOCK」这条阶梯必须仍然成立——
     * 否则卡片会比导航带还厚，区域化的层次<b>倒挂</b>。
     */
    public static final int NAV_MAX_FILL_ALPHA = 0x4D;

    /**
     * TOP 区（顶条）玻璃底 alpha 的<b>上限</b>（34.9% = 89）。
     *
     * 阶梯必须单调递增。
     */
    public static final int TOP_MAX_FILL_ALPHA = 0x59;

    /**
     * MAIN 区（卡片与主体）玻璃底 alpha 的<b>下限</b>（10.2% = 26）。
     *
     * 而是<b>按实测面亮度在 {@code [本值, }{@link #MAX_FILL_ALPHA}{@code ]} 区间内分档</b>。
     * <b>壁纸够亮时一律取这一档</b>，于是「够亮的壁纸上卡片仍然很透」这条不变。
     */
    public static final int MAIN_MIN_FILL_ALPHA = 0x1A;

    /**
     * 底栏（DOCK 区）玻璃底的 alpha 上限（40% = 102）。
     *
     * <p>Dock 是「基准」（界面规范 §12：一切向 Dock 看齐），因此它的上限
     * 比卡片一系高一档——但也<b>只高一档</b>：再厚就压成一条实色带，
     *
     * MAIN 的上限抬到 25.1% 之后，「Dock 严格厚于 MAIN 的**每一档**」
     * 这条硬要求必须重新成为常数关系。
     * 「底厚下限 0x52（32%）」那条可读性下限
     * （{@code desktop/DockBarView#SMART_BAR_ALPHA_FLOOR}），
     * 只是当时被 DOCK 区的 0x40 上限<b>压回去</b>了——
     * 本轮把上限抬到 0x66，那条下限才第一次真正生效。
     */
    public static final int DOCK_MAX_FILL_ALPHA = 0x66;

    private GlassArea() {
        // 纯静态工具：不允许实例化。
    }

    // ---------------- 区域 → 令牌 ----------------

    /**
     * 区域 + 档 → 该区玻璃底的<b>资源 id</b>。
     *
     * <p><b>返回资源 id 而不是 ARGB</b>：调用方多半还要改 alpha，
     * 拿到底色再自己拼 alpha 才是这套材质真正的用法（见 {@link #fillAlpha}）。
     *
     * @param area 区域常量之一
     * @param mode 日夜档（未判定按日间）
     * @return {@code R.color.*} 资源 id
     */
    public static int fillRes(int area, int mode) {
        switch (area) {
            case NAV:
                return night(mode) ? R.color.sg_nav_glass_night : R.color.sg_nav_glass_day;
            case TOP:
                return night(mode) ? R.color.sg_top_glass_night : R.color.sg_top_glass_day;
            case DOCK:
                return night(mode) ? R.color.sg_dock_glass_night : R.color.sg_dock_glass_day;
            case MAIN:
            default:
                return night(mode) ? R.color.sg_main_glass_night : R.color.sg_main_glass_day;
        }
    }

    /**
     * 区域 + 档 → 该区发丝边的<b>资源 id</b>。
     *
     * @param area 区域常量之一
     * @param mode 日夜档（未判定按日间）
     * @return {@code R.color.*} 资源 id
     */
    public static int edgeRes(int area, int mode) {
        switch (area) {
            case NAV:
                return night(mode) ? R.color.sg_nav_edge_night : R.color.sg_nav_edge_day;
            case TOP:
                return night(mode) ? R.color.sg_top_edge_night : R.color.sg_top_edge_day;
            case DOCK:
                return night(mode) ? R.color.sg_dock_edge_night : R.color.sg_dock_edge_day;
            case MAIN:
            default:
                return night(mode) ? R.color.sg_main_edge_night : R.color.sg_main_edge_day;
        }
    }

    /**
     * 顶高光的<b>资源 id</b>（四个区<b>共用</b>一档）。
     *
     * <p><b>为什么不按区分</b>：顶高光是「受光面」那一层，白 6%、只画顶部 30%，
     * 它交代的是<b>材质</b>而不是<b>层级</b>——层级由底与边两档承担。
     * 把它也分四档只会在界面上多出四种说不清的差别。
     *
     * @param mode 日夜档（未判定按日间）
     * @return {@code R.color.*} 资源 id
     */
    public static int sheenRes(int mode) {
        return night(mode) ? R.color.sg_glass_sheen_night : R.color.sg_glass_sheen_day;
    }

    // ---------------- 区域 → 厚度 ----------------

    /**
     * 该区玻璃底的 <b>alpha</b>（0~255）。
     *
     * <p>取值 = 该区令牌自带的 alpha，<b>再钳到本区的上限</b>。
     * 钳位在这里而不是各调用点，是为了「底最多能多厚」只有一处定义。
     *
     * @param area 区域常量之一
     * @param mode 日夜档（未判定按日间）
     * @return alpha（0~255）
     */
    public static int fillAlpha(int area, int mode) {
        return clamp(fillAlphaOfToken(area, mode), maxFillAlpha(area));
    }

    /**
     * 该区玻璃底 alpha 的<b>上限</b>（0~255）。
     *
     * （MAIN {@code 0x40} &lt; NAV {@code 0x4D} &lt; TOP {@code 0x59} &lt; DOCK {@code 0x66}），
     * 于是「阶梯单调」与「Dock 比卡片沉」两条都仍是常数关系。
     *
     * @param area 区域常量之一
     * @return alpha 上限
     */
    public static int maxFillAlpha(int area) {
        switch (area) {
            case NAV:
                return NAV_MAX_FILL_ALPHA;
            case TOP:
                return TOP_MAX_FILL_ALPHA;
            case DOCK:
                return DOCK_MAX_FILL_ALPHA;
            case MAIN:
            default:
                return MAX_FILL_ALPHA;
        }
    }

    /**
     * 令牌自带的 alpha（未钳位）。<b>只给内部与单测用</b>——
     * 界面代码要的是钳位后的 {@link #fillAlpha}。
     *
     * @param area 区域常量之一
     * @param mode 日夜档（未判定按日间）
     * @return alpha（0~255）
     */
    public static int fillAlphaOfToken(int area, int mode) {
        switch (area) {
            case NAV:
                return 0x4D;
            case TOP:
                return 0x59;
            case DOCK:
                return 0x66;
            case MAIN:
            default:
                return 0x1A;
        }
    }
    /**
     * 该区发丝边的 <b>alpha</b>（0~255）。
     *
     * <p>阶梯与底<b>同序</b>：MAIN 0x1F &lt; NAV 0x26 &lt; TOP 0x2E &lt; DOCK 0x3A。
     * 边越重，这一块面在壁纸上的<b>轮廓</b>越清楚——这正是「区域化」在
     * 只有发丝边、没有实色边框的近透明材质上能被人看出来的主要手段。
     *
     * @param area 区域常量之一
     * @param mode 日夜档（未判定按日间）
     * @return alpha（0~255）
     */
    public static int edgeAlpha(int area, int mode) {
        switch (area) {
            case NAV:
                return 0x26;
            case TOP:
                return 0x2E;
            case DOCK:
                return 0x3A;
            case MAIN:
            default:
                return 0x1F;
        }
    }

    // ---------------- 取色 ----------------

    /**
     * 区域 + 档 → 玻璃底<b>资源 id</b>（给 {@code Resources.getColor} 用）。
     *
     * <p>与 {@link #fillRes} 同义；这一支只是把名字写得更像取色动作，
     * 免得调用点读成「我要一个 res id」时又去猜参数顺序。
     *
     * @param area 区域常量之一
     * @param mode 日夜档（未判定按日间）
     * @return {@code R.color.*} 资源 id
     */
    public static int fillColorRes(int area, int mode) {
        return fillRes(area, mode);
    }

    /**
     * 区域 + 档 → 玻璃底 ARGB（**带该区自己的 alpha**）。
     *
     * <p><b>什么时候用它</b>：直接把这个 ARGB 当底色用（不另拼 alpha）时。
     * 想「拿底色、alpha 另算」（按壁纸加厚）时用 {@link #fillColor}。
     *
     * @param res  资源表；为 null 时返回 0
     * @param area 区域常量之一
     * @param mode 日夜档（未判定按日间）
     * @return ARGB 整数
     */
    public static int fillColorWithAlpha(Resources res, int area, int mode) {
        if (res == null) {
            return 0;
        }
        return res.getColor(fillRes(area, mode));
    }

    /**
     * 区域 + 档 → 玻璃底 ARGB（alpha 换成给定值）。
     *
     * <p><b>为什么给这一支</b>：按壁纸加厚的表面（桌面卡片 / Dock）
     * 要的是「同一支底色 + 一个算出来的 alpha」——
     * 颜色那一半由令牌给，厚度那一半由算法给，两件事各归各的。
     *
     * @param res   资源表；为 null 时返回 0
     * @param area  区域常量之一
     * @param mode  日夜档（未判定按日间）
     * @param alpha 底的不透明度（0~255）
     * @return ARGB 整数
     */
    public static int fillColor(Resources res, int area, int mode, int alpha) {
        if (res == null) {
            return 0;
        }
        return CardGlassBackdrop.withAlpha(res.getColor(fillRes(area, mode)), alpha);
    }

    /**
     * 区域 + 档 → 玻璃底 ARGB（**带该区自己的 alpha**，自资源表取）。
     *
     * <p><b>为什么叫 {@code fillOf} 而不是 {@code fillColor}</b>：
     * {@code fillColor(Context, ...)} 那一支已经占了「Context 便利入口」这个位置，
     * 两个同名重载（{@code Resources} 与 {@code Context}）在调用点上分不清——
     * 编译器报的是「Resources 无法转换为 Context」，读起来比直接换个名字费劲。
     * 因此资源表这一支叫 {@code fillOf}，与 {@link #edgeColor(Resources, int, int)} 那种
     * 「只接 Resources」的重载区分开。
     *
     * @param res  资源表；为 null 时返回 0
     * @param area 区域常量之一
     * @param mode 日夜档（未判定按日间）
     * @return ARGB 整数
     */
    public static int fillOf(Resources res, int area, int mode) {
        if (res == null) {
            return 0;
        }
        return res.getColor(fillRes(area, mode));
    }

    /**
     * 区域 + 档 → 发丝边 ARGB（alpha 取该区那一档）。
     *
     * @param res  资源表；为 null 时返回 0
     * @param area 区域常量之一
     * @param mode 日夜档（未判定按日间）
     * @return ARGB 整数
     */
    public static int edgeColor(Resources res, int area, int mode) {
        if (res == null) {
            return 0;
        }
        return res.getColor(edgeRes(area, mode));
    }

    /**
     * 区域 + 档 → 顶高光 ARGB（四个区共用一档）。
     *
     * @param res  资源表；为 null 时返回 0
     * @param mode 日夜档（未判定按日间）
     * @return ARGB 整数
     */
    public static int sheenColor(Resources res, int mode) {
        if (res == null) {
            return 0;
        }
        return res.getColor(sheenRes(mode));
    }

    /**
     * 区域 + 档 → 玻璃底 ARGB（Context 便利入口）。
     *
     * @param context 任意 Context；为 null 时返回 0
     * @param area    区域常量之一
     * @param mode    日夜档（未判定按日间）
     * @return ARGB 整数
     */
    public static int fillColor(Context context, int area, int mode) {
        if (context == null) {
            return 0;
        }
        return fillColorWithAlpha(context.getResources(), area, mode);
    }

    // ---------------- 区域判定 ----------------

    /**
     * 当前是不是夜间档。
     *
     * <p><b>与 {@link SoftGlassScheme#night(int)} 同一口径</b>（只有明确的 1 才算夜间，
     * 未判定与越界一律按日间）——这里单独写一份是为了让本类
     * <b>不 import SoftGlassScheme</b>，从而「玻璃值只有 GlassArea 一处」这条纪律
     * 在依赖图上也成立（SoftGlassScheme 不再持有玻璃角色）。
     *
     * @param mode 日夜档整数
     * @return true 表示夜间档
     */
    public static boolean night(int mode) {
        return mode == 1;
    }

    /**
     * 区域代号（{@link #MAIN} 等）的名字，供日志与单测用。
     *
     * @param area 区域常量之一
     * @return 区域名；未知区域返回 {@code "?"}
     */
    public static String nameOf(int area) {
        switch (area) {
            case MAIN:
                return "MAIN";
            case NAV:
                return "NAV";
            case TOP:
                return "TOP";
            case DOCK:
                return "DOCK";
            default:
                return "?";
        }
    }

    /** alpha 钳进 0~255。 */
    private static int clamp(int alpha, int max) {
        if (alpha < 0) {
            return 0;
        }
        int ceiling = max > 255 ? 255 : max;
        return alpha > ceiling ? ceiling : alpha;
    }
}
