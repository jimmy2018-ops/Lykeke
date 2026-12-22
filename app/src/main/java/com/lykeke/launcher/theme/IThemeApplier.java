package com.lykeke.launcher.theme;

/**
 * 主题色应用契约（domain 层，实现见 {@link ThemeApplier}）。
 *
 * <p>界面只调这里的方法：报告日夜档、读当前生效的一整套色、注册变化回调。
 * 主题值的来源是<b>日夜档 + 色板索引</b>两个维度（色板见 {@link ThemePalette}），
 * 取色规则收在实现里，界面不参与。
 *
 * 「当前那套色等于哪个常量」就不成立了。原来有几处调用点靠
 * {@code currentColors().equals(ThemeColors.nightColors())} 反推档位，色板一开
 * 会一律判成日间档——夜里换个颜色全站变浅底。档位的真相只有一个，因此写进契约，
 * 谁要判档就问这里，不再靠颜色比对。
 *
 * <p>回调同步派发在调用线程（生产调用方都在主线程），界面可以直接改视图。
 */
public interface IThemeApplier {

    /** 应用当前主题色（按当前日夜档与色板重算一次，颜色变了才回调）。 */
    void apply();

    /** 当前生效的一整套主题色；永不为 null。 */
    ThemeColors currentColors();

    /**
     * 当前是不是夜间档。
     *
     * <p>与 {@link #currentColors()} 的颜色值<b>无关</b>：用户换了色板之后颜色不再等于
     * 任何一个常量，档位仍然准确。
     *
     * @return true 表示夜间档
     */
    boolean isNight();

    /**
     *
     * @return 当前色板索引，恒在 {@code 0 ~ ThemePalette.size()-1}
     */
    int paletteIndex();

    /**
     * 日夜切换通知（复用 daynight 模块）。
     *
     * @param mode {@code 0} 日间 / {@code 1} 夜间；其它值按当前时钟推定
     */
    void onDayNightChanged(int mode);

    /** 注册主题色变化回调；新注册者立刻收到一次当前色。 */
    void addListener(Listener l);

    /** 摘掉回调；页面销毁时必须调，否则回调会指向已释放的视图。 */
    void removeListener(Listener l);

    /** 主题色变化回调。 */
    interface Listener {

        /**
         * 主题色已变更。
         *
         * @param colors 新的整套主题色，不为 null
         */
        void onThemeChanged(ThemeColors colors);
    }
}
