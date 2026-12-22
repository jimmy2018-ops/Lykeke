package com.lykeke.launcher.ui;

import android.content.res.Resources;
import android.view.View;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.InkOnBackdrop;

/**
 *
 * <p><b>它接的是界面规范 §10.1 第 3 条</b>：「空态必须自带底——空态提示的
 * <b>字压自己的底</b>，两档都 ≥ 4.5:1」。
 *
 * （粗标题 / 人话原因 / 重扫出口）走的是<b>按档定色</b>——
 * 标题与按钮取 {@code sg_text_primary_*}（日间纯黑 / 夜间纯白），
 * 副行取 {@code sg_text_muted_*}（日间 {@code #4A4A4A} / 夜间 {@code #CCCCCC}）。
 * 而那张空态卡的底是 {@code sg_main_glass_*}（白 / 黑 <b>10%</b>，§7 的硬上限），
 * 压在一张<b>夜景照片</b>上。于是<b>日档那一行字是「深灰压深底」</b>：
 * 实测副行只有 <b>1.43:1</b>，标题只有 <b>2.78:1</b>（本轮判据
 * {@code 仓库校验闸门} 的读数），
 * 远低于 §10.1 第 3 条的 4.5:1 红线。
 *
 * <p><b>为什么「按档定色」在这里必然翻车</b>：按档定色等于假设
 * 「日间档的底一定是浅的」。而这一页的底是<b>玻璃</b>——玻璃要真透，
 * 底就只有 10%，字真正压着的是<b>壁纸</b>，而壁纸是用户自选图，明暗不可控。
 * <b>压在壁纸上的字只能按「底有多亮」选色，不能按档</b>。
 *
 * <p><b>本类做三件事</b>：
 * <ol>
 *   <li><b>给空态提示装上「那块玻璃面」</b>：底 + 液态玻璃三层 + 顶高光 + 发丝边，
 *       与桌面卡片<b>同一套材质</b>（{@link CardGlassBackdrop#plate}），
 *       并且<b>带上那块模糊壁纸底</b>（{@link BackdropLuminance#blurredBaseOf}）——
 *       与桌面卡片、Dock 胶囊完全同材同构；</li>
 *   <li><b>按实测面亮度挑墨色</b>：采样 → 合成面亮度 → {@link InkOnBackdrop}
 *       在纯黑 / 纯白里挑对比度高的那个（与桌面卡片主文字同一条链）；</li>
 *   <li><b>次文字够不着 4.5:1 就升级到主文字那一档</b>
 *       （与 {@code desktop/CardBackdropHost#applySecondaryFallback} 同一口径）。</li>
 * </ol>
 *
 * <p><b>层级怎么办</b>：升级之后次文字与主文字<b>同色</b>，
 * 层级改由<b>字号</b>表达（副行 16sp / 标题 24sp 粗体，§8.11.4 的规格不变）。
 * <b>层级靠字号表达，不靠褪色</b>——把颜色洗淡在深底上等于让那一行消失，
 * 那不是层级，是丢信息。
 *
 * <p><b>零新增色值</b>：两个候选墨色都由调用方从既有令牌取；
 * 玻璃那一族走 {@link GlassArea}（玻璃值的唯一入口）。
 * 本类不持有任何色值。
 *
 * <p><b>分层</b>：只 import {@code android.*} 与本包 / {@code daynight} 包的类，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
public final class EmptyStateInk {

    /**
     * 次文字那支本色够不着门槛时的<b>可读性底线</b>（WCAG 2.x AA 正文 4.5:1）。
     *
     * <p>与 {@code desktop/CardBackdropHost#SECONDARY_MIN_RATIO}、
     * {@code ui/BackdropLuminance#SECONDARY_MIN_RATIO} <b>同一个数</b>——
     * 「次文字够不着就升级」这条规矩在三处必须是同一个门槛，
     * 否则三处会各自漂移。
     */
    public static final double SECONDARY_MIN_RATIO = 4.5;

    private EmptyStateInk() {
        // 纯静态工具：不允许实例化。
    }

    /**
     * 给一个空态提示块装上<b>玻璃面</b>（底 + 液态玻璃三层 + 顶高光 + 1dp 发丝边）。
     *
     * <p><b>为什么空态提示要自己装</b>：它原本用一张 XML 的选择器 drawable
     * （{@code bg_music_library_empty_card_day}）——那是「底 + 发丝边 + 顶高光」
     * <b>三层</b>，既<b>没有那层模糊壁纸底</b>，也没有<b>边缘折射 / 高光 / 厚度</b>。
     * 于是它压着的是<b>锐利的夜景</b>（霓虹竖条一条条清清楚楚），
     * 而同屏的桌面卡片压的是<b>糊过的那块</b>——
     * 同样是「玻璃」，两者的底却不是同一种材质。
     *
     * <p><b>装上之后</b>：字真正压着的是「糊过的壁纸 + 10% 玻璃」，
     * 明暗变化被压平了；这与桌面卡片、Dock 胶囊<b>同材同构</b>。
     *
     * <p><b>为什么底厚不动</b>：底仍是 {@code sg_main_glass_*} 的 {@code 0x1A}——
     * §7 的硬上限（§7 alpha 上限表「曲库行底 / 空态卡」那一行明写「硬上限」），
     * 可读性由<b>墨色</b>负责，底厚由<b>规范</b>负责。
     *
     * <p><b>为什么内缩要补回去</b>：{@code View#setBackground} 会把该视图自己的
     * padding 换成 drawable 的（本项目的玻璃底没声明 padding，= 0）——
     * 空态卡那 24dp 内缩写在 XML 里（§8.11.4），一换底就被清零，
     * 卡里的字于是贴到卡边（早期迭代在「重扫」出口上踩过同一条，
     * 修法一样：换底与补内缩必须成对）。
     *
     * @param card  空态提示块；null 时什么都不做
     * @param night true 表示夜间档
     */
    public static void applyGlassSurface(View card, boolean night) {
        if (card == null) {
            return;
        }
        if (PagePanelStyle.hasPanelSize(card) && WallpaperBlur.current() != null) {
            BlurGlassPanel.applyFrostedBackground(card, night, false);
            return;
        }
        Resources res = card.getResources();
        int fill = GlassArea.fillOf(res, GlassArea.MAIN, night ? 1 : 0);
        // **先记住内缩**：setBackground 会把它清零（见上面那段）。
        int left = card.getPaddingLeft();
        int top = card.getPaddingTop();
        int right = card.getPaddingRight();
        int bottom = card.getPaddingBottom();
        card.setBackground(CardGlassBackdrop.plate(res, night, fill,
                BackdropLuminance.blurredBaseOf(card), GlassArea.MAIN));
        card.setPadding(left, top, right, bottom);
    }

    /**
     * 把一个空态提示块里的<b>主文字与次文字</b>一次刷好。
     *
     * <p><b>为什么几行字各按各的一段采</b>：这几行压的是<b>同一块玻璃</b>，
     * 但它们<b>各自占的那一段</b>不一样——说明行是 {@code match_parent} 宽的，
     * 而<b>字只有那么几个</b>。一张夜景壁纸上，同一行里左边是暗的街景、
     * 右边是被车灯照亮的橙色车；按整行采样，量到的是「整行压着什么」，
     * 不是「<b>这几个字</b>压着什么」。
     * §10.1 第 3 条那句话问的是后者，所以按各自那一段采。
     *
     * @param card        空态提示块（采样区域按它算）；null 时什么都不做
     * @param night       true 表示夜间档
     * @param primary     主文字视图（可空）
     * @param secondary   次文字视图（可空）
     */
    public static void applyInk(View card, boolean night, TextView primary, TextView secondary) {
        applyInk(card, night, primary, secondary, null);
    }

    /**
     * 把一个空态提示块里的<b>主文字与次文字</b>一次刷好，
     * 并把字底下<b>已经压着的那些层</b>一并算进去。
     *
     * 二级页整页那层（{@link GlassArea#MAIN}）底下<b>还有一层</b>——
     * 页面自己的玻璃底。<b>日间档每加一层白玻璃，合成面就抬亮一点</b>，
     * 只算卡自己那一层等于把这张面算暗了，挑出来的墨色于是偏亮。
     * 实测后果：曲库页空态卡那一行副行走的是本类这条链，
     * 而它只算了一层，漏了底下整页那层——实测只有 <b>4.25:1</b>，
     * 差一点点够不着 4.5 的红线。
     *
     * @param card        空态提示块（采样区域按它算）；null 时什么都不做
     * @param night       true 表示夜间档
     * @param primary     主文字视图（可空）
     * @param secondary   次文字视图（可空）
     * @param underAreas  字<b>底下</b>已经压着的玻璃区（<b>自下而上</b>）；
     *                    null 或空数组时只算卡自己那一层（与改前逐字等价）
     */
    public static void applyInk(View card, boolean night, TextView primary, TextView secondary,
                               int[] underAreas) {
        if (card == null) {
            return;
        }
        Resources res = card.getResources();
        if (BlurGlassPanel.hasFrostedBackground(card)) {
            int primaryInk = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, night ? 1 : 0);
            if (primary != null) {
                primary.setTextColor(primaryInk);
            }
            if (secondary != null) {
                int mutedInk = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_MUTED, night ? 1 : 0);
                secondary.setTextColor(BlurGlassPanel.contrastSafeColor(
                        card, secondary, night, mutedInk));
            }
            return;
        }
        int dark = res.getColor(R.color.sg_text_primary_day);
        int light = res.getColor(R.color.sg_text_primary_night);
        if (primary != null) {
            primary.setTextColor(primaryOnGlass(card, night, dark, light,
                    GlassArea.MAIN, primary, GlassArea.MAIN, underAreas));
        }
        if (secondary != null) {
            secondary.setTextColor(secondaryOnGlass(card, night,
                    res.getColor(R.color.sg_text_muted_day),
                    res.getColor(R.color.sg_text_muted_night),
                    dark, light, GlassArea.MAIN, secondary, GlassArea.MAIN, underAreas));
        }
    }

    /**
     * 给一个空态提示的主文字定墨色（按实测面亮度在纯黑 / 纯白里挑）。
     *
     * @param view     这块提示所在的视图（用来采样它压着的那块底）；null 时按 {@code night} 兜底
     * @param night    true 表示夜间档
     * @param darkInk  浅底候选（纯黑一支，由调用方从令牌取）
     * @param lightInk 深底候选（纯白一支，由调用方从令牌取）
     * @return 该用的那一支字色
     */
    public static int primaryOnGlass(View view, boolean night, int darkInk, int lightInk) {
        return primaryOnGlass(view, night, darkInk, lightInk, GlassArea.MAIN, null, GlassArea.MAIN);
    }

    /**
     * 给一个空态提示的主文字定墨色（按<b>该区那一档</b>的实测面亮度挑）。
     *
     * 合成面的亮度也就不同——<b>用 MAIN 那一档去算 NAV 区的面亮度会算错</b>，
     * 于是挑出来的字色可能在真实的那块面上不够读。
     *
     * @param view     这块提示所在的视图；null 时按 {@code night} 兜底
     * @param night    true 表示夜间档
     * @param darkInk  浅底候选（纯黑一支，由调用方从令牌取）
     * @param lightInk 深底候选（纯白一支，由调用方从令牌取）
     * @param area     玻璃区（{@link GlassArea#MAIN} 等）
     * @param ink      这一行文字（采样范围按它算）；null 时按整块面采
     * @param underArea 这一行字<b>底下</b>那一层的玻璃区（卡自身那一层）；
     *                  {@code area} 是它自己那一层。两者相同时传同一个值
     * @return 该用的那一支字色
     */
    public static int primaryOnGlass(View view, boolean night, int darkInk, int lightInk,
                                     int area, TextView ink, int underArea) {
        return primaryOnGlass(view, night, darkInk, lightInk, area, ink, underArea, null);
    }

    /**
     * 给一个空态提示的主文字定墨色（按实测面亮度挑），并把字<b>底下</b>
     * 已经压着的那些层一并算进去。
     *
     * @param view       这块提示所在的视图（用来采样它压着的那块底）；null 时按 {@code night} 兜底
     * @param night      true 表示夜间档
     * @param darkInk    浅底候选（纯黑一支，由调用方从令牌取）
     * @param lightInk   深底候选（纯白一支，由调用方从令牌取）
     * @param area       这一行字<b>自己</b>那一层的玻璃区
     * @param ink        这一行文字（采样范围按它算）；null 时按整块面采
     * @param underArea  这一行字<b>底下</b>那一层的玻璃区（卡自身那一层）
     * @param underAreas 字底下<b>更下头</b>已经压着的玻璃区（<b>自下而上</b>）；
     *                   null 或空数组时只算上面那两个
     * @return 该用的那一支字色
     */
    public static int primaryOnGlass(View view, boolean night, int darkInk, int lightInk,
                                     int area, TextView ink, int underArea, int[] underAreas) {
        double surface = surfaceOf(view, night, area, ink, underArea, underAreas);
        if (Double.isNaN(surface)) {
            // 采不到底（视频 / 动态壁纸、位图还没解码完）：**按「底是黑的」处理**，
            // 旧口径是「按档兜底」，可采不到的那一态恰恰是视频壁纸（没有静态位图），
            // 那一态的底要么是解出来的画面、要么是 `drawVideoBackdrop` 铺的深色兜底，
            // **两种都不是亮底**；日间档取深字压黑底只有 1.03:1。
            // 白字压纯黑底是 21:1，黑字压纯黑底是 1:1——「两种错法里选错得少的那一种」。
            // 与 `daynight/WallpaperInk`、`desktop/CardBackdropHost` 同源、同判据。
            return lightInk;
        }
        return InkOnBackdrop.inkFor(surface, darkInk, lightInk) == InkOnBackdrop.DARK
                ? darkInk : lightInk;
    }

    /**
     * 给一个空态提示的次文字定墨色：<b>本色够不着底线就升级到主文字那一档</b>。
     *
     * @param view         同 {@link #primaryOnGlass}
     * @param night        同 {@link #primaryOnGlass}
     * @param mutedDark    次文字档的浅底候选（日间那一支）
     * @param mutedLight   次文字档的深底候选（夜间那一支）
     * @param primaryDark  主文字档的浅底候选（升级时用它）
     * @param primaryLight 主文字档的深底候选（升级时用它）
     * @param area         玻璃区
     * @param ink          这一行文字（采样范围按它算）；null 时按整块面采
     * @param underArea    底下那一层的玻璃区
     * @return 该用的那一支次文字色
     */
    public static int secondaryOnGlass(View view, boolean night, int mutedDark, int mutedLight,
                                       int primaryDark, int primaryLight, int area, TextView ink,
                                       int underArea) {
        return secondaryOnGlass(view, night, mutedDark, mutedLight, primaryDark, primaryLight,
                area, ink, underArea, null);
    }

    /**
     * 给一个空态提示的次文字定墨色（本色够不着底线就升级到主文字那一档），
     * 并把字<b>底下</b>已经压着的那些层一并算进去。
     *
     * @param view         同 {@link #primaryOnGlass}
     * @param night        同 {@link #primaryOnGlass}
     * @param mutedDark    次文字档的浅底候选（日间那一支）
     * @param mutedLight   次文字档的深底候选（夜间那一支）
     * @param primaryDark  主文字档的浅底候选（升级时用它）
     * @param primaryLight 主文字档的深底候选（升级时用它）
     * @param area         玻璃区
     * @param ink          这一行文字（采样范围按它算）；null 时按整块面采
     * @param underArea    底下那一层的玻璃区
     * @param underAreas   更下头已经压着的玻璃区（<b>自下而上</b>）；null 或空数组时只算上面那两个
     * @return 该用的那一支次文字色
     */
    public static int secondaryOnGlass(View view, boolean night, int mutedDark, int mutedLight,
                                       int primaryDark, int primaryLight, int area, TextView ink,
                                       int underArea, int[] underAreas) {
        double surface = surfaceOf(view, night, area, ink, underArea, underAreas);
        if (Double.isNaN(surface)) {
            // 采不到底：按「底是黑的」处理，取浅字那一支（见 primaryOnGlass 那一段的说明）。
            int muted = InkOnBackdrop.inkFor(0.0, mutedDark, mutedLight) == InkOnBackdrop.DARK
                    ? mutedDark : mutedLight;
            double ratio = InkOnBackdrop.contrastRatio(
                    InkOnBackdrop.relativeLuminance(muted), 0.0);
            if (ratio >= SECONDARY_MIN_RATIO) {
                return muted;
            }
            // 本色够不着：升级到主文字那一档（纯黑 / 纯白里更清楚的那个）
            return InkOnBackdrop.inkFor(0.0, primaryDark, primaryLight) == InkOnBackdrop.DARK
                    ? primaryDark : primaryLight;
        }
        int chosen = InkOnBackdrop.inkFor(surface, mutedDark, mutedLight) == InkOnBackdrop.DARK
                ? mutedDark : mutedLight;
        double ratio = InkOnBackdrop.contrastRatio(
                InkOnBackdrop.relativeLuminance(chosen), surface);
        if (ratio >= SECONDARY_MIN_RATIO) {
            return chosen;
        }
        // 本色够不着：升级到主文字那一档（纯黑 / 纯白里更清楚的那个）
        return InkOnBackdrop.inkFor(surface, primaryDark, primaryLight) == InkOnBackdrop.DARK
                ? primaryDark : primaryLight;
    }

    /**
     * 这一块玻璃面的实测相对亮度（采不到时为 {@link Double#NaN}）。
     *
     * 全工程有<b>三个</b>「这块壁纸有多亮」的口径，本轮在曲库页空态卡上
     * （一张<b>夜景街景</b>壁纸）把三个都算了，逐行与<b>像素实测</b>对照：
     * <table border="1">
     *   <caption>三个口径在六行上的挑色结果（对照像素实测）</caption>
     *   <tr><th>口径</th><th>出处</th><th>六行里挑对的行数</th></tr>
     *   <tr><td><b>均值</b></td><td>{@code ui/BackdropLuminance#meanOf}</td>
     *       <td><b>6 / 6</b></td></tr>
     *   <tr><td>较亮那一段</td><td>{@code ui/BackdropLuminance#of}</td>
     *       <td>5 / 6（夜间档那枚重扫出口挑成黑字，压上去只有 1.41:1）</td></tr>
     *   <tr><td>均值 − 2σ</td>
     *       <td>{@code desktop/CardBackdropHost#worstCaseLuminance}</td>
     *       <td>4 / 6（同一枚出口两档都挑反）</td></tr>
     * </table>
     * <p><b>为什么「较亮那一段」与「均值 − 2σ」都不适合这里</b>：
     * 前者回答「这行字整体压着什么」，后者回答「<b>卡片底</b>最不利的位置有多暗」
     * （卡片底可以厚到 51%，那才是要担心最坏点的地方）。
     * 而空态卡的底被 §7 钉死在 10%，<b>底几乎透出壁纸</b>——
     * 此时字的可读性由「<b>这几个字底下那块 wallpaper</b>有多亮」决定，
     * 那正是<b>均值</b>回答的问题。
     *
     * <p><b>为什么底厚不同要分别合成</b>：字底下可能压着<b>两层</b>玻璃——
     * 卡片自己那一层（MAIN）与它上面那枚按钮自己那一层（NAV）。
     * 两层的 alpha 不同，合成后的面亮度也不同，
     * 所以要<b>按顺序各合成一次</b>（{@link DayNightSurface#surfaceLuminance}）。
     *
     * @param view      玻璃面所在的视图
     * @param night     true 表示夜间档
     * @param area      这一行字<b>自己</b>那一层的玻璃区
     * @param ink       这一行文字（采样范围按它算）；null 时按整块面采
     * @param underArea 这一行字<b>底下</b>那一层的玻璃区
     * @return 面相对亮度（0~1）；采不到时为 {@link Double#NaN}
     */
    private static double surfaceOf(View view, boolean night, int area, TextView ink, int underArea) {
        return surfaceOf(view, night, area, ink, underArea, null);
    }

    /**
     * 这一块玻璃面的实测相对亮度（含字底下<b>更下头</b>已经压着的那些层）。
     *
     * @param view       玻璃面所在的视图
     * @param night      true 表示夜间档
     * @param area       这一行字<b>自己</b>那一层的玻璃区
     * @param ink        这一行文字（采样范围按它算）；null 时按整块面采
     * @param underArea  这一行字<b>底下</b>那一层的玻璃区
     * @param underAreas 更下头已经压着的玻璃区（<b>自下而上</b>）；null 或空数组时只算上面两个
     * @return 面相对亮度（0~1）；采不到时为 {@link Double#NaN}
     */
    private static double surfaceOf(View view, boolean night, int area, TextView ink,
                                    int underArea, int[] underAreas) {
        if (view == null) {
            return Double.NaN;
        }
        // 采样矩形由 {@link GlassTextInk#textRectOf} 出（按 gravity 对齐到字形），
        // 合成由 {@link BackdropLuminance#stackedSurfaceOf} 出。
        // 本方法只负责把「层」从玻璃区换算成 ARGB。
        int layerCount = 1 + (underAreas == null ? 0 : underAreas.length)
                + (area == underArea ? 0 : 1);
        int[] layers = new int[layerCount];
        int index = 0;
        if (underAreas != null) {
            for (int i = 0; i < underAreas.length; i++) {
                layers[index++] = GlassArea.fillOf(view.getResources(), underAreas[i],
                        night ? 1 : 0);
            }
        }
        layers[index++] = GlassArea.fillOf(view.getResources(), underArea, night ? 1 : 0);
        if (area != underArea) {
            layers[index] = GlassArea.fillOf(view.getResources(), area, night ? 1 : 0);
        }
        return BackdropLuminance.stackedSurfaceOf(view, layers, GlassTextInk.textRectOf(ink));
    }
}
