package com.lykeke.launcher.pet;

import android.content.Context;

import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;

/**
 * 悬浮球外观（工具球 / 小宠物）与桌宠总开关的落盘真相（业务领域层）。
 *
 * <p><b>为什么要有落盘</b>：熄火即断电。用户把小宠物切成工具球、或者干脆关掉桌宠，
 * 下次冷启动必须还是那个状态，否则「关掉后重启又冒出来」就等于关不掉。
 *
 * 观感零变化。新的小宠物要用户自己长按 / 按键切过去——
 * 派单写得明白：「默认保持现有工具球（不改变老用户观感）」。
 *
 * <p><b>三个键各管一件事</b>（key 名是落盘契约的一部分，改名等于老配置失效）：
 * <ul>
 *   <li>{@link #KEY_APPEARANCE}——外观档位（{@link #APPEARANCE_BALL} / {@link #APPEARANCE_PET}）；</li>
 *   <li>{@link #KEY_PET_ENABLED}——桌宠开关。关掉后<b>不创建桌宠视图、不跑动画</b>，
 *       球本身还在（工具球），「彻底不要球」是 {@code FloatBallSwitch} 那一层的事；</li>
 *   <li>没有第三个键——不存时间、不存来源、不做「多久没动就自动打开」这种自作主张。</li>
 * </ul>
 */
public final class PetAppearance {

    /** 落盘键：外观档位。 */
    public static final String KEY_APPEARANCE = "float_ball_appearance";

    /** 落盘键：桌宠是否启用（关掉后不画、不动画）。 */
    public static final String KEY_PET_ENABLED = "pet_enabled";

    public static final int APPEARANCE_BALL = 0;

    /** 小宠物（自绘光球精灵）。 */
    public static final int APPEARANCE_PET = 1;

    /** 外观默认档：工具球。 */
    private static final int DEFAULT_APPEARANCE = APPEARANCE_BALL;

    /** 桌宠默认开关：开。外观默认是工具球，所以「开着」并不等于「一装就看见宠物」。 */
    private static final boolean DEFAULT_PET_ENABLED = true;

    private PetAppearance() {
    }

    /**
     * 当前外观档位。
     *
     * <p>读到的值非法（被外部改坏 / 未来版本写入未知值）时回落工具球——
     * 回落方向永远是「老观感」，不会把用户丢进一个没见过的界面。
     *
     * @param context 任意 Context；null 时返回默认档
     */
    public static int appearance(Context context) {
        ISettingsStore store = store(context);
        if (store == null) {
            return DEFAULT_APPEARANCE;
        }
        return normalize(store.getInt(KEY_APPEARANCE, DEFAULT_APPEARANCE));
    }

    /**
     * 记下外观档位并同步落盘。
     *
     * @param context    任意 Context；null 时空操作
     * @param appearance {@link #APPEARANCE_BALL} 或 {@link #APPEARANCE_PET}；非法值按工具球存
     */
    public static void setAppearance(Context context, int appearance) {
        ISettingsStore store = store(context);
        if (store != null) {
            store.putInt(KEY_APPEARANCE, normalize(appearance));
        }
    }

    /**
     * 在两种外观之间来回切一次并落盘。
     *
     * @param context 任意 Context；null 时返回默认档
     * @return 切换后的档位
     */
    public static int toggleAppearance(Context context) {
        int next = oppositeOf(appearance(context));
        setAppearance(context, next);
        return next;
    }

    /** 桌宠是否启用。关掉后服务不创建桌宠视图、不跑任何动画。 */
    public static boolean petEnabled(Context context) {
        ISettingsStore store = store(context);
        return store == null ? DEFAULT_PET_ENABLED
                : store.getBoolean(KEY_PET_ENABLED, DEFAULT_PET_ENABLED);
    }

    /**
     * 开关桌宠并同步落盘。
     *
     * @param context 任意 Context；null 时空操作
     * @param enabled true 表示允许桌宠出现（外观仍是宠物时才真的画）
     */
    public static void setPetEnabled(Context context, boolean enabled) {
        ISettingsStore store = store(context);
        if (store != null) {
            store.putBoolean(KEY_PET_ENABLED, enabled);
        }
    }

    /**
     * 此刻要不要画桌宠：外观是宠物 <b>且</b> 开关是开的。
     *
     * <p>两个条件必须同时成立：只判外观会让「关掉桌宠」无效，只判开关会
     * 让工具球也去建一个用不上的视图。<b>关掉后一个 View 都不创建</b>就靠这一句。
     *
     * @param context 任意 Context；null 时返回 false（宁可不画）
     */
    public static boolean shouldShowPet(Context context) {
        return shouldShowPetOf(appearance(context), petEnabled(context));
    }

    /**
     * 纯判据：外观 + 开关 → 要不要画桌宠。可 JVM 单测。
     *
     * @param appearance  {@link #normalize} 之后的外观档
     * @param petEnabled  用户开关
     * @return true 表示允许创建桌宠视图
     */
    public static boolean shouldShowPetOf(int appearance, boolean petEnabled) {
        return petEnabled && normalize(appearance) == APPEARANCE_PET;
    }

    /**
     * 外观档归一：只认 {@link #APPEARANCE_PET}，其余（含非法值）一律回 {@link #APPEARANCE_BALL}。
     *
     * <p>回落方向永远是「老观感」：用户不会被丢进一个没见过的界面。
     *
     * @param raw 落盘里读到的原始值
     */
    public static int normalize(int raw) {
        return raw == APPEARANCE_PET ? APPEARANCE_PET : APPEARANCE_BALL;
    }

    /**
     * 另一种外观：工具球 ⇄ 宠物。
     *
     * @param current 当前档（非法值先归一）
     */
    public static int oppositeOf(int current) {
        return normalize(current) == APPEARANCE_PET ? APPEARANCE_BALL : APPEARANCE_PET;
    }

    private static ISettingsStore store(Context context) {
        return context == null ? null : SettingsStores.get(context);
    }
}
