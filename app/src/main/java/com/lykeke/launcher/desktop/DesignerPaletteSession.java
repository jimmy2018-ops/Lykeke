package com.lykeke.launcher.desktop;

import com.lykeke.launcher.designer.DesignerPalette;
import com.lykeke.launcher.designer.DesignerPaletteStore;
import com.lykeke.launcher.designer.DesignerStatus;

/**
 *
 * <p><b>职责只有一件</b>：记住「现在用第几套角色色」，按左右键前后走一档，
 * 走的时候<b>先落盘再回读</b>（{@link DesignerPaletteStore#saveAndVerify(int)}），
 * 结论交给状态条显示。取色与绘制不在本类，界面按角色去
 * {@link DesignerPalette#colorOf} 问，因此换色不需要改任何一个界面类。
 *
 * 理由是「无级取色必然出现读不清的组合」。本类的每一套色都在
 * {@code DesignerPaletteTest} 里逐条验过对比度，用户无论怎么按都不会按出一个低对比组合。
 *
 * <p><b>落盘失败不偷偷放过</b>：{@code commit()} 在闪存只读 / 空间不足时返回 false，
 * 此时<b>不切换界面上的档</b>——让用户看到读数没动 + 状态条红字说明，
 * 而不是「界面换了色、重启又回出厂档」。
 *
 * <p>不碰 View、不碰 Canvas、不认识焦点：按键由 {@link DesignerStyleSession} 转发。
 */
final class DesignerPaletteSession {

    /** 角色色板的位置（样式段里的第 4 项，名字见 {@link #itemName()}）。 */
    static final String ITEM_NAME = "配色";

    /** 落盘口；为 null 时纯内存（单测 / 无 Context）。 */
    private final DesignerPaletteStore store;

    /** 当前预设索引。 */
    private int index;

    /** 最近一次切换结论；还没切过时为 null。 */
    private DesignerStatus status;

    /**
     * @param store 落盘口；允许为 null（纯内存，切换照常生效但不持久）
     */
    DesignerPaletteSession(DesignerPaletteStore store) {
        this.store = store;
        this.index = store == null ? DesignerPalette.DEFAULT_INDEX : store.load();
    }

    /** 当前预设索引。 */
    int index() {
        return index;
    }

    /** 当前预设名字（状态条与徽标显示用）。 */
    String name() {
        return DesignerPalette.roles(index).name();
    }

    /** 预设套数（徽标的「第几档 / 共几档」用）。 */
    int size() {
        return DesignerPalette.size();
    }

    /** 最近一次切换结论；没切过时为 null（状态条据此显示「尚未保存」）。 */
    DesignerStatus status() {
        return status;
    }

    /** 某一档的预设名字（徽标显示用）。 */
    String nameOf(int value) {
        return DesignerPalette.roles(value).name();
    }

    /**
     * 往前 / 往后走一档并落盘。
     *
     * @param direction 正数下一套、负数上一套
     * @return true 表示确实换了一套（落盘成功或纯内存生效）
     */
    boolean step(int direction) {
        if (direction == 0) {
            return false;
        }
        int target = direction > 0
                ? DesignerPalette.next(index) : DesignerPalette.previous(index);
        boolean saved = store == null || store.saveAndVerify(target);
        if (!saved) {
            status = DesignerStatus.writeFailed("闪存写入未成功");
            return false;
        }
        index = target;
        status = DesignerStatus.saved();
        return true;
    }
}
