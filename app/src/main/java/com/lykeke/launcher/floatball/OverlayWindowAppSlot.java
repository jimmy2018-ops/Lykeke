package com.lykeke.launcher.floatball;

/**
 *
 * <p><b>为什么要有它</b>：这一轮之前浮动窗口<b>没有任何绑定内容</b>——开出来就是一个
 * 空白黑框（用户原话「只看到空白内容的黑色框」「怎么去绑定对应的程序？」）。
 * 现在一个窗口装一个应用快捷磁贴：图标 + 名称，点一下打开它。
 *
 * <p><b>只带两个字段</b>：包名用来启动与取图标，名称用来在「应用已卸载 / 图标取不到」时
 * 仍然有一行字可显示（不至于变回空白框）。图标本身<b>不进落盘</b>——它是第三方应用的
 * 运行时资产（C 类红线），每次渲染现取，取不到由 {@code desktop/AppIconPlate} 画占位轮廓。
 *
 * <p><b>空值是合法态</b>：没选过应用时 {@link #isEmpty()} 为 true，界面据此显示
 * 「点这里选一个应用放进浮窗」，而不是替用户瞎猜一个包名。
 */
public final class OverlayWindowAppSlot {

    /** 没选应用时的唯一实例（不可变，可安全共享）。 */
    public static final OverlayWindowAppSlot EMPTY = new OverlayWindowAppSlot("", "");

    private final String packageName;
    private final String label;

    private OverlayWindowAppSlot(String packageName, String label) {
        this.packageName = packageName == null ? "" : packageName.trim();
        this.label = label == null ? "" : label.trim();
    }

    /**
     * 由一个包名 + 名称造一个槽位。
     *
     * @param packageName 目标应用包名；空白视为「没选」
     * @param label       显示名；空白时退回包名（不显示空白）
     * @return 永不为 null；包名为空时返回 {@link #EMPTY}
     */
    public static OverlayWindowAppSlot of(String packageName, String label) {
        if (packageName == null || packageName.trim().isEmpty()) {
            return EMPTY;
        }
        return new OverlayWindowAppSlot(packageName, label);
    }

    /** 目标应用包名；没选时为空串。 */
    public String packageName() {
        return packageName;
    }

    /** 保存下来的显示名；可能为空（老存档只留了包名）。 */
    public String label() {
        return label;
    }

    /** 是否还没选应用。 */
    public boolean isEmpty() {
        return packageName.isEmpty();
    }

    /**
     * 界面上那行字：名称优先，没有名称就显示包名。
     *
     * <p>不返回空串——空串会让磁贴看起来又是「空白框」。
     */
    public String displayName() {
        return label.isEmpty() ? packageName : label;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof OverlayWindowAppSlot)) {
            return false;
        }
        OverlayWindowAppSlot that = (OverlayWindowAppSlot) other;
        return packageName.equals(that.packageName) && label.equals(that.label);
    }

    @Override
    public int hashCode() {
        return 31 * packageName.hashCode() + label.hashCode();
    }

    @Override
    public String toString() {
        return "OverlayWindowAppSlot{" + packageName + " / " + label + '}';
    }
}
