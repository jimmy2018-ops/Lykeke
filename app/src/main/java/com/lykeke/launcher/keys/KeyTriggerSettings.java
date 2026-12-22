package com.lykeke.launcher.keys;

import com.lykeke.launcher.domain.ISettingsStore;

/**
 * 每个按键的「触发方式 → 动作」映射落盘（业务领域层，仅依赖 {@link ISettingsStore}）。
 *
 * <p><b>为什么是「一个键可以绑三个动作」而不是「一个键绑一个动作 + 一个触发方式」</b>：
 * 派单的原话是「『单击』和『双击』同时绑了动作时」，也就是同一个键上两种触发方式
 * 各有各的动作。所以存储形态是 <b>键 × 触发方式 → 动作号</b>，与老存档的
 * 「键 → 动作号」只差一个后缀。
 *
 * <p><b>老存档零迁移（结构上成立，不靠迁移代码）</b>：
 * <ul>
 *   <li>单击沿用<b>原样不动</b>的 {@value #SINGLE_PREFIX}{@code <keyCode>} 键——
 *       老用户盘上那条记录被当作单击动作读取，一个字节都不用改；</li>
 *   <li>双击与长按是<b>新增</b>的键，不存在就是「没配」，读到 {@code ACTION_NONE}；</li>
 *   <li>三个都读不到时本类返回 {@code ACTION_NONE}，派发侧据此什么都不做，
 *       与老行为「这个键没配动作」完全一致。</li>
 * </ul>
 *
 * <p><b>「单击立即响应」是全局开关不是逐键开关</b>：它描述的是「我能不能接受按键变迟钝」，
 * 属于用户对整台车的感觉，不随单个键变化。逐键设会让用户在十几个键上分别纠结一次。
 */
public final class KeyTriggerSettings {

    /** 落盘 key 前缀：单击动作。与老存档完全同名，一个字节都不改。 */
    public static final String SINGLE_PREFIX = "custom_key_action_";

    /** 落盘 key 前缀：双击动作。 */
    public static final String DOUBLE_PREFIX = "custom_key_action_double_";

    /** 落盘 key 前缀：长按动作。 */
    public static final String LONG_PREFIX = "custom_key_action_long_";

    /** 落盘 key：单击立即响应开关。 */
    public static final String KEY_IMMEDIATE_SINGLE = "custom_key_immediate_single";

    /** 「单击立即响应」默认关：配了双击就该按双击走，默认不该偷偷把双击废掉。 */
    public static final boolean DEFAULT_IMMEDIATE_SINGLE = false;

    /**
     * 读写契约。
     *
     * <p>抽接口是为了让设置页的「换个触发方式 / 选个动作」能在没有 {@code SharedPreferences}
     * 的 JVM 单测里验完（与 {@link GlobalKeySettings.Store} 同一范式）。
     */
    public interface Store {

        /**
         * 某个键在某种触发方式下绑的动作。
         *
         * @param keyCode 键码
         * @param event   触发方式，只接受 {@code SINGLE} / {@code DOUBLE} / {@code LONG}
         * @return 动作号；没配过返回 {@code ACTION_NONE}
         */
        int actionOf(int keyCode, KeyGestureGate.Event event);

        /**
         * 写某个键在某种触发方式下的动作并同步落盘。
         *
         * @param keyCode  键码
         * @param event    触发方式
         * @param actionId 动作号；{@code ACTION_NONE} 表示清除这一档
         * @return 是否写入成功
         */
        boolean setAction(int keyCode, KeyGestureGate.Event event, int actionId);

        /**
         * 该键<b>配了哪几档</b>（位掩码），由三档动作的存在性推导，不单独落盘。
         *
         * <p>不单独存是为了避免「配了双击动作但方式位没写上」这种半新半旧的状态——
         * 判据只有一个：这个键在这一档上有没有动作。
         *
         * @param keyCode 键码
         * @return {@link KeyGestureGate#MODE_SINGLE} 等位掩码；一档都没配返回 {@code 0}
         */
        int modeOf(int keyCode);

        /** 是否「单击立即响应」。 */
        boolean immediateSingle();

        /**
         * 写「单击立即响应」并同步落盘。
         *
         * @param on 目标状态
         * @return 是否写入成功
         */
        boolean setImmediateSingle(boolean on);
    }

    private KeyTriggerSettings() {
    }

    /** 某一档对应的落盘前缀。 */
    public static String prefixOf(KeyGestureGate.Event event) {
        if (event == KeyGestureGate.Event.DOUBLE) {
            return DOUBLE_PREFIX;
        }
        if (event == KeyGestureGate.Event.LONG) {
            return LONG_PREFIX;
        }
        return SINGLE_PREFIX;
    }

    /** 位掩码里包含几种触发方式。 */
    public static int countOf(int mode) {
        int count = 0;
        for (int bit : bits()) {
            if ((mode & bit) != 0) {
                count++;
            }
        }
        return count;
    }

    /** 三种触发方式位，顺序即界面上的排列顺序：单击 → 双击 → 长按。 */
    public static int[] bits() {
        return new int[]{KeyGestureGate.MODE_SINGLE, KeyGestureGate.MODE_DOUBLE,
                KeyGestureGate.MODE_LONG};
    }

    /**
     * 位掩码里某一位对应的触发方式。
     *
     * @param bit 单一位，取值见 {@link #bits()}
     * @return 对应的枚举；不认识时返回 {@link KeyGestureGate.Event#SINGLE}
     */
    public static KeyGestureGate.Event eventOfBit(int bit) {
        if (bit == KeyGestureGate.MODE_DOUBLE) {
            return KeyGestureGate.Event.DOUBLE;
        }
        if (bit == KeyGestureGate.MODE_LONG) {
            return KeyGestureGate.Event.LONG;
        }
        return KeyGestureGate.Event.SINGLE;
    }

    /**
     * 读触发方式的落盘实现。
     *
     * @param storage 存储出口；null 时读全部落空、写恒失败（纯内存 / 单测场景）
     * @return 永不为 null
     */
    public static Store real(final ISettingsStore storage) {
        return new Store() {
            @Override
            public int actionOf(int keyCode, KeyGestureGate.Event event) {
                if (storage == null) {
                    return ICustomKeyManager.ACTION_NONE;
                }
                int saved = storage.getInt(prefixOf(event) + keyCode,
                        ICustomKeyManager.ACTION_NONE);
                return saved < 0 ? ICustomKeyManager.ACTION_NONE : saved;
            }

            @Override
            public boolean setAction(int keyCode, KeyGestureGate.Event event, int actionId) {
                if (storage == null || actionId < ICustomKeyManager.ACTION_NONE) {
                    return false;
                }
                return storage.putInt(prefixOf(event) + keyCode, actionId);
            }

            @Override
            public int modeOf(int keyCode) {
                int mode = 0;
                for (int bit : bits()) {
                    if (actionOf(keyCode, eventOfBit(bit)) != ICustomKeyManager.ACTION_NONE) {
                        mode |= bit;
                    }
                }
                return mode;
            }

            @Override
            public boolean immediateSingle() {
                return storage == null ? DEFAULT_IMMEDIATE_SINGLE
                        : storage.getBoolean(KEY_IMMEDIATE_SINGLE, DEFAULT_IMMEDIATE_SINGLE);
            }

            @Override
            public boolean setImmediateSingle(boolean on) {
                return storage != null && storage.putBoolean(KEY_IMMEDIATE_SINGLE, on);
            }
        };
    }
}
