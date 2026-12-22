package com.lykeke.launcher.desktop;

/**
 *
 * <p><b>抽出的理由</b>：解析是「一串字符 → 四个槽位」的纯函数，与「什么时候写盘、
 * 在不在重排模式」毫无关系。混在控制器里时，为了守住「坏配置整体回落」这条规则，
 * 控制器要额外持有去重表、配额计数器，状态与规则搅在一起；抽出来之后
 * 控制器只剩一句 {@code NavBarSlotCodec.parse(串)}。
 *
 * <p><b>两种格式都要认，两种都不带版本号</b>：
 * <ul>
 *   <li>新格式 {@code "action:camera360,clock:,action:media,lyric:"}；</li>
 *   <li>旧格式 {@code "camera360,home,media,apps"}——不带冒号即等价于
 *       {@code action:} + 原 token。</li>
 * </ul>
 * 归一在 {@link #decode(String)} 一处完成：没有迁移分支、没有版本键，
 * 老配置因此零丢失（见 {@code NavBarSlotTypeTest}）。
 *
 * <p><b>坏配置不容忍</b>：段数不对、类型未知、动作未知 / 重复、时间或歌词槽超限 /
 * 带载荷时<b>整体</b>判坏（{@link #parse(String, int)} 返回 null），由调用方回落出厂槽位。
 * Dock 快捷段绝不能出现空槽、重复动作或半新半旧的混合态——那比整条回默认更难解释。
 *
 * <p><b>写盘只有一处</b>：{@link #serialize(NavBarSlot[])} 恒写新格式，
 * 读旧格式的能力只用于「老用户的闪存」，写回时自然升级，不需要额外迁移步骤。
 */
final class NavBarSlotCodec {

    /** 段分隔符。动作 token 与类型都只含小写字母，不会与分隔符冲突。 */
    static final String SEP = ",";

    /** 类型与载荷之间的分隔符。 */
    static final String TYPE_SEP = ":";

    private NavBarSlotCodec() {
    }

    /**
     * 解析落盘串，同时认旧格式与新格式。
     *
     * @param raw       落盘串，可为 null（视为没有配置）
     * @param slotCount 期望的槽位总数
     * @return 合法时返回长度恰为 {@code slotCount} 的数组；否则 null（调用方回落出厂槽位）
     */
    static NavBarSlot[] parse(String raw, int slotCount) {
        if (raw == null || raw.length() == 0) {
            return null;
        }
        String[] parts = raw.split(SEP, -1);
        if (parts.length != slotCount) {
            return null;
        }
        NavBarSlot[] result = new NavBarSlot[slotCount];
        for (int i = 0; i < slotCount; i++) {
            NavBarSlot slot = decode(parts[i].trim());
            if (slot == null || quotasExceeded(result, slot)) {
                return null;
            }
            result[i] = slot;
        }
        return result;
    }

    /**
     * 已解析的槽位里是否已有同动作，或本槽位是否超出该类配额。
     *
     * <p><b>配额统一问规则表，不再逐个 if</b>：读数型（时间 / 歌词 / 媒体 / 温度）各限 1 个，
     * 若继续逐类写 if，新增一类就得记住回来改这里——现在改成「先按类型数一遍，再问上限」。
     * 计数直接扫已解析部分，因此没有第二份计数器可能与数组不同步。
     *
     * @param done 已解析部分（未填的位置为 null）
     * @param slot 待放槽位
     */
    private static boolean quotasExceeded(NavBarSlot[] done, NavBarSlot slot) {
        if (slot.isAction() || slot.isIcon()) {
            return NavBarSlotRules.isTakenByAction(done, slot.payload, -1);
        }
        return countOf(done, slot.type) + 1 > NavBarSlotRules.maxCountOf(slot.type, done.length);
    }

    /** 已解析部分里该类型占了几格。 */
    private static int countOf(NavBarSlot[] done, String type) {
        int count = 0;
        for (int i = 0; i < done.length; i++) {
            if (done[i] != null && type.equals(done[i].type)) {
                count++;
            }
        }
        return count;
    }

    /**
     * 单段解码成槽位；非法段返回 null。
     *
     * <p>不含冒号的老格式按 {@code action:} + 原 token 解释，这是「老配置零丢失」的全部实现。
     *
     * <ul>
     *   <li>{@code action} 段必须带一个认可的动作 token；</li>
     *   <li>{@code icon} 段载荷可为空（纯装饰），非空时也必须是认可的动作 token——
     *       否则点下去是个死按钮，比不带动作更糟；</li>
     *   <li>其余读数型 / 装饰型段载荷必须为空，带了就是坏配置（多半是把类型写成了别的字段）。</li>
     * </ul>
     */
    static NavBarSlot decode(String segment) {
        if (segment == null) {
            return null;
        }
        int cut = segment.indexOf(TYPE_SEP);
        String type = cut >= 0 ? segment.substring(0, cut).trim() : INavBarController.SLOT_TYPE_ACTION;
        String payload = cut >= 0 ? segment.substring(cut + 1).trim() : segment.trim();
        if (!NavBarSlotRules.isKnownType(type)) {
            return null;
        }
        if (NavBarSlotRules.payloadMustBeEmpty(type)) {
            return payload.length() == 0 ? new NavBarSlot(type, "") : null;
        }
        if (INavBarController.SLOT_TYPE_ICON.equals(type) && payload.length() == 0) {
            return new NavBarSlot(type, "");
        }
        return NavBarSlotRules.isKnownAction(payload) ? new NavBarSlot(type, payload) : null;
    }

    /**
     * 编码成新格式落盘串。
     *
     * <p>写路径恒写新格式：老用户在下次任意一次改动后自然升级，不需要单独的迁移步骤，
     * 也不会出现「读得懂旧格式、但永远写不回去」的半吊子状态。
     *
     * @param slots 槽位，长度不限（按数组实际长度写）
     * @return 逗号分隔的 {@code type:payload} 串
     */
    static String serialize(NavBarSlot[] slots) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < slots.length; i++) {
            if (i > 0) {
                sb.append(SEP);
            }
            sb.append(slots[i].type).append(TYPE_SEP).append(slots[i].payload);
        }
        return sb.toString();
    }
}
