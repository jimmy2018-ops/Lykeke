package com.lykeke.launcher.desktop;

import android.content.Context;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;

/**
 * 增强导航栏槽位管理实现（domain 层）。
 *
 * <p>维护槽位的「类型 + 载荷」、按重排模式决定落盘时机、把槽位写进 {@link ISettingsStore}。
 * 本类<b>不 import 任何 android.view / android.widget 类型</b>，也不持有 View，可在 JVM 单测里用内存
 * SharedPreferences 跑通；单槽位渲染归 ui 层的 {@link DockQuickSlotRow}。
 *
 * 能力表与容量策略 {@link NavBarSlotRules}、落盘串编解码 {@link NavBarSlotCodec}。
 * 本类只剩「当前几个槽、它们各是什么 + 什么时候落盘 + 导航动作透传」，每件事一句话说得清。
 *
 * 原先 {@code SLOT_COUNT} 是编译期常量、{@code slots} 是定长数组，所有 {@code arraycopy}
 * 都按 4 写死。现在数量走 {@link DockLayoutSettings}，<b>{@code slots} 数组长度恒等于
 * 当前数量</b>——增删时整体新建数组，不做「长度固定、只标记前 n 个」那种半吊子做法
 * （那样每个消费点都要自己判上限，漏一处就数组越界）。
 * 全部 {@code SLOT_COUNT} 消费点已改成读 {@link #slotCount()}，一处常量都不留。
 *
 * <p><b>增删时载荷怎么对齐</b>：{@link NavBarSlot} 是「类型 + 载荷」的不可变值对象，
 * 增删只搬整个对象、从不搬平行数组，所以结构上不可能出现「类型属于 A、载荷属于 B」。
 * 删中间槽位时后面的对象整体前移，被删的那个对象连类型带载荷一起消失。
 *
 * <p><b>载荷语义</b>：只有 {@link #SLOT_TYPE_ACTION} 与绑了动作的 {@link #SLOT_TYPE_ICON}
 * 有动作 token，读数型与纯装饰型的载荷恒为空串，{@link #actionAt(int)} 对它们返回 null。
 *
 * <p><b>落盘时机</b>：非重排模式下每次改动立即 {@code commit()}（车机熄火即断电）；
 * 重排模式中只改内存，由 {@link #exitReorderMode(boolean)} 定夺，回滚快照同时含类型与载荷。
 *
 * <p><b>老配置零丢失</b>：见 {@link NavBarSlotCodec}——旧格式与新格式归一成同一形态，
 * 数量不落盘时按出厂 4 个解释，无迁移代码。
 *
 * <p><b>无触摸屏 / 分档</b>：不做拖拽，只提供「按下标换位」「按下标换类型」「增删一个」三种原语，
 * 按键组合由 ui 层拼装。槽位管理属 {@link ICapabilityGate#FEATURE_BASE}，API 19 起全档通用；
 * 能力门不可用时读接口仍返回默认槽位（界面保留、只置灰），写接口一律不生效、不落盘。
 */
public final class NavBarController implements INavBarController {

    /** 落盘 key：槽位类型与载荷（逗号分隔，每段 {@code type:payload}）。 */
    public static final String KEY_SLOTS = "nav_bar_slots";

    /**
     * 导航动作宿主（ui 层实现）：把「返回上一层 / 回桌面」翻译成真实的视图操作。
     *
     * <p>抽成接口而不是让本类 import 桌面类：domain 层不许 new View、不许知道浮层长什么样。
     * 实现方是 {@link LauncherActivity}，两个方法都返回「是否真的收掉了东西」。
     */
    public interface NavigationTarget {

        /** 收起最内层叠加层。@return true 表示真的收掉了一层 */
        boolean onBackRequested();

        /** 收起全部叠加层并让焦点归位。@return true 表示真的做 */
        boolean onHomeRequested();
    }

    private static volatile NavBarController instance;

    /** 落盘出口；为 null 时退化为纯内存态（单测 / 无 Context 场景）。 */
    private final ISettingsStore storage;

    /** 能力门；为 null 视为不可用，防止漏注入时误开功能。 */
    private final ICapabilityGate gate;

    private final DockLayoutSettings.Store layout;

    /** 基础能力是否可用，构造时算一次。 */
    private final boolean supported;

    /**
     * 当前槽位，长度恒等于 {@link #slotCount()}。
     *
     * <p><b>为什么不保留定长数组</b>：定长 + 计数器会让每个消费点都要判「我看到的长度是几」，
     * 漏一处就是越界。改成「长度即数量」之后，所有遍历它的地方天然正确。
     * 元素整体替换、不就地改写，快照才能浅拷贝。
     */
    private NavBarSlot[] slots;

    /** 进入重排模式时的槽位快照，用于取消回滚；非重排模式为 null。 */
    private NavBarSlot[] snapshot;

    /** 是否处于重排模式。 */
    private boolean reorderMode;

    /** 导航动作宿主（返回上一层 / 回桌面主屏）；null 表示没接桌面，两个动作返回 false。 */
    private NavigationTarget navigation;

    /**
     * 便于单测与替换依赖的构造。
     *
     * @param storage 落盘出口，可为 null（纯内存）
     * @param gate    能力门，为 null 视为不可用
     */
    public NavBarController(ISettingsStore storage, ICapabilityGate gate) {
        this.storage = storage;
        this.gate = gate;
        this.supported = gate != null && gate.can(ICapabilityGate.FEATURE_BASE);
        this.layout = DockLayoutSettings.real(storage);
        restore();
    }

    /** 进程内单例：导航栏槽位在多入口之间必须是同一份；{@code context} 为空时退化为纯内存态。 */
    public static NavBarController getInstance(Context context) {
        if (instance == null) {
            synchronized (NavBarController.class) {
                if (instance == null) {
                    instance = new NavBarController(
                            context != null ? SettingsStores.get(context) : null,
                            CapabilityGate.getInstance());
                }
            }
        }
        return instance;
    }

    // ---------------- INavBarController 读 ----------------

    @Override
    public synchronized int slotCount() {
        return slots.length;
    }

    @Override
    public synchronized String typeAt(int slotIndex) {
        return isValidIndex(slotIndex) ? slots[slotIndex].type : null;
    }

    /**
     * 指定槽位绑定的动作。
     *
     * {@link #SLOT_TYPE_ACTION}，以及绑了动作的 {@link #SLOT_TYPE_ICON}。
     * 时间 / 歌词 / 媒体 / 温度 / 分隔 / 空位，以及<b>纯装饰的图标位</b>一律返回 null。
     */
    @Override
    public synchronized String actionAt(int slotIndex) {
        if (!isValidIndex(slotIndex) || !slots[slotIndex].hasAction()) {
            return null;
        }
        return slots[slotIndex].payload;
    }

    @Override
    public synchronized int maxCountOf(String type) {
        return NavBarSlotRules.maxCountOf(type, slots.length);
    }

    @Override
    public synchronized int countOf(String type) {
        return NavBarSlotRules.countOf(slots, type);
    }

    @Override
    public synchronized boolean canAdd(String type) {
        return countOf(type) < maxCountOf(type);
    }

    @Override
    public synchronized boolean isReorderMode() {
        return reorderMode;
    }


    /** 当前高度档（{@link DockLayoutSettings#HEIGHT_COMPACT} 等）。 */
    public synchronized int heightTier() {
        return layout.heightTier();
    }

    /** 是否还能再加一个槽位（已在上限返回 false）。 */
    public synchronized boolean canAddSlot() {
        return slots.length < DockLayoutSettings.MAX_COUNT;
    }

    /** 是否还能再减一个槽位（已在下限返回 false）。 */
    public synchronized boolean canRemoveSlot() {
        return slots.length > DockLayoutSettings.MIN_COUNT;
    }

    /**
     * 末尾加一个槽位，类型为「空位」（不显示、不获焦，用户随后用上下键改成想要的类型）。
     *
     * <p>为什么默认是空位而不是动作：自动绑一个用户没选的动作，方向键走过去一按就拉起 360，
     * 那不是他要的；这与 {@link #setSlotType} 对图标位的处置同一口径。
     * 空位在 Dock 里占位但不绘制，正好是「刚加进来、还没配」的诚实表达。
     *
     * @return true 表示真的加了一个
     */
    public synchronized boolean addSlot() {
        if (!supported || !canAddSlot()) {
            return false;
        }
        NavBarSlot[] grown = new NavBarSlot[slots.length + 1];
        System.arraycopy(slots, 0, grown, 0, slots.length);
        grown[slots.length] = new NavBarSlot(INavBarController.SLOT_TYPE_EMPTY, "");
        applySlots(grown);
        return true;
    }

    /**
     * 删掉末尾一个槽位。
     *
     * <p><b>为什么删末尾而不是「删当前选中」</b>：删中间会让后面的槽位整体前移，
     * 用户刚配好的版式在视觉上「跳一下」；而在增删这个粒度上，用户要的是「少一格」，
     * 不是「插到某处删掉某格」。想调整某格的位置用 {@link #moveSlot}——
     * 那本来就是为「按下标换位」设计的原语。
     *
     * @return true 表示真的删了一个
     */
    public synchronized boolean removeSlot() {
        if (!supported || !canRemoveSlot()) {
            return false;
        }
        NavBarSlot[] shrunk = new NavBarSlot[slots.length - 1];
        // 整体搬对象：类型与载荷绑在同一个 NavBarSlot 上，不会错位
        System.arraycopy(slots, 0, shrunk, 0, shrunk.length);
        applySlots(shrunk);
        return true;
    }

    /**
     * 换高度档并立即落盘。
     *
     * @param tier 目标档；不认识的值按标准档
     * @return true 表示写入成功
     */
    public synchronized boolean setHeightTier(int tier) {
        if (!supported) {
            return false;
        }
        return layout.setHeightTier(tier);
    }

    /** 高度的档名（{@code compact} / {@code standard} / {@code roomy}），UI 据此取资源。 */
    public synchronized String heightName() {
        return DockLayoutSettings.heightName(layout.heightTier());
    }

    // ---------------- INavBarController 写 ----------------

    @Override
    public synchronized void moveSlot(int fromIndex, int toIndex) {
        if (!supported || !isValidIndex(fromIndex) || !isValidIndex(toIndex)) {
            return;
        }
        if (fromIndex == toIndex) {
            return;
        }
        NavBarSlot moved = slots[fromIndex];
        if (fromIndex < toIndex) {
            System.arraycopy(slots, fromIndex + 1, slots, fromIndex, toIndex - fromIndex);
        } else {
            System.arraycopy(slots, toIndex, slots, toIndex + 1, fromIndex - toIndex);
        }
        slots[toIndex] = moved;
        // 重排模式中先攒着，退出时统一确认；非重排模式立即落盘
        persistIfIdle();
    }

    @Override
    public synchronized boolean setSlotType(int slotIndex, String type) {
        if (!supported || !isValidIndex(slotIndex) || !NavBarSlotRules.isKnownType(type)) {
            return false;
        }
        if (type.equals(slots[slotIndex].type)) {
            // 类型没变：保留原载荷（尤其是原动作绑定），不做无谓的重新挑选
            return true;
        }
        if (!canAdd(type)) {
            return false;
        }
        String payload = payloadFor(slotIndex, type);
        if (payload == null) {
            return false;
        }
        slots[slotIndex] = new NavBarSlot(type, payload);
        persistIfIdle();
        return true;
    }

    @Override
    public synchronized void resetToDefault() {
        if (!supported) {
            return;
        }
        // 默认槽位覆盖一切，重排中的回滚点也随之作废
        reorderMode = false;
        snapshot = null;
        slots = NavBarSlotRules.factory();
        persist();
    }

    @Override
    public synchronized void enterReorderMode() {
        if (!supported || reorderMode) {
            return;
        }
        snapshot = slots.clone();
        reorderMode = true;
    }

    @Override
    public synchronized void exitReorderMode(boolean save) {
        if (!reorderMode) {
            return;
        }
        reorderMode = false;
        if (save) {
            snapshot = null;
            persist();
            return;
        }
        if (snapshot != null) {
            slots = snapshot.clone();
        }
        snapshot = null;
    }


    /**
     * 返回上一层：把请求原样转给宿主注册的 {@link NavigationTarget}。
     *
     * <p>本类只保证「只有一个出口」：手势区、返回钮、Dock 主页动作全调这里。
     * 未接宿主时返回 false：单测与无 Activity 场景下不假装成功。
     */
    @Override
    public boolean goBack() {
        NavigationTarget target = navigationTarget();
        return target != null && target.onBackRequested();
    }

    /** 回桌面主屏：同 {@link #goBack()}，出口是 {@link NavigationTarget#onHomeRequested()}。 */
    @Override
    public boolean goHome() {
        NavigationTarget target = navigationTarget();
        return target != null && target.onHomeRequested();
    }

    /**
     * 挂导航动作宿主（桌面 Activity 在 onCreate 里挂、onDestroy 里摘）。
     *
     * <p>只允许一个宿主：本类是进程内单例，桌面重建时若不覆盖旧引用，
     * 手就会点到一个已经销毁的 Activity 上。{@code onDestroy} 必须传 null 摘掉。
     *
     * @param target 宿主实现，可为 null（摘除）
     */
    public synchronized void setNavigationTarget(NavigationTarget target) {
        this.navigation = target;
    }

    /** 取宿主引用：只在锁里读一次字段，回调在锁外执行（回调可能反过来调回本类）。 */
    private synchronized NavigationTarget navigationTarget() {
        return navigation;
    }

    // ---------------- 内部实现 ----------------

    /**
     * 换掉整个槽位数组（增删 / 恢复默认的唯一入口）。
     *
     * <p>只做两件事、顺序固定：先把新数组装上，再按模式落盘。
     * <b>数量不单独写盘</b>——它就是这串里数出来的段数（见 {@link #restore()}），
     * 所以不存在「数量写成功、串写失败」的半新半旧状态。
     *
     * @param next 新数组，长度必须在 {@code [3, 6]} 内
     */
    private void applySlots(NavBarSlot[] next) {
        slots = next;
        persistIfIdle();
    }

    /** 新类型的载荷：动作类型挑一个空闲 token；图标类型留空（纯装饰）；其余恒为空串。 */
    private String payloadFor(int slotIndex, String type) {
        if (!INavBarController.SLOT_TYPE_ACTION.equals(type)) {
            return "";
        }
        return NavBarSlotRules.pickFreeAction(slots, slotIndex);
    }

    /** 编辑态只改工作副本，退出时统一落盘；非重排模式立即落盘（熄火即断电）。 */
    private void persistIfIdle() {
        if (!reorderMode) {
            persist();
        }
    }

    /** 同步写盘（新格式）；存储缺失（纯内存态）时直接跳过。 */
    private void persist() {
        if (storage != null) {
            storage.putString(KEY_SLOTS, NavBarSlotCodec.serialize(slots));
        }
    }

    /**
     * 启动时恢复槽位。
     *
     * 一开始的确想过存 {@code nav_bar_slot_count}，但那样就多了一份可能与串不一致的真值：
     * 车机熄火即断电，两次 {@code commit()} 之间断电就会留下「数量说 5、串里只有 4 段」，
     * 下次开机按「段数对不上」整体回落默认——用户配的每一格都没了。
     * 现在数量就是串里数出来的段数：<b>一个 key、一份真值、不可能不一致</b>。
     *
     * <p>三种情况：
     * <ol>
     *   <li>没有串（新装 / 从没配过）→ 出厂 4 个槽，老存档零迁移；</li>
     *   <li>有串且段数在 {@code [3, 6]} 内、每段都合法 → 用它；</li>
     *   <li>段数越界或任一段非法 → <b>整体</b>回落出厂槽位。
     *       这条与 {@link NavBarSlotCodec} 的既有承诺一致：脏配置不容忍，
     *       宁可整条回默认，也不半新半旧地摆出来。</li>
     * </ol>
     */
    private void restore() {
        String raw = storage != null ? storage.getString(KEY_SLOTS, null) : null;
        NavBarSlot[] parsed = parseStored(raw);
        slots = parsed != null ? parsed : NavBarSlotRules.factory();
    }

    /**
     * 按串里实际的段数解析；段数越界或内容非法时返回 null。
     *
     * @param raw 落盘串，可为 null
     * @return 解析结果；不可用时返回 null（调用方回落出厂槽位）
     */
    private static NavBarSlot[] parseStored(String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        int segments = raw.split(NavBarSlotCodec.SEP, -1).length;
        if (!DockLayoutSettings.isValidCount(segments)) {
            return null;            // 段数越界：不是本模块能解释的配置
        }
        return NavBarSlotCodec.parse(raw, segments);
    }

    /**
     * 下标是否落在当前槽位范围内。
     *
     * 任何写死的上界都会在用户增删之后错位——写死 4 时加第 5 格就永远读不到，
     * 写死 6 时删到 3 个就会越界崩。
     */
    private boolean isValidIndex(int index) {
        return index >= 0 && index < slots.length;
    }
}
