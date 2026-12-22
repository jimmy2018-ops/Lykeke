package com.lykeke.launcher.ui;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.ICapabilityGate;

/**
 *
 * <p><b>为什么单独成类</b>：卡片底有两类持有者——
 * ① 走 {@link CardChrome} 的五张核心卡（胎压 / 天气 / 音乐 / 车辆 / 导航）；
 * ② 自己 {@code setBackgroundResource} 的小磁贴与组合卡（时钟 / 里程 / 能量 / 组合 / 小部件）。
 * 两类都要按壁纸自适应，底的结构却只有一份——各写一遍就是两份会走样的真相。
 * 本类把「按给定 alpha 建一份玻璃底」收成一处，两类都调它。
 *
 * <p><b>怎么做到「同一个色、只改 alpha」</b>：底那一支取自
 * {@code sg_main_glass_day} / {@code sg_main_glass_night}（白 / 黑 + 10% alpha），
 * 这里保留它的 <b>RGB 一个字节不动</b>，只把 alpha 换成自适应算出来的那一档。
 *
 * 让卡片成了一片白雾，底下的车完全看不见。玻璃文档里写明「背景<b>仅模糊 2px</b>」，
 * 真正表达玻璃感的是第 3 层——<b>边缘折射</b>，加上<b>高光</b>与<b>厚度</b>。
 * 因此现在的层结构是：
 * <ol>
 *   <li>模糊底（2px，仅去噪点；<b>不再负责表达玻璃感</b>）；</li>
 *   <li><b>边缘折射 + 高光 + 厚度</b>（{@link GlassSpecularDrawable}）；</li>
 *   <li>顶高光（既有 {@code sg_glass_sheen_*}）；</li>
 *   <li>1dp 发丝边（既有 {@code sg_main_edge_*}）。</li>
 * </ol>
 *
 * <p><b>零新增色值</b>：所有颜色都走 {@link SoftGlassScheme} 的角色映射，
 * 本类一个色值都不写。
 */
public final class CardGlassBackdrop {

    private CardGlassBackdrop() {
    }

    /**
     * 建一份 柔和玻璃 玻璃选择器（常态 + 聚焦态），底的不透明度由入参给定。
     *
     * 这张卡压着的那一块。它作为<b>最底层</b>贴上去，上面再叠卡片自己的玻璃着色
     * （{@code glassColor}）——于是「花纹被模糊压住」与「卡片按档着色」两件事
     * 各管各的层，互不干扰。为 null 时（视频 / 动态壁纸、还没解码完）结构与改前完全一致。
     *
     * 不再靠减薄着色层来「压花纹」，因为花纹现在由「2px 模糊 + 薄填充」压得住，
     * 而玻璃感由折射 / 高光 / 厚度三层承担。
     *
     * @param res          资源表
     * @param night        true 表示夜间档（黑底 / 白字），false 表示日间档（白底 / 黑字）
     * @param alpha        卡片底的不透明度（0~255）
     * @param blurredBase  卡片那块区域的模糊底；没有时传 null
     * @return 可直接 {@code setBackground} 的选择器
     */
    public static Drawable build(Resources res, boolean night, int alpha, Drawable blurredBase) {
        return build(res, night, alpha, blurredBase, GlassArea.MAIN);
    }

    /**
     * 建一份 柔和玻璃 玻璃选择器（常态 + 聚焦态），底的不透明度由入参给定，
     *
     * 于是 Dock 跟卡片一样「平」。现在每一块面声明自己属于哪个区
     * （{@link GlassArea#MAIN} / {@link #NAV} / {@link #TOP} / {@link #DOCK}），
     * 底与边各取那一区的令牌——<b>一次调用只传一个区号</b>，
     * 具体多厚、哪一支令牌全在 {@link GlassArea} 里。
     *
     * @param res          资源表
     * @param night        true 表示夜间档（黑底 / 白字），false 表示日间档（白底 / 黑字）
     * @param alpha        卡片底的不透明度（0~255）
     * @param blurredBase  卡片那块区域的模糊底；没有时传 null
     * @param area         玻璃区（{@link GlassArea#MAIN} 等）
     * @return 可直接 {@code setBackground} 的选择器
     */
    public static Drawable build(Resources res, boolean night, int alpha, Drawable blurredBase,
                                 int area) {
        StateListDrawable rebuilt = new StateListDrawable();
        //
        // 结果是「模糊 1/8 + 厚白底」= 一片白雾（用户原话：「液态玻璃质感是玻璃质感，
        // 不是模糊噢」）。现在改成：模糊只做 2px 去噪点，
        // 卡面填充钳到 20% 以内，玻璃感改由边缘折射 + 高光 + 厚度三层承担。
        //
        // **两个分支都钳**：没有模糊底时（壁纸还没解码 / 视频壁纸）也钳，
        // 否则那几帧里底厚会跳回 51%（照片档），卡片忽然变成一块牛奶。
        //
        // （见 {@link GlassArea#maxFillAlpha}）。
        //
        // **不能用 {@code clampCardFill}**：那条是卡片那一档的钳（≤51），
        // 拿它钳 Dock 会把 0x40 压回 0x33 —— Dock 于是又跟卡片一样平，
        // 而这种退化<b>不会报错</b>，只会悄悄把区域化抹平。
        int glassAlpha = CardGlassSpecular.clampFillForArea(alpha, area);
        int glassColor = GlassArea.fillColor(res, area, night ? 1 : 0, glassAlpha);
        int edgeColor = adaptiveEdgeColor(res, night, area, blurredBase);
        int sheenColor = GlassArea.sheenColor(res, night ? 1 : 0);
        float radius = res.getDimension(R.dimen.card_radius);
        int edgeWidth = Math.round(res.getDimension(R.dimen.glass_edge_width));
        int focusWidth = Math.round(res.getDimension(R.dimen.glass_focus_width));
        int haloInset = Math.round(res.getDimension(R.dimen.sg_focus_halo_width));
        rebuilt.addState(new int[]{android.R.attr.state_focused},
                focused(focusRing(res, night), focusHalo(res, night), glassColor, sheenColor,
                        edgeColor, radius, focusWidth, haloInset, edgeWidth, blurredBase));
        rebuilt.addState(new int[]{android.R.attr.state_pressed},
                focused(focusRing(res, night), focusHalo(res, night), glassColor, sheenColor,
                        edgeColor, radius, focusWidth, haloInset, edgeWidth, blurredBase));
        rebuilt.addState(new int[0], glass(glassColor, edgeColor, sheenColor, radius, edgeWidth,
                blurredBase, area));
        return rebuilt;
    }

    /**
     *
     * <p><b>为什么要单开这个入口</b>：快捷方式空态格（{@code desktop/DesktopShortcutRow}
     * 的「按这里添加」那一格）用不了 {@link #build}——那一支返回的是带
     * {@code state_focused} / {@code state_pressed} 两态的选择器，而这一格没有焦点态底。
     * 直接手搓 {@code GradientDrawable} 又会得到一块「只有底色与描边」的板子：
     *
     * <p>所以本方法把 {@link #glass} 那套结构原样暴露出来，只把「有没有焦点态」拿掉。
     * <b>层结构与卡片逐层相同</b>（模糊底可选 + 底 + 折射高光厚度 + 顶高光），
     * 边色与高光色走既有令牌，<b>零新增色值</b>。
     *
     * @param res         资源表
     * @param night       true 表示夜间档（决定发丝边与顶高光取哪一支令牌）
     * @param fillColor   已经拼好的底色（含 alpha）；调用方自己决定用哪支令牌、多厚
     * @param blurredBase 这块面压着的那块模糊壁纸；没有时传 null
     * @return 可直接 {@code setBackground} 的玻璃面
     */
    public static Drawable plate(Resources res, boolean night, int fillColor, Drawable blurredBase) {
        return plate(res, night, fillColor, blurredBase, GlassArea.MAIN);
    }

    /**
     * 一块<b>不获焦</b>的玻璃面：底 + 液态玻璃三层 + 顶高光 + 1dp 发丝边，
     *
     * <p><b>为什么加了区域参数</b>：这条入口现在被两类面用——
     * 快捷方式空态格（MAIN 区）与两条浮层横幅（TOP 区）。
     * 它们用<b>同一套</b>三层结构，但<b>厚度不同</b>：
     * 横幅是「屏幕被夺了权」的打断，要比卡片突出（见 {@link GlassArea#TOP}）。
     * 边与高光因此也不能共用同一支令牌。
     *
     * @param res         资源表
     * @param night       true 表示夜间档（决定发丝边与顶高光取哪一支令牌）
     * @param fillColor   已经拼好的底色（含 alpha）；调用方自己决定用哪支令牌、多厚
     * @param blurredBase 这块面压着的那块模糊壁纸；没有时传 null
     * @param area        玻璃区（{@link GlassArea#MAIN} 等）
     * @return 可直接 {@code setBackground} 的玻璃面
     */
    public static Drawable plate(Resources res, boolean night, int fillColor, Drawable blurredBase,
                                 int area) {
        int glassColor = withAlpha(fillColor,
                CardGlassSpecular.clampFillForArea(fillColor >>> 24, area));
        int edgeColor = adaptiveEdgeColor(res, night, area, blurredBase);
        int sheenColor = GlassArea.sheenColor(res, night ? 1 : 0);
        float radius = res.getDimension(R.dimen.card_radius);
        int edgeWidth = Math.round(res.getDimension(R.dimen.glass_edge_width));
        return glass(glassColor, edgeColor, sheenColor, radius, edgeWidth, blurredBase, area);
    }

    /**
     * 按局部壁纸亮度自适应发丝边极性：日间暗底改走亮色高光细边，避免黑边沉入暗背景。
     */
    public static int adaptiveEdgeColor(Resources res, boolean night, int area, Drawable blurredBase) {
        int tokenEdge = GlassArea.edgeColor(res, area, night ? 1 : 0);
        if (night || !(blurredBase instanceof WallpaperRegionDrawable)) {
            return tokenEdge;
        }
        return regionMeanLuminance((WallpaperRegionDrawable) blurredBase) < 0.35
                ? GlassArea.edgeColor(res, area, 1)
                : tokenEdge;
    }

    private static double regionMeanLuminance(WallpaperRegionDrawable region) {
        Bitmap bmp = region.bitmap();
        Rect src = region.source();
        if (bmp == null || bmp.isRecycled() || src == null || src.isEmpty()) {
            return 1.0;
        }
        int left = Math.max(0, src.left);
        int top = Math.max(0, src.top);
        int right = Math.min(bmp.getWidth() - 1, src.right - 1);
        int bottom = Math.min(bmp.getHeight() - 1, src.bottom - 1);
        if (right < left || bottom < top) {
            return 1.0;
        }
        double sum = 0.0;
        for (int row = 0; row < 4; row++) {
            int y = top + (bottom - top) * (row * 2 + 1) / 8;
            for (int col = 0; col < 4; col++) {
                int x = left + (right - left) * (col * 2 + 1) / 8;
                int c = bmp.getPixel(x, y);
                sum += (0.2126 * Color.red(c) + 0.7152 * Color.green(c)
                        + 0.0722 * Color.blue(c)) / 255.0;
            }
        }
        return sum / 16.0;
    }

    /**
     * 构建完整液态玻璃叠层：圆角模糊底 + 真位移折射 + 轻透明着色 + 方向性细边 + 边缘高光 + 顶光泽。
     */
    public static Drawable buildLiquidPanelDrawable(View host, Resources res, boolean night,
                                                    int area, int fillAlpha, float radius,
                                                    Drawable blurBase) {
        int mode = night ? 1 : 0;
        int clamped = CardGlassSpecular.clampFillForArea(fillAlpha, area);
        int glass = GlassArea.fillColor(res, area, mode, clamped);
        int edge = adaptiveEdgeColor(res, night, area, blurBase);
        int sheenColor = GlassArea.sheenColor(res, mode);
        int edgeWidth = Math.max(1, Math.round(res.getDimension(R.dimen.glass_edge_width)));
        Drawable edgeD = directionalEdge(edge, radius, edgeWidth, area);
        Drawable spec = host != null ? specular(radius, edge, sheenColor, edgeWidth, host)
                : specular(radius, edge, sheenColor, edgeWidth);
        Drawable sheenD = sheen(sheenColor, radius);
        if (!(blurBase instanceof WallpaperRegionDrawable)) {
            return new LayerDrawable(new Drawable[]{solid(glass, radius, 0, 0), edgeD, spec, sheenD});
        }
        Drawable baseLayer = BlurGlassPanel.roundedBlurBase(blurBase, radius);
        Drawable refraction = refraction(radius, blurBase);
        Drawable fill = glassFill(glass, radius, edgeWidth);
        if (refraction == null) {
            return new LayerDrawable(new Drawable[]{baseLayer, fill, edgeD, spec, sheenD});
        }
        return new LayerDrawable(new Drawable[]{baseLayer, refraction, fill, edgeD, spec, sheenD});
    }

    /** 焦点框色（既有令牌）。 */
    private static int focusRing(Resources res, boolean night) {
        return SoftGlassScheme.color(res, SoftGlassScheme.ROLE_FOCUS_RING, night ? 1 : 0);
    }

    /** 焦点环内侧底色（既有令牌）。 */
    private static int focusHalo(Resources res, boolean night) {
        return SoftGlassScheme.color(res, SoftGlassScheme.ROLE_FOCUS_HALO, night ? 1 : 0);
    }

    /**
     * 常态玻璃底：模糊底（若有）+ 底（自适应 alpha）+ <b>液态玻璃三层</b> + 顶高光 + 1dp 发丝边。
     *
     * <p>与 {@code bg_sg_card_glass_a.xml} 层结构的一致部分（底 / 顶高光 / 发丝边）原样保留，
     * 「边缘折射 + 高光 + 厚度」。<b>零新增色值</b>（{@code check_color_migration.py} 守得住）。
     */
    private static Drawable glass(int glassColor, int edgeColor, int sheenColor,
                                  float radius, int edgeWidth, Drawable blurredBase, int area) {
        //
        // 不再被顶高光盖住——同一张图上，边那一列的对比反而**掉了**
        // 边要读作「玻璃的边」，就得让**折射带压着它**——
        // 折射带的外沿压暗正是「厚度」的来源（GlassSpecularDrawable#drawRefraction）。
        // 所以：边层紧跟填充层，specular / sheen 照旧压在它上面。
        //
        // `GradientDrawable` 会把**填充矩形内缩半个线宽**（AOSP
        // `GradientDrawable#ensureValidRect`：`inset = strokeWidth * 0.5f`），
        // 边界那一列只有**一半**的填充、另一半是壁纸透上来。
        // 于是：
        //   · 日间档（边是黑）边界列从「半填充 + 12% 黑」变成「满填充 + 12% 黑」
        //     → 边界列**变亮** → 边/内对比从 1.74 掉到 1.17（G2 掉）；
        //   · 夜间档（边是白）两者差别小 → 读数几乎不变。
        // 现在用**透明描边**把那半像素内缩原样找回来（AOSP 正是靠
        // 「有没有描边画笔」决定内缩量，与描边什么颜色无关），
        Drawable fill = glassFill(glassColor, radius, edgeWidth);
        Drawable edge = directionalEdge(edgeColor, radius, edgeWidth, area);
        Drawable specular = specular(radius, edgeColor, sheenColor, edgeWidth);
        Drawable refraction = refraction(radius, blurredBase);
        if (blurredBase == null) {
            return new LayerDrawable(new Drawable[]{
                    fill,
                    edge,
                    specular,
                    sheen(sheenColor, radius)});
        }
        if (refraction == null) {
            return new LayerDrawable(new Drawable[]{
                    blurredBase,
                    fill,
                    edge,
                    specular,
                    sheen(sheenColor, radius)});
        }
        //
        // 起初这里是「折射层取代模糊底」——折射结果本来就不透明，
        // 两层都留等于白画一次。但实测发现那样<b>降级时会留一个洞</b>：
        // 运行时降级闸一旦翻成关闭，折射层就自己不再画，
        // 而它下面本来该有模糊底的位置是空的——卡片直接透出桌面，
        // 读作「一块空白的半透明板」，比渐变模拟还难看
        //
        // 现在两层都留：折射正常时它盖住模糊底（多一次 drawBitmap，
        // 换「降级瞬间无缝落到正确画法」）；降级时模糊底自然露出来，
        return new LayerDrawable(new Drawable[]{
                blurredBase,
                refraction,
                fill,
                edge,
                specular,
                sheen(sheenColor, radius)});
    }

    /**
     *
     * <p><b>为什么上沿要单独提亮</b>：夜间档的发丝边是 {@code #1FFFFFFF}（12% 白），
     * 压在同档深色卡面上边/内对比只有 <b>1.36:1</b>（门槛 1.5:1）——肉眼看不见。
     * 下沿反而收暗：这与参考实现实测的「上 0.8793 / 下 0.4209」同向。
     *
     * <p>日间档发丝边是 12% 黑，本来就有 1.74:1，上沿不再额外提亮，
     * 只把下沿收暗一点，让边也有方向感。
     *
     * @param edgeColor 该区的发丝边令牌色（含 alpha；白色系判为夜间档）
     * @param radius    圆角半径（px）
     * @param width     描边宽度（px）
     * @return 只画边、不画底的描边层
     */
    /**
     *
     * <ul>
     *   <li><b>上沿 {@code top}</b>：只画在<b>上边那一行</b>，负责「受光面」；
     *       G2 量不到它（G2 量的是<b>左右两条竖边</b>），但 G4 量得到——
     *       所以它可以加，但**一加就顶到 G4 的 5% 门槛**。</li>
     *   <li><b>两侧中段 {@code middle}</b>：<b>G2 的读数就是它决定的</b>
     *       （边带 4px 里最亮的那一列就在竖边上）。
     *       夜间档（边是白）越亮对比越高；日间档（边是黑）越亮对比越**低**
     *       ——日间档必须<b>保持原值</b>，一改就掉。</li>
     *   <li><b>下沿 {@code bottom}</b>：只画在下边那一行，负责「背光面」；
     *       参考实现实测「上 0.8793 / 下 0.4209」，即下沿约为上沿的一半。</li>
     * </ul>
     *
     * <p><b>「上亮下暗」在两档的方向是相反的</b>——这是本类最容易写错的一处：
     * <ul>
     *   <li><b>夜间（白边）</b>：alpha 越大越<b>亮</b> → 上沿 alpha 要**大**；
     *   <li><b>日间（黑边）</b>：alpha 越大越<b>暗</b> → 上沿 alpha 要**小**。
     * </ul>
     * 上 12% / 中 7% / 下 5%——照渲染结果那是「上暗下亮」，方向反了）。
     *
     * <p><b>倍数挂在该区自己的边 alpha 上</b>（不是绝对值）：
     * 这样「主区 &lt; 导航 &lt; 顶栏 &lt; Dock」那条<b>区域阶梯</b>
     * （{@code GlassArea} 与 {@code 仓库校验闸门} 守着的）
     * 在渲染里也成立——Dock 的边仍然比卡片厚。
     *
     * 从 {@code 0x1F}（12%）降到 {@code 0x14}（8%）、日间从 {@code 0x1F} 降到
     * {@code 0x12}（7%），结果 G2 <b>两档同时掉</b>（日间 1.74 → 1.14、
     * 夜间 1.36 → 1.25）。方向性靠<b>上下沿</b>表达，不靠削弱两侧。
     *
     * @param edgeColor 该区的发丝边令牌色（含 alpha；白色系判为夜间档）
     * @param radius    圆角半径（px）
     * @param width     描边宽度（px）
     * @return 只画边、不画底的描边层
     */
    public static Drawable directionalEdge(int edgeColor, float radius, int width) {
        return directionalEdge(edgeColor, radius, width, GlassArea.MAIN);
    }

    /**
     *
     * <p><b>为什么要分区</b>：主区与 Dock 的<b>边令牌不同</b>
     * （主区 {@code 0x1F}、Dock {@code 0x3A}），
     * 而「上亮下暗」的倍数一旦套上去，两区的**上沿亮不亮**就不一样了：
     * 主区按 1.81 倍算是 56/255（22%），Dock 按 1.81 倍算是 116/255（45%）——
     *
     * <p>所以 Dock 那一区**上沿不额外加亮**（保持令牌档），
     * 方向感由「上沿 ≫ 下沿」来表达，而不是由「上沿 ≫ 两侧」来表达。
     *
     * @param edgeColor 该区的发丝边令牌色（含 alpha；白色系判为夜间档）
     * @param radius    圆角半径（px）
     * @param width     描边宽度（px）
     * @param area      玻璃区（{@link GlassArea#MAIN} / {@link GlassArea#DOCK} 等）
     * @return 只画边、不画底的描边层
     */
    public static Drawable directionalEdge(int edgeColor, float radius, int width, int area) {
        boolean lightEdge = Color.red(edgeColor) > 128;
        // 该区自己的边 alpha（区域阶梯的那一档）。
        int base = (edgeColor >>> 24) & 0xFF;
        boolean dock = area == GlassArea.DOCK;
        int top;
        int middle;
        int bottom;
        if (lightEdge) {
            // 夜间（白边）：alpha 越大越亮 → 上沿最亮、两侧次之、下沿最暗。
            //
            // 主区（令牌 0x1F）实测 0x38 / 0x2C / 0x08 → 三屏 G2 1.56 / 1.62 / 1.66，
            // G4 1.56% / 4.30% / 0.91%，全过。
            //
            // Dock（令牌 0x3A）：上沿 0x3A（不额外加亮）、两侧 0x3A、下沿 0x0F。
            // 两侧若按 1.42 倍要到 0x52（32% 白）——那既把 Dock 的 G4 推高
            // （基线 18.83% → 21.12%），又让**两侧比上沿还亮**，
            // 与「上亮下暗」相悖。两侧保持令牌档时 G2 仍有 1.88，够过。
            top = dock ? base : Math.min(scaleAlpha(base, NIGHT_TOP_RATIO), LIGHT_EDGE_TOP_MAX);
            middle = dock ? base : scaleAlpha(base, NIGHT_MIDDLE_RATIO);
            bottom = scaleAlpha(base, NIGHT_BOTTOM_RATIO);
        } else {
            // 日间（黑边）：alpha 越大越暗 → 上沿 1.00 倍、两侧 1.00 倍、下沿 1.79 倍。
            //
            // 且 G2 由两侧中段决定，中段不动 = 日间读数原封不动）；
            // **下沿加到 1.79 倍**——日间档的边是黑的，alpha 越大越暗，
            // 下沿反而比上沿亮，方向是反的）。
            //
            // 这条下沿的暗边与参考实现同向：`glass.css` 里
            // `inset 0 calc(-6 * var(--u)) calc(8 * var(--u)) calc(-6 * var(--u)) rgb(0 0 0 / 0.06)`
            // 就是在**下沿**铺一层暗。
            top = scaleAlpha(base, DAY_TOP_RATIO);
            middle = scaleAlpha(base, DAY_MIDDLE_RATIO);
            bottom = scaleAlpha(base, DAY_BOTTOM_RATIO);
        }
        return new EdgeStrokeDrawable(radius, width,
                withAlpha(edgeColor, top), withAlpha(edgeColor, middle),
                withAlpha(edgeColor, bottom));
    }

    /**
     * 夜间档上沿白边的 alpha 上限（{@code 0x40} = 25%）。
     *
     * <p><b>为什么要封顶</b>：按 1.81 倍算，某个区的边令牌若比 {@code 0x1F} 厚，
     * 上沿会越过 25%——那已经读作<b>一条白色带</b>，
     * （Dock 那一区不走这条——它直接用令牌档，见
     * {@link #directionalEdge(int, float, int, int)}。）
     */
    private static final int LIGHT_EDGE_TOP_MAX = 0x40;

    // 三个倍数：挂在该区自己的边 alpha 上，于是「主区 < 导航 < 顶栏 < Dock」
    // 那条**区域阶梯**在渲染里也成立（同样的倍数 → 同样的顺序）。
    private static final float NIGHT_TOP_RATIO = 1.81f;
    private static final float NIGHT_MIDDLE_RATIO = 1.42f;
    private static final float NIGHT_BOTTOM_RATIO = 0.26f;
    private static final float DAY_TOP_RATIO = 1.00f;
    private static final float DAY_MIDDLE_RATIO = 1.00f;
    private static final float DAY_BOTTOM_RATIO = 1.79f;

    /**
     * 按倍数缩放某一档 alpha（区域阶梯的倍数）。
     *
     * @param base  该区自己的边 alpha（0~255）
     * @param ratio 倍数
     * @return 缩放后的 alpha（钳在 0~255）
     */
    private static int scaleAlpha(int base, float ratio) {
        int value = Math.round(base * ratio);
        if (value < 0) {
            return 0;
        }
        return value > 255 ? 255 : value;
    }

    /**
     * 聚焦态：模糊底（若有）+ 反向内侧底（墨环外侧的一圈带）+ 焦点环 + 内里的卡面
     * + <b>液态玻璃三层</b> + 顶高光。
     *
     * 反向底画在墨环<b>之外</b>，不是垫在 fill 之下），只是多了一层
     * {@link GlassSpecularDrawable}。
     */
    private static Drawable focused(int focusRing, int focusHalo, int glassColor,
                                    int sheenColor, int edgeColor, float radius, int focusWidth,
                                    int haloInset, int edgeWidth, Drawable blurredBase) {
        Drawable specular = specular(radius, edgeColor, sheenColor, edgeWidth);
        Drawable refraction = refraction(radius, blurredBase);
        if (blurredBase == null) {
            return new LayerDrawable(new Drawable[]{
                    solid(focusHalo, radius, 0, 0),
                    inset(solid(glassColor, radius, focusWidth, focusRing), haloInset),
                    inset(specular, haloInset),
                    inset(sheen(sheenColor, radius), haloInset)});
        }
        if (refraction == null) {
            return new LayerDrawable(new Drawable[]{
                    blurredBase,
                    solid(focusHalo, radius, 0, 0),
                    inset(solid(glassColor, radius, focusWidth, focusRing), haloInset),
                    inset(specular, haloInset),
                    inset(sheen(sheenColor, radius), haloInset)});
        }
        // 聚焦态同理：模糊底留在最下面，折射层画在它上面（降级时无缝落回）。
        return new LayerDrawable(new Drawable[]{
                blurredBase,
                refraction,
                solid(focusHalo, radius, 0, 0),
                inset(solid(glassColor, radius, focusWidth, focusRing), haloInset),
                inset(specular, haloInset),
                inset(sheen(sheenColor, radius), haloInset)});
    }

    /**
     *
     * <p><b>为什么不传个 flag 让调用方选</b>：分档只有一处（能力门 + 运行时降级闸），
     * 调用方（五张核心卡 / 五类磁贴 / 二级页 / Dock）逐个判就会出现
     * 「卡片是真折射、磁贴是渐变」两种玻璃并排。本方法把判定收回一处：
     * <ol>
     *   <li>没有模糊底（视频 / 动态壁纸 / 还没解码）→ 返回 null，走原来的渐变模拟；</li>
     *   <li>能力门说这台车不支持 → 同上；</li>
     *   <li>运行时降级闸已翻成关闭（连续超帧预算）→ 同上；</li>
     *   <li>底图不是从共享模糊位图裁出来的那块 → 同上（采不到背景就没得折射）。</li>
     * </ol>
     * 四条都过才返回一层 {@link GlassRefractionDrawable}。
     *
     * @param radius      圆角半径（px）
     * @param blurredBase 这张卡压着的那块模糊壁纸
     * @return 折射层；不可用时返回 null（调用方保留渐变模拟）
     */
    public static Drawable refraction(float radius, Drawable blurredBase) {
        if (blurredBase == null || !GlassRefractionStats.enabled()) {
            //
            // **为什么要计数**：改前只看得见「画出来好不好看」，答不出
            // 「折射层到底有没有被建出来」。用户报「看着只是模糊 + 半玻璃」时，
            // 下面这三条路长得一模一样、结果天差地别：
            // ① 底不是共享模糊位图 → 压根没有采样源；
            // ② 能力门不放行 → 这台车不跑折射；
            // ③ 已降级 → 跑过但被关掉了。
            // 计数把三条路分开，取证才有话说。
            GlassRefractionStats.countLayerRefused();
            return null;
        }
        if (!refractionAllowed()) {
            GlassRefractionStats.countLayerRefused();
            return null;
        }
        GlassRefractionDrawable layer = new GlassRefractionDrawable(
                radius, refractionSdkInt(), blurredBase);
        if (!layer.usable()) {
            GlassRefractionStats.countLayerRefused();
            return null;
        }
        GlassRefractionStats.countLayerCreated();
        return layer;
    }

    /**
     * 能力门放不放行真折射。
     *
     * <p>没有能力门实例时（单元测试 / 极早期启动）<b>放行</b>：{@code drawBitmapMesh}
     * 在 API 19 上本来就可用，这时候判 false 只会让玻璃在首帧闪一下渐变。
     * 真正的兜底是运行时降级闸，不是这里。
     *
     * @return true 表示走真折射
     */
    public static boolean refractionAllowed() {
        ICapabilityGate gate = EffectiveGate.get();
        return gate == null || gate.can(ICapabilityGate.FEATURE_GLASS_REFRACTION);
    }

    /**
     * 网格密度与色散要按哪一档算。
     *
     * <p>版本号从能力门取（{@code 项目约定.md} §4：UI 层不 import {@code android.os.Build}）。
     * 没有能力门时按硬件下限 19 算——网格最省、色散关闭，宁可保守。
     *
     * @return 系统版本号
     */
    static int refractionSdkInt() {
        ICapabilityGate gate = EffectiveGate.get();
        return gate == null ? 19 : gate.sdkInt();
    }

    /**
     *
     * <p>内缩量取发丝边宽度——折射带从内壁开始画，<b>不压掉那根 1dp 发丝边</b>：
     * 发丝边是「这块面有多厚」的轮廓线，折射带是「边缘那圈光怎么走」，两层各管一件事。
     *
     * @param radius     圆角半径（px）
     * @param edgeColor  外沿颜色（既有发丝边令牌）
     * @param sheenColor 高光颜色（既有顶高光令牌）
     * @param edgeWidth  发丝边宽度（px）
     * @return 材质层
     */
    public static Drawable specular(float radius, int edgeColor, int sheenColor, int edgeWidth) {
        return specular(radius, edgeColor, sheenColor, edgeWidth, null);
    }

    /**
     *
     * <p>内缩量取发丝边宽度——折射带从内壁开始画，<b>不压掉那根 1dp 发丝边</b>：
     * 发丝边是「这块面有多厚」的轮廓线，折射带是「边缘那圈光怎么走」，两层各管一件事。
     *
     * @param radius     圆角半径（px）
     * @param edgeColor  外沿颜色（既有发丝边令牌）
     * @param sheenColor 高光颜色（既有顶高光令牌）
     * @param edgeWidth  发丝边宽度（px）
     *                   为 null 时那一层不画移动高光
     * @return 材质层
     */
    public static Drawable specular(float radius, int edgeColor, int sheenColor, int edgeWidth,
                                    View host) {
        GlassSpecularDrawable layer =
                new GlassSpecularDrawable(radius, edgeColor, sheenColor, edgeWidth, 1);
        // 焦点移动时 {@link GlassFocusGlow#refresh} 要把焦点的屏幕坐标喂给每一层，
        // 让那道移动高光跟着焦点走。
        GlassFocusGlow.register(layer);
        if (host != null) {
            layer.setHostView(host);
        }
        return layer;
    }

    /** 一层纯色圆角矩形（{@code strokeWidth} 为 0 时不描边）。 */
    private static Drawable solid(int color, float radius, int strokeWidth, int strokeColor) {
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.RECTANGLE);
        shape.setColor(color);
        shape.setCornerRadius(radius);
        if (strokeWidth > 0) {
            shape.setStroke(strokeWidth, strokeColor);
        }
        return shape;
    }

    /**
     *
     * {@link GradientDrawable} 上的（{@code solid(glassColor, radius, edgeWidth, edgeColor)}）。
     * AOSP 的 {@code GradientDrawable#ensureValidRect} 在**有描边画笔**时会把
     * 绘制矩形<b>内缩半个线宽</b>：
     * <pre>
     *   float inset = 0;
     *   if (mStrokePaint != null) {
     *       inset = mStrokePaint.getStrokeWidth() * 0.5f;
     *   }
     *   mRect.set(bounds.left + inset, bounds.top + inset,
     *             bounds.right - inset, bounds.bottom - inset);
     * </pre>
     * 也就是说，<b>填充与描边共用同一条路径</b>：那一列画的是「半填充 + 半描边」。
     *
     * 填充层就<b>铺满整个矩形</b>了——边界那一列从「半填充 + 半描边」
     * 变成「满填充 + 描边」。日间档的边是<b>黑</b>的：满填充让边界列
     * <b>变亮</b>（原来有一半是壁纸透上来的暗色），
     * 边/内对比于是从 1.74 掉到 1.17。
     *
     * <p><b>为什么描边给透明色而不是不描边</b>：AOSP 判的是
     * 「<b>有没有</b>描边画笔」，不是「描边什么颜色」——
     * 给一支 {@code 0x00000000} 的描边，内缩量照样是半个线宽，
     * 方向性只体现在独立的边层上（{@link #directionalEdge}），不掺进填充层。
     *
     * @param color      卡面底色（含 alpha）
     * @param radius     圆角半径（px）
     * @param edgeWidth  发丝边宽度（px）；0 时不描边（也就没有内缩）
     * @return 卡面填充层
     */
    private static Drawable glassFill(int color, float radius, int edgeWidth) {
        if (edgeWidth <= 0) {
            return solid(color, radius, 0, 0);
        }
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.RECTANGLE);
        shape.setColor(color);
        shape.setCornerRadius(radius);
        shape.setStroke(edgeWidth, 0x00000000);
        return shape;
    }

    /** 顶高光：顶部一条极弱渐变（与既有 drawable 同一支色）。 */
    private static Drawable sheen(int sheenColor, float radius) {
        GradientDrawable shape = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{sheenColor, 0x00000000, 0x00000000});
        shape.setShape(GradientDrawable.RECTANGLE);
        shape.setCornerRadius(radius);
        return shape;
    }

    /** 给某一层留出内缩边距（焦点态那两支要缩进去 {@code sg_focus_halo_width}）。 */
    private static Drawable inset(Drawable drawable, int inset) {
        LayerDrawable layer = new LayerDrawable(new Drawable[]{drawable});
        layer.setLayerInset(0, inset, inset, inset, inset);
        return layer;
    }

    /**
     * 换一个 alpha，RGB 与色相一个字节不动（零新增色值的做法）。
     *
     * @param argb  原色（含 alpha）
     * @param alpha 新 alpha（0~255）
     * @return 换过 alpha 的颜色
     */
    public static int withAlpha(int argb, int alpha) {
        int a = alpha < 0 ? 0 : (alpha > 255 ? 255 : alpha);
        return (argb & 0x00FFFFFF) | (a << 24);
    }
}
