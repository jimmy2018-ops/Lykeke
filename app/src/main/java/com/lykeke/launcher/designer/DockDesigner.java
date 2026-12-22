package com.lykeke.launcher.designer;

import com.lykeke.launcher.desktop.INavBarController;

/**
 *
 * <p><b>它解决的问题</b>：设计器以前只能编辑<b>桌面磁贴</b>，Dock 的槽位顺序与类型只能从快捷菜单里
 * 另开一次「导航重排」，两条入口、两套键位，用户分不清自己在改哪一层。
 *
 * <p><b>为什么不往 {@link IDesignerController} 里塞 Dock 方法</b>：那个接口的四个原语
 * （{@code toggleVisible} / {@code setSize} / {@code setCol} / {@code setSpan}）描述的是
 * 「这块磁贴显不显示、多大、摆第几格」——<b>Dock 槽位一个维度都没有</b>：四个槽位恒可见、
 * 恒等宽、位置就是顺序。硬塞进去只能写成「Dock 目标下静默不生效」，那是把不可用的东西包装成可用的接口。
 * 因此本类<b>不复用它的方法名，只复用它的交互范式</b>：同样的「进入编辑态 → 选中 → 改动 →
 * 确认或回滚」四段，同样的左右换位 / 上下换值 / 确认键保存 / 返回键放弃。
 *
 * <p><b>落盘复用既有通路</b>：本类不碰存储，写盘时机完全交给
 * {@link INavBarController#enterReorderMode()} / {@link INavBarController#exitReorderMode(boolean)}——
 * 那是 Dock 槽位本来就有的事务（改动攒内存、退出时一次 {@code commit()}）。本类只把它的开关
 * 绑到设计器的编辑态上，「熄火即断电」不需要第二份实现。
 *
 * <p><b>可编辑范围由宿主给</b>：{@code editable} 是<b>控制器槽位下标</b>的清单，不一定等于
 * {@code 0..count-1}——Dock 快捷行会跳过音乐槽（由媒体宽格承担），看不见的格子不该被选中。
 * 选中与换位都在这个清单内走，不会把用户送到一个画不出框的位置上。
 *
 * <p>本类<b>不 import 任何 android.view / android.widget 类型</b>，不持有 View、不读存储，
 * 可在 JVM 单测里用内存 SharedPreferences 跑通。
 */
public final class DockDesigner {

    /**
     *
     * <p>以前这里与 {@code DockQuickSlotRow} 各抄一份三元素数组，靠注释互相提醒「要一致」。
     */
    private static final String[] TYPE_ORDER = INavBarController.SLOT_TYPE_ORDER;

    /** 槽位数据来源；null 表示没接 Dock，所有写操作静默不生效。 */
    private final INavBarController slots;

    /** 可编辑的控制器槽位下标（由宿主给，顺序即方向键遍历顺序）。 */
    private final int[] editable;

    /** 在 {@link #editable} 里的游标；-1 表示没有选中。 */
    private int cursor = -1;

    /** 是否处于编辑态。 */
    private boolean editing;

    /**
     * 默认把全部槽位都当作可编辑。
     *
     * @param slots 槽位数据来源，可为 null
     */
    public DockDesigner(INavBarController slots) {
        this(slots, null);
    }

    /**
     * @param slots    槽位数据来源，可为 null
     * @param editable 可编辑的控制器槽位下标；null 或空表表示「全部槽位」
     */
    public DockDesigner(INavBarController slots, int[] editable) {
        this.slots = slots;
        this.editable = resolveEditable(slots, editable);
    }

    /**
     * 当前是否处于编辑态。
     *
     * <p><b>以控制器的重排模式为唯一真相</b>：触摸拖拽抬手会经
     * {@link INavBarController#exitReorderMode(boolean)} 自己结束这次编辑（Dock 原有的
     * 「拖完即确认」语义），本类收不到那个回调。若只认自己的标志，就会出现
     * 「控制器已退出重排、界面还画着编辑框」的半截态。
     */
    public boolean isEditing() {
        return editing && slots != null && slots.isReorderMode();
    }

    /** 可编辑槽位数。 */
    public int count() {
        return editable.length;
    }

    /** 当前选中的<b>控制器槽位下标</b>；未进入编辑态或没有槽位时为 -1。 */
    public int selectedIndex() {
        return cursor < 0 || cursor >= editable.length ? -1 : editable[cursor];
    }

    /** 第 {@code cell} 个可编辑槽位的控制器下标；越界返回 -1。 */
    public int slotAt(int cell) {
        return cell >= 0 && cell < editable.length ? editable[cell] : -1;
    }

    /** 指定控制器槽位的类型；越界或没接 Dock 返回 null。 */
    public String typeAt(int index) {
        return slots == null ? null : slots.typeAt(index);
    }

    /** 指定控制器槽位绑定的动作；非动作槽、越界或没接 Dock 返回 null。 */
    public String actionAt(int index) {
        return slots == null ? null : slots.actionAt(index);
    }

    /**
     * 进入编辑态并把选中落到首个可编辑槽位。
     *
     * <p><b>Dock 已被「导航重排」占着时不进入</b>：两层编辑态叠在一起会争同一个
     * {@code NavBarController} 的回滚快照，退出顺序一换回滚点就指错。
     *
     * @return true 表示本次真的进入了编辑态
     */
    public boolean enter() {
        if (slots == null || editing || slots.isReorderMode() || editable.length == 0) {
            return false;
        }
        slots.enterReorderMode();
        if (!slots.isReorderMode()) {
            return false;                  // 能力门拦截：界面保留，但一次都不改
        }
        editing = true;
        cursor = 0;
        return true;
    }

    /**
     * 退出编辑态。
     *
     * @param save true 确认并立即落盘；false 放弃，槽位顺序与类型回滚到进入编辑前的快照
     */
    public void exit(boolean save) {
        if (!editing) {
            return;
        }
        editing = false;
        cursor = -1;
        if (slots != null) {
            slots.exitReorderMode(save);
        }
    }

    /**
     * 选中第 {@code cell} 个可编辑槽位。
     *
     * @return true 表示选中态确实变了
     */
    public boolean selectCell(int cell) {
        if (!editing || cell < 0 || cell >= editable.length || cell == cursor) {
            return false;
        }
        cursor = cell;
        return true;
    }

    /**
     * 与相邻格换位（左右键）。
     *
     * <p>换的是<b>控制器槽位</b>的内容（{@link INavBarController#moveSlot}），因此两格的类型与动作
     * 一起搬过去，不会出现「位置换了、动作没换」的半新半旧状态。编辑态中只改内存，由
     * {@link #exit(boolean)} 统一决定写盘还是回滚。
     *
     * @param direction 正数向右、负数向左
     * @return true 表示确实换了一次位
     */
    public boolean move(int direction) {
        int to = cursor + direction;
        if (!editing || direction == 0 || cursor < 0 || to < 0 || to >= editable.length) {
            return false;
        }
        slots.moveSlot(editable[cursor], editable[to]);
        // 选中态跟着被移动的槽位走：方向键连按才不会跑偏
        cursor = to;
        return true;
    }

    /**
     * 把当前选中槽位的类型循环到下一个可用的类型（上下键）。
     *
     * <p>「可用」由 {@link INavBarController#canAdd(String)} 判：读数型（时间 / 歌词 / 媒体 / 温度 / 风量）
     * 各最多 1 个，已有一个时跳过它继续往后找；装饰型（图标 / 分隔 / 空位）不受限。
     * 全部不可用时什么都不改——返回 false 而不是硬塞一个越权类型。
     *
     * @return true 表示类型确实变了
     */
    public boolean cycleType() {
        int index = selectedIndex();
        if (!editing || index < 0) {
            return false;
        }
        int start = indexOfType(slots.typeAt(index));
        if (start < 0) {
            return false;
        }
        for (int step = 1; step < TYPE_ORDER.length; step++) {
            String next = TYPE_ORDER[(start + step) % TYPE_ORDER.length];
            if (slots.canAdd(next) && slots.setSlotType(index, next)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 槽位在设计器覆盖层里的几何 token。
     *
     * <p>覆盖层不认视图类型，只按 {@code TileTag} 上的 token 在容器里找槽位视图；
     * 本方法是「槽位下标 → token」的唯一映射，打标（{@code DockQuickSlotRow}）与查几何
     * （{@code DockDesignerLayer}）都调它，两边不会各写一套字符串。
     *
     * <p>前缀与磁贴 token（{@code music / weather / …}）不相交，两套对象因此共用同一个 tag 槽。
     *
     * @param index 控制器槽位下标，0 起
     */
    public static String slotToken(int index) {
        return "dock_slot_" + index;
    }

    /**
     * 槽位类型在循环顺序里的下标；未知类型返回 -1。
     *
     * <p>静态纯函数便于单测：九个类型漏一个，用户按上下键就会「卡在某一档翻不过去」。
     */
    static int indexOfType(String type) {
        for (int i = 0; i < TYPE_ORDER.length; i++) {
            if (TYPE_ORDER[i].equals(type)) {
                return i;
            }
        }
        return -1;
    }

    /** 某一档之后的下一档（按 {@link #TYPE_ORDER} 循环）；未知类型返回 {@code ACTION}。 */
    static String nextType(String current) {
        int start = indexOfType(current);
        return start < 0 ? TYPE_ORDER[0] : TYPE_ORDER[(start + 1) % TYPE_ORDER.length];
    }

    /** 把宿主给的可编辑下标收敛成「有效且去重」的数组；没给或全无效时退化成全部槽位。 */
    private static int[] resolveEditable(INavBarController slots, int[] given) {
        int total = slots == null ? 0 : slots.slotCount();
        int[] picked = new int[total];
        int size = 0;
        for (int i = 0; given != null && i < given.length; i++) {
            if (given[i] >= 0 && given[i] < total && !contains(picked, size, given[i])) {
                picked[size++] = given[i];
            }
        }
        if (size == 0) {
            for (int i = 0; i < total; i++) {
                picked[size++] = i;
            }
        }
        int[] result = new int[size];
        System.arraycopy(picked, 0, result, 0, size);
        return result;
    }

    private static boolean contains(int[] pool, int size, int value) {
        for (int i = 0; i < size; i++) {
            if (pool[i] == value) {
                return true;
            }
        }
        return false;
    }
}
