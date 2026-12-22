package com.lykeke.launcher.desktop;

import com.lykeke.launcher.domain.ISettingsStore;

/**
 *
 * <p><b>为什么这里没有「槽位数量」这个落盘 key</b>：数量的唯一真相是
 * {@link NavBarSlotCodec} 那串里数出来的段数（见 {@code NavBarController#restore()}）。
 * 另存一个 {@code nav_bar_slot_count} 就等于多一份可能与串不一致的真值——
 * 车机熄火即断电，两次 {@code commit()} 之间断电就会留下「数量说 5、串里只有 4 段」，
 * 下次开机按「段数对不上」整条回落默认，用户配的每一格都没了。
 * 一个 key、一份真值、不可能不一致，所以这里只留<b>规则</b>（区间与夹取）和<b>高度档</b>。
 *
 * <p><b>为什么数量区间是 3~6</b>：
 * <ul>
 *   <li><b>下限 3</b>：Dock 的存在意义是「常用入口随手可及」。两格撑不起一排，
 *       视觉上会变成一块孤零零的按钮，而「回主页 + 应用抽屉」两件事就已经是底限；
 *       少于 3 与其说是「精简」，不如说把 Dock 关掉更诚实。</li>
 *   <li><b>上限 6</b>：目标是 1080×600 / 1024×600 / 1280×720 的横屏车机，
 *       一格 {@code dock_cell_width}（48dp）加两格空调组合与媒体宽格，
 *       6 格是「还留得下媒体宽格读得清歌名」的极限。再多就会把媒体宽格挤成细条。</li>
 * </ul>
 *
 * <p><b>高度为什么走资源而不是这里写死 dp</b>：三档高度是<b>设计令牌</b>，
 * 与全工程其它间距一样必须在 {@code dimens.xml} 里按屏幕档位分别给值
 * （{@code values} / {@code values-w700dp} / {@code values-w900dp} 各一套）。
 * 本类只存「用户选了哪一档」这个枚举值，具体 dp 由 UI 层按档位读资源。
 */
public final class DockLayoutSettings {

    /** 落盘 key：高度档。数量不落盘，理由见类注释。 */
    public static final String KEY_HEIGHT_TIER = "nav_bar_height_tier";

    public static final int DEFAULT_COUNT = 4;

    /** 用户可选的槽位数量下限（理由见类注释）。 */
    public static final int MIN_COUNT = 3;

    /** 用户可选的槽位数量上限（理由见类注释）。 */
    public static final int MAX_COUNT = 6;

    /** 高度档：紧凑。 */
    public static final int HEIGHT_COMPACT = 0;

    /** 高度档：标准（出厂档，与既有 {@code nav_bar_height} 一致）。 */
    public static final int HEIGHT_STANDARD = 1;

    /** 高度档：宽松。 */
    public static final int HEIGHT_ROOMY = 2;

    /** 出厂高度档：标准。 */
    public static final int DEFAULT_HEIGHT = HEIGHT_STANDARD;

    /** 全部高度档，顺序即界面上的排列顺序：紧凑 → 标准 → 宽松。 */
    public static final int[] HEIGHT_TIERS = {HEIGHT_COMPACT, HEIGHT_STANDARD, HEIGHT_ROOMY};

    private DockLayoutSettings() {
    }

    /** 数量是否在可选区间内（段数越界即视为坏配置，整体回落出厂槽位）。 */
    public static boolean isValidCount(int count) {
        return count >= MIN_COUNT && count <= MAX_COUNT;
    }

    /**
     * 把任意入参夹到合法区间。
     *
     * <p>夹而不是拒：用于「算出来的新数量」这种内部路径，夹一下比抛更稳；
     * 而从盘上读到的段数不走这里——那是 {@link #isValidCount} 说了算（脏配置不容忍）。
     *
     * @param count 目标数量
     * @return {@code [3, 6]} 之间的值
     */
    public static int clampCount(int count) {
        if (count < MIN_COUNT) {
            return MIN_COUNT;
        }
        return count > MAX_COUNT ? MAX_COUNT : count;
    }

    /** 高度档是否合法；不认识的值按标准档处理。 */
    public static int clampHeight(int tier) {
        for (int known : HEIGHT_TIERS) {
            if (known == tier) {
                return tier;
            }
        }
        return DEFAULT_HEIGHT;
    }

    /**
     * 加一个槽位时的目标数量；已在上限返回原值（调用方据此判「加不动了」）。
     *
     * @param current 当前数量
     * @return 新的数量或原值
     */
    public static int nextCountUp(int current) {
        return current >= MAX_COUNT ? MAX_COUNT : clampCount(current + 1);
    }

    /**
     * 减一个槽位时的目标数量；已在下限返回原值。
     *
     * @param current 当前数量
     * @return 新的数量或原值
     */
    public static int nextCountDown(int current) {
        return current <= MIN_COUNT ? MIN_COUNT : clampCount(current - 1);
    }

    /**
     * 高度档在界面上的资源名后缀（{@code compact} / {@code standard} / {@code roomy}）。
     *
     * <p>写成字符串而不是直接引 {@code R.dimen}：domain 层不碰资源 id，
     * 名字由 UI 层映射成具体尺寸，与 {@code NavBarSlotRules} 同一口径。
     *
     * @param tier 高度档
     * @return 档名；不认识的值返回 {@code standard}
     */
    public static String heightName(int tier) {
        if (tier == HEIGHT_COMPACT) {
            return "compact";
        }
        return tier == HEIGHT_ROOMY ? "roomy" : "standard";
    }

    /**
     * 高度档的读写契约；抽接口是为了让「换档 / 落盘往返」能在 JVM 单测里验完。
     */
    public interface Store {

        /** 高度档，恒是 {@link #HEIGHT_TIERS} 之一。 */
        int heightTier();

        /**
         * 写高度档并同步落盘（不认识的值按标准档）。
         *
         * @param tier 目标档
         * @return 是否写入成功
         */
        boolean setHeightTier(int tier);
    }

    /**
     * 落盘实现。
     *
     * @param storage 存储出口；null 时读返回默认值、写恒失败
     * @return 永不为 null
     */
    public static Store real(final ISettingsStore storage) {
        return new Store() {
            @Override
            public int heightTier() {
                return storage == null ? DEFAULT_HEIGHT
                        : clampHeight(storage.getInt(KEY_HEIGHT_TIER, DEFAULT_HEIGHT));
            }

            @Override
            public boolean setHeightTier(int tier) {
                return storage != null && storage.putInt(KEY_HEIGHT_TIER, clampHeight(tier));
            }
        };
    }
}
