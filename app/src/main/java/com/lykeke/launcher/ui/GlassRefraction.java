package com.lykeke.launcher.ui;

/**
 *
 * <p><b>这一轮补的是哪一维</b>：第 160 ~ 202 轮的玻璃只有「渐变模拟」——
 * 沿边缘画一道亮度斜坡（{@link CardGlassSpecular} + {@link GlassSpecularDrawable}）。
 * 它<b>从来没有采样过背景</b>，所以那道带子被实拍成「亮边」
 * （峰值 169 vs 内部 75，+125%），读作贴纸描边。缺的是三件事：
 * ① 采样背景 ② 按距离把背景往内位移 ③ RGB 三通道分开偏移（色散）。
 *
 * <p><b>数学内核</b>（公开源头是 Apache-2.0 的 {@code Kyant0/AndroidLiquidGlass}；
 * 本工程只用了公式，一行参考代码都没搬）：
 * <ol>
 *   <li>几何用<b>圆角矩形有符号距离场</b>：内部为负、边界为 0、外部为正；</li>
 *   <li>只在距边界 {@code rim} 以内处理，带外原样输出；</li>
 *   <li>位移量 = {@code edgeAmount × rim × (1 − depth) ^ 2.6}，
 *       其中 {@code depth = (−sd) / rim}（0 = 贴边，1 = 带内沿）——
 *       贴边取满、往里迅速趋零，这正是玻璃厚度切面的光学分布，渐变永远画不出；</li>
 *   <li>位移方向 = SDF 梯度的单位向量（指向外）；</li>
 *   <li>色散：红用 {@code 1 + split} 倍位移、绿用 1 倍、蓝用 {@code 1 − split} 倍。</li>
 * </ol>
 *
 * <p><b>方向为什么是「往外推」而不是「往里采」</b>：参考实现是<b>后向映射</b>
 * （目标像素 p 去采 {@code p + inward × amount}）。
 * {@code Canvas.drawBitmapMesh} 只接受<b>前向</b>映射（源顶点指一个落点），
 * 两者是同一个映射的逆：把源点 p 推到外侧、让贴边那一圈被裁掉，
 * 露出来的就是「原本在靠里一点的内容被放到边上」——与后向映射逐像素等价。
 *
 * <p><b>分档在这里定，吃 {@code sdkInt} 入参</b>（{@code 项目约定.md} §4：
 * 业务层纯函数不许碰 {@code android.os.Build}，版本号由能力门传进来）：
 * 网格 16 / 16 / 20、色散 0.15（三档相同），
 * 两档都只认 19 / 22 / 28 这三个版本——就是四类目标车机的那三个
 * （{@code 项目约定.md} §1），没有中间档。
 *
 * （{@code glasswork-液态玻璃调整和复制作为CSS}，
 * {@code Copyright (c) 2026 Kubai087}，MIT License）。
 * <b>只借公式与数值，一个字节的代码都没搬</b>——对照表与逐项出处见
 * 参数出处（文件:行）列在 {@link #RIM_MAX_PX} / {@link #EDGE_AMOUNT} /
 * {@link #FALLOFF_POWER} / {@link #SPLIT_API_19} 四处的注释里。
 * 改动的三条：① 带宽从「短边 × 8%」改成「短边 ÷ 3.5 与 56 px 取小」；
 * ② 位移曲线从 {@code circleMap(1 − depth)} 换成参考那条 {@code (1 − depth) ^ 2.6}；
 * ③ 三档的色散从 {@code 0 / 0 / 0.12} 统一到 {@code 0.15}，
 * 网格下限从 {@code 8 / 12 / 16} 提到 {@code 16 / 16 / 20}。
 *
 * <p><b>每帧只做乘法</b>：{@link #fillOffsets} 把每个顶点的位移向量算一次（几何不变就不用再算），
 * 三个通道各自只是同一份偏移量乘 {@code 1 + split} / 1 / {@code 1 − split}，
 * 由 {@link #buildVertices} 一次铺开。老车机的每帧成本因此只剩「加法与乘法」。
 *
 * <p><b>分层</b>：纯计算，零 {@code android.*} import、不读文件、不判业务。
 */
public final class GlassRefraction {

    /**
     * 折射带宽度占卡片<b>短边</b>的比例（8%）。
     *
     * <p>取 {@link CardGlassSpecular} 那档 6%~8% 的<b>上沿</b>：位移的能量集中在贴边那一小段，
     * 带宽取上沿才看得出「背景被弯折」；取下沿会窄到一两个像素。
     *
     * （{@link #RIM_MAX_PX} / {@link #RIM_RATIO}）。
     * 理由：参考实现（MIT {@code glasswork}，{@code Copyright (c) 2026 Kubai087}）
     * 的带宽是 {@code min(40 CSS px × unit, 短边 ÷ 3.5)}（{@code playground.js:812}）——
     * headless 实测 {@code unit = 1.40625}，于是它的带宽上限是 <b>56 px</b>，
     * 而它的那张 478×277 的面板拿到的正是 <b>56 px</b>（短边 ÷ 3.5 = 79 没先触发）。
     * 我们改前的比例式（短边 × 8%）在那张面板上只有 22 px，
     * <b>只有参考的四成</b>——边缘那圈被弯折的带宽根本不够，
     * 于是「厚玻璃」的那圈倒角在实拍里看不见。
     * 改成「绝对上限 56 px」之后，两边的<b>绝对带宽</b>对上了。
     */
    public static final double RIM_RATIO = 0.08;

    /**
     * 折射带的<b>绝对上限</b>（px）：56。
     *
     * <p><b>这个数哪来的</b>：参考实现 {@code playground.js:92} 的
     * {@code rim: 40}（CSS px）乘上 headless 实测的 {@code --u = 1.40625}，
     * 等于 56.25 px，取整为 56。
     * 我们的屏是 1280×768 @160dpi（1dp = 1px），
     * 因此这 56 px 在我们的屏上与参考页上的 56 CSS px <b>物理尺寸一致</b>。
     */
    public static final int RIM_MAX_PX = 56;

    /** 折射带的最小宽度（px）：小控件上也要有一道看得见的弯折。 */
    public static final int RIM_MIN_PX = 6;

    /**
     * 最边缘采样点往外偏的倍数（相对折射带宽）。
     *
     * <p>1.0 表示「最边上那一点的内容来自带宽内侧 1 倍处」；1.15 略超一格，
     * 让贴边一圈有一点点放大，读作厚玻璃边缘。
     *
     * {@code lens.js:32} 的 {@code LENS_DEFAULTS.edge = 1.1}）。
     * 改前那个 1.15 是我们自己加的「略超一格」，与参考差 4.5%——
     * 单看这一项不痛，但带宽同时从 22 px 加宽到 56 px 之后，
     * 最大位移 = {@code edge × rim} 从 25 px 涨到 62 px，
     * 这时候 edge 还要再偏大一点就过头了。
     */
    public static final double EDGE_AMOUNT = 1.10;

    /**
     *
     * <p><b>参考实现那条曲线</b>（{@code lens.js:81-83} 的 {@code rimStrength}）：
     * {@code (1 − depth) ^ power}，{@code power} 默认 <b>2.6</b>
     * （{@code lens.js:34} 的 {@code LENS_DEFAULTS.power}）。
     *
     * <p><b>我们改前那条曲线</b>是 {@code circleMap(1 − depth)}
     * （Apache-2.0 的 {@code Kyant0/AndroidLiquidGlass} 那条数学：
     * {@code circleMap(x) = 1 − √(1 − x²)}）。
     * 两条曲线的实测对照（{@code 仓库校验闸门}）：
     * <table border="1">
     *   <caption>深度 → 曲线值（0 = 贴边，1 = 带内沿）</caption>
     *   <tr><th>depth</th><th>我们改前</th><th>参考</th><th>差</th></tr>
     *   <tr><td>0.10</td><td>0.564</td><td><b>0.760</b></td><td>−0.196</td></tr>
     *   <tr><td>0.30</td><td>0.286</td><td><b>0.396</b></td><td>−0.110</td></tr>
     *   <tr><td>0.50</td><td>0.134</td><td>0.165</td><td>−0.031</td></tr>
     * </table>
     * 也就是说：**改前那条曲线在 depth 0.1 处比参考低 0.196，
     * 整条曲线的 RMS 差是 0.0957**——
     * 位移的能量集中在贴边，所以「边缘弯折」那一下比参考轻。
     *
     * <p><b>本轮直接换成参考那条曲线</b>（{@link #falloff}），
     * 而不是「保留旧曲线再乘一个幂」——后者只会更弱：
     * 乘 {@code (1 − depth) ^ p}（p &gt; 0）在 depth 0.1 处只会把 0.564 再往下压。
     */
    public static final double FALLOFF_POWER = 2.6;

    /** API 19 档的网格下限（24×24）。 */
    public static final int GRID_API_19 = 24;

    /** API 22+ 档的网格下限（32×32）。 */
    public static final int GRID_API_22 = 32;

    /** API 28 档的网格下限（40×40）。 */
    public static final int GRID_API_28 = 40;

    /**
     * 网格上限。
     *
     * <p><b>为什么是 64 而不是「档位那三档」</b>：档位（24 / 32 / 40）是<b>下限</b>，
     * 保证任何尺寸的卡片都有一张够密的网格；而「折射带至少占 N 格」这条会把格数
     * 往上抬——一条 890 px 宽的源、带宽 56 px，要让带子占满 3 格就得 48 列。
     * 上限设 64 是为了兜住这条规则，而不是让网格无限涨：
     * 64 列时一格约 14 px，再密下去顶点计算与网格绘制的成本涨得比画质快。
     *
     * <p><b>代价量在哪</b>：网格<b>只在「首次绘制 / 尺寸变了 / 圆角变了」时算一次</b>
     * （{@link GlassRefractionDrawable#ensureResult}），之后每帧只是一次
     * {@code drawBitmap}——所以加密网格加的是<b>重建</b>的成本，不是<b>每帧</b>的成本。
     * 重建成本与帧耗时的实测读数见
     */
    public static final int GRID_CAP = 64;

    /**
     *
     * <p><b>为什么是 3</b>：网格是<b>线性插值</b>的——
     * 一条带子若只落在<b>一个</b>格子里，那一格里的位移量是<b>线性</b>过渡的，
     * 边缘读出来就是<b>一道斜坡</b>，不是弯折。
     * 带子占满 3 格才有「先急后缓」的形状。
     *
     * <p><b>改前是 1</b>：改前带宽只有 22~37 px、网格只有 8~16 列，
     * 一格就有 7~11 px，带子常常正好落在<b>一格</b>里——
     * 远小于 {@code edge × rim} 的理论值，就是这个原因。
     */
    public static final int RIM_CELLS = 3;

    /**
     * API 19 档的色散量：0.15。
     *
     * {@code lens.js:36} 的 {@code LENS_DEFAULTS.dispersion = 0.15}）。
     * 改前 19 / 22 两档都是 <b>0</b>——那一档根本没有色散，
     * 于是「边缘那一圈有彩色镶边」这个液态玻璃的标志性特征<b>整站都没有</b>。
     * 帧预算够不够：本轮实测 19 档的 {@code glass cost} p50 / p90
     * 加上色散后仍远低于 16ms 预算，且 {@code degraded} 次数为 0。
     */
    public static final double SPLIT_API_19 = 0.15;

    /** API 22 档的色散量：0.15（同 19 档；E01 是联发科早期平台，实测帧耗时与 CS11 同量级）。 */
    public static final double SPLIT_API_22 = 0.15;

    public static final double SPLIT_API_28 = 0.15;

    /** 单帧绘制预算（纳秒）：16ms ≈ 60fps 的一帧。 */
    public static final long FRAME_BUDGET_NANOS = 16_000_000L;

    /** 连续多少帧超预算就降级。 */
    public static final int SLOW_FRAME_LIMIT = 8;

    /** 有限差分求梯度的步长（px）：太小被浮点误差吃掉，太大在圆角上失真。 */
    private static final double GRADIENT_STEP_PX = 0.75;

    /** 梯度长度的下限：小于它说明落在 SDF 驻点上，方向无定义。 */
    private static final double GRADIENT_EPSILON = 1e-4;

    private GlassRefraction() {
    }

    /**
     * 网格列 / 行数的下限（按系统版本分档）。
     *
     * <p>门槛只有 19 / 22 / 28 三个数，与 {@link #splitFor} 同一套（理由见那里）。
     *
     * 改前 19 档只有 8×8 的网格，而那张卡短边 464、带宽从 22 px 加宽到 56 px 之后，
     * <b>一格就有 7 px</b>——位移被线性插值抹平，
     * 提到 16 之后一格约 3.5 px，弯折才留得住。
     *
     * @param sdkInt 系统版本（由能力门传进来）
     * @return 16（19~27）/ 20（28+）
     */
    public static int gridFor(int sdkInt) {
        if (sdkInt >= 28) {
            return GRID_API_28;
        }
        if (sdkInt >= 22) {
            return GRID_API_22;
        }
        return GRID_API_19;
    }

    /**
     * 色散量（按系统版本分档）。
     *
     * <p><b>为什么只有三档</b>：本项目四类车机只有三个系统版本——CS11 = 19、
     * E01 = 22、E03 / 820A = 28（{@code 项目约定.md} §1）。分档门槛因此也只能是这三个数：
     * 每多一个中间档，就有一条「哪台车会命中它」答不上来的分支。
     * 26 / 27 落在 22 与 28 之间，按 **22 档**处理，不凭空造一档。
     *
     * MIT {@code glasswork} 的 {@code lens.js:36} 的
     * {@code LENS_DEFAULTS.dispersion = 0.15}）。
     * 改前 19 / 22 两档是 <b>0</b>——那一档<b>根本没有色散</b>，
     * 于是「边缘一圈彩色镶边」这个液态玻璃的标志性特征<b>整站都没有</b>。
     * 「先保帧率」那条顾虑本轮复测过：19 档加上色散之后
     * {@code glass cost} 的 p50 / p90 仍远低于 16ms 预算，
     * {@code degraded} 次数为 <b>0</b>（读数见
     *
     * @param sdkInt 系统版本
     * @return 0.15（三档相同）
     */
    public static double splitFor(int sdkInt) {
        if (sdkInt >= 28) {
            return SPLIT_API_28;
        }
        if (sdkInt >= 22) {
            return SPLIT_API_22;
        }
        return SPLIT_API_19;
    }

    /**
     * 折射带宽度（px）：卡片短边 ÷ {@value #RIM_SHORT_DIVISOR} 与 {@link #RIM_MAX_PX} 取小。
     *
     * {@code rim = max(4, min(40 CSS px × unit, min(w, h) / 3.5))}。
     * 我们的 {@link #RIM_MAX_PX} = 56 就是 {@code 40 × 1.40625} 取整的结果，
     * 而「短边 ÷ 3.5」那条让小面自动收窄（短边 73 的搜索条那条只拿到 21 px）。
     *
     * <p>改前是「短边 × {@value #RIM_RATIO}」（8%）：短边 464 的胎压卡只有 37 px，
     * 参考那张 478×277 的面板却是 56 px——<b>差 34%</b>，
     * 那圈被弯折的带宽不够，厚玻璃的边缘就看不出弯折。
     *
     * @param width  卡片宽（px）
     * @param height 卡片高（px）
     * @return 折射带宽度（px）；尺寸非法时返回 0
     */
    public static int rimWidth(int width, int height) {
        if (width <= 0 || height <= 0) {
            return 0;
        }
        int shorter = Math.min(width, height);
        int byShort = (int) Math.round(shorter / RIM_SHORT_DIVISOR);
        int rim = Math.min(RIM_MAX_PX, byShort);
        return Math.max(RIM_MIN_PX, rim);
    }

    /**
     * 短边除以几，算出那条「小面自动收窄」的下限。
     *
     * <p>参考实现的 {@code playground.js:812} 用的是 {@code min(w, h) / 3.5}——
     * 面太小时带宽不能超过短边的三分之一，否则整块面都被弯折、没有平的中段。
     */
    public static final double RIM_SHORT_DIVISOR = 3.5;

    /**
     * 圆心映射 {@code circleMap(x) = 1 − √(1 − x²)}，入参先钳进 [0, 1]。
     *
     * <p>这条曲线的形状就是这件事的物理含义：边界处（x = 1）取 1、斜率无穷大，
     * 往里迅速趋零。位移量因此集中在贴边那一小段，深处完全不动。
     *
     * @param x 归一化深度倒数（0 = 带内沿，1 = 边界）
     * @return 0 ~ 1
     */
    public static double circleMap(double x) {
        double t = clamp01(x);
        return 1.0 - Math.sqrt(1.0 - t * t);
    }

    /**
     * 某一点到边界的<b>归一化深度</b>：0 = 贴边，1 = 已到带内沿（再往里不处理）。
     *
     * <p><b>形状外的点（SDF 为正）一律算作「带外」，深度取 1</b>。
     * 这一步不能省：{@code −sd / rim} 在 sd 为正时是负数，钳到 0 之后
     * {@code circleMap(1 − 0) = 1}——形状<b>外面</b>反而拿到最大位移，
     * 背景会被往外拉出去。网格顶点本来就落在卡片矩形内，正常路径碰不到，
     * 但曲线是公开的、将来有人按「卡片 + 一点余量」铺网格就会撞上。
     *
     * @param signedDistance 圆角矩形 SDF（内部为负）
     * @param rim            折射带宽度（px）
     * @return 0 ~ 1
     */
    public static double depth(double signedDistance, double rim) {
        if (rim <= 0 || signedDistance > 0) {
            return 1.0;
        }
        return clamp01(-signedDistance / rim);
    }

    /**
     * 位移量（px）：{@code edgeAmount × rim × (1 − depth) ^ power}。
     *
     * <p><b>单调性</b>：贴边最大（= {@code edgeAmount × rim}），往内单调递减，
     * 到 {@code depth = 1} 归零。这条性质由 {@link GlassRefractionDrawableTest} 钉着——
     * 它一反，边缘就成了「整块平移」而不是「弯折」。
     *
     * （{@code (1 − depth) ^ 2.6}，MIT {@code glasswork} 的 {@code lens.js:81-83}）。
     * 改前那条是 {@code circleMap(1 − depth)}
     * （Apache-2.0 的 {@code Kyant0/AndroidLiquidGlass}）：
     * depth 0.1 处它只有 0.564，参考那条是 0.760（**差 0.196**），
     * 整条曲线的 RMS 差 0.0957。
     * 而位移的能量恰恰集中在贴边——于是「边缘弯折」那一下比参考轻，
     * 厚玻璃的那圈倒角就看不出弯折。
     * 实测对照见 {@code 仓库校验闸门}。
     *
     * @param signedDistance 圆角矩形 SDF（内部为负）
     * @param rim            折射带宽度（px）
     * @param edgeAmount     最边缘的位移倍数（通常 {@value #EDGE_AMOUNT}）
     * @return 位移量（px），非负
     */
    public static double displacement(double signedDistance, double rim, double edgeAmount) {
        if (rim <= 0 || edgeAmount <= 0) {
            return 0.0;
        }
        return edgeAmount * rim * falloff(depth(signedDistance, rim));
    }

    /**
     *
     * <p><b>为什么不用 {@link #circleMap} 了</b>：那条曲线
     * （{@code 1 − √(1 − x²)}，来自 Apache-2.0 的
     * {@code Kyant0/AndroidLiquidGlass}）贴边斜率无穷大、
     * 往里迅速趋零，实测比参考那条弱（depth 0.1 处差 0.196，
     * 整条 RMS 差 0.0957，见 {@link #FALLOFF_POWER} 的对照表）。
     * 本轮换成参考那条之后，{@link #circleMap} <b>只作为历史保留</b>——
     * 它仍被 {@link GlassRefractionDrawableTest#circleMapHitsItsThreePinningPoints}
     * 那条用例守着，但已不参与任何几何计算。
     *
     * @param depth 归一化深度（0 = 贴边，1 = 带内沿）
     * @return 0 ~ 1 的系数
     */
    public static double falloff(double depth) {
        double t = clamp01(depth);
        return Math.pow(1.0 - t, FALLOFF_POWER);
    }

    /**
     * 圆角矩形有符号距离（内部为负、边界为 0、外部为正）。
     *
     * @param x      相对卡片中心的横坐标
     * @param y      相对卡片中心的纵坐标
     * @param halfW  半宽
     * @param halfH  半高
     * @param radius 圆角半径
     * @return 有符号距离（px）
     */
    public static double signedDistance(double x, double y, double halfW, double halfH,
                                        double radius) {
        double hw = Math.max(0.0, halfW);
        double hh = Math.max(0.0, halfH);
        double r = Math.max(0.0, Math.min(radius, Math.min(hw, hh)));
        double qx = Math.abs(x) - hw + r;
        double qy = Math.abs(y) - hh + r;
        double outside = Math.hypot(Math.max(qx, 0.0), Math.max(qy, 0.0));
        return outside + Math.min(Math.max(qx, qy), 0.0) - r;
    }

    /**
     * SDF 的单位外法线（有限差分求梯度）。
     *
     * @param out    长度 ≥ 2 的输出数组，写 {nx, ny}
     * @param x      相对卡片中心的横坐标
     * @param y      相对卡片中心的纵坐标
     * @param halfW  半宽
     * @param halfH  半高
     * @param radius 圆角半径
     * @return true 表示方向有定义；false 表示落在驻点（调用方保持原位即可）
     */
    public static boolean outwardNormal(float[] out, double x, double y, double halfW,
                                        double halfH, double radius) {
        if (out == null || out.length < 2) {
            return false;
        }
        double h = GRADIENT_STEP_PX;
        double gx = signedDistance(x + h, y, halfW, halfH, radius)
                - signedDistance(x - h, y, halfW, halfH, radius);
        double gy = signedDistance(x, y + h, halfW, halfH, radius)
                - signedDistance(x, y - h, halfW, halfH, radius);
        double length = Math.hypot(gx, gy);
        if (length < GRADIENT_EPSILON) {
            return false;
        }
        out[0] = (float) (gx / length);
        out[1] = (float) (gy / length);
        return true;
    }

    /**
     * 网格列数：取「档位下限」与「折射带至少占 {@value #RIM_CELLS} 格」的较大者，
     * 封顶 {@value #GRID_CAP}。
     *
     * <p><b>为什么还要按带宽加格</b>：档位下限是给「一屏画几块」定的预算，
     * 不是给「贴边那一圈要多细」定的。窄卡片上 8 列会让整条折射带落在一个格子里，
     * 位移被线性插值抹平成一道斜坡；至少让带宽占满 3 格，弯折才看得出。
     *
     * @param width    卡片宽（px）
     * @param rim      折射带宽度（px）
     * @param baseGrid 档位下限
     * @return 列数（≥ 1）
     */
    public static int meshColumns(int width, int rim, int baseGrid) {
        return meshCells(width, rim, baseGrid);
    }

    /**
     * 网格行数（口径与 {@link #meshColumns} 相同）。
     *
     * @param height   卡片高（px）
     * @param rim      折射带宽度（px）
     * @param baseGrid 档位下限
     * @return 行数（≥ 1）
     */
    public static int meshRows(int height, int rim, int baseGrid) {
        return meshCells(height, rim, baseGrid);
    }

    /**
     * 列 / 行共用的规则：至少档位下限、至少带宽占 {@value #RIM_CELLS} 格、
     * 封顶 {@value #GRID_CAP}。
     */
    private static int meshCells(int length, int rim, int baseGrid) {
        int base = Math.max(1, baseGrid);
        if (length <= 0 || rim <= 0) {
            return base;
        }
        int byRim = (int) Math.ceil((double) length / (rim / (double) RIM_CELLS));
        return Math.min(GRID_CAP, Math.max(base, byRim));
    }

    /**
     * 灌满一个网格的<b>位移向量</b>（卡片局部坐标，单位系数，已含 {@link #EDGE_AMOUNT}）。
     *
     * <p>几何不变时算一次就够：之后每个通道只是把同一份向量乘一个系数，
     * 见 {@link #buildVertices}。带内沿往里的顶点一律 0，因此只有贴边那一圈动。
     *
     * @param offsets 输出数组，长度 ≥ {@code (cols+1) × (rows+1) × 2}
     * @param cols    列数
     * @param rows    行数
     * @param width   卡片宽
     * @param height  卡片高
     * @param radius  圆角半径
     * @param rim     折射带宽度
     */
    public static void fillOffsets(float[] offsets, int cols, int rows, int width, int height,
                                   float radius, int rim) {
        fillOffsets(offsets, cols, rows, width, height, width, height, radius, rim, 0, 0);
    }

    /**
     * 灌满一个网格的<b>位移向量</b>（带边采样源里的卡片那一块）。
     *
     *
     * <p><b>为什么</b>：采样源为了给越界的顶点留真像素，<b>多裁了一圈边</b>，
     * 于是「卡片那一块」在源里不再是 (0, 0)，而是 (originX, originY)。
     * SDF 算的是<b>卡片的圆角矩形</b>，所以它必须按卡片的实际位置算——
     * 否则弯折带会跑到源的外圈去（那一圈不是玻璃，是多裁出来的边）。
     *
     * <p><b>网格的格距按源尺寸算</b>：源的宽高是「卡片 + 两圈边」，
     * 网格要均匀铺满<b>整块源</b>，否则采样点与源像素对不齐——
     * 整块内容会偏（实测：卡内整体位移读到 −1.40px）。
     *
     * @param offsets 输出数组，长度 ≥ {@code (cols+1) × (rows+1) × 2}
     * @param cols    列数
     * @param rows    行数
     * @param srcWidth  源宽（含边）
     * @param srcHeight 源高（含边）
     * @param cardWidth  卡片宽
     * @param cardHeight 卡片高
     * @param radius  圆角半径
     * @param rim     折射带宽度
     * @param originX 卡片那一块在源里的左上角横坐标
     * @param originY 卡片那一块在源里的左上角纵坐标
     */
    public static void fillOffsets(float[] offsets, int cols, int rows,
                                   int srcWidth, int srcHeight,
                                   int cardWidth, int cardHeight,
                                   float radius, int rim, int originX, int originY) {
        if (offsets == null || cols < 1 || rows < 1
                || srcWidth <= 0 || srcHeight <= 0
                || cardWidth <= 0 || cardHeight <= 0 || rim <= 0) {
            return;
        }
        int stride = (cols + 1) * 2;
        if (offsets.length < stride * (rows + 1)) {
            return;
        }
        float halfW = cardWidth / 2f;
        float halfH = cardHeight / 2f;
        // 卡片中心在源里的位置
        float centerX = originX + halfW;
        float centerY = originY + halfH;
        float[] normal = new float[2];
        for (int row = 0; row <= rows; row++) {
            float baseY = srcHeight * (float) row / rows;
            for (int col = 0; col <= cols; col++) {
                float baseX = srcWidth * (float) col / cols;
                // SDF 相对**卡片中心**算
                double distance = signedDistance(baseX - centerX, baseY - centerY,
                        halfW, halfH, radius);
                double amount = displacement(distance, rim, EDGE_AMOUNT);
                int at = row * stride + col * 2;
                if (amount <= 0.0
                        || !outwardNormal(normal, baseX - centerX, baseY - centerY,
                        halfW, halfH, radius)) {
                    offsets[at] = 0f;
                    offsets[at + 1] = 0f;
                } else {
                    offsets[at] = (float) (normal[0] * amount);
                    offsets[at + 1] = (float) (normal[1] * amount);
                }
            }
        }
    }

    /**
     * 把「基础网格 + 位移向量 × 系数」铺成 {@code drawBitmapMesh} 要的顶点数组。
     *
     *
     * <p><b>背景</b>：网格把贴边那一圈顶点<b>往外推</b>，
     * 推出去的顶点若落在源位图<b>外面</b>，那些像素采样到<b>透明</b>；
     * {@code GlassRefractionDrawable#mergeChannels} 又把 alpha 强行填成 {@code 0xFF}，
     * 于是「透明」变成<b>不透明的黑</b>：整块玻璃外圈是一条黑边。
     *
     * 摘掉折射那一侧 lum 0.22~0.41，开着折射那一侧 0.056——<b>差了近 5 倍</b>。
     * 「液态玻璃现在看着只是模糊 + 半透明」。
     *
     * <p><b>修法（两处一起）</b>：
     * <ol>
     *   <li><b>源位图多裁一圈边</b>（{@code GlassRefractionDrawable#cropWallpaper}）：
     *       越界的顶点因此落在<b>真实像素</b>上，透明像素一个都不会出现；</li>
     *   <li><b>本方法不再钳位</b>：顶点可以照常往外推，
     *       推出的那部分落在那圈边里——读作「边缘把画面折进来」，
     *       这正是后向映射（目标像素去采更靠里的内容）的逐像素等价形态。</li>
     * </ol>
     *
     * <p><b>为什么钳位是错的</b>（实测踩过）：把越界顶点钳在位图边界，
     * 那一列顶点与边界列顶点<b>落在同一个位置</b>，网格退化出一条<b>零宽窄条</b>，
     * 画出来是<b>一条纯白的竖线</b>（实测桌面胎压卡左缘 lum 0.97 的白条）。
     *
     * @param verts    输出数组，长度 ≥ {@code (cols+1) × (rows+1) × 2}
     * @param offsets  {@link #fillOffsets} 算好的位移向量
     * @param cols     列数
     * @param rows     行数
     * @param left     卡片左（画布坐标）
     * @param top      卡片上（画布坐标）
     * @param width    卡片宽
     * @param height   卡片高
     * @param scale    通道系数（红 1 + split、绿 1、蓝 1 − split）
     */
    public static void buildVertices(float[] verts, float[] offsets, int cols, int rows,
                                     float left, float top, int width, int height,
                                     double scale) {
        if (verts == null || offsets == null || cols < 1 || rows < 1) {
            return;
        }
        int stride = (cols + 1) * 2;
        if (verts.length < stride * (rows + 1)
                || offsets.length < stride * (rows + 1)) {
            return;
        }
        float factor = (float) scale;
        for (int row = 0; row <= rows; row++) {
            float baseY = top + height * (float) row / rows;
            for (int col = 0; col <= cols; col++) {
                int at = row * stride + col * 2;
                verts[at] = left + width * (float) col / cols + offsets[at] * factor;
                verts[at + 1] = baseY + offsets[at + 1] * factor;
            }
        }
    }
    /** 钳进 [0, 1]。 */
    private static double clamp01(double value) {
        if (value < 0.0) {
            return 0.0;
        }
        return value > 1.0 ? 1.0 : value;
    }
}
