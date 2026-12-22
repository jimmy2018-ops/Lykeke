package com.lykeke.launcher.ui;

/**
 * 第三方小部件（系统 {@code android.appwidget} 视图）在台面上的<b>摆法</b>
 * （UI 表现层，<b>纯算术</b>，零 Android import，可 JVM 直测）。
 *
 * <hr>
 * <p><b>它解决的是哪一个缺陷</b>：桌面磁贴把系统视图以
 * {@code MATCH_PARENT × MATCH_PARENT} 塞进台面，违反
 * {@code 界面规范.md} §8.10.3「小部件不拉伸规则（硬规则）」——
 * 2×2 的数字时钟被拉成 344×380dp，提供方排好的字与间距一起撑变形，
 * 被拉到 332×422px，1.61× 宽 / 3.27× 高）。
 *
 * 一份「按自然尺寸摆、放不下等比缩小」的算法，本类把它提到 {@code ui/}，
 * <b>两条链共用同一个出口</b>——同一个系统能力，两处各写一份算法，
 * 迟早会分叉（浮窗那一份当时就漏了单位口径，见
 * {@code floatball/OverlayWidgetPresenter#readNaturalSize}）。
 *
 * <p><b>两条硬规则，只允许这两种摆法</b>（§8.10.3）：
 * <ol>
 *   <li><b>按自然尺寸原样摆</b>——放得下就<b>不许放大</b>；
 *       放大同样会把提供方固定字号的排版撑变形（留一大圈死白边）。</li>
 *   <li><b>放不下时等比缩小</b>——缩放系数取宽高两者的较小值，
 *       <b>绝不横向纵向各拉一次</b>。</li>
 * </ol>
 * 两条之外<b>没有第三种</b>：不许拉伸、不许裁切、不许放大。
 *
 * <p><b>自然尺寸的单位是 px</b>：{@code AppWidgetProviderInfo#minWidth/minHeight}
 * 运行期<b>已经是像素</b>——框架在 {@code AppWidgetManager#getAppWidgetInfo}
 * 里按当前显示密度换算过（设备实测：本机 API 19 的 framework dex 里
 * {@code getAppWidgetInfo} 逐字调 {@code TypedValue#complexToDimensionPixelSize}）。
 * 因此<b>不许再乘 density</b>，否则在 2x 屏上会放大一倍。
 *
 * 框架给 {@code AppWidgetHostView} 自动加了一圈内边距
 * （{@code AppWidgetHostView#setAppWidget} → {@code getDefaultPaddingForWidget}），
 * <b>框架在把这圈尺寸报给提供方时会自己减掉</b>（{@code updateAppWidgetSize}
 * 内部逐字是 {@code newMinWidth = minWidth - xPaddingDips}），
 * 所以提供方最终拿到的是<b>去掉这圈内边距之后</b>的盒子——
 * <b>减法在框架里，不在提供方进程里</b>。若宿主把外框按
 * {@code minWidth/minHeight} 原样给出，提供方实际拿到的高度就少了
 * {@code paddingTop + paddingBottom}——它自己的内容（图标 / 字）被裁掉。
 * 本类因此提供 {@link #frameAround(int, int, int, int)}：
 * <b>内容尺寸 + 内边距 = 外框尺寸</b>，两条链都用它，才不会各扣各的。
 *
 * <p><b>分层</b>：纯 UI 排版算术，只 import 自身包外零个类；
 * 不 import {@code domain} / {@code data} / {@code net}，不读存储、
 * 不落盘、不判系统版本、不持有 View。
 */
public final class WidgetFit {

    private WidgetFit() {
    }

    /**
     * 自然尺寸 → 台面上<b>实际显示</b>的尺寸（等比，绝不横向纵向各拉一次）。
     *
     * <p><b>为什么「放得下就原样放」而不是放大</b>：小部件是<b>别人画的
     * {@code RemoteViews}</b>，它的排版按 {@code AppWidgetProviderInfo#minWidth/minHeight}
     * 设计——提供方自己的字是固定字号的（DeskClock 的大钟是 80dp / 130dp 的
     * {@code dp} 值，不随容器缩放）。把容器放大只会让字相对变小、
     * 四周留一圈死白边；那是「难看」而不是「填满」。
     *
     * <p><b>为什么「放不下就等比缩小」</b>：两个方向按<b>同一个系数</b>缩，
     * 提供方排好的字与间距比例不变，只是整体小一号。
     * 横向纵向各拉一次（{@code MATCH_PARENT × MATCH_PARENT}）是本条规则的
     * 禁止项——那正是桌面磁贴此前踩的坑。
     *
     * @param naturalWidthPx  自然宽（px）；非正表示「不知道尺寸」，原样返回
     * @param naturalHeightPx 自然高（px）
     * @param availableWidthPx  台面可用宽（px）；非正表示「还没量出来」，不缩
     * @param availableHeightPx 台面可用高（px）
     * @return 实际显示尺寸 {@code [宽, 高]}（px）
     */
    public static int[] fitInside(int naturalWidthPx, int naturalHeightPx,
                                  int availableWidthPx, int availableHeightPx) {
        if (naturalWidthPx <= 0 || naturalHeightPx <= 0) {
            return new int[]{Math.max(0, naturalWidthPx), Math.max(0, naturalHeightPx)};
        }
        if (availableWidthPx <= 0 || availableHeightPx <= 0) {
            return new int[]{naturalWidthPx, naturalHeightPx};
        }
        float scale = Math.min(1f, Math.min(availableWidthPx / (float) naturalWidthPx,
                availableHeightPx / (float) naturalHeightPx));
        return new int[]{Math.max(1, Math.round(naturalWidthPx * scale)),
                Math.max(1, Math.round(naturalHeightPx * scale))};
    }

    /**
     * 「内容尺寸 + 框架自动内边距」= 宿主视图的<b>外框</b>尺寸。
     *
     * <p><b>为什么要有这一步</b>：{@code AppWidgetProviderInfo#minWidth/minHeight}
     * 描述的是提供方<b>内容</b>该占多大——框架在
     * {@code AppWidgetHostView#setAppWidget} 里给宿主视图加的那圈内边距
     * （{@code getDefaultPaddingForWidget}，读系统资源的
     * {@code default_app_widget_padding_*}）是<b>额外</b>的，
     * 提供方拿到的是<b>扣掉这圈内边距之后</b>的盒子。
     *
     * <p>实测（API 19 模拟器，160dpi，sw720dp 变体生效）：
     * 内边距为 左12 / 上4 / 右12 / 下20 px。
     * {@code com.android.settings} 的小部件声明 {@code min = 325×50dp}，
     * 它的布局要 {@code paddingTop 12dp + 图标 32dp = 44dp} 才放得下图标。
     * 若宿主把外框按 325×50dp 原样给出，提供方实际拿到
     * {@code 325−24 = 301 × 50−24 = 26dp}——<b>26 < 44，图标被裁掉一半</b>
     * （实测：图标只露出上半截，wifi 弧线被切）。
     * 把内边距补回去（外框 349×74px）之后，提供方拿到的正好是 325×50dp，
     * 图标完整。
     *
     * <p><b>为什么内边距由调用方传入而不是这里去读</b>：本类不 import
     * Android 框架（保持纯算术、可 JVM 直测），框架那圈内边距要由
     * {@code AppWidgetHostView} 自己算——它已经算好了，调用方直接取即可。
     *
     * @param contentWidthPx  提供方内容宽（px）；非正表示「不知道尺寸」，原样返回
     * @param contentHeightPx 提供方内容高（px）
     * @param paddingLeftPx   框架自动内边距·左（px）
     * @param paddingTopPx    框架自动内边距·上（px）
     * @param paddingRightPx  框架自动内边距·右（px）
     * @param paddingBottomPx 框架自动内边距·下（px）
     * @return 外框尺寸 {@code [宽, 高]}（px）
     */
    public static int[] frameAround(int contentWidthPx, int contentHeightPx,
                                    int paddingLeftPx, int paddingTopPx,
                                    int paddingRightPx, int paddingBottomPx) {
        if (contentWidthPx <= 0 || contentHeightPx <= 0) {
            return new int[]{Math.max(0, contentWidthPx), Math.max(0, contentHeightPx)};
        }
        int width = contentWidthPx + Math.max(0, paddingLeftPx) + Math.max(0, paddingRightPx);
        int height = contentHeightPx + Math.max(0, paddingTopPx) + Math.max(0, paddingBottomPx);
        return new int[]{width, height};
    }
}
