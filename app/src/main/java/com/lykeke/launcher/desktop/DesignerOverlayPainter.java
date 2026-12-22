package com.lykeke.launcher.desktop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;

import com.lykeke.launcher.R;
import com.lykeke.launcher.designer.CardGrid;
import com.lykeke.launcher.designer.TileConfig;

import java.util.HashMap;
import java.util.Map;

/**
 *
 * <p>职责只有一件：<b>怎么画</b>。什么时候画、画哪些磁贴由覆盖层决定；
 * 磁贴在哪由 {@link TileTagGeometry} 决定；能不能搬、搬到哪由 {@link TileCarrySession} 决定。
 * 三者不互相掺，覆盖层因此守得住 500 行门槛。
 *
 * <p><b>零新增 drawable / dimens</b>：颜色全部来自 {@code colors.xml} 令牌——
 * {@code focus_border} / {@code fg} / {@code designer_scrim}（编辑态遮罩）/
 * {@code overlay_scrim}（提示条底，与弹层遮罩同值同角色，直接复用不另立）；
 * 尺寸取 {@code R.dimen.card_radius} / {@code R.dimen.text_card_body}。
 * 本类只加两个「画法常量」（描边宽度、外扩距离），不新增 {@code dimens.xml} 条目。
 *
 * <p><b>色值为什么在构造时取一次</b>：{@link #onDraw} 那条路上每帧都要铺遮罩、
 * 画提示条，每帧调一次 {@code getResources().getColor(...)} 在 IMX6 上是白扔的开销
 * （与 {@code MapBackdropView} / {@code WallpaperBackdropPainter} 同一口径）。
 */
final class DesignerOverlayPainter {

    /** 高亮框相对磁贴外扩的距离（dp）。 */
    private static final float FRAME_INSET_DP = 6f;

    private static final float FRAME_STROKE_DP = 3f;
    private static final float IDLE_STROKE_DP = 1f;

    /** 幽灵磁贴的虚线节奏（dp）：实线段 / 空白段。 */
    private static final float GHOST_DASH_DP = 6f;
    private static final float GHOST_GAP_DP = 4f;

    private static final float LIFT_SHADOW_DP = 10f;

    private static final int LIFT_SHADOW_ALPHA = 0xB0;

    private static final int LIFT_EDGE_ALPHA = 0x99;

    /** 编辑态遮罩：轻微压暗桌面，让高亮框跳出来，同时不遮住磁贴内容。 */
    private final int scrimColor;


    /** 未选中磁贴的描边透明度。 */
    private static final int IDLE_ALPHA = 0x66;

    /** 提示条底色（半透明深色，保证浅色壁纸上也读得清）。 */
    private final int hintBgColor;

    private static final String ARROW_LEFT = "◀";
    private static final String ARROW_RIGHT = "▶";

    /**
     * 底部操作提示的后缀，拼在 {@code R.string.designer_hint} 后面。
     *
     * 逐格加宽」，方向键左右也从「换顺序」改成「移一格」。这里只补<b>键盘独有</b>的两条长按——
     * 长按确认键也能调大小、长按菜单键拿起磁贴搬移。三句都与
     * {@link DesignerOverlayView#onKeyLongPress} 的分支逐条对应，不写做不到的事。
     *
     * 不在提示里写出来用户永远找不到（这两个键在其它页面上是滚动语义）。
     * 页号本身由顶边状态条如实显示，这里只说「怎么按」。
     */
    private static final String HINT_SUFFIX =
            " · 长按确认键调大小 · 长按菜单键搬移 · 翻页键换版式";

    /**
     *
     * <p><b>为什么要写在屏幕上</b>：编辑态里实体 BACK 能退、悬浮返回钮这时也显示了，
     * 但「边缘滑动返回 / 悬浮球返回」这两条仍然要无障碍（全局动作）。用户实报的场景是
     * 「关掉无障碍进编辑布局就返回不了」——只把返回钮显示出来还不够，
     * 必须在同一屏说清「还能怎么退」和「去哪儿把开关打开」。
     *
     * <p>三条路各说一句、不写做不到的事：返回键（任何情况下都能用）、右上角返回钮
     * （编辑态已显示）、屏幕左右边缘往里划（不需要任何授权）。最后一句给开关位置。
     */
    private static final String A11Y_SUFFIX =
            " · 返回键 / 右上角返回钮 / 左右边缘往里划 都能退出；要开无障碍：设置 → 无障碍";

    private final Paint framePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint idlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ghostPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dropPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint liftShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint liftEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF frameRect = new RectF();
    private final Context context;

    DesignerOverlayPainter(Context context) {
        this.context = context;
        this.scrimColor = context.getResources().getColor(R.color.designer_scrim);
        this.hintBgColor = context.getResources().getColor(R.color.overlay_scrim);
        initPaints();
    }

    /**
     * 编辑态遮罩色（整层画布压暗）。
     *
     * <p>取色仍在构造时完成：{@code onDraw} 每帧都要把这一层铺满，
     * 每帧查一次资源在 IMX6 上是白扔的开销。
     */
    int scrimColor() {
        return scrimColor;
    }

    /** 文字画笔（搬移段与尺寸徽标共用同一支，避免两处字号各写一套）。 */
    Paint textPaint() {
        return textPaint;
    }


    /** 落点竖条画笔。 */
    Paint dropPaint() {
        return dropPaint;
    }

    Paint liftShadowPaint() {
        return liftShadowPaint;
    }

    /**
     *
     * <p><b>为什么画在覆盖层，而不是给 View 加 elevation</b>：{@code setElevation} 是 API 21 起
     * 的属性，本工程下限 API 19，设了也没效果。影子的作用不是装饰，是告诉用户
     * 「这张卡已经离开了桌面、现在跟着你的手指」——没有它，卡片放大 1.1 倍只是「看起来大了」。
     *
     * <p><b>只画一圈环，不填充</b>：卡片本体在覆盖层<b>之下</b>，实心底会把整块卡片内容涂黑。
     * 所以把影子画成一条很宽的<b>描边</b>（{@code strokeWidth = 外扩距离 × 2}），
     * 环的中心线落在卡片外缘上，环的外半边就是投影、内半边压在卡片边缘上。
     * 不用 {@code PorterDuff.CLEAR} 抠洞——那在 API 19 上会打穿到窗口画布，
     * 把底下壁纸一起擦掉。
     *
     * <p>两笔都用既有令牌（{@code designer_scrim} / {@code fg}），零新增色值、零新增 drawable。
     *
     * @param canvas 画布
     * @param bounds 放大后的卡片矩形（覆盖层坐标）
     */
    void drawLiftShadow(Canvas canvas, Rect bounds) {
        if (bounds == null || bounds.isEmpty()) {
            return;
        }
        float spread = LIFT_SHADOW_DP * density();
        frameRect.set(bounds.left, bounds.top, bounds.right, bounds.bottom);
        liftShadowPaint.setStrokeWidth(spread * 2f);
        canvas.drawRoundRect(frameRect, cardRadius(), cardRadius(), liftShadowPaint);
        canvas.drawRoundRect(frameRect, cardRadius(), cardRadius(), liftEdgePaint);
    }

    /**
     * 画一块磁贴的框。
     *
     * @param canvas   画布
     * @param bounds   磁贴矩形
     * @param tile     磁贴配置（选中态要读名称、显隐与尺寸）
     * @param selected 是否选中
     */
    void drawTile(Canvas canvas, Rect bounds, TileConfig tile, boolean selected) {
        if (selected) {
            canvas.drawRoundRect(toFrame(bounds), cardRadius(), cardRadius(), framePaint);
            drawSelectionLabel(canvas, bounds, tile);
            DesignerSizeBadge.draw(canvas, textPaint, bounds, tile.spanOf(),
                    DesignerSizeBadge.insetPx(density()));
            return;
        }
        // 未选中：幽灵磁贴（未启用）用虚线框，启用态用细实线。两者都不碰卡片本身，
        // 卡片里的文字因此保持与正常态同一个对比度（见 GhostTileStyle）
        canvas.drawRoundRect(toFrame(bounds), cardRadius(), cardRadius(),
                GhostTileStyle.isGhost(tile) ? ghostPaint : idlePaint);
    }

    /** 名称与显隐态贴在框上方，超出屏幕顶部时落到框内侧，保证任何布局都看得见。 */
    private void drawSelectionLabel(Canvas canvas, Rect bounds, TileConfig tile) {
        float textSize = textPaint.getTextSize();
        String text = labelOf(tile.label()) + " · "
                + context.getString(tile.visible()
                ? R.string.designer_tile_shown : R.string.designer_tile_hidden);
        float baseline = bounds.top - FRAME_INSET_DP * density() - textSize * 0.4f;
        if (baseline < textSize) {
            baseline = bounds.top + textSize;
        }
        canvas.drawText(text, bounds.left, baseline, textPaint);
        float arrowY = bounds.centerY() + textSize * 0.35f;
        canvas.drawText(ARROW_LEFT, bounds.left - textSize, arrowY, textPaint);
        canvas.drawText(ARROW_RIGHT, bounds.right + textSize * 0.4f, arrowY, textPaint);
    }

    /**
     * 底部操作提示条。
     *
     * @param canvas  画布
     * @param width   覆盖层宽度
     * @param height  覆盖层高度
     * @param suffix  搬移段时追加的额外提示；null 表示不追加
     */
    void drawHint(Canvas canvas, int width, int height, String suffix, boolean a11yOff) {
        String hint = context.getString(R.string.designer_hint)
                + (suffix == null ? HINT_SUFFIX : suffix)
                + (a11yOff ? A11Y_SUFFIX : "");
        float pad = 10f * density();
        // 提示条经常比屏宽：按可用宽收一次字号，宁可小一号也不出屏。
        // 收字号必须自己还原——textPaint 与磁贴名、格号徽标共用同一支，
        // 就地改大小会让下一帧的磁贴名跟着变小（这正是「字一会儿大一会儿小」的来源）。
        float base = textPaint.getTextSize();
        float maxWidth = width - pad * 4;
        float textWidth = textPaint.measureText(hint);
        if (maxWidth > 0f && textWidth > maxWidth) {
            textPaint.setTextSize(base * (maxWidth / textWidth));
        }
        try {
            float boxHeight = textPaint.getTextSize() + pad * 2;
            float boxWidth = textPaint.measureText(hint) + pad * 4;
            float left = (width - boxWidth) / 2f;
            float top = height - boxHeight - pad * 2;
            frameRect.set(left, top, left + boxWidth, top + boxHeight);
            canvas.drawRoundRect(frameRect, boxHeight / 2f, boxHeight / 2f, hintPaint);
            canvas.drawText(hint, left + pad * 2, top + pad + textPaint.getTextSize(), textPaint);
        } finally {
            textPaint.setTextSize(base);
        }
    }

    /**
     * 底部操作提示条（不带无障碍提示）。
     *
     * @param canvas  画布
     * @param width   覆盖层宽度
     * @param height  覆盖层高度
     * @param suffix  搬移段时追加的额外提示；null 表示不追加
     */
    void drawHint(Canvas canvas, int width, int height, String suffix) {
        drawHint(canvas, width, height, suffix, false);
    }

    /**
     *
     * <p><b>为什么要有它</b>：网格是抽象量，用户拖完一张卡如果屏幕上没有任何数字反馈，
     * 只能靠「卡片挪了没」猜；而一张卡占 6 格时它本来就是满宽，再拖也只有数字能说明位置。
     * 这个小徽标画在提示条正上方，永远显示当前选中卡的位置，用户拖完立刻能确认。
     *
     * <p>配色与提示条完全共用（{@code overlay_scrim} 底 + 同一个文字画笔），
     * 因此零新增颜色令牌、零新增 dimens。
     *
     * @param canvas 画布
     * @param width  覆盖层宽度
     * @param height 覆盖层高度
     * @param tile   当前选中的磁贴；null 表示没有选中，不画
     * @param col    这张卡实际所在的起始格号（自动排已解好）
     */
    void drawGridBadge(Canvas canvas, int width, int height, TileConfig tile, int col) {
        if (tile == null) {
            return;
        }
        String text = context.getString(R.string.designer_grid_badge)
                + "：" + (col + 1) + "/" + CardGrid.CELLS
                + " · " + DesignerSizeBadge.labelOf(tile.spanOf());
        drawBadgeAboveHint(canvas, width, height, text);
    }

    /**
     *
     * <p>显示「字号 · 大（2/3）」这样的形式：既说清当前是哪一项、哪一档，
     * 也说清它在几档里的第几档——用户看不到滑条，只能靠这个数字知道「再按一下会不会到顶」。
     *
     * <p>位置与配色和 {@link #drawGridBadge} 完全一致（同一个位置、同一支画笔、同一个底色），
     * 因为两者互斥不会同时出现：进样式段时换画这一个，退出后换回格号。
     *
     * @param canvas 画布
     * @param width  覆盖层宽度
     * @param height 覆盖层高度
     * @param style  样式段状态（当前项与档位）
     * @param tile   当前选中的磁贴；null 时不画
     */
    void drawStyleBadge(Canvas canvas, int width, int height,
                        DesignerStyleSession style, TileConfig tile) {
        if (style == null || tile == null) {
            return;
        }
        int value = style.valueOf(tile);
        String text = style.itemName() + " · " + style.valueName(value)
                + "（" + (value + 1) + "/" + style.itemCount() + "）";
        drawBadgeAboveHint(canvas, width, height, text);
    }

    /** 在提示条正上方画一枚胶囊底 + 居中文案（格号徽标与样式徽标共用这一处几何）。 */
    private void drawBadgeAboveHint(Canvas canvas, int width, int height, String text) {
        float pad = 8f * density();
        float boxHeight = textPaint.getTextSize() + pad * 2;
        float boxWidth = textPaint.measureText(text) + pad * 4;
        // 提示条本身的高度也算出来：徽标贴在它上面，两者不重叠
        float hintBoxHeight = textPaint.getTextSize() + 20f * density();
        float left = (width - boxWidth) / 2f;
        float top = height - hintBoxHeight - boxHeight - 24f * density();
        frameRect.set(left, top, left + boxWidth, top + boxHeight);
        canvas.drawRoundRect(frameRect, boxHeight / 2f, boxHeight / 2f, hintPaint);
        canvas.drawText(text, left + pad * 2, top + pad + textPaint.getTextSize(), textPaint);
    }

    /** 磁贴矩形 → 外扩后的高亮框。 */
    private RectF toFrame(Rect source) {
        float inset = FRAME_INSET_DP * density();
        frameRect.set(source.left - inset, source.top - inset,
                source.right + inset, source.bottom + inset);
        return frameRect;
    }

    /** 文案 key → 界面文案；未知 key 原样显示，不吞掉信息。 */
    private String labelOf(String labelKey) {
        int res = labelResOf(labelKey);
        return res == 0 ? labelKey : context.getString(res);
    }

    /**
     * 文案 key → 字符串资源 id；未知 key 返回 0（由调用方原样显示）。
     *
     * 圈复杂度已经贴着上限。表也只该有一份——文案 key 的真相在
     * {@code DesignerTileCatalog} 的注册表里，这里只是「key → 资源」的映射。
     */
    private static int labelResOf(String labelKey) {
        if (labelKey == null) {
            return 0;
        }
        Integer res = LABEL_RES_OF.get(labelKey);
        return res == null ? 0 : res;
    }

    /** 文案 key → 资源 id 的只读表；注册表新增磁贴时这里补一行。 */
    private static final Map<String, Integer> LABEL_RES_OF = new HashMap<String, Integer>();

    static {
        LABEL_RES_OF.put("tile_music", R.string.designer_tile_music);
        LABEL_RES_OF.put("tile_weather", R.string.designer_tile_weather);
        LABEL_RES_OF.put("tile_tire", R.string.designer_tile_tire);
        LABEL_RES_OF.put("tile_clock", R.string.designer_tile_clock);
        LABEL_RES_OF.put("tile_vehicle", R.string.designer_tile_vehicle);
        LABEL_RES_OF.put("tile_mileage", R.string.designer_tile_mileage);
        LABEL_RES_OF.put("tile_energy", R.string.designer_tile_energy);
        LABEL_RES_OF.put("tile_widget", R.string.designer_tile_widget);
        LABEL_RES_OF.put("tile_embed", R.string.designer_tile_embed);
        LABEL_RES_OF.put("tile_combined", R.string.designer_tile_combined);
    }

    private void initPaints() {
        framePaint.setStyle(Paint.Style.STROKE);
        framePaint.setStrokeWidth(FRAME_STROKE_DP * density());
        framePaint.setColor(context.getResources().getColor(R.color.focus_border));
        idlePaint.setStyle(Paint.Style.STROKE);
        idlePaint.setStrokeWidth(IDLE_STROKE_DP * density());
        idlePaint.setColor(context.getResources().getColor(R.color.fg));
        idlePaint.setAlpha(IDLE_ALPHA);
        // 幽灵描边：与未选中框同色同宽，只换成虚线——卡片里面一个字都不压，
        // 「这块没启用」全靠这条虚线表达（见 GhostTileStyle 与 DESIGN.md §9）
        ghostPaint.setStyle(Paint.Style.STROKE);
        ghostPaint.setStrokeWidth(IDLE_STROKE_DP * density());
        ghostPaint.setColor(context.getResources().getColor(R.color.fg));
        ghostPaint.setAlpha(IDLE_ALPHA);
        ghostPaint.setPathEffect(new DashPathEffect(new float[]{
                GHOST_DASH_DP * density(), GHOST_GAP_DP * density()}, 0f));
        hintPaint.setStyle(Paint.Style.FILL);
        hintPaint.setColor(hintBgColor);
        dropPaint.setStyle(Paint.Style.FILL);
        dropPaint.setColor(context.getResources().getColor(R.color.focus_border));
        // 因此不新增色值；影子只在拖动那几个帧里画，平时一行都走不到。
        // 宽度在 drawLiftShadow 里按 dp 现算（不是固定 3dp），这里不预设。
        liftShadowPaint.setStyle(Paint.Style.STROKE);
        liftShadowPaint.setColor(context.getResources().getColor(R.color.designer_scrim));
        liftShadowPaint.setAlpha(LIFT_SHADOW_ALPHA);
        liftEdgePaint.setStyle(Paint.Style.STROKE);
        liftEdgePaint.setStrokeWidth(FRAME_STROKE_DP * density());
        liftEdgePaint.setColor(context.getResources().getColor(R.color.fg));
        liftEdgePaint.setAlpha(LIFT_EDGE_ALPHA);
        textPaint.setColor(context.getResources().getColor(R.color.fg));
        textPaint.setTextSize(context.getResources().getDimension(R.dimen.text_card_body));
    }

    private int cardRadius() {
        return Math.round(context.getResources().getDimension(R.dimen.card_radius));
    }

    private float density() {
        return context.getResources().getDisplayMetrics().density;
    }
}
