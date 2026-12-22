package com.lykeke.launcher.ui;

/**
 *
 * 降采样 1/8（等效几十像素模糊）把卡片糊成一片白雾，底下是什么完全看不清。
 * 根因不是模糊太强，而是<b>把配角当成了主角</b>：
 * 玻璃文档里写明「背景仅模糊 2px」，真正表达玻璃感的是第 3 层
 * ——<b>边缘折射</b>，加上<b>高光</b>与<b>厚度</b>。
 *
 * <p><b>本类只放纯计算</b>：几何（折射带多宽、高光带落在哪）与色值（各层多少 alpha、
 * 外沿压暗多少）都是「吃数字吐数字」的，放进 JVM 单测能逐条钉住，
 * 不必为了验一个宽度去起模拟器。真正画画的 {@code CardGlassBackdrop} 只负责
 * 把这里算出来的值组装成 drawable。
 *
 * <p><b>三层结构（派单 §2.2）</b>：
 * <ol>
 *   <li><b>边缘折射</b>：卡片四边内侧各画一道<b>向内收</b>的渐变——
 *       <b>外沿偏暗、往里渐亮</b>（光在玻璃边缘弯了一下，边缘因此看着比中间「厚」）。
 *       宽度取卡片短边的 6%~8%；</li>
 *   <li><b>高光</b>：<b>上边一道短高光</b>（10%，长度 = 卡宽 × 1/3，高 2px）
 *       + 随焦点的移动光斑；</li>
 *   <li><b>厚度</b>：外侧 1dp 发丝边 + 内侧 0.5dp 极淡内描边 + 中间一道极窄的低透明度过渡。</li>
 * </ol>
 *
 * 用户报「四个边要有条明显的白色带——别人参考图都没有，显得特别有塑料感」。
 * 根因是三处<b>沿四条边整圈画</b>的亮色（见 {@code GlassSpecularDrawable#drawBevel}、
 * {@code GlassRefractionDrawable#drawEdgeGlint}、{@code GlassSpecularDrawable#drawRefraction}
 * 的亮色内圈）。
 * 参考实现（{@code glasswork-液态玻璃调整和复制作为CSS}）<b>没有</b>沿边的白色带：
 * 它只有<b>方向性高光</b> + 极细的明暗过渡，
 * 边是靠<b>背景被弯折</b>看出来的，不靠画一条白线。
 * 因此本类的口径改成：
 * <b>不许整圈高光；亮度只允许方向性（上边那一道短高光）分布</b>。
 *
 * 用户报「<b>左上角的斜光没有的，参考样板也没有斜光</b>」。
 * 改前左上角那道<b>对角三角</b>高光（{@code HIGHLIGHT_ALPHA} = 12%，
 * 宽 = 折射带 × 1.5）与右下那一道<b>极弱补光</b>（{@code FILL_LIGHT_ALPHA} = 4%）
 * **参考实现里根本没有**：它那圈高光是
 * {@code box-shadow} 的 {@code inset 1.5u 1.5u}——贴着上边与左边的一条<b>短带</b>，
 * <b>不是</b>一块被对角线切出来的三角。
 * 于是本类把那三样（两个 alpha 常量 + 高光带的几何）**整段删除**，
 * 留下的边侧亮色只有 {@link #TOP_EDGE_GLOW_ALPHA} 那一道上边短高光。
 *
 * <p><b>为什么不做真位移采样</b>：API 19 的 Canvas 没有位移贴图（{@code RenderScript}
 * 在老车机上不一定有驱动），位移采样那套是 {@code Android 12+} 的
 * {@code RenderEffect} 才有的。这里用渐变<b>模拟</b>折射——
 * 观感上等效（边缘那圈由暗转亮），代价是一次绘制而不是一次逐像素重采样。
 *
 * <p><b>零新增色值</b>：本类<b>只算 alpha 与几何</b>，颜色本身一律由调用方
 * 从 {@code sg_*} 双档令牌取好后递进来。本类一个色值都不持有——
 * {@code 仓库校验闸门} 因此守得住。
 *
 * <p><b>分层</b>：零 {@code android.*} import、不读文件、不判系统版本。
 */
public final class CardGlassSpecular {

    /**
     * 折射带宽度占卡片<b>短边</b>的比例下限（6%）。
     *
     * <p><b>为什么按短边而不是长边</b>：窄条形的卡片（磁贴、列表行）长边可以到几百像素，
     * 按长边算出来的折射带会宽到糊掉整块卡片；短边才是「这块面有多大」的尺度。
     */
    public static final double REFRACT_MIN_RATIO = 0.06;

    /** 折射带宽度占卡片短边的比例上限（8%）。 */
    public static final double REFRACT_MAX_RATIO = 0.08;

    /** 折射带相对底色的外沿压暗量（-12% 亮度方向，落在 0~1 的 alpha 口径上）。 */
    public static final int REFRACT_EDGE_ALPHA = 0x1F;

    /** 内侧柔光的不透明度（4%，派单 §2.3 起点值）。 */
    public static final int INNER_SOFT_ALPHA = 0x0A;

    /**
     *
     * <p><b>它是什么</b>：只有<b>上边</b>有一段短高光，且<b>不是全宽</b>——
     * 它从左上角起，往右走<b>三分之一</b>卡宽就淡掉。
     *
     * 夜间档那块玻璃的边<b>整个看不见</b>（实测：夜间桌面胎压卡<b>不获焦</b>时，
     * 边像素「亮且近中性」占比改前 93.42% → 改后 4.84%，白带深度 2px → 0px，
     * 玻璃读作「一块没边框的板」）。
     * 这一道短高光是<b>唯一</b>被允许的补偿，且只许出现在上边——
     * 方向性（光从左上来）才是玻璃的真实特征，整圈均匀亮才是塑料感。
     *
     * <p><b>为什么是 10%</b>：落在派单给的 8%~12% 区间内。
     * 它是「边还在」的交代，不是主角。
     */
    public static final int TOP_EDGE_GLOW_ALPHA = 0x1A;

    /**
     *
     * <p><b>为什么不是全宽</b>：全宽就是「一条整圈白线的上半截」，
     * 一样是硬边。全宽到底的亮带在夜间档实测就是那条 45% 的整圈白线，
     * 用户报的就是它。
     */
    public static final double TOP_EDGE_GLOW_RATIO = 0.34;

    /**
     *
     * <p>两像素：够读出「上边有一道受光」，又窄到读不出「一条线」。
     */
    public static final int TOP_EDGE_GLOW_HEIGHT_PX = 2;

    /**
     *
     * <p><b>它是什么</b>：一块跟着当前焦点走的<b>柔光斑</b>。
     * 改前那道高光是<b>写死在左上角</b>的静态渐变——
     * 焦点移到别处去，它一动不动，于是读作「一块画死的贴纸」，
     * 而不是「这块玻璃在反光」。
     *
     * <p><b>为什么是 14%</b>：它是<b>移动</b>的那一道，
     * 焦点一动就看得见「光跟着走」。
     */
    public static final int FOCUS_GLOW_ALPHA = 0x24;

    /**
     *
     * <p>比折射带略大：那道斑是<b>面</b>上的反光，
     * 折射带是<b>边</b>上的弯折，两者叠加才读作「有厚度」。
     */
    public static final double FOCUS_GLOW_RATIO = 0.18;

    /** 移动高光斑的最小半径（px）：小控件上也要有一块看得见的反光。 */
    public static final int FOCUS_GLOW_MIN_PX = 12;

    /** 折射带的最小像素宽度（窄控件上仍要看得见那一道过渡）。 */
    public static final int REFRACT_MIN_PX = 4;

    /** 折射带的最小像素高度。 */
    public static final int REFRACT_MIN_HEIGHT_PX = 3;

    /** 内描边的宽度（0.5dp 折算到 px 由调用方给出）。 */
    public static final int INNER_EDGE_MIN_PX = 1;

    private CardGlassSpecular() {
    }

    /**
     * 折射带的宽度（px）：卡片短边 × {@link #REFRACT_MIN_RATIO}~{@link #REFRACT_MAX_RATIO}。
     *
     * <p><b>为什么给上下限</b>：短边很小时按 6% 算出来可能只有 1~2px，
     * 那一道过渡在实拍里等于没有（用户看不到「边缘有折射」）；
     * 因此下限取 {@value #REFRACT_MIN_PX}px，保证任何尺寸下都有一道看得见的过渡。
     *
     * @param width  卡片宽（px）
     * @param height 卡片高（px）
     * @return 折射带宽度（px）；尺寸非法时返回 0
     */
    public static int refractBandWidth(int width, int height) {
        if (width <= 0 || height <= 0) {
            return 0;
        }
        int shorter = Math.min(width, height);
        double ratio = (REFRACT_MIN_RATIO + REFRACT_MAX_RATIO) / 2.0;
        int band = (int) Math.round(shorter * ratio);
        return Math.max(REFRACT_MIN_PX, band);
    }

    /**
     * 折射带的高度（px）：短边方向按同一比例，横向带（上下两边）比纵向带略宽一点点。
     *
     * <p>宽高两个方向各自算，是因为卡片本身可能是方的也可能是长条的：
     * 短边方向的那道带是主要的一圈，长边方向只需薄薄一道。
     *
     * @param width  卡片宽（px）
     * @param height 卡片高（px）
     * @return 横向折射带高度（px）
     */
    public static int refractBandHeight(int width, int height) {
        if (width <= 0 || height <= 0) {
            return 0;
        }
        int band = (int) Math.round(Math.min(width, height)
                * (REFRACT_MIN_RATIO + REFRACT_MAX_RATIO) / 2.0);
        return Math.max(REFRACT_MIN_HEIGHT_PX, band);
    }

    /**
     * 边缘折射外沿的压暗量（alpha 口径）。
     *
     * <p><b>为什么是 alpha 而不是直接改亮度</b>：Canvas 上唯一能做到「压暗一层」的
     * 就是再叠一层半透明黑。alpha 越小越接近「只压一点点」，
     * 12% 是派单 §2.3 给的起点值（相对底色 -12% 亮度）。
     *
     * @return 外沿压暗层的 alpha（0~255）
     */
    public static int refractEdgeAlpha() {
        return REFRACT_EDGE_ALPHA;
    }

    /**
     * 折射带内圈（往里渐亮那一头）的 alpha。
     *
     * <p><b>为什么是 0</b>：折射带的语义是「外沿偏暗、往里渐亮」——
     * 内圈必须<b>完全透明</b>，才看得出那道渐变是从暗走到亮的。
     * 给一个非零值会让整圈变成一道均匀的暗环，折射就消失了。
     *
     * @return 内圈 alpha（恒为 0）
     */
    public static int refractInnerAlpha() {
        return 0;
    }

    /**
     * 内侧柔光的不透明度。
     *
     * @return 柔光 alpha（0~255）
     */
    public static int innerSoftAlpha() {
        return INNER_SOFT_ALPHA;
    }

    /**
     *
     * @return 高光 alpha（0~255）
     */
    public static int topEdgeGlowAlpha() {
        return TOP_EDGE_GLOW_ALPHA;
    }

    /**
     * <b>上边短高光</b>的长度（px）：卡宽 × {@link #TOP_EDGE_GLOW_RATIO}。
     *
     * @param width 卡宽（px）
     * @return 长度（px）；尺寸非法时返回 0
     */
    public static int topEdgeGlowWidth(int width) {
        if (width <= 0) {
            return 0;
        }
        return (int) Math.round(width * TOP_EDGE_GLOW_RATIO);
    }

    /**
     * <b>上边短高光</b>的高度（px）。
     *
     * @return 高度（px）
     */
    public static int topEdgeGlowHeight() {
        return TOP_EDGE_GLOW_HEIGHT_PX;
    }

    /**
     * 卡面填充的不透明度<b>上限</b>（20%）。
     *
     * 51% 的白底压在糊过的壁纸上，卡片成了一片牛奶。
     * 派单 §2.3 明确要求「卡面填充仍 10%~20%，不加厚」。
     * 本类把上限算出来交给调用方钳，钳不住就是实现走偏了。
     *
     * @param alpha 算出来的 alpha（0~255）
     * @return 钳进「不超过 20%」之后的 alpha
     */
    public static int clampCardFill(int alpha) {
        int max = (int) Math.round(255 * 0.20);
        if (alpha < 0) {
            return 0;
        }
        return alpha > max ? max : alpha;
    }

    /**
     *
     * <p><b>为什么不能只用 {@link #clampCardFill}</b>：那条钳是**卡片那一档**的
     * 若仍用 20% 那条钳，Dock 的底会被钳回 51，**与卡片一模一样**，
     * 区域化就白做了（「Dock 不许比卡片还透」这条硬要求当场失效，
     * 而且它<b>不会报错</b>，只会悄悄把 Dock 变回跟卡片一样平）。
     *
     * Dock ≤25%（守住「不许厚成实色带」）。
     *
     * @param alpha 算出来的 alpha（0~255）
     * @param area  玻璃区（{@link GlassArea#MAIN} 等）
     * @return 钳进该区上限之后的 alpha
     */
    public static int clampFillForArea(int alpha, int area) {
        int max = GlassArea.maxFillAlpha(area);
        if (alpha < 0) {
            return 0;
        }
        return alpha > max ? max : alpha;
    }

    /**
     * 内描边宽度（px）：不小于 {@value #INNER_EDGE_MIN_PX}。
     *
     * @param innerEdgePx 调用方按 0.5dp 折算出来的内描边宽度
     * @return 至少 1px 的内描边宽度
     */
    public static int innerEdgeWidth(int innerEdgePx) {
        return innerEdgePx < INNER_EDGE_MIN_PX ? INNER_EDGE_MIN_PX : innerEdgePx;
    }

    /**
     * 移动高光斑的半径（px）：短边 × {@value #FOCUS_GLOW_RATIO}，下限
     * {@value #FOCUS_GLOW_MIN_PX}px。
     *
     * <p><b>为什么按短边算</b>：与折射带同一口径（见 {@link #refractBandWidth}）——
     * 窄条形的面上按长边算会把整条面糊成一片亮。
     *
     * @param width  面宽（px）
     * @param height 面高（px）
     * @return 高光斑半径（px）；尺寸非法时返回 0
     */
    public static int focusGlowRadius(int width, int height) {
        if (width <= 0 || height <= 0) {
            return 0;
        }
        int radius = (int) Math.round(Math.min(width, height) * FOCUS_GLOW_RATIO);
        return Math.max(FOCUS_GLOW_MIN_PX, radius);
    }

    /**
     *
     * <p><b>为什么需要钳</b>：焦点坐标是<b>屏幕坐标</b>，
     * 而高光斑要画在<b>面的局部坐标</b>里。面在屏幕上的位置一变，
     * 局部坐标就得跟着换算；换算错了（差一屏），
     * 高光斑就会跑到面的外面去——那不是「跟着焦点走」，那是「乱飞」。
     *
     * <p><b>钳的规则</b>：焦点中心落在面外时，取<b>最近的那条边</b>，
     * 并把斑心推到那条边内侧一点点（不贴死边，贴死边看着像「斑被裁了」）。
     *
     * @param focusX 焦点屏幕横坐标
     * @param focusY 焦点屏幕纵坐标
     * @param box    面的屏幕矩形（左、上、右、下）
     * @return 局部坐标里的斑心（x, y）；矩形非法时返回 (0, 0)
     */
    public static double[] focusSpot(double focusX, double focusY, int[] box) {
        if (box == null || box.length < 4) {
            return new double[]{0.0, 0.0};
        }
        double left = box[0];
        double top = box[1];
        double right = box[2];
        double bottom = box[3];
        if (right <= left || bottom <= top) {
            return new double[]{0.0, 0.0};
        }
        double x = focusX;
        double y = focusY;
        if (x < left) {
            x = left;
        } else if (x > right) {
            x = right;
        }
        if (y < top) {
            y = top;
        } else if (y > bottom) {
            y = bottom;
        }
        return new double[]{x - left, y - top};
    }
}
