package com.lykeke.launcher.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 *
 * <p><b>为什么必须有一个「记账的人」</b>：{@link OverlayStack} 只声明了 z 序，
 * 但同一窗口类型下的叠放由<b>加窗顺序</b>决定，而三块 overlay 的加窗时机各不相干
 * （球在服务起来时加、空调条在点 Dock 时加、歌词层在副屏就绪时加）。于是「后加的在上面」
 * 只有记住「现在挂着谁、按什么顺序挂的」，才谈得上把次序改回来。
 *
 * <p><b>怎么改次序</b>：{@code updateViewLayout} 只改位置尺寸，改不了同类型窗口的叠放；
 * 唯一手段是 {@code removeView} + {@code addView} 把窗口重挂一次（视图复用，内容不重建）。
 * 本类不碰 {@code WindowManager}，它只调调用方登记上来的 {@link Window#restack()}——
 * 于是本类零 Android import，可 JVM 单测。
 *
 * <p><b>只在必要时重挂</b>：新窗口加进来时只有一种情形需要动别人——它比某些已经挂着的窗口
 * <b>更低</b>。这时把那些更高的窗口按 z 升序依次重挂，它们就又回到上面，相对次序仍然正确。
 * 反过来（新窗口最高）什么都不用做，它本来就是最后加的那个。这样「开空调条」这种高频动作
 * 不会每次都把球摘下来重挂一遍（那会闪一下，也会丢一次输入焦点）。
 *
 * <p><b>互斥在这里强制执行</b>：{@link OverlayStack.Exclusive} 声明的成对窗口，
 * 后来的那个挂上去时，先来的那个被 {@link Closable#close()} 收掉。空调条与空调面板同 z，
 * 若让它们并存，「同层」就退化成又一次隐式约定。
 *
 * <p><b>进程级静态表</b>：三块 overlay 分属三个互不相识的子系统（{@code floatball} /
 * {@code climate} / {@code cluster}），没有一个共同所有者能注入这份记账；而「此刻屏幕上
 * 挂着哪几个浮窗、按什么顺序挂的」全进程只有一个真值，做成实例反而会出现两份各说各话。
 * 表里只存枚举与回调，<b>不持有 View / Context / WindowManager</b>——窗口对象由调用方
 * 在回调里以弱引用自持，{@link #detach} 即出表。
 */
public final class OverlayStackRegistry {

    /**
     * 一扇窗能被栈要求的动作。
     *
     * <p>{@link #restack()} 由所有者实现成「把这扇窗重挂到最前」（视图复用，不重建）。
     * 能被互斥顶掉的窗口另实现 {@link Closable}，本类才会去收它。
     */
    public interface Window {
        /** 把这扇窗重挂到最前（{@code removeView} + {@code addView}，视图复用）。 */
        void restack();
    }

    /**
     * 能被互斥顶掉的窗口。
     *
     * <p>{@link #close()} 必须走本窗口<b>正常的收起路径</b>（不是硬摘窗口），
     * 这样展开态、自动消失定时、落盘都跟着走正常流程。
     */
    public interface Closable extends Window {
        /** 按本窗口正常的收起路径收掉它。 */
        void close();
    }

    /** 当前挂着的窗口 → 它的动作；插入顺序即<b>加窗顺序</b>（尾部在最上）。 */
    private static final Map<OverlayStack.Slot, Window> ATTACHED =
            new LinkedHashMap<OverlayStack.Slot, Window>();

    private OverlayStackRegistry() {
    }

    /**
     * 登记一扇<b>已经 addView 成功</b>的窗口，并按 {@link OverlayStack} 把次序摆正。
     *
     * <p>调用时机是硬要求：窗口必须<b>先</b>挂上再调这里。本类的「新窗口在最上」这一前提
     * 正是从 {@code addView} 来的——先登记后加窗会让后面的重挂顺序全错一位。
     *
     * @param slot   窗口的身份
     * @param window 动作实现；null 时忽略（视为登记失败，不抛）
     */
    public static void attach(OverlayStack.Slot slot, Window window) {
        if (slot == null || window == null) {
            return;
        }
        // 先摘再放：LinkedHashMap 的 put 遇到已存在的键<b>不会</b>把它挪到队尾，
        // 而「刚刚 addView 成功」的这扇窗在真实窗口栈里确实是最上面那个。
        ATTACHED.remove(slot);
        ATTACHED.put(slot, window);
        closeExclusivePartner(slot);
        restackEverythingAbove(slot);
    }

    /**
     * 窗口撤下（正常收起 / 加窗失败回滚 / 服务销毁）时出表。
     *
     * <p>幂等：没登记过也不报错。撤窗本身由所有者做，本类不替它摘窗口。
     *
     * @param slot 窗口的身份；null 时忽略
     */
    public static void detach(OverlayStack.Slot slot) {
        if (slot == null) {
            return;
        }
        ATTACHED.remove(slot);
    }

    /**
     * 这一扇窗此刻是否挂着。
     *
     * @param slot 窗口的身份
     * @return true 表示已登记
     */
    public static boolean isAttached(OverlayStack.Slot slot) {
        return slot != null && ATTACHED.containsKey(slot);
    }

    /**
     * 当前挂着的窗口，按<b>加窗顺序</b>给出（最底下的在最前）。
     *
     * @return 不可变快照；无人挂着时为空表
     */
    public static List<OverlayStack.Slot> attachOrder() {
        return Collections.unmodifiableList(new ArrayList<OverlayStack.Slot>(ATTACHED.keySet()));
    }

    /**
     * 这一扇窗挂上去时，谁会被互斥顶掉。
     *
     * <p>纯查询，不动任何状态——给单测与诊断用，也让「谁顶谁」不必靠读实现推断。
     *
     * @param incoming 将要挂上的窗口
     * @return 被顶掉的那个窗口；不互斥或对方没挂着时返回 null
     */
    public static OverlayStack.Slot exclusiveVictim(OverlayStack.Slot incoming) {
        if (incoming == null) {
            return null;
        }
        OverlayStack.Slot partner = incoming.exclusiveWith();
        return partner != null && ATTACHED.containsKey(partner) ? partner : null;
    }

    /**
     * 清空记账（只给单测用）。
     *
     * <p>生产路径永不调用：三块 overlay 的挂 / 摘必须各自走 {@link #attach} / {@link #detach}，
     * 否则记账与真实窗口会脱节。
     */
    public static void resetForTest() {
        ATTACHED.clear();
    }

    /** 互斥：同一组里若有另一个挂着，先让它按正常路径收起。 */
    private static void closeExclusivePartner(OverlayStack.Slot incoming) {
        OverlayStack.Slot victim = exclusiveVictim(incoming);
        if (victim == null) {
            return;
        }
        Window window = ATTACHED.remove(victim);
        if (window instanceof Closable) {
            ((Closable) window).close();
        }
    }

    /**
     * 把「必须压在新窗口之上、此刻已经挂着」的那些窗口，按 z 升序依次重挂。
     *
     * <p>升序重挂是关键：重挂的顺序就是它们之间的新次序，反过来重挂会把两个高窗的
     * 相对次序再弄反一次。重挂成功后它们都跑到 {@link #attachOrder()} 的尾部，
     * 且相对次序仍是 z 升序——记账与真实窗口栈因此始终一致。
     */
    private static void restackEverythingAbove(OverlayStack.Slot incoming) {
        for (OverlayStack.Slot above : OverlayStack.ascending()) {
            if (above == incoming) {
                continue;
            }
            if (!OverlayStack.sameSurface(above, incoming) || !above.above(incoming)) {
                continue;
            }
            Window window = ATTACHED.get(above);
            if (window == null) {
                continue;
            }
            window.restack();
            // 重挂 = 先摘再加：它在真实窗口栈里已经是最上面那个，记账跟着挪到队尾
            ATTACHED.remove(above);
            ATTACHED.put(above, window);
        }
    }
}
