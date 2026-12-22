package com.lykeke.launcher.desktop;

import android.content.Context;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import androidx.core.content.ContextCompat;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.climate.IClimateModel;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.climate.IHvacController;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.music.NowPlaying;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;

/**
 * Dock 快捷段（ui 层）：按槽位类型建 / 复用 / 绑定子视图，维护重排选中态。
 *
 * <p>ACTION → {@link DockQuickButton}，CLOCK → {@link DockClockSlot}，LYRIC → {@link DockLyricSlot}；
 * CLIMATE → {@link DockClimateSlot}，FAN → {@link DockFanSlot}；同类型复用，
 * 跨类型直接摘掉重建。摘视图前一定先 {@code close()} 或 {@code release()}，否则时间槽的定时器与歌词槽的取词
 * 控制器还在空转。子视图按 0→2 顺序进场，即焦点遍历顺序。
 *
 * 底栏每个快捷格固定一份宽度，横向只排得下 3 格；音乐已由媒体宽格承担
 * （点宽格开音乐页），再留一个「音乐」图标就是两个入口一个意思。
 * 因此本行跳过 {@link INavBarController#ACTION_MEDIA} 动作槽，并把视图下标经
 * {@link #visible} 映射回控制器槽位下标——重排改的是<b>看得见的那几格</b>，
 * 隐藏槽位原地不动。
 *
 * <p><b>触摸拖拽</b>：重排模式下长按任一槽位起拖、过中线实时换位、抬手即确认退出（{@link SlotDragReorder}）。
 * 每次换位调 {@link INavBarController#moveSlot}（重排模式只改内存，安全可回滚），抬手 / 取消交给宿主
 * {@code DockBarView.endReorder(true)} / {@code endReorder(false)}。三种子视图都挂长按，按键路径一字未改。
 */
final class DockQuickSlotRow extends LinearLayout {

    /** 动作槽被按下时的出口：执行动作，或在重排模式下保存退出。 */
    interface OnActivate {
        void onActivate(String action);
    }

    /** 槽位类型被循环切换后的回调。 */
    interface OnChanged {
        void onChanged(int slotIndex);
    }

    /**
     * 快捷格数量下限/兜底：没有控制器时按 3 格算。
     *
     * （见 {@link #maxCellsOf(INavBarController)}）。这个常量只剩两个用途：
     * 没有数据源时的兜底宽度，以及既有单测里「装配基线」的断言基准。
     */
    static final int MAX_CELLS = 3;

    /**
     *
     * <p><b>为什么不写死</b>：槽位总数现在可由用户调到 3~6 个，快捷格能上屏几个取决于
     * 「控制器里可显示的槽位有几个」，而不是一个编译期常量。原先写死 3 会把用户加的第 4、
     * 第 5 个槽位永远挡在屏幕外——这正是「槽位数量可调」最容易被漏掉的消费点。
     *
     * <p>真正的宽度约束由 {@code DockRowLayout} 的等比收缩负责（放不下时按同一系数缩，
     * 缩到最小宽为止），不是靠这里砍数量。
     *
     * @param source 槽位数据来源；null 时返回 {@link #MAX_CELLS}
     */
    static int maxCellsOf(INavBarController source) {
        return source == null ? MAX_CELLS : source.slotCount();
    }

    /**
     *
     * 抄的那份一旦漏抄，用户就会看到「重排里翻不过去」而设计器里翻得过去。
     */
    private static final String[] CYCLE_ORDER = INavBarController.SLOT_TYPE_ORDER;

    private final SlotDragReorder drag;
    private INavBarController controller;
    private OnActivate onActivate;
    private OnChanged onChanged;
    /** 拖拽抬手：宿主按「确认」退出重排模式并落盘。 */
    private Runnable onDragCommitted;
    /** 拖拽取消：宿主按「取消」回滚到进入重排前的顺序与类型。 */
    private Runnable onDragCancelled;
    private boolean reorderUi;
    private int selected = -1;
    /** 视图下标 → 控制器槽位下标；每次 {@link #refresh()} 按当前槽位重算。 */
    private int[] visible = new int[0];
    /** 最近一次推下来的曲目：新建歌词槽 / 媒体槽时补绑，免得类型切回来是空的。 */
    private boolean trackBound;
    private NowPlaying track;
    private String trackTitle;
    private String trackArtist;
    private boolean trackPlaying;
    /** 温度槽的只读来源；由宿主经 {@link #bindClimateSource} 灌进来，可为 null。 */
    private IClimateModel climateModel;
    private IHvacController climateController;

    /** 换位：视图下标经 {@link #visible} 翻回控制器下标；不换位次数由控制器自己除重。 */
    private final SlotDragReorder.Listener dragListener = new SlotDragReorder.Listener() {
        @Override
        public void onSwap(int from, int to) {
            if (controller != null) {
                controller.moveSlot(controllerIndexOf(from), controllerIndexOf(to));
            }
        }

        @Override
        public void onDragEnd(boolean committed) {
            Runnable exit = committed ? onDragCommitted : onDragCancelled;
            if (exit != null) {
                exit.run();             // 宿主 endReorder：退出重排态并刷新槽位
            }
        }
    };

    DockQuickSlotRow(Context context) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setFocusable(false);        // 焦点只落在槽位视图上，容器本身不抢
        drag = new SlotDragReorder(this, dragListener);
    }

    /**
     *
     * <p><b>为什么转发而不是各格自己判</b>：「当前是哪一档外观」只有一处真相，
     * 五种槽位类型各判一次就是五份可能走样的真相。
     *
     * @param primary  主图标色
     * @param muted    次图标 / 标签色
     * @param mode     日夜档（未判定按日间）
     */
    void setSoftGlassLook(int primary, int muted, int mode) {
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child instanceof DockQuickButton) {
                ((DockQuickButton) child).setSoftGlassLook(primary, muted, mode);
            } else if (child instanceof DockIconSlot) {
                ((DockIconSlot) child).setSoftGlassLook(primary, muted, mode);
            } else if (child instanceof DockClockSlot) {
                ((DockClockSlot) child).setSoftGlassLook(primary, muted, mode);
            } else if (child instanceof DockLyricSlot) {
                ((DockLyricSlot) child).setSoftGlassLook(primary, muted, mode);
            } else if (child instanceof DockMediaSlot) {
                ((DockMediaSlot) child).setSoftGlassLook(primary, muted, mode);
            } else if (child instanceof DockClimateSlot) {
                ((DockClimateSlot) child).setSoftGlassLook(primary, muted, mode);
            } else if (child instanceof DockFanSlot) {
                ((DockFanSlot) child).setSoftGlassLook(primary, muted, mode);
            }
        }
    }

    /** 绑定槽位数据来源并渲染；可重复调用，同类型子视图复用不重建（{@code null} 表示清空）。 */
    void bind(INavBarController controller) {
        this.controller = controller;
        refresh();
    }

    void setOnActivate(OnActivate l) {
        this.onActivate = l;
    }

    void setOnChanged(OnChanged l) {
        this.onChanged = l;
    }

    /** 重排模式下当前选中的槽位下标（视图下标）；非重排模式返回 -1。 */
    int selectedIndex() {
        return selected;
    }

    /** 下发重排界面态：{@code index} 为选中槽位下标，非重排模式返回 -1。 */
    void setReorderUi(boolean reorder, int index) {
        this.reorderUi = reorder;
        this.selected = reorder ? index : -1;
        // 那一支与「全站只有黑白双档」的配色铁律冲突（界面规范 §1.4）：
        // 蓝色只许留在状态四色与空调冷暖色上。改走 sg_focus_halo_*（环外反向底）。
        int highlight = DockCellChrome.selectedBgColor(getResources(), PageNightMode.mode());
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            boolean chosen = reorderUi && i == selected;
            applyReorderLook(child, reorderUi, chosen, highlight);
            if (chosen && child.isFocusable()) {
                child.requestFocus();
            }
        }
    }

    /**
     * 单个子视图的重排外观。
     *
     * <p>{@link DockIconSlot} 自己画选中底与描边（它已经是自绘 View，不想被一层背景色盖住）；
     * 其余类型统一用背景色表达。分隔线与空位<b>没有选中态</b>——它们不可获焦，
     * 涂一块高亮反而会让人以为能操作。
     */
    private static void applyReorderLook(View child, boolean reorder, boolean chosen,
                                         int highlight) {
        if (child instanceof DockQuickButton) {
            ((DockQuickButton) child).setReorderMode(reorder);
            ((DockQuickButton) child).setReorderSelected(chosen);
            return;
        }
        if (child instanceof DockIconSlot) {
            ((DockIconSlot) child).setReorderMode(reorder);
            ((DockIconSlot) child).setReorderSelected(chosen);
            return;
        }
        if (child instanceof DockFanSlot) {
            // 风量槽是自绘 View，自己画选中底与描边（理由同 DockIconSlot：一层背景色会盖住图标）
            ((DockFanSlot) child).setReorderMode(reorder);
            ((DockFanSlot) child).setReorderSelected(chosen);
            return;
        }
        if (child instanceof DockSeparatorSlot || child instanceof DockEmptySlot) {
            return;
        }
        // 未选中还原成透明（Color.TRANSPARENT 是平台常量，不另立色板令牌）
        child.setBackgroundColor(chosen ? highlight : DockCellChrome.idleFillColor());
    }

    /**
     * 静态口径：某槽位要不要出现在快捷行里。纯函数，可单测。
     *
     * <p>音乐动作由媒体宽格承担，故不占快捷格；其余类型（动作 / 时间 / 歌词 / 媒体 /
     * 必须写成「只排除那一个已知例外」，否则新类型会安静地掉出底栏。
     *
     * @param type   槽位类型
     * @param action 槽位动作（仅动作槽有值，其余为 null）
     */
    static boolean isQuickCell(String type, String action) {
        return !(INavBarController.SLOT_TYPE_ACTION.equals(type)
                && INavBarController.ACTION_MEDIA.equals(action));
    }

    /** 重新按控制器渲染全部快捷格：先重算映射，再多退少补。 */
    void refresh() {
        if (drag.isDragging()) {
            return;                     // 拖拽中宿主回推：槽位正跟着手指，不许重画
        }
        visible = visibleSlots(controller);
        int count = visible.length;
        for (int i = getChildCount() - 1; i >= count; i--) {
            dropSlot(i);
        }
        for (int i = 0; i < count; i++) {
            int slotIndex = visible[i];
            String type = controller.typeAt(slotIndex);
            if (i >= getChildCount() || !typeOf(getChildAt(i)).equals(type)) {
                if (i < getChildCount()) {
                    dropSlot(i);
                }
                addView(newSlot(type), i, slotParams(type));
            }
            bindSlot(getChildAt(i), type, slotIndex);
        }
        setReorderUi(reorderUi, selected);
        markSlotTags();
    }

    /**
     * 一格的布局参数。
     *
     * {@code weight=1} 平分，温度槽要放「22.5°」这类带小数的读数，
     * 分到的宽度不够，而它的 TextView 是 {@code setSingleLine(true)}
     * （末尾省略号），于是实测被截成「22....」——车外温度这个核心信息直接没了
     * （实拍 {@code .gbtmp/temp.png}）。
     *
     * <p>现在温度槽走 {@code wrap_content}：先按自己内容量够宽度，剩下的才由
     * 其余槽位按权重分。其他槽位行为完全不变。
     *
     * @param type 槽类型
     * @return 该类型的布局参数
     */
    private LayoutParams slotParams(String type) {
        if (INavBarController.SLOT_TYPE_CLIMATE.equals(type)
                || INavBarController.SLOT_TYPE_FAN.equals(type)) {
            return new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
        }
        return new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
    }

    /**
     * 给一格灌数据。时间槽自己走定时器、空位 / 分隔线没有数据，都只落到别处。
     *
     * @param child     该格的视图
     * @param type      槽位类型
     * @param slotIndex 控制器槽位下标
     */
    private void bindSlot(View child, String type, int slotIndex) {
        if (INavBarController.SLOT_TYPE_ACTION.equals(type)) {
            ((DockQuickButton) child).bind(controller.actionAt(slotIndex));
            return;
        }
        if (INavBarController.SLOT_TYPE_LYRIC.equals(type)) {
            if (trackBound) {
                ((DockLyricSlot) child).bindTrack(trackTitle, trackArtist, trackPlaying);
            }
            return;
        }
        if (INavBarController.SLOT_TYPE_ICON.equals(type)) {
            ((DockIconSlot) child).bind(controller.actionAt(slotIndex));
            return;
        }
        if (INavBarController.SLOT_TYPE_MEDIA.equals(type) && trackBound) {
            ((DockMediaSlot) child).bindTrack(currentTrack());
        }
    }

    /**
     * 控制器里该出现的那几个槽位下标（按原顺序）。
     *
     * <p>抽成纯函数是为了让它可单测：过滤条件一旦写错，用户就会看到「少一格」或
     * 「多出一格被挤成细条」，而界面上看不出是哪条规则错。
     *
     * 槽位总数可由用户调到 3~6，写死 3 会把第 4、5 格永远挡在屏幕外。
     * 放不下时由 {@code DockRowLayout} 等比收缩，不在这里砍。
     *
     * @param source 槽位数据来源，可为 null（返回空表）
     */
    static int[] visibleSlots(INavBarController source) {
        if (source == null) {
            return new int[0];
        }
        int[] picked = new int[Math.min(maxCellsOf(source), source.slotCount())];
        int size = 0;
        for (int i = 0; i < source.slotCount() && size < picked.length; i++) {
            if (isQuickCell(source.typeAt(i), source.actionAt(i))) {
                picked[size++] = i;
            }
        }
        if (size == picked.length) {
            return picked;
        }
        int[] trimmed = new int[size];
        System.arraycopy(picked, 0, trimmed, 0, size);
        return trimmed;
    }

    /**
     * 拖拽确认 / 取消的出口，由 {@link DockBarView} 注入。
     *
     * @param committed 抬手（true = 确认退出重排并落盘）；可为 null
     * @param cancelled 取消（false = 回滚）；可为 null
     */
    void setOnDragExit(Runnable committed, Runnable cancelled) {
        this.onDragCommitted = committed;
        this.onDragCancelled = cancelled;
    }

    /**
     * 起拖那一笔：只有重排模式才认拖拽（非重排时三个槽位单击有动作，拖拽无对象可换）。
     *
     * <p>非重排下把 DOWN 照常放行，长按计时不会启动，单击语义一字不动。
     * 门以控制器的 {@link INavBarController#isReorderMode()} 为准，不用 UI 标志
     * {@code reorderUi}——退重排时控制器先变、UI 标志后翻，那一个 tick 内若还用
     * UI 标志，已提交的数据会被再换一次位。
     */
    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        return isReordering() && drag.onIntercept(e);
    }

    /** 是否处于重排模式；控制器缺失时按非重排处理。 */
    private boolean isReordering() {
        return controller != null && controller.isReorderMode();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        return isReordering() && drag.onTouch(e);
    }

    /** 把下标槽位的类型循环到下一个可用类型；没有可切换的类型时返回 false 交还系统。 */
    boolean cycleTypeAt(int cellIndex) {
        int slotIndex = controllerIndexOf(cellIndex);
        int start = indexOfType(controller == null || slotIndex < 0 ? null
                : controller.typeAt(slotIndex));
        if (start < 0) {
            return false;
        }
        for (int step = 1; step < CYCLE_ORDER.length; step++) {
            String next = CYCLE_ORDER[(start + step) % CYCLE_ORDER.length];
            if (controller.canAdd(next) && controller.setSlotType(slotIndex, next)) {
                refresh();
                if (onChanged != null) {
                    onChanged.onChanged(cellIndex);
                }
                return true;
            }
        }
        return false;
    }

    /**
     * 把当前曲目推给歌词槽与媒体槽；没有这类槽时静默记下，等槽位建出来再补绑。
     *
     * <p>四个媒体字段（原始快照 + 三元组）都留一份：{@link DockLyricSlot} 只要三元组，
     * {@link DockMediaSlot} 要整个 {@link NowPlaying}。宿主每次回调各推一次，
     * 两边因此永远是同一条播放事件的结果。
     *
     * @param nowPlaying 当前播放信息，可为 null
     */
    void bindTrack(NowPlaying nowPlaying) {
        boolean valid = nowPlaying != null && nowPlaying.isValid();
        trackBound = true;
        track = nowPlaying;
        trackTitle = valid ? nowPlaying.title : "";
        trackArtist = valid ? nowPlaying.artist : "";
        trackPlaying = valid && Boolean.TRUE.equals(nowPlaying.playing);
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child instanceof DockLyricSlot) {
                ((DockLyricSlot) child).bindTrack(trackTitle, trackArtist, trackPlaying);
            } else if (child instanceof DockMediaSlot) {
                ((DockMediaSlot) child).bindTrack(nowPlaying);
            }
        }
    }

    /** 最近一次推下来的曲目快照；还没推过时返回 null。 */
    private NowPlaying currentTrack() {
        return track;
    }

    /** 视图下标 → 控制器槽位下标；映射还没建立或越界时返回 -1。 */
    int controllerIndexOf(int cellIndex) {
        return cellIndex >= 0 && cellIndex < visible.length ? visible[cellIndex] : -1;
    }

    /**
     *
     * <p><b>为什么由本行打标而不是设计器自己数</b>：本行是唯一知道
     * 「视图下标 ↔ 控制器槽位下标」这条映射的地方（{@link #visible} 会跳过音乐槽）。
     * 设计器若按视图顺序数，用户框住的会是隔壁那一格。标记幂等，重复调用不换值。
     */
    void markSlotTags() {
        for (int i = 0; i < visible.length && i < getChildCount(); i++) {
            TileTag.mark(getChildAt(i),
                    com.lykeke.launcher.designer.DockDesigner.slotToken(visible[i]));
        }
    }

    /**
     *
     * <p><b>为什么抽</b>：七种类型的「造谁、要不要先绑模型」是这张表的全部内容，
     * 而「造完统一挂长按起拖」是每个子视图都一样的收尾。两者混在一个方法里，
     * 每加一种槽位就多一个分支——那是复杂度涨在错的地方。
     *
     * <p>识别不了的类型一律按动作槽造：动作槽是底栏的默认内容，
     * 未知值落到那里，用户至少还能看到并点得动一格。
     */
    private View instantiate(String type) {
        if (INavBarController.SLOT_TYPE_CLOCK.equals(type)) {
            return new DockClockSlot(getContext());
        }
        if (INavBarController.SLOT_TYPE_LYRIC.equals(type)) {
            return new DockLyricSlot(getContext());
        }
        if (INavBarController.SLOT_TYPE_MEDIA.equals(type)) {
            return new DockMediaSlot(getContext());
        }
        if (INavBarController.SLOT_TYPE_CLIMATE.equals(type)) {
            DockClimateSlot climate = new DockClimateSlot(getContext());
            climate.bind(climateModel(), climateController());
            return climate;
        }
        if (INavBarController.SLOT_TYPE_FAN.equals(type)) {
            DockFanSlot fan = new DockFanSlot(getContext());
            fan.bind(climateModel(), climateController());
            return fan;
        }
        if (INavBarController.SLOT_TYPE_ICON.equals(type)) {
            DockIconSlot icon = new DockIconSlot(getContext());
            icon.setOnActivate(action -> notifyActivate(action));
            return icon;
        }
        if (INavBarController.SLOT_TYPE_SEPARATOR.equals(type)) {
            return new DockSeparatorSlot(getContext());
        }
        if (INavBarController.SLOT_TYPE_EMPTY.equals(type)) {
            return new DockEmptySlot(getContext());
        }
        DockQuickButton button = new DockQuickButton(getContext());
        button.setOnActivate(action -> notifyActivate(action));
        return button;
    }

    /** 动作槽被按下：转给宿主的出口（没有宿主时什么都不做）。 */
    private void notifyActivate(String action) {
        if (onActivate != null) {
            onActivate.onActivate(action);
        }
    }

    private View newSlot(String type) {
        View view = instantiate(type);
        drag.attachTo(view);            // 各类型子视图统一挂长按起拖（不可获焦的也一样，见 SlotDragReorder）
        return view;
    }

    /** 温度槽的只读模型来源；要由宿主在装配时灌进来，未灌时温度槽显示占位。 */
    private IClimateModel climateModel() {
        return climateModel;
    }

    /** 温度槽的能力出口；未灌时为 null，温度槽按「不可用」显示占位。 */
    private IHvacController climateController() {
        return climateController;
    }

    /**
     *
     * <p>不直接在这里 {@code getInstance}：{@code DockBarView} 已经把这两个依赖交给宿主
     * 按生命周期绑定，槽位行自己再去取一遍会出现两份来源各说各话的局面
     * （宿主那份已释放、槽位行仍握着它）。因此本类只做转发，来源由宿主给。
     *
     * @param model      空调状态机（只读），可为 null
     * @param controller 空调同步框架，可为 null
     */
    void bindClimateSource(IClimateModel model, IHvacController controller) {
        this.climateModel = model;
        this.climateController = controller;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child instanceof DockClimateSlot) {
                ((DockClimateSlot) child).bind(model, controller);
            } else if (child instanceof DockFanSlot) {
                ((DockFanSlot) child).bind(model, controller);
            }
        }
    }

    /** 刷新温度槽与风量槽（模型变了由宿主调）。 */
    void refreshClimate() {
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child instanceof DockClimateSlot) {
                ((DockClimateSlot) child).refresh();
            } else if (child instanceof DockFanSlot) {
                ((DockFanSlot) child).refresh();
            }
        }
    }

    /** 摘掉下标子视图并收尾：先摘长按，再让时间槽停表、歌词槽停取词。 */
    private void dropSlot(int index) {
        View child = getChildAt(index);
        drag.detachFrom(child);
        if (child instanceof DockClockSlot) {
            ((DockClockSlot) child).close();
        } else if (child instanceof DockLyricSlot) {
            ((DockLyricSlot) child).release();
        }
        removeViewAt(index);
    }

    /** 子视图 → 槽位类型；用于判断可否复用。 */
    private static String typeOf(View child) {
        if (child instanceof DockClockSlot) {
            return INavBarController.SLOT_TYPE_CLOCK;
        }
        if (child instanceof DockLyricSlot) {
            return INavBarController.SLOT_TYPE_LYRIC;
        }
        if (child instanceof DockMediaSlot) {
            return INavBarController.SLOT_TYPE_MEDIA;
        }
        if (child instanceof DockClimateSlot) {
            return INavBarController.SLOT_TYPE_CLIMATE;
        }
        if (child instanceof DockFanSlot) {
            return INavBarController.SLOT_TYPE_FAN;
        }
        if (child instanceof DockIconSlot) {
            return INavBarController.SLOT_TYPE_ICON;
        }
        if (child instanceof DockSeparatorSlot) {
            return INavBarController.SLOT_TYPE_SEPARATOR;
        }
        if (child instanceof DockEmptySlot) {
            return INavBarController.SLOT_TYPE_EMPTY;
        }
        return INavBarController.SLOT_TYPE_ACTION;
    }

    /** 类型在顺序里的下标；未知类型返回 -1。 */
    private static int indexOfType(String type) {
        for (int i = 0; i < CYCLE_ORDER.length; i++) {
            if (CYCLE_ORDER[i].equals(type)) {
                return i;
            }
        }
        return -1;
    }
}
