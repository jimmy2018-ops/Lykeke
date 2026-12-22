package com.lykeke.launcher.desktop;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * 底栏应用槽位段（ui 层）：横排最多 {@value #CELLS} 个 {@link DockAppSlotView}。
 *
 * <p>从 {@link DockBarView} 抽出来只为一件事：底栏容器已经贴着单文件行数上限，
 * 应用槽位段自己的「建 / 复用 / 绑 / 转发」不该继续堆在它里面。
 *
 * 后 2 个应用槽不再上屏。清单本身仍有 {@link IDockAppSlots#MAX_APP_SLOTS} 格，
 * 用户的选择不丢，只是底栏一行放不下全部——拖拽换位也只在看得见的这 2 格里进行。
 *
 * {@link DockAppSlotLayout#isHidden}：只有「明确没装」才隐藏；已装但取不到图标仍要显示
 * （继续画通用轮廓），否则用户装了应用却看不见，更糟。隐藏之后剩下的格紧挨着排，
 * 本段宽度由 {@link DockBarView} 按<b>可见格数</b>重算（不再固定两格宽）。
 *
 * <p><b>职责边界</b>：本类不落盘、不读存储、不判系统版本；清单只读
 * {@link IDockAppSlots}，图标经 {@link AppIcons} 现取（取不到回落占位）。
 *
 * <p><b>空表合法</b>：没有一格可显示时整段 {@code GONE}——底栏退化为纯动作槽位，
 * 不留空白格，焦点遍历也不会停在一格看不见的地方。
 *
 * <p><b>无触摸屏</b>：槽位按创建顺序即焦点遍历顺序，方向键在槽位间移动、确认键触发。
 *
 * <p><b>触摸拖拽</b>：长按一格起拖、过中线实时换位、抬手一次落盘（{@link SlotDragReorder}）。
 * 拖拽只改本地的「可见项下标表」与视图顺序，<b>拖拽中途不落盘</b>；取消（多指 / BACK / 被上层抢走）
 * 按 {@link IDockAppSlots#getSlots()} 重画，回到拖前顺序。按键路径一字未改。
 *
 * <p><b>隐藏项不许被拖丢</b>：落盘的那份清单是「可见项按新顺序 + 其余项按原顺序」拼回来的
 * （{@link DockAppSlotLayout#reorder}），未安装项与排在 2 格之后的项都原样留在配置里。
 */
final class DockAppSlotRow extends LinearLayout implements IDockAppSlots.Listener {

    /** 本段最多几格：一格一份宽，横向只排得下 2 格。 */
    static final int CELLS = 2;

    private final IDockAppSlots slots;
    private final SlotDragReorder drag;
    /** 当前上屏项在清单里的下标（按视图顺序）；拖拽换位改的就是它。 */
    private final List<Integer> shown = new ArrayList<Integer>();
    private String boundKey;
    /** 可见格数变化时的出口，由 {@link DockBarView} 重算本段宽度。 */
    private Runnable onVisibleCountChanged;
    private DockBarView.OnAppSlotActivate activate;

    /** 换位：视图已由拖拽器移好，这里只跟着改下标表。 */
    private final SlotDragReorder.Listener dragListener = new SlotDragReorder.Listener() {
        @Override
        public void onSwap(int from, int to) {
            SlotDragReorder.moveInPlace(shown, from, to);
        }

        @Override
        public void onDragEnd(boolean committed) {
            rebind(committed ? reordered() : rowsOf(slots));
            if (committed && slots != null) {
                // 抬手一次落盘；隐藏项由 reorder 原样带回，不会因为没上屏就丢配置
                slots.saveSlots(reordered());
            }
        }
    };

    /**
     * @param context 宿主 Context
     * @param slots   应用槽位数据来源；为 null 时整段保持 {@code GONE}
     */
    DockAppSlotRow(Context context, IDockAppSlots slots) {
        super(context);
        this.slots = slots;
        setOrientation(HORIZONTAL);
        setGravity(android.view.Gravity.CENTER_VERTICAL);
        setFocusable(false);            // 焦点只落在槽位上，容器本身不抢
        setVisibility(GONE);
        drag = new SlotDragReorder(this, dragListener);
        if (slots != null) {
            slots.addListener(this);    // addListener 立刻回调一次，槽位在这里建好
        }
    }

    /** 槽位点击 / 确认键回调，由底栏容器转发给宿主。 */
    void setOnAppSlotActivate(DockBarView.OnAppSlotActivate l) {
        this.activate = l;
    }

    /**
     * 可见格数变化回调（宿主据此重算本段宽度）。
     *
     * @param l 回调；null 表示不通知
     */
    void setOnVisibleCountChanged(Runnable l) {
        this.onVisibleCountChanged = l;
        notifyVisibleCount();
    }

    /** 当前渲染出的槽位数（= 可见格数）；未绑定时为 0。 */
    int slotCount() {
        return getChildCount();
    }

    /** 当前可见格数，夹在本段上限内；宿主算宽度用。 */
    int visibleCells() {
        return DockAppSlotLayout.cellsOf(getChildCount(), CELLS);
    }

    @Override
    public void onSlotsChanged(List<AppItem> updated) {
        if (drag.isDragging()) {
            return;                     // 拖拽中宿主回推清单：格子正跟着手指，不许重画
        }
        rebind(updated);
    }

    /**
     * 重新现取一遍安装状态并重画（回到桌面 / 装完应用后由宿主调）。
     *
     * <p>与 {@link #onSlotsChanged} 的差别只是「不依赖清单变化事件」——安装 / 卸载
     * 不会改清单，但会改可见性。
     */
    void refresh() {
        if (drag.isDragging()) {
            return;
        }
        rebind(rowsOf(slots));
    }

    /**
     * 按清单重画：先算出哪几格该上屏，再逐格绑图标与已装态。
     *
     * <p>隐藏的格<b>不建视图</b>（不是 {@code GONE}）：整格不画底、不画图标，也不占焦点。
     */
    private void rebind(List<AppItem> updated) {
        List<AppItem> source = updated == null ? new ArrayList<AppItem>() : updated;
        List<AppItem> visible = new ArrayList<AppItem>();
        List<AppIcons.Slot> resolved = new ArrayList<AppIcons.Slot>();
        List<Integer> configs = new ArrayList<Integer>();
        for (int i = 0; i < source.size() && visible.size() < CELLS; i++) {
            AppItem item = source.get(i);
            AppIcons.Slot slot = item == null ? null
                    : AppIcons.resolve(getContext(), item.getPackageName());
            if (DockAppSlotLayout.isHidden(item, slot)) {
                continue;               // 未安装：整格隐藏；未配置：不建格
            }
            visible.add(item);
            resolved.add(slot);
            configs.add(i);
        }
        String key = keyOf(visible, resolved);
        if (key.equals(boundKey)) {
            notifyVisibleCount();       // 内容没变：不重建视图、不闪（早期迭代防抖）
            return;
        }
        boundKey = key;
        ensureViews(visible.size());
        shown.clear();
        shown.addAll(configs);
        for (int i = 0; i < visible.size(); i++) {
            DockAppSlotView view = (DockAppSlotView) getChildAt(i);
            AppIcons.Slot slot = resolved.get(i);
            // 已装但没图标：icon 为 null、installed 为 true → 保留通用轮廓，不隐藏
            view.bind(visible.get(i), slot.icon(), slot.installed());
        }
        setVisibility(visible.isEmpty() ? GONE : VISIBLE);
        notifyVisibleCount();
        requestLayout();
    }

    /** 绑定指纹：包名 + 已装态。任一项变了才需要重画。 */
    private static String keyOf(List<AppItem> visible, List<AppIcons.Slot> resolved) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < visible.size(); i++) {
            out.append(visible.get(i).getPackageName()).append(':')
                    .append(resolved.get(i).installed()).append('|');
        }
        return out.toString();
    }

    /** 拖拽后的完整清单：可见项按当前顺序在前，其余项按原顺序在后。 */
    private List<AppItem> reordered() {
        return DockAppSlotLayout.reorder(rowsOf(slots), toArray(shown));
    }

    private static int[] toArray(List<Integer> values) {
        int[] out = new int[values.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = values.get(i);
        }
        return out;
    }

    private void notifyVisibleCount() {
        if (onVisibleCountChanged != null) {
            onVisibleCountChanged.run();
        }
    }

    /** 把本段宽度均分给每格：格子自己据此判断整条应用名放不放得下。 */
    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        int count = getChildCount();
        if (count <= 0) {
            return;
        }
        int each = (w - getPaddingLeft() - getPaddingRight()) / count;
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            if (child instanceof DockAppSlotView) {
                ((DockAppSlotView) child).setLabelWidth(each);
            }
        }
    }

    /**
     * 起拖那一笔：不需要复制清单——「当前顺序」就是 {@link #shown} 这张下标表，
     * 抬手时才用 {@link #reordered()} 拼回完整清单落盘。
     *
     * <p>「是否拖拽中」以拖拽器的 {@link SlotDragReorder#isDragging()} 为准，这里不另记一份标志——
     * 普通点击也会走到 DOWN，自记标志一旦置上而没起拖就再也回不来，整行会永远停止重画。
     */
    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        return drag.onIntercept(e);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        return drag.onTouch(e);
    }

    /** 数据来源的当前清单快照；来源缺失时为空表。 */
    private static List<AppItem> rowsOf(IDockAppSlots source) {
        return source == null ? new ArrayList<AppItem>() : source.getSlots();
    }

    /** 槽位数量与可见格数对齐；多退少补，避免每次回调都 new。 */
    private void ensureViews(int count) {
        while (getChildCount() > count) {
            drag.detachFrom(getChildAt(getChildCount() - 1));
            removeViewAt(getChildCount() - 1);
        }
        while (getChildCount() < count) {
            addSlotView();
        }
    }

    /** 加一格：宽度等分本段（本段总宽由 {@link DockBarView} 按可见格数给定）。 */
    private void addSlotView() {
        DockAppSlotView slot = new DockAppSlotView(getContext());
        slot.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        slot.setOnActivate(new DockAppSlotView.OnActivate() {
            @Override
            public void onActivate(AppItem item, boolean present) {
                if (activate != null) {
                    activate.onAppSlotActivate(item, present);
                }
            }
        });
        drag.attachTo(slot);            // 触摸路径：长按起拖
        addView(slot);
    }

    /**
     *
     * <p><b>为什么转发而不是各格自己判</b>：「当前是哪一档外观」只有一处真相。
     *
     * @param primary  主文字色
     * @param muted    弱文字色
     * @param mode     日夜档（未判定按日间）
     */
    void setSoftGlassLook(int primary, int muted, int mode) {
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child instanceof DockAppSlotView) {
                ((DockAppSlotView) child).setSoftGlassLook(primary, muted, mode);
            }
        }
    }

    /** 解除监听（宿主重建底栏时调用，避免回调打到已摘除的视图上）。 */
    void release() {
        drag.release();                 // 长按计时器持着格子引用，必须先摘
        if (slots != null) {
            slots.removeListener(this);
        }
    }

    /** 当前绑定的槽位视图；越界返回 null（单测与宿主核对用）。 */
    View slotAt(int index) {
        return index >= 0 && index < getChildCount() ? getChildAt(index) : null;
    }
}
