package com.lykeke.launcher.desktop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

import com.lykeke.launcher.R;
import com.lykeke.launcher.designer.DesignerController;
import com.lykeke.launcher.designer.DesignerPalette;
import com.lykeke.launcher.designer.DesignerPages;
import com.lykeke.launcher.designer.DesignerStatus;
import com.lykeke.launcher.designer.DesignerStatusBar;
import com.lykeke.launcher.designer.DesignerViewport;
import com.lykeke.launcher.designer.IDesignerController;

import java.util.HashMap;
import java.util.Map;

/**
 *
 * <p><b>与既有的「提示条」不是一回事</b>：{@link DesignerOverlayPainter#drawHint} 画的是
 * <b>怎么操作</b>（双击调大小 · 拖动换位…），本条画的是<b>现在是什么状态</b>——
 * 正在编辑哪个模式、选中了哪一块、上一次保存成功没有。两者同时存在、位置分开：
 * 状态条贴屏幕顶边，提示条贴底边，中间的编辑区一个像素都不占。
 *
 * <p><b>三段各按角色取色</b>（{@link DesignerPalette}）：模式名走标题色、选中项走正文色、
 * 保存结果成功走次要色、失败走警示色。换预设就是换一个整数，本类不用改一行取色代码。
 * 即使保存失败，也只有第三段变红——整条变红会让「模式名」这类信息一起变得难读。
 *
 * <p><b>为什么单独一个类</b>：{@link DesignerOverlayView} 已 325 纯代码行，
 * 状态条的取色、排版、三段拼接自成一块，塞回覆盖层会把它推回门槛上。
 *
 * <p><b>方向键可达</b>：本条只显示、不吃按键——覆盖层持有焦点，状态条不抢焦点、
 * 也不作为可聚焦控件参与遍历。用户改状态全靠方向键，本条随时把改完的结果显示出来，
 * 因此方向键路径天然完整；读数由 {@link #describe} 产出，单测可直接断言。
 *
 * <p><b>取色在构造 / 换档时做一次</b>：{@code onDraw} 那条路上每帧都要铺一次底，
 * 每帧查资源在 IMX6 上是白扔的开销（与 {@link DesignerOverlayPainter} 同一口径）。
 */
final class DesignerStatusStrip {

    /** 状态条相对屏幕顶边的留白（dp）。 */
    private static final float TOP_INSET_DP = 6f;

    /** 状态条内文与边框的内边距（dp）。 */
    private static final float PAD_DP = 8f;

    /** 三段之间的分隔符。 */
    private static final String SEPARATOR = " ｜ ";

    private final Context context;
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF barRect = new RectF();

    /** 当前角色色板预设索引；换预设时由 {@link #setPaletteIndex(int)} 更新。 */
    private int paletteIndex = DesignerPalette.DEFAULT_INDEX;

    /** 当前是否夜间档；由 {@link #setNightMode(boolean)} 更新。 */
    private boolean night;

    /** 最近一次保存结论；null 表示本次编辑还没保存过。 */
    private DesignerStatus status;

    /** 上一帧状态条顶边的 y（px）；没画过时无意义。 */
    private float lastTopInset;

    /** 是否画过至少一帧（决定 {@link #bottom()} 能不能给出有效值）。 */
    private boolean hasSize;

    /** 磁贴 token → 中文名的翻译口（domain 层不认识 R.string，故由此注入）。 */
    private final DesignerStatusBar.LabelSource labels = new DesignerStatusBar.LabelSource() {
        @Override
        public String labelOf(String labelKey, String tileId) {
            return nameOf(labelKey, tileId);
        }
    };

    /**
     * @param context 取字号与密度
     */
    DesignerStatusStrip(Context context) {
        this.context = context;
        textPaint.setTextSize(context.getResources().getDimension(R.dimen.text_card_body));
        barPaint.setStyle(Paint.Style.FILL);
        updateBarColor();
    }

    /**
     * 换角色色板预设并立即让下一帧生效。
     *
     * @param index 预设索引；越界按出厂档处理（不抛异常）
     */
    void setPaletteIndex(int index) {
        this.paletteIndex = DesignerPalette.normalize(index);
        updateBarColor();
    }

    /**
     * 换日夜档。
     *
     * @param night true 表示夜间档
     */
    void setNightMode(boolean night) {
        if (this.night == night) {
            return;
        }
        this.night = night;
        updateBarColor();
    }

    /** 当前预设索引（单测与状态条自述用）。 */
    int paletteIndex() {
        return paletteIndex;
    }

    /** 当前是否夜间档。 */
    boolean isNight() {
        return night;
    }

    /**
     * 记下最近一次保存结论。
     *
     * @param status 结论；null 表示「本次编辑尚未保存」，不抛异常
     */
    void setStatus(DesignerStatus status) {
        this.status = status;
    }

    /** 当前记着的保存结论；没保存过时为 null。 */
    DesignerStatus status() {
        return status;
    }

    /**
     * 按控制器当前状态出一份状态条读数（三段）。
     *
     * <p>给单测与无障碍朗读用：方向键改完任何一项之后，下一次重绘拿到的就是新读数，
     * 「方向键可达」因此在数据层面可断言，不必依赖截图。
     *
     * @param controller 设计器；可为 null
     * @return 三段读数，永不为 null
     */
    DesignerStatusBar.Snapshot describe(IDesignerController controller) {
        DesignerStatusBar.Snapshot base = DesignerStatusBar.of(controller, labels, status);
        if (!(controller instanceof DesignerController)) {
            return base;
        }
        // 页号拼在第一段模式名后面（「壁纸模式 · 第 2 / 3 页」），不新增第五段：
        // 状态条是一行胶囊，多一段文字在多语言下定宽档会挤爆。
        int page = ((DesignerController) controller).currentPage();
        return base.withModeText(base.modeText() + " · " + DesignerPages.describe(page));
    }

    /**
     * 状态条底边的 y 坐标（px）。
     *
     * <p>给 Dock 编辑层用：它的「正在编辑底栏」标题要画在状态条下方，
     * 否则两条横条会叠在一起。取不到尺寸时返回 0（标题退回顶边，不出屏）。
     *
     * @return 状态条底边 y；视口不可用时为 0
     */
    float bottom() {
        if (!hasSize) {
            return 0f;
        }
        return lastTopInset + barHeight();
    }

    /** 状态条自身的高度（px，含上下内边距）。 */
    private float barHeight() {
        return textPaint.getTextSize() + PAD_DP * density() * 2;
    }

    /** 画状态条。
     *
     * @param canvas   覆盖层画布
     * @param viewport 当前视口（宽高与缩放比）；null 或不可用时整条不画
     * @param text     三段读数；null 时不画
     */
    void draw(Canvas canvas, DesignerViewport viewport, DesignerStatusBar.Snapshot text) {
        if (canvas == null || viewport == null || !viewport.isUsable() || text == null) {
            hasSize = false;
            return;
        }
        String[] parts = {
                text.modeText(), SEPARATOR + text.selectionText(),
                SEPARATOR + text.saveText(), SEPARATOR + viewport.label(),
        };
        float pad = PAD_DP * density();
        float contentWidth = measure(parts);
        float boxWidth = Math.min(viewport.canvasWidth() - pad * 2, contentWidth + pad * 4);
        float boxHeight = textPaint.getTextSize() + pad * 2;
        float left = (viewport.canvasWidth() - boxWidth) / 2f;
        float top = TOP_INSET_DP * density();
        lastTopInset = top;
        hasSize = true;
        barRect.set(left, top, left + boxWidth, top + boxHeight);
        canvas.drawRoundRect(barRect, boxHeight / 2f, boxHeight / 2f, barPaint);
        drawParts(canvas, parts, left + pad * 2, top + pad + textPaint.getTextSize(), text);
    }

    /** 逐段画文字：前三段按角色取色，末段（视口读数）固定用次要色。 */
    private void drawParts(Canvas canvas, String[] parts, float startX, float baseline,
                           DesignerStatusBar.Snapshot text) {
        DesignerPalette.Role[] roles = {
                DesignerPalette.Role.TITLE, DesignerPalette.Role.BODY,
                text.saveRole(), DesignerPalette.Role.MUTED,
        };
        float x = startX;
        for (int i = 0; i < parts.length; i++) {
            textPaint.setColor(DesignerPalette.colorOf(roles[i], paletteIndex, night));
            canvas.drawText(parts[i], x, baseline, textPaint);
            x += textPaint.measureText(parts[i]);
        }
    }

    /** 四段文字的总宽（px）。 */
    private float measure(String[] parts) {
        float width = 0f;
        for (String part : parts) {
            width += textPaint.measureText(part);
        }
        return width;
    }

    /**
     * 文案 key → 中文名。
     *
     * <p>与 {@link DesignerOverlayPainter} 的取表口径一致：注册表的真相在
     * {@code DesignerTileCatalog}，这里只是「key → 资源」的映射；未知 key 原样显示，
     * 不吞掉信息。
     */
    private String nameOf(String labelKey, String tileId) {
        int res = labelResOf(labelKey);
        if (res != 0) {
            return context.getString(res);
        }
        if (labelKey != null && labelKey.length() > 0) {
            return labelKey;
        }
        return String.valueOf(tileId);
    }

    /** 文案 key → 字符串资源 id；未知 key 返回 0。 */
    private static int labelResOf(String labelKey) {
        if (labelKey == null) {
            return 0;
        }
        Integer res = LABEL_RES_OF.get(labelKey);
        return res == null ? 0 : res;
    }

    /** 换预设 / 换档之后重算底条颜色；文字色在 {@link #drawParts} 里逐段取。 */
    private void updateBarColor() {
        barPaint.setColor(DesignerPalette.colorOf(
                DesignerPalette.Role.BACKGROUND, paletteIndex, night));
    }

    /**
     * 文案 key → 资源 id 的只读表。
     *
     * 分支已到 9 个，圈复杂度贴着上限；表也只该有一份——文案 key 的真相在
     * {@code DesignerTileCatalog} 的注册表里，这里只是「key → 资源」的映射。
     */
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

    private float density() {
        return context.getResources().getDisplayMetrics().density;
    }
}
