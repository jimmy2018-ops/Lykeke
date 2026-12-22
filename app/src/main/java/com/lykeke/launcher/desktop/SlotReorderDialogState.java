package com.lykeke.launcher.desktop;

import java.util.ArrayList;
import java.util.List;

/**
 * 槽位重排对话框的键盘状态机（纯逻辑，零 Android import，差距表 #49）。
 *
 * <hr>
 * <p><b>补的是什么</b>：Dock 槽位重排的能力早就有——{@code DockBarView} 里内联的
 * 「左右键换位、上下键换类型、确认键保存」一套在跑。但它<b>没有管理弹层</b>：
 * 用户得先有焦点落在底栏上、再盲按方向键，屏幕上只有一行提示条。本类补的是
 * 「点开一个对话框，里面一格格列出来，选中哪格改哪格」——两种形态的差别不是好看，
 * 是<b>能不能看见自己在改什么</b>。
 *
 * <p><b>本类做什么</b>：把对话框里的「当前选中哪一格、上下键换什么、左右键挪到哪」全部
 * 算成纯状态，界面只负责按状态画。三个动作：
 * <ul>
 *   <li>{@link #stepSelection}：左右键换选中格（到底回绕，不停在边界——对话框里没有
 *       「走不动就卡住」的理由，用户会以为按键坏了）；</li>
 *   <li>{@link #cycleType}：上下键换当前格的槽位类型（按 {@link INavBarController#SLOT_TYPE_ORDER}，
 *       已占满的类型跳过）；</li>
 *   <li>{@link #move}：把当前格与相邻格换位。</li>
 * </ul>
 *
 * <p><b>为什么类型循环要「跳过已占满」</b>：时间槽与歌词槽全 Dock 各只允许一个。
 * 不跳过的话，用户按上下键会经过它们、选上去却什么也没发生（{@code setSlotType} 返回
 * false），表现为「按键失灵」——而实际上是规则在拦。跳过之后每一次按键都有可见结果。
 *
 * <p><b>与 {@code DockDesigner} 的分工</b>：那是<b>设计器层</b>（覆盖层里编辑，带回滚快照）；
 * 本类是<b>对话框层</b>（一个独立弹层，确认时一次性提交）。两者读同一份
 * {@link INavBarController}，但状态各管各的——合并会让「编辑中途退出」出现两种回滚语义。
 */
public final class SlotReorderDialogState {

    /** 面板动作：什么都没发生。 */
    public static final int ACTION_NONE = 0;

    /** 面板动作：选中格变了，重画即可。 */
    public static final int ACTION_SELECTION = 1;

    /** 面板动作：槽位内容变了（类型或顺序），要重读控制器。 */
    public static final int ACTION_CONTENT = 2;

    /** 面板动作：用户要确认，提交并关闭。 */
    public static final int ACTION_COMMIT = 3;

    /** 面板动作：用户要取消，回滚并关闭。 */
    public static final int ACTION_CANCEL = 4;

    private final int slotCount;

    /** 当前选中格；-1 表示没有选中（槽位数为 0）。 */
    private int selected;

    /**
     * @param slotCount 槽位数量；非正数会退化成 0（此时所有按键都是 {@link #ACTION_NONE}）
     */
    public SlotReorderDialogState(int slotCount) {
        this.slotCount = Math.max(0, slotCount);
        this.selected = this.slotCount > 0 ? 0 : -1;
    }

    /** 槽位数量。 */
    public int slotCount() {
        return slotCount;
    }

    /** 当前选中格；没有选中返回 -1。 */
    public int selected() {
        return selected;
    }

    /**
     * 选中某一格。
     *
     * @param index 目标下标
     * @return 选中态确实变了返回 {@link #ACTION_SELECTION}，否则 {@link #ACTION_NONE}
     */
    public int select(int index) {
        if (index < 0 || index >= slotCount || index == selected) {
            return ACTION_NONE;
        }
        selected = index;
        return ACTION_SELECTION;
    }

    /**
     * 左右键换选中格：回绕，不停在边界。
     *
     * @param direction 正数向右、负数向左
     * @return {@link #ACTION_SELECTION} 或 {@link #ACTION_NONE}
     */
    public int stepSelection(int direction) {
        if (slotCount <= 0 || direction == 0) {
            return ACTION_NONE;
        }
        int next = Math.floorMod(selected + Integer.signum(direction), slotCount);
        return select(next);
    }

    /**
     * 上下键换当前格的槽位类型。
     *
     * <p><b>为什么「能不能换」由调用方判</b>：类型上限规则（时间槽最多 1 个等）住在
     * 控制器里（{@link INavBarController#canAdd}），本类不复制一份。调用方只传
     * 「这个类型此刻能不能加」，本类负责跳过不能加的、把能加的那个算出来。
     *
     * @param direction 正数向后（{@link INavBarController#SLOT_TYPE_ORDER} 的下一个）、负数向前
     * @param current   当前格子的类型
     * @param allowed   类型是否能加（入参是类型常量）；为 null 时一个都不跳
     * @return 该换成的类型；没有可换的（或只有它自己）返回 null 表示不动
     */
    public static String nextType(int direction, String current, Allowed allowed) {
        if (direction == 0) {
            return null;
        }
        String[] order = INavBarController.SLOT_TYPE_ORDER;
        int start = indexOf(order, current);
        if (start < 0) {
            start = 0;                      // 未知类型：从第一档开始找
        }
        int step = Integer.signum(direction);
        for (int i = 1; i <= order.length; i++) {
            int index = Math.floorMod(start + step * i, order.length);
            String candidate = order[index];
            if (candidate.equals(current)) {
                continue;                   // 转一圈回到自己＝没有别的可换
            }
            if (allowed == null || allowed.canAdd(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * 把当前格与相邻格换位（换的是内容：类型 + 动作一起走）。
     *
     * @param direction 正数向右、负数向左
     * @return 目标格下标；越界或没有选中返回 -1（调用方据此不动控制器）
     */
    public int moveTarget(int direction) {
        if (slotCount <= 0 || selected < 0 || direction == 0) {
            return -1;
        }
        int target = selected + Integer.signum(direction);
        return target >= 0 && target < slotCount ? target : -1;
    }

    /**
     * 换位后选中态跟过去（用户连按右键时感觉是「拿着这一格在走」）。
     *
     * @param target 刚落到的下标
     * @return 选中态确实变了返回 {@link #ACTION_CONTENT}，否则 {@link #ACTION_NONE}
     */
    public int followMove(int target) {
        if (target < 0 || target >= slotCount) {
            return ACTION_NONE;
        }
        selected = target;
        return ACTION_CONTENT;
    }

    /**
     * 按键 → 面板动作的统一入口（界面只调这一个方法，不自己拆键）。
     *
     * @param keyCode 键码，取值用 {@link KeyCodes} 里的常量（本类不 import android.view）
     * @param current 当前选中格的类型
     * @param allowed 类型能否加
     * @return 动作号
     */
    public int onKey(int keyCode, String current, Allowed allowed) {
        switch (keyCode) {
            case KeyCodes.LEFT:
                return stepSelection(-1);
            case KeyCodes.RIGHT:
                return stepSelection(1);
            case KeyCodes.UP:
            case KeyCodes.DOWN:
                return wantsType(keyCode, current, allowed);
            case KeyCodes.CONFIRM:
                return ACTION_COMMIT;
            case KeyCodes.BACK:
                return ACTION_CANCEL;
            default:
                return ACTION_NONE;
        }
    }

    /** 上下键的处理：算出下一个可换类型并记在 {@link #pendingType}，供面板取用。 */
    private int wantsType(int keyCode, String current, Allowed allowed) {
        String next = nextType(keyCode == KeyCodes.UP ? -1 : 1, current, allowed);
        if (next == null) {
            return ACTION_NONE;             // 没有别的可换：什么都不发生，也不报错
        }
        pendingType = next;
        return ACTION_CONTENT;
    }

    /** 上一次上下键算出的目标类型；取过一次就清空。 */
    private String pendingType;

    /**
     * 取走「该换成什么类型」。
     *
     * @return 目标类型；没有待处理的返回 null
     */
    public String consumePendingType() {
        String value = pendingType;
        pendingType = null;
        return value;
    }

    /**
     * 选中格的显示读数（如「第 2 格 · 时间」）。纯函数，样式与文案由界面决定。
     *
     * @param labels 类型 → 中文名；为 null 时直接用类型常量
     * @return 一句读数；没有选中时返回空串
     */
    public String selectionLabel(String type, TypeLabel labels) {
        if (selected < 0) {
            return "";
        }
        String name = labels == null ? type : labels.labelOf(type);
        return "第 " + (selected + 1) + " 格 · " + name;
    }

    /**
     * 全部格子的读数快照（对话框每行的文字）。
     *
     * @param types  各格类型，长度应与槽位数一致
     * @param labels 类型 → 中文名
     * @return 与槽位数等长的字符串表；越界项给「空位」
     */
    public List<String> labelsOf(String[] types, TypeLabel labels) {
        List<String> out = new ArrayList<String>(slotCount);
        for (int i = 0; i < slotCount; i++) {
            String type = types != null && i < types.length ? types[i] : null;
            String name = labels == null ? type : labels.labelOf(type);
            out.add(name == null || name.isEmpty() ? "空位" : name);
        }
        return out;
    }

    /** 类型能否加（由控制器实现，避免本类复制一份上限规则）。 */
    public interface Allowed {

        /**
         * @param type 槽位类型常量
         * @return true 表示此刻还能再加一个这种类型的槽位
         */
        boolean canAdd(String type);
    }

    /** 类型 → 中文名（界面层实现，domain / 纯逻辑层不认识 {@code R.string}）。 */
    public interface TypeLabel {

        /**
         * @param type 槽位类型常量；可能为 null
         * @return 中文名；返回 null 表示交给调用方兜底
         */
        String labelOf(String type);
    }

    /**
     * 键码常量（本类不 import {@code android.view.KeyEvent}，于是整套状态机可在 JVM 单测里跑）。
     *
     * <p>界面层负责把 {@code KeyEvent.KEYCODE_*} 翻成本类的四个名字，映射只写一次。
     */
    public static final class KeyCodes {

        /** 左方向键。 */
        public static final int LEFT = 1;
        /** 右方向键。 */
        public static final int RIGHT = 2;
        /** 上方向键。 */
        public static final int UP = 3;
        /** 下方向键。 */
        public static final int DOWN = 4;
        /** 确认键。 */
        public static final int CONFIRM = 5;
        /** 返回键。 */
        public static final int BACK = 6;

        private KeyCodes() {
        }
    }

    /** 在类型顺序表里找下标；找不到返回 -1。 */
    private static int indexOf(String[] order, String value) {
        if (order == null || value == null) {
            return -1;
        }
        for (int i = 0; i < order.length; i++) {
            if (value.equals(order[i])) {
                return i;
            }
        }
        return -1;
    }
}
