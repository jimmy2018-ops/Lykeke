package com.lykeke.launcher.files;

/**
 *
 * <p><b>要解决的那件事</b>：文件管理页要读 {@code Download}（共享存储），
 * API 23+ 那是运行时权限。用户拒绝之后最常见的坏结果是<b>一片空白</b>——
 * 页面不知道该说「这里没有安装包」还是「我没权限看一眼」，车主只能猜。
 * 所以「能不能读」与「读不到时说什么」必须由同一处判定给出。
 *
 * <h3>为什么扫描不整体挂在这一条上</h3>
 * <p>本页要扫的四个根里，<b>只有 {@code Download} 与可移动存储根需要这条权限</b>；
 * 应用自己的外部私有目录（传输落盘处 {@code getExternalFilesDir}）自 API 19 起
 * 就归本应用所有，没有它照样读得到。<b>所以拒绝授权不是「功能全废」</b>：
 * 传输目录里的包仍然列得出来、装得上。这也是为什么本类把结论分成四档而不是
 * 一个 boolean——界面要能如实说出「哪一块能看、哪一块被挡了」。
 *
 * <h3>四档</h3>
 * <ul>
 *   <li>{@link #GRANTED}：已授权（或本机版本根本不需要授权）；</li>
 *   <li>{@link #NEED_ASK}：还没问过 / 还能再问一次，页面该主动申请；</li>
 *   <li>{@link #DENIED_FOREVER}：问过并被拒且勾了「不再询问」（{@code shouldShowRequestPermissionRationale}
 *       返回 false），只能去系统设置改；</li>
 *   <li>{@link #DENIED_ONCE}：问过被拒，但还能再问（页面给一个「重新申请」）。</li>
 * </ul>
 *
 * <p><b>为什么不在这里读 {@code Build.VERSION.SDK_INT}</b>：版本号由调用方从能力门
 * 取到后作为入参注入（{@code 项目约定.md} §4 的裁决）。本类因此零 Android 依赖，
 * 四档判定能在 JVM 单测里逐格钉住。
 */
public final class StorageAccess {

    /** 已授权（含「本机版本不需要运行时授权」那一档）。 */
    public static final int GRANTED = 0;

    /** 还没问过，或问过之后系统允许再问：页面应主动申请。 */
    public static final int NEED_ASK = 1;

    /** 问过被拒，且用户不再允许弹窗：只能去系统设置里改。 */
    public static final int DENIED_FOREVER = 2;

    /** 问过被拒，但还能再问一次。 */
    public static final int DENIED_ONCE = 3;

    /** 需要运行时授权的最低系统版本（API 23）。 */
    public static final int API_RUNTIME_PERMISSION = 23;

    private StorageAccess() {
    }

    /**
     * 算一次结论。
     *
     * @param sdkInt            系统版本号（由能力门注入，不在这里读 {@code Build}）
     * @param granted           现在是否已经拿到权限
     * @param askedBefore       这次是否已经问过（进程内记住的「问过没有」）
     * @param canAskAgain       系统是否还允许弹窗（{@code shouldShowRequestPermissionRationale}
     *                          与「被永久拒绝」的差别就在这里）
     * @return {@link #GRANTED} / {@link #NEED_ASK} / {@link #DENIED_FOREVER} / {@link #DENIED_ONCE}
     */
    public static int stateOf(int sdkInt, boolean granted, boolean askedBefore, boolean canAskAgain) {
        if (granted) {
            return GRANTED;
        }
        if (sdkInt < API_RUNTIME_PERMISSION) {
            // 低版本是安装时授权：能装上就说明已经授权了，槽里恒 true。
            // 走到这里说明真的读不到（卡没挂 / ROM 改了挂载点），那不是权限问题，
            // 但仍按「已授权」返回，让界面去走「读到 0 个包」那条说明，而不是
            // 对着一个装不上权限的旧系统喊「请去设置里授权」。
            return GRANTED;
        }
        if (!askedBefore) {
            return NEED_ASK;
        }
        return canAskAgain ? DENIED_ONCE : DENIED_FOREVER;
    }

    /**
     * 这档结论要不要现在就弹申请框。
     *
     * <p>只有 {@link #NEED_ASK} 与 {@link #DENIED_ONCE} 会自动弹；
     * {@link #DENIED_FOREVER} 弹了也不会出现（系统直接吞掉），那种情况必须改走
     * 「打开应用详情页」这条手动路径，否则用户对着一个按了没反应的按钮干等。
     */
    public static boolean shouldRequest(int state) {
        return state == NEED_ASK || state == DENIED_ONCE;
    }

    /**
     * 这条结论下，共享存储是不是读不到（界面据此决定要不要提示「可能少了一些包」）。
     *
     * @param state {@link #stateOf} 的返回值
     * @return true 表示 {@code Download} / U 盘根这块可能读不全
     */
    public static boolean sharedStorageBlocked(int state) {
        return state == DENIED_FOREVER || state == DENIED_ONCE || state == NEED_ASK;
    }
}
