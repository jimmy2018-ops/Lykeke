package com.lykeke.launcher.floatball;

import android.util.Log;

import com.lykeke.launcher.storage.StorageRepository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 *
 * <p><b>它把三块拼起来</b>：纯状态机 {@link OverlayWindowStack}（谁在、谁在前、到没到上限）、
 * 平台出口 {@link IOverlayWindowHost}（真加窗 / 重挂）、落盘 {@link StorageRepository}
 * （熄火即断电，窗口位置不能攒着）。
 *
 * <p><b>与既有悬浮球的关系：并存，不替代</b>。悬浮球（{@code FloatBallService}）是
 * 本类是<b>另一类东西</b>——用户手动开的若干个小窗，可以并存、可以各自拖动、可以层序互换。
 * 两者共用同一份窗口类型判据（{@code domain/OverlayWindowType}），但<b>窗口互不干扰</b>：
 * 本类不碰球的位置，球也不认本类的窗口。
 *
 * <p><b>为什么落盘只存位置不存窗口本身</b>：窗口是「这一刻用户开着的东西」，
 * 冷启动时重开一堆浮窗会让人以为应用失控。落盘只记<b>每类窗口上次摆在哪</b>
 * （键前缀 {@link #KEY_PREFIX} + 类别），下次开同类窗口时回到原处——这才是用户要的「记住位置」。
 *
 * <p><b>上限</b>：{@link OverlayWindowStack#MAX_WINDOWS}。超了返回失败并给一句人话，
 * <b>不挤掉已有窗口</b>——用户开着的东西不该被悄悄关掉。
 */
public final class OverlayWindowController {

    private static final String TAG = "OverlayWindow";

    /** 落盘键前缀：后面接窗口类别 + {@code _x} / {@code _y}。 */
    public static final String KEY_PREFIX = "overlay_window_";

    /** 失败原因：平台层加窗失败（权限 / 数量上限 / ROM 拒绝）。 */
    public static final String REASON_ADD_FAILED = "浮动窗口没能显示出来，请检查悬浮窗权限";

    private final OverlayWindowStack stack = new OverlayWindowStack();
    /** 内部 id → 窗口类别（落盘键用它；内部 id 每次冷启动重新编号，不能当键）。 */
    private final Map<String, String> kinds = new HashMap<String, String>();
    private final IOverlayWindowHost host;
    private final StorageRepository storage;
    /** 系统版本，只用于 {@link OverlayLayer#windowType(int)}；由装配方从能力门传进来。 */
    private final int sdkInt;

    /**
     * @param host    平台出口；null 时一律判加窗失败（宁可不出窗，也不假装成功）
     * @param storage 落盘；null 表示不记忆位置
     * @param sdkInt  系统版本，由调用方从能力门取
     */
    public OverlayWindowController(IOverlayWindowHost host, StorageRepository storage, int sdkInt) {
        this.host = host;
        this.storage = storage;
        this.sdkInt = sdkInt;
    }

    // ---------------- 开 / 关 ----------------

    /**
     * 开一个窗口。
     *
     * @param kind   窗口类别（落盘键与默认显示名都用它，例如 {@code "nav"}）
     * @param title  显示名；空白时用类别
     * @param x      左上角 x；传负数表示「用这一类上次摆的位置」
     * @param y      左上角 y；同上
     * @param width  宽（像素），必须为正
     * @param height 高（像素），必须为正
     * @return 结果；失败时 {@code reason} 是人话
     */
    public OverlayWindowStack.Result open(String kind, String title,
                                          int x, int y, int width, int height) {
        if (host == null) {
            return new OverlayWindowStack.Result(null, REASON_ADD_FAILED);
        }
        String safeKind = kind == null || kind.trim().isEmpty() ? "generic" : kind.trim();
        int[] bounds = restore(safeKind, x, y, width, height);
        OverlayWindowStack.Result result = stack.open(
                title == null || title.trim().isEmpty() ? safeKind : title.trim(),
                bounds[0], bounds[1], bounds[2], bounds[3]);
        if (!result.isOpened()) {
            return result;
        }
        String id = result.window.id;
        if (!host.add(id, result.window.title, bounds, layerOf(id))) {
            stack.close(id);              // 平台没挂上：栈里也不许留这个窗口
            Log.w(TAG, "add failed for " + safeKind);
            return new OverlayWindowStack.Result(null, REASON_ADD_FAILED);
        }
        kinds.put(id, safeKind);
        persist(safeKind, bounds);
        return result;
    }

    /**
     * 关掉一个窗口（摘窗 + 出栈 + 记位置）。
     *
     * @param id 窗口标识
     * @return true 表示真的关掉了一个
     */
    public boolean close(String id) {
        OverlayWindowStack.Window window = stack.find(id);
        if (window == null) {
            return false;
        }
        if (host != null) {
            host.remove(id);
        }
        persist(kindOf(id), window.bounds());
        kinds.remove(id);
        return stack.close(id);
    }

    /** 全部关掉（服务销毁时调，保证不留系统资源）。 */
    public void closeAll() {
        for (OverlayWindowStack.Window window : new ArrayList<OverlayWindowStack.Window>(
                stack.windows())) {
            close(window.id);
        }
    }

    // ---------------- 层序 ----------------

    /**
     * 把窗口提到最前，并让平台真的重挂一次。
     *
     * <p>只有「这次真的改变了层序」才重挂（{@link OverlayWindowStack#bringToFront} 返回 true）：
     * 已经在前面的窗口再摘一次再加一次，会闪一下，而且没有任何好处。
     *
     * @param id 窗口标识
     * @return true 表示已到最前（本来就在最前也算成功）
     */
    public boolean bringToFront(String id) {
        OverlayWindowStack.Window window = stack.find(id);
        if (window == null) {
            return false;
        }
        if (!stack.bringToFront(id)) {
            return true;                  // 已经在前：不重挂，避免闪一下
        }
        if (host != null) {
            host.restack(id, window.bounds(), layerOf(id));
        }
        return true;
    }

    /**
     * 方向键 / 旋钮：把焦点移到层序上相邻的窗口。
     *
     * <p>「前一个」= 层序更靠前的一个，到头不动（不循环）。循环会让用户按一圈回到原点
     * 却不知道自己在哪；到头停住才有「这里已经是最前面了」的确定感。
     *
     * @param currentId 当前窗口；null 表示还没有焦点（返回最前那个）
     * @param forward   true 表示往更靠前的方向走，false 往更靠后
     * @return 目标窗口；栈空时返回 null
     */
    public OverlayWindowStack.Window neighbour(String currentId, boolean forward) {
        List<OverlayWindowStack.Window> ordered = stack.windows();
        if (ordered.isEmpty()) {
            return null;
        }
        if (currentId == null) {
            return ordered.get(0);
        }
        for (int i = 0; i < ordered.size(); i++) {
            if (!ordered.get(i).id.equals(currentId)) {
                continue;
            }
            int next = forward ? i - 1 : i + 1;   // 列表从前到后：下标小 = 更靠前
            if (next < 0 || next >= ordered.size()) {
                return ordered.get(i);            // 到头停住
            }
            return ordered.get(next);
        }
        return ordered.get(0);
    }

    /**
     * 拖完松手：写进栈并落盘。
     *
     * @param id     窗口标识
     * @param x      新 x
     * @param y      新 y
     * @param width  新宽
     * @param height 新高
     * @return true 表示已更新
     */
    public boolean moveTo(String id, int x, int y, int width, int height) {
        if (!stack.moveTo(id, x, y, width, height)) {
            return false;
        }
        int[] bounds = new int[]{x, y, width, height};
        if (host != null) {
            host.update(id, bounds);
        }
        persist(kindOf(id), bounds);
        return true;
    }

    // ---------------- 查询 ----------------

    /** 按层序从前到后的窗口列表。 */
    public List<OverlayWindowStack.Window> windows() {
        return stack.windows();
    }

    /** 最前面的窗口；栈空时 null。 */
    public OverlayWindowStack.Window top() {
        return stack.top();
    }

    /** 窗口总数。 */
    public int count() {
        return stack.size();
    }

    /** 是否已开满（界面据此给「最多 N 个」的提示）。 */
    public boolean isFull() {
        return stack.isFull();
    }

    /** 窗口上限。 */
    public int limit() {
        return OverlayWindowStack.MAX_WINDOWS;
    }

    public int windowType() {
        return OverlayLayer.windowType(sdkInt);
    }

    // ---------------- 位置落盘 ----------------

    /**
     * 位置上一次摆在哪。
     *
     * <p>{@code x / y} 传负数表示「用上次的」——调用方确实存在「只想用记忆位置、
     * 不想自己算默认落点」的场景；非负时用调用方给的，并立刻把这次的位置记下来。
     */
    private int[] restore(String kind, int x, int y, int width, int height) {
        int w = width > 0 ? width : 1;
        int h = height > 0 ? height : 1;
        int baseX = Math.max(0, x);
        int baseY = Math.max(0, y);
        if (storage == null) {
            return new int[]{baseX, baseY, w, h};
        }
        int storedX = storage.getInt(KEY_PREFIX + kind + "_x", baseX);
        int storedY = storage.getInt(KEY_PREFIX + kind + "_y", baseY);
        return new int[]{x >= 0 ? x : storedX, y >= 0 ? y : storedY, w, h};
    }

    /** 位置落盘：每次变化同步写（车机熄火即断电，不能攒）。 */
    private void persist(String kind, int[] bounds) {
        if (storage == null || bounds == null || bounds.length < 2) {
            return;
        }
        String safeKind = kind == null || kind.isEmpty() ? "generic" : kind;
        storage.putInt(KEY_PREFIX + safeKind + "_x", bounds[0]);
        storage.putInt(KEY_PREFIX + safeKind + "_y", bounds[1]);
    }

    /** 内部 id 对应的窗口类别；查不到时退回 id（落盘键仍可用）。 */
    private String kindOf(String id) {
        String kind = kinds.get(id);
        return kind == null ? "generic" : kind;
    }

    /** 窗口在「从前到后」列表里的下标（= 它该拿的层序序号）。 */
    private int layerOf(String id) {
        List<OverlayWindowStack.Window> ordered = stack.windows();
        for (int i = 0; i < ordered.size(); i++) {
            if (ordered.get(i).id.equals(id)) {
                return OverlayLayer.layerFor(i);
            }
        }
        return OverlayLayer.layerFor(0);
    }
}
