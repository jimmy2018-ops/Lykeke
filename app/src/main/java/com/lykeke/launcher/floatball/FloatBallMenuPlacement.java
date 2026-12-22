package com.lykeke.launcher.floatball;

/**
 * 展开菜单时「窗口放哪、气泡在窗口里哪一列」（纯计算，不 import 任何 Android 类型）。
 *
 * <p><b>它要回答的两件事</b>：气泡<b>停在原地不动</b>，菜单往有空位的一侧铺开；
 * 两者<b>各占一列</b>，谁都不许压住谁。窗口因此不再是「菜单那么宽」，
 * 而是「菜单宽 + 气泡宽」。
 *
 * （{@code MENU_WIDTH_DP}），布局里菜单 {@code match_parent}、气泡也贴窗口同一侧，
 * 于是<b>菜单和气泡叠在同一块矩形里</b>。实拍证据（API 19 / 1280×768）：菜单展开后
 * 窗口 {@code [1046,0][1266,396]}，气泡 {@code [1230,360][1266,396]}——气泡正落在
 * 「新开浮动窗口」那一行上，被菜单整块盖住，用户看到的是「球不见了，只剩菜单」。
 * 两列之后气泡永远在菜单旁边，展开只是「旁边多了一块菜单」。
 *
 * <p><b>为什么规则是「气泡不动、菜单换边」</b>：气泡是用户亲手拖到的位置，
 * 展开菜单让它自己移位等于否掉用户的操作。菜单是临时长出来的那块，空间不够时
 * 该换边的是它。
 *
 * <p><b>为什么是纯计算</b>：这四步全是加减法，没有窗口、没有视图。抽出来之后
 * {@code FloatBallMenuPlacementTest} 能把四个角、两块屏、以及「气泡与菜单永不相交」
 * 逐格跑一遍，不必起模拟器才发现菜单盖住球。
 */
public final class FloatBallMenuPlacement {

    /** 窗口左上角 x。 */
    private final int windowX;
    /** 窗口左上角 y。 */
    private final int windowY;
    /** 窗口宽：菜单宽 + 气泡宽（两列并排）。 */
    private final int windowWidth;
    /** 窗口高：菜单与气泡取高者。 */
    private final int windowHeight;
    /** 气泡是否贴窗口右边（= 菜单在气泡左侧）。 */
    private final boolean bubbleAtRight;
    /** 气泡是否贴窗口下边（= 菜单与气泡的下沿对齐）。 */
    private final boolean bubbleAtBottom;

    private FloatBallMenuPlacement(int windowX, int windowY, int windowWidth, int windowHeight,
                                   boolean bubbleAtRight, boolean bubbleAtBottom) {
        this.windowX = windowX;
        this.windowY = windowY;
        this.windowWidth = windowWidth;
        this.windowHeight = windowHeight;
        this.bubbleAtRight = bubbleAtRight;
        this.bubbleAtBottom = bubbleAtBottom;
    }

    /**
     * 算一次展开后的窗口位置与尺寸。
     *
     * <p><b>水平</b>：左侧放得下菜单就把菜单摆在气泡左边（气泡贴窗口右列），
     * 放不下就整个翻到气泡右边。气泡的屏幕坐标<b>两种情况下都不变</b>。
     *
     * <p><b>垂直</b>：菜单与气泡上沿对齐；下方放不下时改成下沿对齐（整体上翻）。
     *
     * <p><b>兜底</b>：结果整体夹进屏幕，窗口永远不会跨出屏幕边界。
     *
     * @param anchorX    气泡屏幕左上角 x
     * @param anchorY    气泡屏幕左上角 y
     * @param ballWidth  气泡宽
     * @param ballHeight 气泡高
     * @param menuWidth  菜单宽（不含气泡那一列）
     * @param menuHeight 菜单高
     * @param screenWidth  屏幕宽
     * @param screenHeight 屏幕高
     * @return 摆放结果，永不为 null
     */
    public static FloatBallMenuPlacement of(int anchorX, int anchorY, int ballWidth, int ballHeight,
                                            int menuWidth, int menuHeight,
                                            int screenWidth, int screenHeight) {
        int ballW = Math.max(ballWidth, 0);
        int ballH = Math.max(ballHeight, 0);
        int menuW = Math.max(menuWidth, 0);
        int menuH = Math.max(menuHeight, 0);
        int width = menuW + ballW;
        int height = Math.max(menuH, ballH);

        // 菜单要占 [anchorX - menuW, anchorX)，放得下才放左边
        boolean atRight = anchorX - menuW >= 0;
        int x = atRight ? anchorX - menuW : anchorX;
        // 上沿对齐时窗口占 [anchorY, anchorY + height)，放不下就改成下沿对齐
        boolean atBottom = anchorY + height > screenHeight;
        int y = atBottom ? anchorY + ballH - height : anchorY;

        return new FloatBallMenuPlacement(clamp(x, screenWidth - width),
                clamp(y, screenHeight - height), width, height, atRight, atBottom);
    }

    /** 夹进 {@code [0, 上限]}；上限为负（窗口比屏幕还大）时一律归 0。 */
    private static int clamp(int value, int max) {
        int high = Math.max(max, 0);
        return Math.min(Math.max(value, 0), high);
    }

    /** @return 窗口左上角 x */
    public int windowX() {
        return windowX;
    }

    /** @return 窗口左上角 y */
    public int windowY() {
        return windowY;
    }

    /** @return 窗口宽（菜单宽 + 气泡宽） */
    public int windowWidth() {
        return windowWidth;
    }

    /** @return 窗口高（菜单与气泡取高者） */
    public int windowHeight() {
        return windowHeight;
    }

    /** @return true 表示气泡贴窗口右边、菜单在气泡左侧 */
    public boolean bubbleAtRight() {
        return bubbleAtRight;
    }

    /** @return true 表示气泡贴窗口下边、菜单与其下沿对齐 */
    public boolean bubbleAtBottom() {
        return bubbleAtBottom;
    }

    /**
     * 菜单在窗口内占的矩形（左, 上, 右, 下）。
     *
     * <p>给单测断言「菜单与气泡互不相交」用：两块的边角都从同一个结果推出来，
     * 不存在「摆放算一套、布局走另一套」的错位。
     *
     * @param menuWidth  菜单宽
     * @param menuHeight 菜单高
     */
    public int[] menuRect(int menuWidth, int menuHeight) {
        int left = bubbleAtRight ? 0 : Math.max(windowWidth - menuWidth, 0);
        int right = bubbleAtRight ? Math.min(menuWidth, windowWidth) : windowWidth;
        int top = bubbleAtBottom ? Math.max(windowHeight - menuHeight, 0) : 0;
        int bottom = bubbleAtBottom ? windowHeight : Math.min(menuHeight, windowHeight);
        return new int[]{left, top, right, bottom};
    }

    /**
     * 气泡在窗口内占的矩形（左, 上, 右, 下）。
     *
     * @param ballWidth  气泡宽
     * @param ballHeight 气泡高
     */
    public int[] ballRect(int ballWidth, int ballHeight) {
        int left = bubbleAtRight ? windowWidth - ballWidth : 0;
        int right = bubbleAtRight ? windowWidth : ballWidth;
        int top = bubbleAtBottom ? windowHeight - ballHeight : 0;
        int bottom = bubbleAtBottom ? windowHeight : ballHeight;
        return new int[]{left, top, right, bottom};
    }
}
