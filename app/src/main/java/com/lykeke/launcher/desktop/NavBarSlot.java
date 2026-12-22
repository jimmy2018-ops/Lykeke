package com.lykeke.launcher.desktop;

/**
 *
 * <p><b>为什么抽成一个类型</b>：槽位的「类型 + 载荷」这一对要同时出现在三个地方——
 * 控制器的运行态、{@link NavBarSlotCodec} 的解析结果、设计器的回滚快照。
 * 原来它是控制器里的私有嵌套类，另外两处只能拿「两个平行数组」凑合，
 * 一错位就是「类型属于 A、载荷属于 B」。给它一个名字，三处都传同一个东西。
 *
 * <p><b>载荷语义</b>：只有 {@link INavBarController#SLOT_TYPE_ACTION} 的槽位有动作 token，
 * 时间槽与歌词槽的载荷恒为空串。这条不变式由 {@link NavBarSlotCodec} 在解码时守住，
 * 本类只负责如实携带。
 *
 * <p><b>不可变</b>：换类型 / 换载荷一律生成新实例，控制器整体替换数组元素。
 * 因此控制器拿 {@code clone()} 得到的快照是<b>浅拷贝即足够</b>的——
 * 回滚时不会出现「改一处带歪两处」。
 */
final class NavBarSlot {

    /** 槽位类型，取值见 {@link INavBarController#SLOT_TYPE_ACTION} 等。 */
    final String type;

    /** 载荷：动作槽是动作 token，其余恒为空串。 */
    final String payload;

    NavBarSlot(String type, String payload) {
        this.type = type == null ? "" : type;
        this.payload = payload == null ? "" : payload;
    }

    /** 是否为动作槽（时间槽与歌词槽没有可执行动作）。 */
    boolean isAction() {
        return INavBarController.SLOT_TYPE_ACTION.equals(type);
    }

    /**
     *
     * <p>图标槽的载荷有两种合法形态：空串＝纯装饰，认可的动作 token＝可点。
     * 两者都要参与「同一动作不许占两格」的去重判定，因此单独给一个判定而不是并进
     * {@link #isAction()}——那会让「图标位」被当成动作槽渲染成按钮。
     */
    boolean isIcon() {
        return INavBarController.SLOT_TYPE_ICON.equals(type);
    }

    /** 载荷是否是一个可执行动作（动作槽恒有；图标槽配了动作才有）。 */
    boolean hasAction() {
        return (isAction() || isIcon()) && payload.length() > 0;
    }

    @Override
    public String toString() {
        return type + ":" + payload;
    }
}
