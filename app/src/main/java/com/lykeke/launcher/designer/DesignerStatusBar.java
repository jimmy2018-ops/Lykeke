package com.lykeke.launcher.designer;

import java.util.List;

/**
 *
 * <p><b>为什么单独一个类</b>：状态条要把三件事一次说清——当前模式名、当前选中项、
 * 最近一次保存结果。这三样分别来自控制器、清单与一次写盘结论，拼装规则写在这里，
 * 界面只负责画三段文字。写成 View 里的一串 {@code if}，就会出现「先画了模式名，
 * 保存结果又盖回去」这类只有截图能发现的错。
 *
 * <p><b>只产出三段文字与一个颜色角色</b>，不持 {@code Paint}、不碰 Canvas：
 * 因此可以在 JVM 单测里逐条断言「保存失败时第三段必须带原因」。
 *
 * <p><b>文案全部本工程自拟中文</b>，不复用任何外部字符串。
 */
public final class DesignerStatusBar {

    /** 模式名：壁纸模式。 */
    public static final String MODE_NAME_WALLPAPER = "壁纸";

    /** 模式名：车辆模式。 */
    public static final String MODE_NAME_VEHICLE = "车辆";

    /** 模式名：地图模式（不支持设计器，状态条仍如实显示）。 */
    public static final String MODE_NAME_MAP = "地图";

    /** 没有选中项时的读数。 */
    public static final String NO_SELECTION = "未选中";

    /** 还没保存过时的读数。 */
    public static final String NOT_SAVED_YET = "本次编辑尚未保存";

    /** 已进入编辑态、还没做任何改动时的读数。 */
    public static final String EDITING = "编辑中";

    /** 控制器缺失时的读数。 */
    public static final String UNAVAILABLE = "设计器不可用";

    /**
     * 状态条的三段内容与配色角色。
     *
     * <p>三段各带一个角色：模式名走标题、选中项走正文、保存结果成功走次要、
     * 失败走警示——「失败」必须比「提示」醒目，这是它存在的意义。
     */
    public static final class Snapshot {

        private final String modeText;
        private final String selectionText;
        private final String saveText;
        private final DesignerPalette.Role saveRole;

        Snapshot(String modeText, String selectionText, String saveText,
                 DesignerPalette.Role saveRole) {
            this.modeText = modeText;
            this.selectionText = selectionText;
            this.saveText = saveText;
            this.saveRole = saveRole;
        }

        /** 第一段：模式名（如「壁纸模式」）。 */
        public String modeText() {
            return modeText;
        }

        /** 第二段：当前选中项（如「胎压磁贴 · 第 2 块 / 共 7 块」）。 */
        public String selectionText() {
            return selectionText;
        }

        /** 第三段：最近一次保存结果（成功 / 失败 + 原因）。 */
        public String saveText() {
            return saveText;
        }

        /** 第三段该用哪个角色取色：成功走 {@code MUTED}，失败走 {@code ALERT}。 */
        public DesignerPalette.Role saveRole() {
            return saveRole;
        }

        /** 整条读数（无障碍朗读与单测断言用，段间用分隔符连起来）。 */
        public String line() {
            return modeText + " ｜ " + selectionText + " ｜ " + saveText;
        }

        /**
         * 换掉第一段（模式名）的文本，其余三段原样保留。
         *
         * 「现在是第几页」，但状态条是一行定宽胶囊，再加一段在 1024 宽的屏上就会挤爆。
         * 页号本来就属于「你在编辑什么」的一部分，拼进模式名那一段是唯一的加法。
         *
         * @param text 新的第一段文字；null 视为空串
         * @return 新快照，原快照不变（本类是不可变值对象）
         */
        public Snapshot withModeText(String text) {
            return new Snapshot(text == null ? "" : text, selectionText, saveText, saveRole);
        }
    }

    private DesignerStatusBar() {
    }

    /**
     * 模式号 → 模式名。
     *
     * @param mode 取值见 {@link IDesignerController#MODE_WALLPAPER} 等
     * @return 中文模式名；越界值如实写「未知模式」而不是猜一个
     */
    public static String modeName(int mode) {
        if (mode == IDesignerController.MODE_WALLPAPER) {
            return MODE_NAME_WALLPAPER;
        }
        if (mode == IDesignerController.MODE_VEHICLE) {
            return MODE_NAME_VEHICLE;
        }
        if (mode == IDesignerController.MODE_MAP) {
            return MODE_NAME_MAP;
        }
        return "未知模式";
    }

    /**
     * 选中项读数。
     *
     * <p>「第几块 / 共几块」而不是只给名字：方向键连按时用户要知道还有多远到头，
     * 只显示名字就永远看不出边界在哪。
     *
     * @param tiles  当前模式的清单
     * @param index  选中下标；越界或清单为空返回「未选中」
     * @param labels 磁贴 token → 中文名；为 null 时退化为 token 原文
     */
    public static String selectionText(List<TileConfig> tiles, int index, LabelSource labels) {
        if (tiles == null || index < 0 || index >= tiles.size()) {
            return NO_SELECTION;
        }
        TileConfig tile = tiles.get(index);
        String name = labels == null ? tile.id() : labels.labelOf(tile.label(), tile.id());
        return name + " · 第 " + (index + 1) + " 块 / 共 " + tiles.size() + " 块";
    }

    /**
     * 保存结果读数。
     *
     * @param status 最近一次保存的结论；null 表示还没保存过
     * @return 第三段文字
     */
    public static String saveText(DesignerStatus status) {
        return status == null ? NOT_SAVED_YET : status.text();
    }

    /**
     * 保存结果该用哪个角色取色。
     *
     * @param status 最近一次保存的结论；null（还没保存）按次要文字处理
     * @return {@link DesignerPalette.Role#MUTED} 或 {@link DesignerPalette.Role#ALERT}
     */
    public static DesignerPalette.Role saveRole(DesignerStatus status) {
        return status != null && status.failed()
                ? DesignerPalette.Role.ALERT : DesignerPalette.Role.MUTED;
    }

    /**
     * 按控制器当前状态出一份状态条快照。
     *
     * <p>唯一入口：界面每次刷新只调这一个方法，三段文案不会各算一遍而互相矛盾。
     *
     * @param controller 设计器控制器；为 null 时给出「不可用」类读数，不抛异常
     * @param labels     磁贴 token → 中文名；可为 null
     * @param status     最近一次保存结论；null 表示本次编辑还没保存过
     * @return 快照，永不为 null
     */
    public static Snapshot of(IDesignerController controller, LabelSource labels,
                              DesignerStatus status) {
        if (controller == null) {
            return new Snapshot(UNAVAILABLE, NO_SELECTION, NOT_SAVED_YET,
                    DesignerPalette.Role.MUTED);
        }
        String mode = modeName(controller.currentMode()) + "模式";
        String selection = selectionText(controller.tiles(), controller.selectedIndex(), labels);
        return new Snapshot(mode, selection, saveText(status), saveRole(status));
    }

    /**
     * 磁贴 token → 中文名的翻译口。
     *
     * <p>domain 层不认识 {@code R.string}，因此把翻译这一步以接口注入：
     * 界面层实现它，单测给一个假的实现就能断言文案拼装。
     */
    public interface LabelSource {

        /**
         * @param labelKey 注册表里的文案 key（如 {@code tile_tire}）
         * @param tileId   磁贴 token（{@code labelKey} 为空时的兜底）
         * @return 界面显示的中文名
         */
        String labelOf(String labelKey, String tileId);
    }
}
