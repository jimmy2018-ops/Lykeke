package com.lykeke.launcher.floatball;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>它管什么</b>：多窗口并存时三件事必须一致——「谁在最前」「关掉一个之后剩下的层序」
 * 「还能不能再开一个」。这三件事如果散在服务里用几个 List 各自维护，迟早出现
 * 「界面上画了三个窗口、栈里只剩两个」这种自相矛盾。所以它们全收在这一个类里，
 * 界面只读 {@link #windows()} 的结果来画。
 *
 * <p><b>为什么层序要单独一个 {@code z} 字段而不是用下标</b>：下标会在关闭中间那个窗口时
 * 整体前移，于是「我刚才置顶的那块」在下标上看起来变了位置。{@code z} 是<b>单调递增</b>的，
 * 关掉别的窗口不会改变它；只有 {@link #bringToFront} 才会给它一个新值。
 * 「谁在最前」= {@code z} 最大的那个，与存储顺序无关。
 *
 * <p><b>上限是硬上限</b>：车机内存小，开太多浮窗会互相抢 GPU 合成层。超了
 * {@link #open} 只返回 null，<b>不挤掉已有的</b>——用户开着的窗口不该被悄悄关掉。
 * 提示由界面按 {@link #isFull()} 给出。
 *
 * <p><b>纯状态机</b>：所有方法只动内存里的列表，不碰 {@code WindowManager}、
 * 不落盘、不读资源。生产侧由 {@code floatball/OverlayWindowController} 驱动，
 * 单测可以直接跑完全套「开 → 置顶 → 关 → 再开」。
 */
public final class OverlayWindowStack {

    /** 一个浮动窗口的纯数据：id + 标题 + 层序 + 位置尺寸。 */
    public static final class Window {

        /** 稳定标识（重挂窗口时靠它认回同一个），全栈唯一。 */
        public final String id;

        /** 显示给用户的短名（如「导航」「音乐」）；由调用方给，本类不生成。 */
        public final String title;

        /** 位置与尺寸：{@code [x, y, width, height]}，屏幕坐标（像素）。 */
        private final int[] bounds;

        /** 层序：越大越靠前。只在 {@link #bringToFront} 里变。 */
        private int z;

        Window(String id, String title, int[] bounds, int z) {
            this.id = id;
            this.title = title;
            this.bounds = bounds.clone();
            this.z = z;
        }

        /** 位置尺寸的副本（外部改了不影响栈）。 */
        public int[] bounds() {
            return bounds.clone();
        }

        /** 层序。 */
        public int z() {
            return z;
        }

        /** 左上角 x。 */
        public int x() {
            return bounds[0];
        }

        /** 左上角 y。 */
        public int y() {
            return bounds[1];
        }

        /** 宽。 */
        public int width() {
            return bounds[2];
        }

        /** 高。 */
        public int height() {
            return bounds[3];
        }

        @Override
        public String toString() {
            return id + "@z" + z;
        }
    }

    /** 一次开窗请求的结果：成功时给窗口，失败时给一句能贴到界面上的原因。 */
    public static final class Result {

        /** 新开的窗口；失败时为 null。 */
        public final Window window;

        /** 失败原因（人话）；成功时为空串。 */
        public final String reason;

        Result(Window window, String reason) {
            this.window = window;
            this.reason = reason;
        }

        /** 是否开成功。 */
        public boolean isOpened() {
            return window != null;
        }
    }

    /** 最多同时开几个（车机内存小，四个已够用；再多就是每个窗口都卡）。 */
    public static final int MAX_WINDOWS = 4;

    private static final String REASON_FULL =
            "浮动窗口最多同时开 " + MAX_WINDOWS + " 个，请先关掉一个";
    private static final String REASON_NO_SIZE = "窗口尺寸不合法，开不了";

    private final List<Window> windows = new ArrayList<Window>();
    private int nextZ = 1;
    private int nextSeq = 1;

    /**
     * 开一个窗口：追加到栈顶（层序最高）。
     *
     * @param title  显示名；空则用 id 顶替（不显示空标题）
     * @param x      左上角 x（像素）
     * @param y      左上角 y（像素）
     * @param width  宽（像素），必须为正
     * @param height 高（像素），必须为正
     * @return 结果对象，永不返回 null；失败时 {@code reason} 非空
     */
    public Result open(String title, int x, int y, int width, int height) {
        if (isFull()) {
            return new Result(null, REASON_FULL);
        }
        if (width <= 0 || height <= 0) {
            return new Result(null, REASON_NO_SIZE);
        }
        String id = "win-" + nextSeq++;
        Window window = new Window(id, title == null || title.trim().isEmpty() ? id : title.trim(),
                new int[]{x, y, width, height}, nextZ++);
        windows.add(window);
        return new Result(window, "");
    }

    /**
     * 关掉一个窗口。
     *
     * @param id 窗口标识；null / 不存在时返回 false（幂等，不抛）
     * @return true 表示真的关掉了一个
     */
    public boolean close(String id) {
        int index = indexOf(id);
        if (index < 0) {
            return false;
        }
        windows.remove(index);
        return true;
    }

    /**
     * 把窗口提到最前（用户点它 / 方向键停在它上面时调）。
     *
     * <p>已经是第一个时<b>不改 z</b>：每次点都刷新 z 会让「谁先开」这个信息
     * 在诊断里彻底看不出来，而且没有任何实际好处（它本来就在最前）。
     *
     * @param id 窗口标识
     * @return true 表示这次真的改变了层序
     */
    public boolean bringToFront(String id) {
        int index = indexOf(id);
        if (index < 0) {
            return false;
        }
        Window window = windows.get(index);
        if (isTop(id)) {
            return false;
        }
        window.z = nextZ++;
        return true;
    }

    /**
     * 移动 / 改尺寸（拖动结束时调）。
     *
     * @param id     窗口标识
     * @param x      新 x
     * @param y      新 y
     * @param width  新宽；非正时丢弃这次调用
     * @param height 新高；非正时丢弃这次调用
     * @return true 表示位置尺寸已更新
     */
    public boolean moveTo(String id, int x, int y, int width, int height) {
        int index = indexOf(id);
        if (index < 0 || width <= 0 || height <= 0) {
            return false;
        }
        Window window = windows.get(index);
        window.bounds[0] = x;
        window.bounds[1] = y;
        window.bounds[2] = width;
        window.bounds[3] = height;
        return true;
    }

    /**
     * 栈里的窗口，<b>按层序从前到后（z 从大到小）</b>。
     *
     * <p>顺序就是界面与方向键要走的顺序：第一个是最前面那个。
     * 每次返回一个新 List（外部改它不影响栈）。
     *
     * @return 层序列表，可能为空
     */
    public List<Window> windows() {
        List<Window> sorted = new ArrayList<Window>(windows);
        // 插入排序：MAX_WINDOWS 只有 4，插入排序在这个规模上比调用 Collections.sort 清楚
        for (int i = 1; i < sorted.size(); i++) {
            Window current = sorted.get(i);
            int at = i - 1;
            while (at >= 0 && sorted.get(at).z < current.z) {
                sorted.set(at + 1, sorted.get(at));
                at--;
            }
            sorted.set(at + 1, current);
        }
        return sorted;
    }

    /**
     * 此刻在最前面的那个窗口（键盘 / 焦点入口）。
     *
     * @return 最前的窗口；栈空时返回 null
     */
    public Window top() {
        Window best = null;
        for (Window window : windows) {
            if (best == null || window.z > best.z) {
                best = window;
            }
        }
        return best;
    }

    /** 窗口总数。 */
    public int size() {
        return windows.size();
    }

    /** 是否已经开满。 */
    public boolean isFull() {
        return windows.size() >= MAX_WINDOWS;
    }

    /** 栈是否为空。 */
    public boolean isEmpty() {
        return windows.isEmpty();
    }

    /**
     * 按 id 找窗口。
     *
     * @param id 标识
     * @return 窗口；找不到返回 null
     */
    public Window find(String id) {
        int index = indexOf(id);
        return index < 0 ? null : windows.get(index);
    }

    /**
     * 这个窗口是不是当前最前面那个。
     *
     * @param id 标识
     * @return true 表示它 z 最大
     */
    public boolean isTop(String id) {
        Window window = find(id);
        if (window == null) {
            return false;
        }
        return top() == window;
    }

    /**
     * 全部关掉（服务销毁时调，保证不留系统资源）。
     *
     * @return 关掉的个数
     */
    public int clear() {
        int count = windows.size();
        windows.clear();
        return count;
    }

    /** 下标查找；找不到返回 -1。 */
    private int indexOf(String id) {
        if (id == null) {
            return -1;
        }
        for (int i = 0; i < windows.size(); i++) {
            if (id.equals(windows.get(i).id)) {
                return i;
            }
        }
        return -1;
    }
}
