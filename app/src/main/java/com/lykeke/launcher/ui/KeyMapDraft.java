package com.lykeke.launcher.ui;

import com.lykeke.launcher.keys.ICustomKeyManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 按键映射设置页的编辑状态（UI 表现层，纯 Java，零 android import）。
 *
 * <p><b>为什么单独一个类</b>：页面本身要 inflate 布局、建视图，JVM 单测跑不动；
 * 而「选中哪个键、候选动作是哪些、改完回读有没有对上」全是纯逻辑，可以在这里直验。
 * 与 {@code HudSettingsDraft} / {@code Camera360SettingsDraft} 同一套拆法。
 *
 * <p><b>不碰存储、不写映射表</b>：本类只持有「用户此刻选了什么」的草稿，
 * 真正落盘由页面调 {@link ICustomKeyManager#setKeyAction} 完成——
 * 中间再拦一层存储访问，就等于把「谁负责落盘」这件事写成两处。
 *
 * <p><b>两段分开的原因</b>：动作值为 {@link ICustomKeyManager#ACTION_NONE} 的键不是
 * 「不存在」，而是「用户明确关掉了它」。它必须留在可见清单里（单列一段），
 * 否则一清除就再也改不回来——那是把一个设置项做成单向操作。
 */
final class KeyMapDraft {

    /** 编辑焦点：当前正在看哪个键的映射；{@code NO_SELECTION} 表示没选。 */
    static final int NO_SELECTION = -1;

    private final ICustomKeyManager manager;
    private final List<Integer> configured = new ArrayList<Integer>();

    private int selectedKey = NO_SELECTION;

    /**
     * 从当前映射表建草稿。
     *
     * @param manager 映射表契约；null 时草稿为空表（页面显示「没有已配置的键」）
     */
    KeyMapDraft(ICustomKeyManager manager) {
        this.manager = manager;
        reload();
    }

    /** 重读映射表：键码升序，动作取实时值。 */
    void reload() {
        configured.clear();
        if (manager == null) {
            selectedKey = NO_SELECTION;
            return;
        }
        List<Integer> keys = manager.configuredKeyCodes();
        if (keys != null) {
            for (Integer code : keys) {
                if (code != null && !configured.contains(code)) {
                    configured.add(code);
                }
            }
        }
        Collections.sort(configured);
        if (!configured.contains(Integer.valueOf(selectedKey))) {
            selectedKey = configured.isEmpty() ? NO_SELECTION : configured.get(0).intValue();
        }
    }

    /**
     * 页面要显示的全部键（已映射在前、未映射在后，各自升序）。
     *
     * <p>两段合成一条列表，是因为界面上它们是一列可聚焦按钮、走同一条方向键链；
     * 分段只体现在每行文案上（未映射那几行标「未映射」）。
     */
    List<Integer> visibleKeys() {
        List<Integer> all = new ArrayList<Integer>(configured.size());
        for (Integer code : configured) {
            if (!isCleared(code.intValue())) {
                all.add(code);
            }
        }
        for (Integer code : configured) {
            if (isCleared(code.intValue())) {
                all.add(code);
            }
        }
        return all;
    }

    /** 已配置映射的键数（动作非「无」）。 */
    int mappedCount() {
        int count = 0;
        for (Integer code : configured) {
            if (!isCleared(code.intValue())) {
                count++;
            }
        }
        return count;
    }

    /** 表里一个键都没有（页面显示空态）。 */
    boolean isEmpty() {
        return configured.isEmpty();
    }

    /** 这个键是不是被明确设成了「不动作」。 */
    boolean isCleared(int keyCode) {
        return actionOf(keyCode) == ICustomKeyManager.ACTION_NONE;
    }

    /** 当前编辑焦点的键码；无选中时为 {@link #NO_SELECTION}。 */
    int selectedKey() {
        return selectedKey;
    }

    /** 当前编辑焦点这个键此刻的动作。 */
    int selectedAction() {
        return actionOf(selectedKey);
    }

    /**
     * 选中一个键开始编辑。
     *
     * @param keyCode 键码；不在表里时忽略（列表外的键没有「改」这一说）
     * @return true 表示选中态真的变了
     */
    boolean select(int keyCode) {
        if (!configured.contains(Integer.valueOf(keyCode)) || keyCode == selectedKey) {
            return false;
        }
        selectedKey = keyCode;
        return true;
    }

    /**
     * 给当前选中的键换动作，并立刻落盘 + 回读核对。
     *
     * <p>回读是<b>必须</b>的一步：写盘可能失败（闪存满、被别的入口覆盖），
     * 不读回来就无法知道「界面上显示的成功」是不是真的。
     *
     * @param actionId 目标动作，必须已被 {@link ICustomKeyManager#isValidAction} 认可
     * @return 落盘结果
     */
    Result apply(int actionId) {
        if (manager == null || selectedKey == NO_SELECTION) {
            return Result.NOT_APPLIED;
        }
        if (!manager.isValidAction(actionId)) {
            return Result.NOT_APPLIED;
        }
        manager.setKeyAction(selectedKey, actionId);
        int readBack = manager.getKeyAction(selectedKey);
        if (readBack != actionId) {
            return Result.READ_BACK_MISMATCH;
        }
        reload();
        return Result.OK;
    }

    /** 某个键此刻的动作（不在表里或未选中返回 {@code ACTION_NONE}）。 */
    int actionOf(int keyCode) {
        if (manager == null || keyCode == NO_SELECTION) {
            return ICustomKeyManager.ACTION_NONE;
        }
        return manager.getKeyAction(keyCode);
    }

    /** 落盘结果。 */
    enum Result {
        /** 写入成功且回读一致。 */
        OK,
        /** 没写（越界动作 / 没选中键 / 没有映射表）。 */
        NOT_APPLIED,
        /** 写了但回读不一致——存储没落成。 */
        READ_BACK_MISMATCH
    }
}
