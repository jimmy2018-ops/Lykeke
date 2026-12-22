package com.lykeke.launcher.pip;

/**
 *
 * <p><b>它做什么</b>：拿到「该动手」的判定后，按两级出口自愈，并在两级之间设冷却，
 * 防止「重建完立刻又判盲 → 无限重建」。
 *
 * <p><b>两级出口</b>（具体落到哪个既有方法，见 {@link VirtualDisplayHealActions}）：
 * <ul>
 *   <li><b>一级（重拉）</b>：承载面还在，只把画面重新接上——最轻，里头的应用不用回桌面；</li>
 *   <li><b>二级（重建）</b>：承载面已经不可用，销毁重建——重，里头的应用会回到自己的桌面。</li>
 * </ul>
 * 顺序固定为「先一级、再二级」，之后回到一级循环：重拉给了起效时间，
 * 没救回来才升级到重建；重建之后又回到重拉，不会连续两次重建。
 *
 * <p><b>恢复即回一级</b>：一帧正常画面就证明本轮盲期结束，{@link #onHealthyFrame()}
 * 把「下一步」拨回一级——画面回来过，下一轮从最轻的动作重来，不该继承上一轮的升级。
 *
 * <p><b>冷却跨回合不重置</b>：{@link #onHealthyFrame()} 只拨级，不动动作级限流
 * （{@code lastActionMs} / {@code acted}）。否则「黑一下、亮一下」每亮一下都能绕过冷却，
 * 重拉被打成高频抖动。
 *
 * <p><b>纯 JVM、零 Android import</b>：出口收在 {@link Actions} 接口后面，
 * 单测用假出口就能把「哪一级、隔多久、冷却期拦不拦」逐条钉死。
 */
public final class PipSelfHeal {

    /**
     * 一级（重拉）之前的冷却：重建之后先等它，再回到一级。
     *
     * <p>依据：重建是重动作（放屏 + 重建 + 重新接 surface），3 秒足够它走完，
     * 又不至于让承载面黑着干等。
     */
    public static final long REATTACH_COOLDOWN_MS = 3000L;

    /**
     * 二级（重建）之前的冷却：重拉之后等它起效，再决定要不要升级。
     *
     * <p>依据：重拉是轻动作，但画面能不能回来需要时间；8 秒既给重拉留足起效窗口，
     * 又避免「重拉无效 → 立刻重建」把里头的应用反复赶回桌面。
     */
    public static final long REBUILD_COOLDOWN_MS = 8000L;

    /** 下一步该做哪一级。 */
    private static final int NEXT_REATTACH = 0;
    private static final int NEXT_REBUILD = 1;

    /**
     * 自愈出口：只调既有方法，不新写建屏 / 释放逻辑。
     *
     * <p>返回值给诊断与单测核对用，编排本身不因单次失败改变冷却节奏——
     * 失败由下一轮冷却后的升级兜住。
     */
    public interface Actions {

        /** 一级：重拉（重设 surface）。 */
        boolean reattach();

        /** 二级：销毁重建承载面。 */
        boolean rebuild();
    }

    private final Actions actions;
    private int next = NEXT_REATTACH;
    private long lastActionMs;
    /** 还没做过任何动作时不受冷却约束（第一下必须能出手）。 */
    private boolean acted;

    /**
     * @param actions 两级出口；null 时一律空操作（不崩）
     */
    public PipSelfHeal(Actions actions) {
        this.actions = actions;
    }

    /**
     * 起手：画面回来了，本轮盲期结束，下一轮从一级重来。
     *
     * <p>只拨级，不重置冷却——动作级限流必须跨回合继续生效。
     */
    public void onHealthyFrame() {
        next = NEXT_REATTACH;
    }

    /**
     * 执行一次自愈：冷却期内不动，到期按当前级出口，并切到下一级。
     *
     * @param nowMs 当前时刻（毫秒）
     * @return true 表示真出手了；false 表示被冷却挡住、或没装出口
     */
    public boolean heal(long nowMs) {
        if (actions == null) {
            return false;
        }
        long cooldown = next == NEXT_REBUILD ? REBUILD_COOLDOWN_MS : REATTACH_COOLDOWN_MS;
        if (acted && nowMs - lastActionMs < cooldown) {
            return false;
        }
        if (next == NEXT_REATTACH) {
            actions.reattach();
            next = NEXT_REBUILD;
        } else {
            actions.rebuild();
            next = NEXT_REATTACH;
        }
        lastActionMs = nowMs;
        acted = true;
        return true;
    }
}
