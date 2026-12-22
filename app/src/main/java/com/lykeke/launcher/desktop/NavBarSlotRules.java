package com.lykeke.launcher.desktop;

/**
 *
 * <p><b>抽出的理由不是行数，是职责</b>：「认哪些类型 / 认哪些动作 / 每类最多几个 /
 * 出厂四个槽是什么」是<b>规则</b>；「现在四个槽实际是什么、什么时候落盘」是<b>状态</b>。
 * 混在一个类里时，解析器（{@link NavBarSlotCodec}）想校验一个动作 token 也得穿透到控制器，
 * 而控制器又想用解析器的结果做容量判断，两边互相要一个私有方法——抽出来各拿各的。
 *
 * <p><b>两代动作 token 都要认</b>：{@link #DEFAULT_SLOTS} 是当前默认（360 / 回家 / 音乐 / 应用），
 * 而 {@link #KNOWN_ACTIONS} 还包含 {@code recent / volume / settings} 三个旧导航条遗留 token。
 * 两者必须分开：默认槽位换了，旧 token 仍然要能被识别并重排，
 * 否则老用户已落盘的配置会被判成坏配置而整条回落默认。
 *
 * <p>本类无状态、不碰存储、不碰 View，全部纯函数，可 JVM 单测。
 */
final class NavBarSlotRules {

    /**
     * 出厂槽位：360 / 回家 / 音乐 / 应用，四个纯动作槽。
     *
     * <p>顺序即 {@link com.lykeke.launcher.desktop.DockBarView} 的横向顺序
     * （见 {@code DockSlotOrderTest}）。
     */
    static final String[] DEFAULT_SLOTS = {
            INavBarController.SLOT_TYPE_ACTION + ":" + INavBarController.ACTION_360,
            INavBarController.SLOT_TYPE_ACTION + ":" + INavBarController.ACTION_HOME,
            INavBarController.SLOT_TYPE_ACTION + ":" + INavBarController.ACTION_MEDIA,
            INavBarController.SLOT_TYPE_ACTION + ":" + INavBarController.ACTION_APPS,
    };

    /** 认可的全部动作 token（两代合计 7 个）；顺序即「换类型时优先挑哪个」。 */
    static final String[] KNOWN_ACTIONS = {
            INavBarController.ACTION_360, INavBarController.ACTION_HOME,
            INavBarController.ACTION_MEDIA, INavBarController.ACTION_APPS,
            INavBarController.ACTION_RECENT, INavBarController.ACTION_VOLUME,
            INavBarController.ACTION_SETTINGS,
    };

    /** 认可的全部槽位类型；顺序即设计器上下键循环的顺序（与 {@link INavBarController#SLOT_TYPE_ORDER} 同一份）。 */
    static final String[] KNOWN_TYPES = INavBarController.SLOT_TYPE_ORDER;

    /** 动作类型的最多槽位数 = 槽位总数（每个位置都能放一个动作）。 */
    static final int MAX_CLOCK = 1;

    /** 歌词槽最多 1 个（与 {@link #MAX_CLOCK} 同一裁量：一排 Dock 里两行歌词没有意义）。 */
    static final int MAX_LYRIC = 1;

    /** 媒体槽最多 1 个：一排 Dock 里两条歌名只会互相打架。 */
    static final int MAX_MEDIA = 1;

    /** 温度槽最多 1 个：一格温度就够，两格必然一个主驾一个副驾，本工程只取主驾。 */
    static final int MAX_CLIMATE = 1;

    /**
     *
     * <p>与 {@link #MAX_CLIMATE} 同一裁量：读数型槽位的唯一性理由不是「重复功能」——
     * 风量格在底栏是<b>入口</b>（点开快控条），槽位是<b>常显读数</b>，两者用途不同；
     * 限 1 是因为第二格风量显示的必然是同一个数，不是因为它与底栏重复。
     */
    static final int MAX_FAN = 1;

    /**
     * 图标 / 分隔 / 空位三种纯装饰型各自的最多槽位数 = 槽位总数。
     *
     * <p>它们没有唯一性理由：四个图标位、三条分隔线在一排里都讲得通，
     * 限死反而让用户排不出想要的版式。这里不写常量，直接取 {@code slotCount}——
     * 写死 4 会在槽位数量真变的那天悄悄变错。
     */

    private NavBarSlotRules() {
    }

    /** 是否为本模块认可的槽位类型（未知值一律不认，防止坏配置把界面带歪）。 */
    static boolean isKnownType(String type) {
        return matches(KNOWN_TYPES, type);
    }

    /** 是否为本模块认可的动作 token。 */
    static boolean isKnownAction(String token) {
        return matches(KNOWN_ACTIONS, token);
    }

    /**
     * 该类型是否要求载荷为空（读数型与装饰型都只有「类型」这一个信息）。
     *
     * <p>与 {@link #SLOT_TYPE_ACTION} / {@link #SLOT_TYPE_ICON} 相对：这两个的载荷有意义。
     */
    static boolean payloadMustBeEmpty(String type) {
        return !INavBarController.SLOT_TYPE_ACTION.equals(type)
                && !INavBarController.SLOT_TYPE_ICON.equals(type);
    }

    /**
     * 该类型最多能占几个槽位。
     *
     * @param type      类型常量
     * @param slotCount 槽位总数
     * @return 动作槽返回槽位总数；读数型（时间 / 歌词 / 媒体 / 温度 / 风量）返回 1；
     *         装饰型同样返回槽位总数；未知类型返回 0
     */
    static int maxCountOf(String type, int slotCount) {
        if (INavBarController.SLOT_TYPE_ACTION.equals(type)) {
            return slotCount;
        }
        if (INavBarController.SLOT_TYPE_CLOCK.equals(type)) {
            return MAX_CLOCK;
        }
        if (INavBarController.SLOT_TYPE_LYRIC.equals(type)) {
            return MAX_LYRIC;
        }
        if (INavBarController.SLOT_TYPE_MEDIA.equals(type)) {
            return MAX_MEDIA;
        }
        if (INavBarController.SLOT_TYPE_CLIMATE.equals(type)) {
            return MAX_CLIMATE;
        }
        if (INavBarController.SLOT_TYPE_FAN.equals(type)) {
            return MAX_FAN;
        }
        return isDecorative(type) ? slotCount : 0;
    }

    /** 是否为纯装饰型（图标 / 分隔 / 空位）：不显示业务数据，也不要求独占。 */
    static boolean isDecorative(String type) {
        return INavBarController.SLOT_TYPE_ICON.equals(type)
                || INavBarController.SLOT_TYPE_SEPARATOR.equals(type)
                || INavBarController.SLOT_TYPE_EMPTY.equals(type);
    }

    /** 当前该类型已占几个槽位；未知类型返回 0。 */
    static int countOf(NavBarSlot[] slots, String type) {
        if (!isKnownType(type)) {
            return 0;
        }
        int count = 0;
        for (int i = 0; i < slots.length; i++) {
            if (type.equals(slots[i].type)) {
                count++;
            }
        }
        return count;
    }

    /**
     * 该动作 token 是否已被别的动作槽占用。
     *
     * @param slots        当前槽位
     * @param action       待查动作
     * @param excludeIndex 跳过这个下标（它马上要被替换，不算占用）；负数表示不跳过任何槽位
     */
    /**
     * 该动作 token 是否已被别的槽位占用。
     *
     * 一个绑了动作的<b>图标槽</b>同样占用了那个动作，若不算进来，
     * 用户切出一个「图标：全景」再加一个「动作：全景」就会得到两个全景入口。
     *
     * @param slots        当前槽位
     * @param action       待查动作
     * @param excludeIndex 跳过这个下标（它马上要被替换，不算占用）；负数表示不跳过任何槽位
     */
    static boolean isTakenByAction(NavBarSlot[] slots, String action, int excludeIndex) {
        for (int i = 0; i < slots.length; i++) {
            if (i != excludeIndex && slots[i] != null && slots[i].hasAction()
                    && action != null && action.equals(slots[i].payload)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 给「改成动作类型」的槽位挑一个当前没被其它动作槽占用的 token。
     *
     * <p>7 个动作里最多只占 4 个槽，因此一定挑得到；挑不到（脏配置）返回 null，
     * 由调用方放弃本次换类型，不落一个半新半旧的槽位。
     *
     * @param slots        当前槽位
     * @param excludeIndex 即将被替换的下标
     */
    static String pickFreeAction(NavBarSlot[] slots, int excludeIndex) {
        for (int i = 0; i < KNOWN_ACTIONS.length; i++) {
            if (!isTakenByAction(slots, KNOWN_ACTIONS[i], excludeIndex)) {
                return KNOWN_ACTIONS[i];
            }
        }
        return null;
    }

    /** 出厂槽位实体（每次调用都是新数组，调用方可放心持有）。 */
    static NavBarSlot[] factory() {
        NavBarSlot[] slots = new NavBarSlot[DEFAULT_SLOTS.length];
        for (int i = 0; i < DEFAULT_SLOTS.length; i++) {
            slots[i] = decodeDefault(DEFAULT_SLOTS[i]);
        }
        return slots;
    }

    /** 出厂串是「类型:载荷」，本模块自己写死的常量，切一刀即可，不走宽容解析。 */
    private static NavBarSlot decodeDefault(String segment) {
        int cut = segment.indexOf(NavBarSlotCodec.TYPE_SEP);
        return new NavBarSlot(segment.substring(0, cut), segment.substring(cut + 1));
    }

    private static boolean matches(String[] pool, String token) {
        if (token == null) {
            return false;
        }
        for (int i = 0; i < pool.length; i++) {
            if (pool[i].equals(token)) {
                return true;
            }
        }
        return false;
    }
}
