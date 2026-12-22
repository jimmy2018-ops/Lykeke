package com.lykeke.launcher.desktop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.KeyEvent;
import android.view.ViewGroup;

import com.lykeke.launcher.R;
import com.lykeke.launcher.designer.DockDesigner;

/**
 *
 * <p><b>它是一个「层」而不是第二套编辑模型</b>：挂在 {@link DesignerOverlayView} 里面，
 * 与磁贴编辑走<b>同一个覆盖层、同一条按键入口</b>。用户看到的差别只有两处：
 * 框住的是 Dock 的槽位（底边一排），顶部标题写着「正在编辑 Dock」。
 *
 * <p><b>为什么不能和磁贴混在一起</b>：磁贴是「显不显示 / 多大 / 第几格」，Dock 槽位是
 * 「什么类型 / 排第几个」——两套对象、两套落盘键、两套回滚快照。混进一个列表，
 * 用户按一次方向键就会同时改动两层的东西。
 *
 * <p><b>交互</b>（方向键全通路，触摸屏只是加分）：
 * <ul>
 *   <li>左右键：与相邻槽位换位，选中态跟过去；</li>
 *       已占满的类型自动跳过；</li>
 *   <li>确认键：确定并立即落盘；返回键：放弃并回滚。</li>
 * </ul>
 *
 * <p><b>落盘归谁</b>：本类不写存储。{@link DockDesigner#exit(boolean)} 把确认 / 回滚交给
 * {@link INavBarController#exitReorderMode(boolean)}——Dock 槽位本来就有的事务，
 * 「熄火即断电」因此不需要第二份实现。
 *
 * <p><b>零新增令牌</b>：颜色取 {@code focus_border} / {@code fg} / {@code overlay_scrim}，
 * 尺寸取 {@code card_radius} / {@code text_card_body}，描边宽度是本类的画法常量。
 */
final class DockDesignerLayer {

    /** 本层改完槽位后宿主要做的事。 */
    interface Host {

        /** 槽位清单已变，请刷新 Dock 显示。 */
        void onDockChanged();

        /**
         * 本层已经结束（确认或放弃），宿主据此收掉覆盖层。
         *
         * @param saved true 表示已落盘，false 表示已回滚
         */
        void onDockExit(boolean saved);
    }

    /** 槽位焦点环外扩距离（dp）：与磁贴高亮框同一口径，不新增 dimens 条目。 */
    private static final float FRAME_INSET_DP = 6f;

    /** 选中描边宽度（dp）。 */
    private static final float FRAME_STROKE_DP = 3f;

    /** 未选中描边宽度（dp）。 */
    private static final float IDLE_STROKE_DP = 1f;

    /** 未选中槽位的描边透明度（与磁贴未选中框同值）。 */
    private static final int IDLE_ALPHA = 0x66;

    /** 提示条 / 标题条的内边距（dp）。 */
    private static final float PAD_DP = 10f;

    private final Context context;
    private final DockDesigner designer;
    /** 槽位视图的坐标来源（Dock 快捷行）；null 表示没接 Dock，本层只画标题。 */
    private final ViewGroup dock;
    private final Paint framePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint idlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect bounds = new Rect();
    private final RectF box = new RectF();

    /**
     * @param context  取色与字号（全部走既有资源令牌）
     * @param designer Dock 槽位编辑器
     * @param dock     槽位视图容器，几何按它在容器里找；可为 null
     */
    DockDesignerLayer(Context context, DockDesigner designer, ViewGroup dock) {
        this.context = context;
        this.designer = designer;
        this.dock = dock;
        initPaints();
    }

    /** 当前是否在编辑 Dock；未进入时本层一次都不画、一个键都不吃。 */
    boolean isEditing() {
        return designer != null && designer.isEditing();
    }

    /**
     * 编辑态按键。
     *
     * @return true 表示本层已处理；false 表示不归本层（如长按菜单键），交回覆盖层
     */
    boolean handleKey(int keyCode, Host host) {
        if (!isEditing()) {
            return false;
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return move(-1, host);
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return move(1, host);
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return cycleType(host);
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                return finish(true, host);
            case KeyEvent.KEYCODE_BACK:
                return finish(false, host);
            default:
                return false;
        }
    }

    /**
     * 与相邻槽位换位；已在边界时吞掉按键。
     *
     * <p>换的是控制器槽位的内容，两格的类型与动作一起搬过去——不会出现
     * 「位置换了、动作没换」的半新半旧状态。
     */
    private boolean move(int direction, Host host) {
        if (designer.move(direction)) {
            host.onDockChanged();
        }
        return true;
    }

    /** 上下键循环该槽位的类型。 */
    private boolean cycleType(Host host) {
        if (designer.cycleType()) {
            host.onDockChanged();
        }
        return true;
    }

    /** 确认 / 放弃：先退出本层（含落盘或回滚），再让宿主收掉覆盖层。 */
    boolean finish(boolean save, Host host) {
        designer.exit(save);
        host.onDockExit(save);
        return true;
    }

    /**
     * 画本层：槽位高亮框 + 顶部「正在编辑 Dock」标题。
     *
     * @param canvas  覆盖层画布
     * @param overlay 覆盖层，坐标系原点
     */
    void draw(Canvas canvas, DesignerOverlayView overlay) {
        if (!isEditing()) {
            return;
        }
        drawSlots(canvas, overlay);
        drawTitle(canvas, overlay.getWidth(), overlay.statusStripBottom());
    }

    /** 逐个可编辑槽位画框：几何按 {@link TileTag} 上的槽位 token 在 Dock 行里找。 */
    private void drawSlots(Canvas canvas, DesignerOverlayView overlay) {
        if (dock == null) {
            return;
        }
        int selected = designer.selectedIndex();
        for (int i = 0; i < designer.count(); i++) {
            int slotIndex = designer.slotAt(i);
            if (TileTagGeometry.boundsOf(dock, overlay, DockDesigner.slotToken(slotIndex),
                    bounds)) {
                drawSlot(canvas, slotIndex, slotIndex == selected);
            }
        }
    }

    /** 单个槽位的框：选中画粗描边 + 「类型 · 第几位」标签，未选中画细线。 */
    private void drawSlot(Canvas canvas, int slotIndex, boolean selected) {
        float inset = FRAME_INSET_DP * density();
        box.set(bounds.left - inset, bounds.top - inset,
                bounds.right + inset, bounds.bottom + inset);
        float radius = context.getResources().getDimension(R.dimen.card_radius);
        if (!selected) {
            canvas.drawRoundRect(box, radius, radius, idlePaint);
            return;
        }
        canvas.drawRoundRect(box, radius, radius, framePaint);
        String label = labelOf(designer.typeAt(slotIndex)) + " · 第 " + (slotIndex + 1) + " 位";
        float baseline = bounds.top - inset - textPaint.getTextSize() * 0.4f;
        canvas.drawText(label, bounds.left, baseline, textPaint);
    }

    /**
     * 顶部标题：明确告诉用户「现在改的是 Dock，不是桌面磁贴」。
     *
     * 用户按了方向键却看见磁贴动了（或者反过来），会认定编辑功能坏了。
     *
     * 贴在屏幕顶边（#120），标题若仍画在 {@code pad*2} 处会与状态条叠在一起。
     * 这里按「状态条高度 + 一条间距」下移，两处都不需要知道对方的字体档。
     *
     * @param canvas   覆盖层画布
     * @param width    覆盖层宽度
     * @param topInset 状态条占掉的高度（含留白）；0 表示没有状态条（单测路径）
     */
    void drawTitle(Canvas canvas, int width, float topInset) {
        String text = context.getString(R.string.designer_dock_title);
        float pad = PAD_DP * density();
        float boxHeight = textPaint.getTextSize() + pad * 2;
        float boxWidth = textPaint.measureText(text) + pad * 4;
        float left = (width - boxWidth) / 2f;
        float top = topInset + pad * 2;
        box.set(left, top, left + boxWidth, top + boxHeight);
        canvas.drawRoundRect(box, boxHeight / 2f, boxHeight / 2f, hintPaint);
        canvas.drawText(text, left + pad * 2, top + pad + textPaint.getTextSize(), textPaint);
    }

    /** 标题盒的高度（含上下留白），供覆盖层算「标题压到第几 px」用。 */
    float titleHeight() {
        return textPaint.getTextSize() + PAD_DP * density() * 4;
    }

    /**
     * 槽位类型 → 界面文案；未知类型显示「动作」，不吞掉信息。
     *
     * {@code R.string.*} 在新版 AGP 里不保证是编译期常量，{@code case} 标签只认常量。
     */
    private String labelOf(String type) {
        if (INavBarController.SLOT_TYPE_CLOCK.equals(type)) {
            return context.getString(R.string.designer_dock_type_clock);
        }
        if (INavBarController.SLOT_TYPE_LYRIC.equals(type)) {
            return context.getString(R.string.designer_dock_type_lyric);
        }
        if (INavBarController.SLOT_TYPE_MEDIA.equals(type)) {
            return context.getString(R.string.designer_dock_type_media);
        }
        if (INavBarController.SLOT_TYPE_CLIMATE.equals(type)) {
            return context.getString(R.string.designer_dock_type_climate);
        }
        if (INavBarController.SLOT_TYPE_FAN.equals(type)) {
            return context.getString(R.string.designer_dock_type_fan);
        }
        if (INavBarController.SLOT_TYPE_ICON.equals(type)) {
            return context.getString(R.string.designer_dock_type_icon);
        }
        if (INavBarController.SLOT_TYPE_SEPARATOR.equals(type)) {
            return context.getString(R.string.designer_dock_type_separator);
        }
        if (INavBarController.SLOT_TYPE_EMPTY.equals(type)) {
            return context.getString(R.string.designer_dock_type_empty);
        }
        return context.getString(R.string.designer_dock_type_action);
    }

    /**
     * 提示条后缀（拼在 {@code R.string.designer_hint} 后面）。
     *
     * <p>四句与 {@link #handleKey} 的分支逐条对应，不写做不到的事。
     */
    static String hintSuffix() {
        return " · 左右键换位 · 上下键换类型 · 确认键保存 · 返回键放弃";
    }

    /** 颜色与字号全部取既有令牌：本轮零新增色值与尺寸。 */
    private void initPaints() {
        framePaint.setStyle(Paint.Style.STROKE);
        framePaint.setStrokeWidth(FRAME_STROKE_DP * density());
        framePaint.setColor(context.getResources().getColor(R.color.focus_border));
        idlePaint.setStyle(Paint.Style.STROKE);
        idlePaint.setStrokeWidth(IDLE_STROKE_DP * density());
        idlePaint.setColor(context.getResources().getColor(R.color.fg));
        idlePaint.setAlpha(IDLE_ALPHA);
        hintPaint.setStyle(Paint.Style.FILL);
        hintPaint.setColor(context.getResources().getColor(R.color.overlay_scrim));
        textPaint.setColor(context.getResources().getColor(R.color.fg));
        textPaint.setTextSize(context.getResources().getDimension(R.dimen.text_card_body));
    }

    private float density() {
        return context.getResources().getDisplayMetrics().density;
    }
}
