package com.lykeke.launcher.domain;

/**
 * 「本应用此刻是不是默认桌面」的三种结果（业务领域层，纯 Java，零 android import）。
 *
 * <hr>
 * <p><b>为什么不是 boolean</b>：判据是 {@code PackageManager.resolveActivity} 解析
 * {@code ACTION_MAIN + CATEGORY_HOME} 的默认结果。这套写法在三种情况下拿不到可信答案：
 * <ul>
 *   <li>本机是默认桌面 → 解析出的包名就是自己；</li>
 *   <li>本机不是默认桌面 → 解析出的是别人；</li>
 *   <li><b>系统不让查</b> → {@code resolveActivity} 返回 null，或抛
 *       {@code SecurityException}。车机固件把 HOME 解析裁掉、或用了自定义 Launcher
 *       而没注册 DEFAULT 类别，都会落到这一档。</li>
 * </ul>
 * 第三种情况和「不是默认桌面」在界面上必须说不同的话：前者要做的是「去系统设置里查一下」，
 * 后者才是「去设成默认桌面」。把两者压成一个 false，界面就会对着一个本来已经设好的
 * 用户反复喊「你还没设」。所以这里如实返回三态。
 *
 * <p><b>{@link #UNKNOWN} 不许被当成 {@link #NO}</b>：调用方在 UNKNOWN 时只能给出
 * 「本机查不到」的说明，<b>不能</b>替用户下结论，也不能因此去引导（他可能已经设好了）。
 */
public final class DefaultHomeState {

    /** 本应用就是默认桌面。 */
    public static final int YES = 0;

    /** 解析到了别的应用，本应用不是默认桌面。 */
    public static final int NO = 1;

    /** 系统不让查 / 解析不到：无法判定。 */
    public static final int UNKNOWN = 2;

    private static final DefaultHomeState YES_INSTANCE = new DefaultHomeState(YES);
    private static final DefaultHomeState NO_INSTANCE = new DefaultHomeState(NO);
    private static final DefaultHomeState UNKNOWN_INSTANCE = new DefaultHomeState(UNKNOWN);

    private final int state;

    private DefaultHomeState(int state) {
        this.state = state;
    }

    /** 本应用是默认桌面。 */
    public static DefaultHomeState yes() {
        return YES_INSTANCE;
    }

    /** 本应用不是默认桌面。 */
    public static DefaultHomeState no() {
        return NO_INSTANCE;
    }

    /** 查不到。 */
    public static DefaultHomeState unknown() {
        return UNKNOWN_INSTANCE;
    }

    /**
     * 按解析结果造一个状态。
     *
     * <p>这一段是纯函数，正好对应「判定」的那一步，界面与平台层都不自己写比较逻辑。
     *
     * @param selfPackage 本应用包名；null / 空白时退化成 {@link #unknown()}
     * @param resolvedPackage 系统解析出的默认桌面包名；null 表示解析不到（＝查不到）
     * @return 三态之一，永不为 null
     */
    public static DefaultHomeState of(String selfPackage, String resolvedPackage) {
        if (selfPackage == null || selfPackage.trim().isEmpty()) {
            return UNKNOWN_INSTANCE;
        }
        if (resolvedPackage == null || resolvedPackage.trim().isEmpty()) {
            // 解析不到：系统没告诉我们默认桌面是谁。这就是「查不到」，不是「不是」。
            return UNKNOWN_INSTANCE;
        }
        return selfPackage.trim().equals(resolvedPackage.trim()) ? YES_INSTANCE : NO_INSTANCE;
    }

    /** 状态码，取值见本类三个状态常量。 */
    public int state() {
        return state;
    }

    /** 是否确定就是默认桌面。 */
    public boolean isYes() {
        return state == YES;
    }

    /** 是否确定不是默认桌面。 */
    public boolean isNo() {
        return state == NO;
    }

    /** 是否查不到。 */
    public boolean isUnknown() {
        return state == UNKNOWN;
    }

    /**
     * 要不要引导用户去设置。
     *
     * <p>只有<b>确定不是</b>才引导。查不到时引导没有意义（他可能已经设好了），
     * 已经是默认桌面时引导更是多余。
     *
     * @return true 表示该出引导入口
     */
    public boolean shouldGuide() {
        return state == NO;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof DefaultHomeState && ((DefaultHomeState) other).state == state;
    }

    @Override
    public int hashCode() {
        return state;
    }

    @Override
    public String toString() {
        switch (state) {
            case YES:
                return "已是默认桌面";
            case NO:
                return "不是默认桌面";
            default:
                return "查不到默认桌面";
        }
    }
}
