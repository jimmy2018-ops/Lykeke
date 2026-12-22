package com.lykeke.launcher.probe;

/**
 * 自检页的**一块**（UI 表现层，仅 debug 源集）。
 *
 * <p><b>为什么是抽象类而不是接口</b>：四块都要「数据变了刷新一下」，
 * 而那个「刷新」由视图层持有。抽象类把 {@link #setOnChanged(Runnable)} 与
 * {@link #notifyChanged()} 收在基类里，四块就不用各写一遍回调管理——
 * 四份各写一遍的回调管理，早晚会有一份忘了摘（页面上就出现「点了没反应」）。
 *
 * <p><b>不自动扫</b>（{@code 项目约定.md} §3 极简启动）：GPS / 气压计 / DLNA 发现
 * 三样都只在 {@link #onAction()} 那一下才开。构造与 {@link #report()} 都是只读的。
 *
 * <p><b>分层</b>：本包只 import {@code android.*} 与本工程既有的公开接口
 * （{@code altitude} / {@code dlna} / {@code music.source} / {@code ui}），
 * 不改其中任何一处。
 */
abstract class SelfCheckBlock {

    /** 数据变了要刷新时回调（**必须在主线程调**）。 */
    private Runnable onChanged;

    /** 装上刷新回调（视图层在构造完这一块时调一次）。 */
    void setOnChanged(Runnable listener) {
        this.onChanged = listener;
    }

    /** 通知视图刷新（只在主线程调）。 */
    protected void notifyChanged() {
        if (onChanged != null) {
            onChanged.run();
        }
    }

    /** 块标题（如「定位与海拔」）。 */
    abstract String title();

    /** 当前读数（多行；这一块要发给别人看的就是它）。 */
    abstract String report();

    /** 动作按钮文案；返回 {@code null} 表示这一块没有动作按钮。 */
    String actionLabel() {
        return null;
    }

    /** 用户点了动作按钮。 */
    abstract void onAction();
}
