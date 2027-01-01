package com.lykeke.launcher.cluster;

/**
 * 副屏歌词条「宿主要显示」的意愿状态机（纯逻辑，零 Android import）。
 *
 * <p><b>为什么把它单独抽出来</b>：这条歌词条其实有<b>两个互不相干的原因</b>决定它挂不挂在屏上，
 * 原先它们挤在同一个布尔量里，于是出一连串真机毛病的根源：
 * <ul>
 *   <li><b>宿主意愿</b>（{@link #wanted}）：用户 / 桌面 {@code show()} 要它显示、
 *       {@code hide()} 不要它显示。只有这两个入口写它；</li>
 *   <li><b>皮肤让位</b>（{@link #suppressed}）：皮肤解释挂在副屏上时，把歌词条<b>临时</b>
 *       让开——它<b>不是</b>「用户关掉了歌词条」，撤掉皮肤必须能原样恢复。</li>
 * </ul>
 * 混在一起的后果是「让位 ＝ 把宿主意愿也清掉」，撤掉皮肤时再问「宿主要不要」恒为否，
 * 恢复永远不触发。所以这里的规则只有三条，写到无歧义为止：
 * <ol>
 *   <li>{@link #show()} / {@link #hide()} 只动 {@link #wanted}；</li>
 *   <li>{@link #suppress()} / {@link #unsuppress()} 只动 {@link #suppressed}；</li>
 *   <li><b>窗此刻该不该在屏上</b>只由 {@link #shouldBeShowing()} 回答：
 *       「要显示」且「没被让位」。</li>
 * </ol>
 *
 * <p>于是「让位期间桌面退后台（{@code hide()}）」这一格的结果自然正确——
 * 意愿已被清掉，撤掉皮肤时 {@code unsuppress()} 之后仍然是「不该显示」，
 * 不会在后台把副屏歌词弹起来。
 *
 * <p><b>真值表</b>（{@code wanted} / {@code suppressed} → {@link #shouldBeShowing()}）：
 * <table border="1">
 *   <caption>意愿 × 让位 → 窗在不在</caption>
 *   <tr><th>wanted</th><th>suppressed</th><th>shouldBeShowing</th></tr>
 *   <tr><td>否</td><td>否</td><td>false</td></tr>
 *   <tr><td>否</td><td>是</td><td>false</td></tr>
 *   <tr><td>是</td><td>否</td><td><b>true</b></td></tr>
 *   <tr><td>是</td><td>是</td><td>false（让位中）</td></tr>
 * </table>
 *
 * <p>本类不碰任何窗口、不读系统服务，纯 JVM 单测可把上面四格 + 全部迁移逐条钉死。
 */
public final class LyricWishState {

    /** 宿主意愿：只有 {@link #show()} / {@link #hide()} 写它。 */
    private boolean wanted;

    /** 皮肤让位：只有 {@link #suppress()} / {@link #unsuppress()} 写它。 */
    private boolean suppressed;

    /**
     * 只读：宿主是否要显示歌词条（{@code show()} 之后为 true，{@code hide()} 之后为 false）。
     *
     * <p>让位<b>不</b>改这个数——它答的是「用户要不要」，不是「此刻看不看得见」。
     */
    public boolean isWanted() {
        return wanted;
    }

    /** 只读：此刻是不是被皮肤让位临时抑制着。 */
    public boolean isSuppressed() {
        return suppressed;
    }

    /**
     * 窗此刻该不该挂在副屏上（唯一判据，取代原先散在各种守卫里的两个布尔量）。
     *
     * @return true 表示「宿主想显示」且「没被皮肤让位」
     */
    public boolean shouldBeShowing() {
        return wanted && !suppressed;
    }

    /** 宿主 {@code show()}：立意愿。幂等。 */
    public void show() {
        wanted = true;
    }

    /** 宿主 {@code hide()}：撤意愿。幂等；不动让位态。 */
    public void hide() {
        wanted = false;
    }

    /** 皮肤要歌词条让位：只置抑制，<b>不动宿主意愿</b>。幂等。 */
    public void suppress() {
        suppressed = true;
    }

    /**
     * 皮肤撤了、让位解除：只清抑制，<b>不动宿主意愿</b>。幂等。
     *
     * <p>清完之后窗该不该回来，由 {@link #shouldBeShowing()} 答——宿主要显示才回来，
     * 期间被 {@code hide()} 过的就留在下面（后台不误弹）。
     */
    public void unsuppress() {
        suppressed = false;
    }
}
