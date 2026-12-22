package com.lykeke.launcher.cluster;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.view.Display;

import java.lang.reflect.Method;

/**
 * 仪表盘副屏探测（domain 层）。
 *
 * <p>车机的仪表盘在 Android 侧就是一块额外的 {@link Display}：它不是本应用创建的虚拟屏，
 * 而是车机开机就存在的屏。因此只要用公开 API 遍历 {@link DisplayManager#getDisplays()}
 * 就能找到它，不需要平台签名，也不碰 {@code VirtualDisplay} / {@code ADD_TRUSTED_DISPLAY}。
 *
 * <p><b>筛选规则</b>（前两条是公开 API，第三条是隐藏 API 反射）：
 * <ol>
 *   <li>跳过 {@link Display#DEFAULT_DISPLAY}——那是中控主屏，不是仪表盘；</li>
 *   <li>{@link Display#getFlags()} 带 {@code FLAG_PRIVATE}（4）的是私有屏，内容只对本屏
 *       创建者可见，不去碰；带 {@code FLAG_PRESENTATION}（8）的是面向演示的公开屏，优先选它；</li>
 *   <li>{@link Display#getType()} 只能反射调用：类型为 overlay（4）的是
 *       {@code OverlayDisplayAdapter} 造出来的独立副屏（开发者选项「模拟次要显示屏」
 *       ／{@code settings put global overlay_display_devices}），它<b>不是主屏的镜像</b>——
 *       {@code overlay:1} 1920x720 上 Presentation 正常显示）。因此不再排除，只是
 *       在打分里低于机身／HDMI／无线／虚拟这几种真面板（见 {@link #isPanelType}）。
 *       反射失败（隐藏 API 被拦、固件没有这个方法）时类型按「未知」处理，仍可作为候选——
 *       老车机固件差异大，宁可多试一次也不要直接放弃。</li>
 * </ol>
 *
 * <p><b>为什么留一层 {@link Candidate}</b>：{@link Display} 在 JVM 单测里造不出来
 * （构造器是隐藏的，实例必须挂在 DisplayManagerGlobal 上）。把「挑哪块屏」的判定抽成
 * 只看 displayId / flags / type 的纯逻辑，就能在开发机上用假数据覆盖「无副屏」与
 * 「有公开副屏」两条路径，不必等真车机。
 */
public final class ClusterDisplayFinder {

    /** 没有副屏时的 displayId 返回值。 */
    public static final int NO_DISPLAY = -1;

    /** {@code Display.TYPE_BUILT_IN}：机身自带面板（车机仪表盘最常见的一种）。 */
    private static final int TYPE_BUILT_IN = 1;

    /** {@code Display.TYPE_HDMI}：HDMI 外接屏。 */
    private static final int TYPE_HDMI = 2;

    /** {@code Display.TYPE_WIFI}：无线投屏。 */
    private static final int TYPE_WIFI = 3;

    /**
     * {@code Display.TYPE_OVERLAY}：{@code OverlayDisplayAdapter} 造的独立副屏
     */
    private static final int TYPE_OVERLAY = 4;

    /** {@code Display.TYPE_VIRTUAL}：虚拟屏（部分车机把仪表盘做成虚拟屏）。 */
    private static final int TYPE_VIRTUAL = 5;

    /** 公开屏加分。 */
    private static final int RANK_PRESENTATION = 2;

    /** 类型已知为独立面板加分。 */
    private static final int RANK_KNOWN_PANEL = 1;

    /**
     *
     * <p>{@code Display#getOwnerUid()} 是隐藏 API：固件裁过、隐藏 API 限制拦住时读不到。
     * 读不到不等于「不是自家屏」，所以按 {@code -1} 单独成一档——既不会被当成自家屏排除，
     * 也不改变改动前的任何判定（{@code eligible} 只在确知 uid 相同时才排除）。
     */
    public static final int UNKNOWN_UID = -1;

    /** {@code Display.getType()} 的反射句柄缓存；null 表示没有这个方法。 */
    private static Method typeMethod;

    /** {@code Display.getOwnerUid()} 的反射句柄缓存；null 表示没有这个方法。 */
    private static Method ownerUidMethod;

    /** 是否已经查过一次 {@link #typeMethod}。 */
    private static boolean lookedUp;

    /** 是否已经查过一次 {@link #ownerUidMethod}。 */
    private static boolean ownerLookedUp;

    private ClusterDisplayFinder() {
    }

    /**
     * 一个候选副屏的最小信息：只保留判定要用的四个字段。
     *
     * <p>生产实现见 {@link DisplayCandidate}；单测里用普通匿名类造数据。
     */
    public interface Candidate {

        /** 屏幕编号，主屏为 0。 */
        int displayId();

        /** {@link Display#getFlags()} 原值。 */
        int flags();

        /** 反射得到的 {@link Display#getType()}；拿不到返回 null。 */
        Integer type();

        /**
         * 建这块屏的进程 uid（{@link Display#getOwnerUid()}；拿不到返回 {@link #UNKNOWN_UID}）。
         *
         * <p><b>为什么要有这一项</b>：本应用自己建的虚拟屏（画中画内嵌、浮窗活画面）
         * 也出现在 {@link DisplayManager#getDisplays()} 里，而且带 {@code FLAG_PRESENTATION}。
         * 没有这一项时它会拿满分当选「仪表盘副屏」，副屏自愈反手把内嵌屏当成仪表盘去摆，
         * 等于自家屏被自家逻辑拆掉。
         */
        int ownerUid();
    }

    /**
     * 副屏来源。生产实现读 {@link DisplayManager}，单测传假数据。
     *
     * <p>约定：无副屏返回空数组，永不返回 null（实现方也允许返回 null，调用方一并兜住）。
     */
    public interface DisplaySource {

        Candidate[] candidates();
    }

    /**
     * 找仪表盘副屏。
     *
     * @param context 任意 Context
     * @return 仪表盘 {@link Display}；没有副屏、取不到系统服务时返回 null，不抛异常
     */
    public static Display findClusterDisplay(Context context) {
        DisplayManager manager = displayManager(context);
        Display[] displays = manager == null ? null : manager.getDisplays();
        if (displays == null || displays.length == 0) {
            return null;
        }
        return displayOf(displays, findClusterDisplayId(new ArraySource(displays), myUid()));
    }

    /**
     * 指定 displayId 是不是仪表盘副屏。
     *
     * @return 没有副屏或编号对不上都返回 false
     */
    public static boolean isClusterTargetDisplay(Context context, int displayId) {
        Display display = findClusterDisplay(context);
        return display != null && display.getDisplayId() == displayId;
    }

    /** 本机有没有可用的仪表盘副屏。 */
    public static boolean availableOnThisDevice(Context context) {
        return findClusterDisplay(context) != null;
    }

    // ---------------- 纯逻辑（单测入口） ----------------

    /**
     * 从候选里挑出仪表盘副屏的 displayId。
     *
     * @param source 副屏来源，可为 null
     * @param myUid  本进程 uid（{@code Process.myUid()}）；自家建的屏一律不当副屏
     * @return 命中返回 displayId，无副屏返回 {@link #NO_DISPLAY}
     */
    static int findClusterDisplayId(DisplaySource source, int myUid) {
        Candidate picked = source == null ? null : pickClusterDisplay(source.candidates(), myUid);
        return picked == null ? NO_DISPLAY : picked.displayId();
    }

    /**
     * 从候选里挑出仪表盘副屏：先过筛选，再按「公开屏 + 类型已知」打分，同分取编号小的。
     *
     * @param candidates 候选数组，可为 null
     * @param myUid      本进程 uid；自家建的屏不可当选
     * @return 命中返回该候选，无副屏返回 null
     */
    static Candidate pickClusterDisplay(Candidate[] candidates, int myUid) {
        if (candidates == null) {
            return null;
        }
        Candidate best = null;
        int bestRank = -1;
        for (Candidate candidate : candidates) {
            if (!eligible(candidate, myUid)) {
                continue;
            }
            int rank = rankOf(candidate);
            if (rank > bestRank || (rank == bestRank && candidate.displayId() < best.displayId())) {
                best = candidate;
                bestRank = rank;
            }
        }
        return best;
    }

    /**
     * 这块屏能不能当仪表盘：不是主屏、不是私有屏，<b>也不是自家建的虚拟屏</b>。
     *
     * {@code FLAG_PRESENTATION}，不带 {@code FLAG_PRIVATE}，类型读出来是 {@code TYPE_VIRTUAL}——
     * 四条老规则全放行，于是自家内嵌屏被当成仪表盘副屏，副屏自愈反手把内嵌屏拆掉。
     * 建屏者 uid 只有<b>确知且与本进程相同</b>时才排除；读不到 uid 时按 {@link #UNKNOWN_UID}
     *
     * API 28）：{@code settings put global overlay_display_devices 1920x720/160} 造出的
     * {@code overlay:1} 是 {@code OverlayDisplayAdapter} 的独立副屏——1920x720、
     * {@code FLAG_PRESENTATION}、能挂 Presentation。它不是主屏镜像（老注释的判断有误），
     * 把它排除会让「飞屏能投、歌词投不了」两条副屏路径口径不一致。
     * 打分里它仍低于真面板（{@link #isPanelType} 不含它），有 built-in 时仍优先 built-in。
     */
    private static boolean eligible(Candidate candidate, int myUid) {
        if (candidate == null || candidate.displayId() == Display.DEFAULT_DISPLAY) {
            return false;
        }
        if ((candidate.flags() & Display.FLAG_PRIVATE) != 0) {
            return false;
        }
        if (candidate.ownerUid() != UNKNOWN_UID && candidate.ownerUid() == myUid) {
            return false;
        }
        return true;
    }

    /**
     * 打分：公开屏 2 分，类型已知为真面板 1 分，类型未知不加分也不排除。
     *
     * <p>{@code TYPE_OVERLAY}（模拟次要显示屏）不在 {@link #isPanelType} 里：得分只靠
     * {@code FLAG_PRESENTATION} 的 2 分，仍低于机身面板（3 分），有真面板时不会被它挤掉。
     */
    private static int rankOf(Candidate candidate) {
        int rank = 0;
        if ((candidate.flags() & Display.FLAG_PRESENTATION) != 0) {
            rank += RANK_PRESENTATION;
        }
        Integer type = candidate.type();
        if (type != null && isPanelType(type.intValue())) {
            rank += RANK_KNOWN_PANEL;
        }
        return rank;
    }

    /** 机身面板 / HDMI / 无线投屏 / 虚拟屏都可能是仪表盘；overlay 副屏可当选但得分低一档。 */
    private static boolean isPanelType(int type) {
        return type == TYPE_BUILT_IN || type == TYPE_HDMI
                || type == TYPE_WIFI || type == TYPE_VIRTUAL;
    }

    // ---------------- 平台接线 ----------------

    private static DisplayManager displayManager(Context context) {
        if (context == null) {
            return null;
        }
        Object service = context.getSystemService(Context.DISPLAY_SERVICE);
        return service instanceof DisplayManager ? (DisplayManager) service : null;
    }

    /**
     * 本进程 uid（{@code Process.myUid()}）。
     *
     * <p>只在平台接线处读一次：纯逻辑那一半收的是 int 参数，JVM 单测才能自己给值。
     * 老车机（minSdk 19）上 {@code Process.myUid()} 一直可用；万一固件异常，回落
     */
    private static int myUid() {
        try {
            return android.os.Process.myUid();
        } catch (RuntimeException e) {
            return UNKNOWN_UID;
        }
    }

    /** 按编号取回真实 Display；编号无效或屏已拔掉时返回 null。 */
    private static Display displayOf(Display[] displays, int displayId) {
        if (displayId == NO_DISPLAY) {
            return null;
        }
        for (Display display : displays) {
            if (display != null && display.getDisplayId() == displayId) {
                return display;
            }
        }
        return null;
    }

    /**
     * 反射读 {@link Display#getType()}。
     *
     * <p>这是隐藏 API：部分固件没有该方法，API 28+ 的隐藏 API 限制也可能直接拒绝调用。
     * 任何失败都降级为 null（类型未知），由 {@link #eligible} / {@link #rankOf} 按未知处理，
     * 绝不让探测本身把桌面拖崩。
     *
     * <p>{@link Method} 查到一次就缓存：IMX6 车机上反射查找比调用本身贵得多，
     * 而副屏探测每次回到前台都会跑一遍。查不到时缓存 null，后续不再反复抛异常。
     */
    private static Integer typeOf(Display display) {
        Method method = getTypeMethod();
        if (method == null) {
            return null;
        }
        try {
            Object value = method.invoke(display);
            return value instanceof Integer ? (Integer) value : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** {@code Display.getType()} 的反射句柄；拿不到时为 null，且只查一次。 */
    private static Method getTypeMethod() {
        if (!lookedUp) {
            try {
                typeMethod = Display.class.getMethod("getType");
            } catch (Exception e) {
                typeMethod = null;
            }
            lookedUp = true;
        }
        return typeMethod;
    }

    /**
     *
     * <p>与 {@link #typeOf(Display)} 同一口径：隐藏 API，读不到就回落 {@link #UNKNOWN_UID}，
     * 判定按「未知」放行（与改动前一致），绝不让探测本身把桌面拖崩。
     *
     * <p><b>为什么不用 {@code Display#getOwnerPackageName()}</b>：它要再查一次包管理器，
     * 而这里只需要「是不是我自己」——uid 一次比对就够，且不引入包名解析失败的分支。
     */
    private static int ownerUidOf(Display display) {
        Method method = getOwnerUidMethod();
        if (method == null) {
            return UNKNOWN_UID;
        }
        try {
            Object value = method.invoke(display);
            return value instanceof Integer ? ((Integer) value).intValue() : UNKNOWN_UID;
        } catch (Exception e) {
            return UNKNOWN_UID;
        }
    }

    /** {@code Display.getOwnerUid()} 的反射句柄；拿不到时为 null，且只查一次。 */
    private static Method getOwnerUidMethod() {
        if (!ownerLookedUp) {
            try {
                ownerUidMethod = Display.class.getMethod("getOwnerUid");
            } catch (Exception e) {
                ownerUidMethod = null;
            }
            ownerLookedUp = true;
        }
        return ownerUidMethod;
    }

    /** 把真实 {@link Display} 包成候选；类型懒反射，只有被判定时才查。 */
    private static final class DisplayCandidate implements Candidate {

        private final Display display;
        private Integer type;
        private boolean resolved;
        private int ownerUid = Integer.MIN_VALUE;
        private boolean ownerResolved;

        DisplayCandidate(Display display) {
            this.display = display;
        }

        @Override
        public int displayId() {
            return display.getDisplayId();
        }

        @Override
        public int flags() {
            return display.getFlags();
        }

        @Override
        public Integer type() {
            if (!resolved) {
                type = typeOf(display);
                resolved = true;
            }
            return type;
        }

        @Override
        public int ownerUid() {
            if (!ownerResolved) {
                ownerUid = ownerUidOf(display);
                ownerResolved = true;
            }
            return ownerUid;
        }
    }

    /** 真实 Display 数组 → 候选数组。 */
    private static final class ArraySource implements DisplaySource {

        private final Display[] displays;

        ArraySource(Display[] displays) {
            this.displays = displays;
        }

        @Override
        public Candidate[] candidates() {
            Candidate[] candidates = new Candidate[displays.length];
            for (int i = 0; i < displays.length; i++) {
                candidates[i] = displays[i] == null ? null : new DisplayCandidate(displays[i]);
            }
            return candidates;
        }
    }
}
