package com.lykeke.launcher.designer;

import android.content.Context;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.storage.StorageRepository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 桌面设计器实现（domain 层）。
 *
 * <p>职责只有三件：维护每个桌面模式的磁贴清单（有哪些磁贴、什么顺序、显不显示）、
 * 按编辑态决定落盘时机、把清单写进 {@link StorageRepository}。本类<b>不 import 任何
 * android.view / android.widget 类型</b>，也不持有 View，因此可以在 JVM 单测里用内存
 * SharedPreferences 跑通。编辑态界面归 ui 层的 {@link com.lykeke.launcher.desktop.DesignerOverlayView}。
 *
 * {@link TileEditor}（改显隐 / 尺寸档 / 起始格号 / 格数的前置判断与联动收敛）、
 * 换行算法 {@link DesignerRowMover}、编辑态状态机 {@link DesignerMode}、
 * 读写与落盘键 {@link DesignerStore}、注册表与编解码 {@link DesignerTileCatalog}。
 * 本类只剩「每个模式当前是哪份清单 + 什么时候落盘 + 通知谁」。
 *
 * <p><b>按模式分清单</b>：壁纸模式（{@link #MODE_WALLPAPER}）与车辆模式（{@link #MODE_VEHICLE}）
 * 各有一份清单、各有一个落盘键（{@code designer_tiles_0} / {@code designer_tiles_1}）。
 * 胎压磁贴在两个模式里都出现，但两份配置互不影响。地图模式只有一块导航卡，
 * 不做设计器：{@link #setMode(int)} 拒绝切过去，{@link #supportsMode(int)} 返回 false。
 *
 * <p><b>重排范式</b>与 {@link com.lykeke.launcher.desktop.NavBarController} 一致：
 * 不在编辑态时每次改动立即 {@code commit()} 落盘（车机熄火即断电）；进入编辑态后
 * 只改内存工作副本，{@link #exitEditMode(boolean)} 统一决定确认落盘还是回滚。
 * 编辑态中途不允许切模式，回滚快照因此不会串到另一个模式的清单上。
 *
 * <p><b>落盘内容</b>：磁贴串只存 token、显隐与尺寸档（如 {@code "weather:1:3,clock:0:1"}），
 * 顺序由串内先后表达；行号、起始格号与格数各存进自己的叠加键
 * （{@code designer_rows_N} / {@code designer_col_N} / {@code designer_span_N}），
 * 缺省即出厂版式。注册表与编解码见 {@link DesignerTileCatalog}。
 * 不存任何定位、车架号、账号信息，不做网络外联。
 *
 * <p><b>旧配置向后兼容</b>：加多模式之前只有 {@code designer_tiles} 一个键，读壁纸模式时
 * 把它当作旧键兜底；车辆模式没有旧键，直接出厂清单。
 *
 * <p><b>分档</b>：磁贴编排属 {@link ICapabilityGate#FEATURE_BASE}，API 19 起全档通用。
 * 能力门缺失或判定不可用时，读接口仍返回出厂清单（界面保留、只置灰），
 * 写接口一律不生效、不落盘，宁可不动配置也不误写。
 */
public final class DesignerController implements IDesignerController, ISaveOutcome {

    /** 落盘 key 前缀：磁贴清单（逗号分隔的 {@code token:显隐:size}），后接模式号。 */
    public static final String KEY_TILES_PREFIX = "designer_tiles_";

    /**
     * 落盘 key 前缀：磁贴行号（逗号分隔的 {@code token:行号}），后接模式号。
     *
     * <p><b>为什么单独一个键</b>：{@link #KEY_TILES_PREFIX} 的格式因此一个字没改，
     * 用户降级回老版本时磁贴的顺序 / 显隐 / 尺寸全部照旧可读，只是行号被忽略、
     * 版式退回按尺寸推导。若把行号塞进磁贴串，老版本会因段数不符把整串判坏、
     * 回落出厂清单——配置就全丢了。
     */
    public static final String KEY_ROWS_PREFIX = "designer_rows_";

    /**
     *
     * <p><b>为什么又是一个新键</b>：理由与 {@link #KEY_ROWS_PREFIX} 完全相同，
     * 磁贴串格式仍然一个字没改，降级回老版本只是丢掉列、退回自动排。
     */
    public static final String KEY_COLS_PREFIX = "designer_col_";

    /**
     *
     * <p>与 {@link #KEY_COLS_PREFIX} 分开存：一个是位置、一个是大小，用户改了哪个就只动哪个，
     * 读坏一个也不会连累另一个。
     */
    public static final String KEY_SPANS_PREFIX = "designer_span_";

    /**
     * 落盘 key 前缀：字号 / 垂直偏移 / 内边距（逗号分隔的 {@code token:三位档位}），
     *
     * <p>与前面几个叠加键一样另开一个键，磁贴串格式仍然一个字没改：降级回老版本时
     * 只是丢掉这三项排版档、退回默认档，顺序 / 显隐 / 尺寸 / 位置全部保住。
     * 三位编码的含义见 {@link TileTextStyle#encode(int, int, int)}。
     */
    public static final String KEY_STYLES_PREFIX = "designer_style_";

    /**
     *
     * <p><b>为什么键名还留在这里</b>：老用户闪存里有这个键，读起来要翻译成起始格号，
     * 翻译完必须把这个键删掉——两套数据并存会让用户困惑「到底听谁的」。
     * 写路径<b>永远不写这个键</b>，{@link DesignerStore#dropLegacyAlign(int)} 会把它删干净。
     */
    public static final String KEY_ALIGN_LEGACY_PREFIX = "designer_align_";

    /** 加多模式之前的旧键，读壁纸模式时兜底，避免老用户的自定义版式被清回出厂。 */
    public static final String KEY_TILES_LEGACY = "designer_tiles";

    /**
     *
     * <p><b>页与模式是两件事</b>（见 {@link DesignerPages}）：模式决定「这一屏显示什么内容」，
     * 页决定「这套内容摆成几版」。{@link #currentMode()} 与 {@link #currentPage()} 正交，
     * 切模式不改页号（用户把壁纸模式摆到第 2 页，切到车辆模式再切回来，还在第 2 页），
     * 切页也不改模式。
     *
     * <p><b>第 0 页就是老清单</b>：不新建落盘键、不迁移数据，老用户的
     * {@code designer_tiles_0} 照旧是第 0 页。
     */
    private int currentPage = DesignerPages.PAGE_FIRST;

    private static volatile DesignerController instance;

    private final DesignerStore store;

    /** 能力门；为 null 视为不可用，防止漏注入时误开功能。 */
    private final ICapabilityGate gate;

    /** 基础能力是否可用，构造时算一次。 */
    private final boolean supported;

    /** 编辑态状态机（编辑标志 + 选中下标 + 回滚快照 + 快照所属模式）。 */
    private final DesignerMode mode = new DesignerMode();

    /** 当前编辑模式；地图模式不支持设计器，构造后恒为壁纸或车辆。 */
    private int currentMode = MODE_WALLPAPER;

    /**
     * 每「模式 × 页」一份磁贴清单（差距表 #116）。
     *
     * <p><b>键是 {@code mode * 100 + page}</b>：两个维度都只有个位数量级，
     * 合成一个整数当下标比嵌套 Map 少一层装箱，也少一次「外层取不到再建内层」的判空。
     *
     * {@code tilesByMode.get(mode)} 指向同一份数据——落盘键没变，读出来的也还是那串。
     */
    private final Map<Integer, List<TileConfig>> tilesByMode =
            new LinkedHashMap<Integer, List<TileConfig>>();

    /** 页号在合成键里的倍率；{@code DesignerPages.MAX_PAGES} 远小于它，不会撞车。 */
    private static final int PAGE_STRIDE = 100;

    /**
     *
     * <p>只给状态条用：车机上 {@code commit()} 会因闪存只读 / 空间不足失败，
     * 界面必须能如实显示。初值为 true——还没写过的时候没有可失败的对象，
     * 报失败会让一进编辑态就标红。
     */
    private boolean lastSaveSucceeded = true;

    /** 变化回调；界面注册后立刻收到一次当前清单。 */
    private final List<Listener> listeners = new CopyOnWriteArrayList<Listener>();

    /**
     * 便于单测与替换依赖的构造。
     *
     * @param storage 落盘出口，可为 null（纯内存）
     * @param gate    能力门，为 null 视为不可用
     */
    public DesignerController(StorageRepository storage, ICapabilityGate gate) {
        this.store = new DesignerStore(storage);
        this.gate = gate;
        this.supported = gate != null && gate.can(ICapabilityGate.FEATURE_BASE);
        restore();
    }

    /**
     * 进程内单例：桌面渲染与编辑入口必须是同一份清单。
     *
     * @param context 为空时退化为纯内存态（不落盘）
     */
    public static DesignerController getInstance(Context context) {
        if (instance == null) {
            synchronized (DesignerController.class) {
                if (instance == null) {
                    instance = new DesignerController(
                            context != null ? StorageRepository.getInstance(context) : null,
                            CapabilityGate.getInstance());
                }
            }
        }
        return instance;
    }

    /** 模式对应的落盘键；不支持设计器的模式返回 null。 */
    public static String keyOf(int mode) {
        return DesignerTileCatalog.of(mode) == null ? null : KEY_TILES_PREFIX + mode;
    }

    /**
     * 模式 + 页号对应的磁贴串落盘键（差距表 #116）。
     *
     * <p>第 0 页返回与 {@link #keyOf(int)} 完全相同的键，所以老配置零迁移；
     * 第 1、2 页在键尾加 {@code _p1} / {@code _p2}（见 {@link DesignerPages#keyFor}）。
     *
     * @param mode 模式；不支持设计器时返回 null
     * @param page 页号；越界收敛到第 0 页
     */
    public static String keyOf(int mode, int page) {
        return DesignerPages.keyFor(keyOf(mode), page);
    }

    /** 模式对应的行号落盘键；不支持设计器的模式返回 null。 */
    public static String rowsKeyOf(int mode) {
        return DesignerTileCatalog.of(mode) == null ? null : KEY_ROWS_PREFIX + mode;
    }

    public static String colsKeyOf(int mode) {
        return DesignerTileCatalog.of(mode) == null ? null : KEY_COLS_PREFIX + mode;
    }

    public static String spansKeyOf(int mode) {
        return DesignerTileCatalog.of(mode) == null ? null : KEY_SPANS_PREFIX + mode;
    }

    public static String stylesKeyOf(int mode) {
        return DesignerTileCatalog.of(mode) == null ? null : KEY_STYLES_PREFIX + mode;
    }

    /** 模式对应的<b>已废弃</b>对齐键；不支持设计器的模式返回 null（迁移用，见 {@link DesignerStore}）。 */
    public static String legacyAlignKeyOf(int mode) {
        return DesignerTileCatalog.of(mode) == null ? null : KEY_ALIGN_LEGACY_PREFIX + mode;
    }

    // ---------------- IDesignerController 模式 ----------------

    @Override
    public synchronized boolean supportsMode(int mode) {
        return DesignerTileCatalog.of(mode) != null;
    }

    @Override
    public synchronized int currentMode() {
        return currentMode;
    }

    /**
     * 当前编辑的页号（差距表 #116）。
     *
     * @return {@code 0 ~ DesignerPages.MAX_PAGES - 1}
     */
    public synchronized int currentPage() {
        return currentPage;
    }

    /**
     * 切页。
     *
     * <p><b>三条约束</b>：
     * <ol>
     *   <li>非法页号静默忽略（{@link DesignerPages#normalizePage} 只兜底不抛）；</li>
     *   <li>与当前页相同时什么都不做（不白刷一次界面）；</li>
     * </ol>
     *
     * @param page 目标页号，0 起
     */
    public synchronized void setPage(int page) {
        switchPage(page);
    }

    /**
     * 翻页（覆盖层翻页键的唯一入口）。
     *
     * @param direction 正数向后、负数向前；到底回绕
     * @return 翻页后的页号
     */
    public synchronized int stepPage(int direction) {
        switchPage(DesignerPages.step(currentPage, direction));
        return currentPage;
    }

    /**
     * 换页的唯一实现：{@link #setPage(int)} 与 {@link #stepPage(int)} 都走这里，
     * 不另开第二个切页入口。
     *
     * 「编辑态一律拒绝切页」，与「三页版式各自编辑」的产品意图正面冲突：覆盖层只在
     * 编辑态出现、控制器又只在非编辑态认页，两条互斥，翻页键在正常路径上永远按不出效果。
     * 现在改成换页时把<b>回滚基线一起换掉</b>，按顺序做三件事：
     * <ol>
     *   <li>{@link #exitEditMode(boolean)} 保存当前页——走既有保存路径，不新写落盘；</li>
     *   <li>页号换到目标页；</li>
     *   <li>{@link #enterEditMode()} 在目标页重建回滚快照（快照因此仍只属于一页）。</li>
     * </ol>
     *
     * <p><b>返回键的语义因此收窄</b>：「返回」只放弃<b>当前页</b>的改动。换页之后按返回，
     * 放弃的是新页；旧页在换页那一刻已经落盘。车机上没有撤销栈，用户要放弃一页改动，
     * 用返回、不换页——两条动作各自语义明确，不重叠。
     *
     * @param target 目标页号，越界收敛到第 0 页
     */
    private void switchPage(int target) {
        int safe = DesignerPages.normalizePage(target);
        if (safe == currentPage) {
            return;                        // 同页 / 方向 0：不白刷一次界面
        }
        // 编辑态必须在换页前记下来：exitEditMode 之后 mode.isEditing() 就为 false 了
        boolean wasEditing = mode.isEditing();
        if (wasEditing) {
            exitEditMode(true);            // 1. 当前页落盘（它自己的回滚快照随之作废）
        }
        currentPage = safe;                // 2. 页号换到目标页
        if (wasEditing) {
            enterEditMode();               // 3. 从目标页的清单重建回滚快照
        }
        notifyTiles();                     // 4. 用新页的清单重绘
    }

    @Override
    public synchronized void setMode(int newMode) {
        // 编辑态不切模式：回滚快照只属于进入时那个清单，中途换模式必然串味
        if (!supportsMode(newMode) || newMode == currentMode || mode.isEditing()) {
            return;
        }
        currentMode = newMode;
        notifyTiles();
    }

    // ---------------- IDesignerController 读 ----------------

    @Override
    public synchronized boolean isEditMode() {
        return mode.isEditing();
    }

    @Override
    public synchronized List<TileConfig> tiles() {
        return snapshotOf(currentMode, currentPage);
    }

    @Override
    public synchronized List<TileConfig> tiles(int mode) {
        return snapshotOf(mode, currentPage);
    }

    /**
     * 指定模式 + 指定页的磁贴清单（差距表 #116）。
     *
     * <p>与 {@link #tiles(int)} 的差别只在「哪一页」：那个用的是当前页。
     * 桌面渲染按自己模式的<b>当前页</b>取，编辑覆盖层按用户翻到的那一页取。
     *
     * @param mode 模式
     * @param page 页号；越界收敛到第 0 页
     */
    public synchronized List<TileConfig> tiles(int mode, int page) {
        return snapshotOf(mode, DesignerPages.normalizePage(page));
    }

    @Override
    public synchronized int selectedIndex() {
        return mode.selectedIndex();
    }

    // ---------------- IDesignerController 写 ----------------

    @Override
    public synchronized void enterEditMode() {
        if (!supported || !mode.enter(tilesOfCurrent(), currentMode, currentPage)) {
            return;
        }
        notifyEnter();
    }

    @Override
    public synchronized void exitEditMode(boolean save) {
        if (!mode.isEditing()) {
            return;
        }
        int editedMode = mode.mode();
        int editedPage = mode.page();
        List<TileConfig> rollback = mode.leave(save);
        if (save) {
            persist(editedMode, editedPage);
        } else if (rollback != null) {
            // 回滚 = 用进入编辑前的快照整体覆盖（列 / 格数都在快照里，一起还回去）
            replaceAll(editedMode, editedPage, rollback);
        }
        notifyExit(save);
        notifyTiles();
    }

    /**
     * 换选中磁贴。
     *
     * 格号徽标全都读 {@code selectedIndex()}。原来只有按键路径自己补 {@code invalidate()}，
     * 触摸路径没补——手指点第二张卡，选中其实已经变了（落盘能验证），画面却仍框着第一张，
     * 用户以为没点中。现在由控制器统一发一次，两条路径都只写一遍，不会再漏。
     */
    @Override
    public synchronized void selectTile(int index) {
        if (mode.select(index, tilesOfCurrent().size())) {
            notifyTiles();
        }
    }

    @Override
    public synchronized void moveTile(int fromIndex, int toIndex) {
        List<TileConfig> tiles = tilesOfCurrent();
        if (!supported) {
            return;
        }
        int moved = TileEditor.move(tiles, fromIndex, toIndex);
        if (moved < 0) {
            return;
        }
        // 选中态跟着被移动的磁贴走，方向键连按才不会跑偏
        followSelection(fromIndex, moved, tiles.size());
        persistIfIdle();
        notifyTiles();
    }

    @Override
    public synchronized boolean moveTileToRow(int index, int targetRow, int position) {
        List<TileConfig> tiles = tilesOfCurrent();
        if (!supported || TileEditor.tileOf(tiles, index) == null
                || !TileRowRules.isValidRow(currentMode, targetRow)) {
            return false;
        }
        int moved = DesignerRowMover.moveToRow(currentMode, tiles, index, targetRow, position);
        if (moved < 0) {
            return false;
        }
        followSelection(index, moved, tiles.size());
        persistIfIdle();
        notifyTiles();
        return true;
    }

    @Override
    public synchronized int rowOf(int index) {
        List<TileConfig> tiles = tilesOfCurrent();
        if (TileEditor.tileOf(tiles, index) == null) {
            return -1;
        }
        return TileRowRules.resolveRows(currentMode, tiles)[index];
    }

    @Override
    public synchronized void toggleVisible(int index) {
        if (supported && TileEditor.toggleVisible(tilesOfCurrent(), index)) {
            persistIfIdle();
            notifyTiles();
        }
    }

    @Override
    public synchronized void setSize(int index, int size) {
        if (supported && TileEditor.setSize(tilesOfCurrent(), index, currentMode, size)) {
            persistIfIdle();
            notifyTiles();
        }
    }

    @Override
    public synchronized void setCol(int index, int col) {
        if (supported && TileEditor.setCol(tilesOfCurrent(), index, col)) {
            persistIfIdle();
            notifyTiles();
        }
    }

    @Override
    public synchronized void setSpan(int index, int span) {
        if (supported && TileEditor.setSpan(tilesOfCurrent(), index, span)) {
            persistIfIdle();
            notifyTiles();
        }
    }

    @Override
    public synchronized void setTextStyle(int index, int textStyle) {
        if (supported && TileEditor.setTextStyle(tilesOfCurrent(), index, textStyle)) {
            persistIfIdle();
            notifyTiles();
        }
    }

    @Override
    public synchronized void setAlignStyle(int index, int alignStyle) {
        if (supported && TileEditor.setAlignStyle(tilesOfCurrent(), index, alignStyle)) {
            persistIfIdle();
            notifyTiles();
        }
    }

    @Override
    public synchronized void setPaddingStyle(int index, int paddingStyle) {
        if (supported && TileEditor.setPaddingStyle(tilesOfCurrent(), index, paddingStyle)) {
            persistIfIdle();
            notifyTiles();
        }
    }

    @Override
    public synchronized void addListener(Listener l) {
        if (l == null || listeners.contains(l)) {
            return;
        }
        listeners.add(l);
        l.onTileChanged(tiles());
    }

    @Override
    public synchronized void removeListener(Listener l) {
        listeners.remove(l);
    }

    // ---------------- 内部实现 ----------------

    /** 选中态跟随被移动的磁贴。 */
    private void followSelection(int from, int to, int size) {
        if (mode.selectedIndex() == from) {
            mode.select(to, size);
        }
    }

    /**
     * 指定模式 + 页的清单实体（可改）。编辑态下当前模式当前页这份就是工作副本。
     *
     * @return 模式不支持时返回一份独立空表（只读不写，调用方按空清单处理）
     */
    private List<TileConfig> tilesOf(int which, int page) {
        List<TileConfig> tiles = tilesByMode.get(slotOf(which, page));
        return tiles != null ? tiles : new ArrayList<TileConfig>(0);
    }

    /** 当前模式当前页的清单实体。 */
    private List<TileConfig> tilesOfCurrent() {
        return tilesOf(currentMode, currentPage);
    }

    /** 指定模式 + 页的清单快照（调用方不得修改）；不支持的模式返回空表。 */
    private List<TileConfig> snapshotOf(int which, int page) {
        return Collections.unmodifiableList(new ArrayList<TileConfig>(tilesOf(which, page)));
    }

    /** 模式 × 页 的合成键：两个维度都是小数，乘 100 后不会撞车。 */
    private static int slotOf(int which, int page) {
        return which * PAGE_STRIDE + DesignerPages.normalizePage(page);
    }

    /** 编辑态只改工作副本，退出时统一落盘；非编辑态立即落盘。 */
    private void persistIfIdle() {
        if (!mode.isEditing()) {
            persist(currentMode, currentPage);
        }
    }

    /**
     * 同步写盘；存储缺失（纯内存态）或不支持的模式由 {@link DesignerStore} 自己跳过。
     *
     * <p>五个键进同一次 commit（熄火即断电的车机上一次操作只写一次闪存），
     * 细节见 {@link DesignerStore#save(int, int, List)}。
     */
    private void persist(int which, int page) {
        lastSaveSucceeded = store.save(which, page, tilesOf(which, page));
    }


    @Override
    public synchronized boolean lastSaveSucceeded() {
        return lastSaveSucceeded;
    }

    /** 用另一份清单整体替换某模式某页的清单（回滚用），并重排下标。 */
    private void replaceAll(int which, int page, List<TileConfig> replacement) {
        List<TileConfig> tiles = tilesOf(which, page);
        tiles.clear();
        tiles.addAll(replacement);
        DesignerRowMover.reindex(tiles);
    }

    /**
     *
     * <p>磁贴串缺失 / 判坏时回落该模式的出厂清单（读路径见 {@link DesignerStore#loadTiles}）；
     * 行号 / 起始格号 / 格数串坏了只丢那一项，磁贴配置原样保留。
     *
     * 老用户的版式一个字节都不用迁移；第 1、2 页没有键时回落出厂清单，
     * 于是「第一次翻到第 2 页」看到的是出厂版式而不是一张空白页。
     *
     * <p><b>迁移只做「靠左→自动」一条</b>：居中是「整带从中间开始」，靠右是「整带贴右」，
     * 而 {@code col} 是逐卡起点——要把整带偏移摊到每张卡上，会写出一堆只为迁就旧数据
     * 的特例。按项目经理的裁决，居中 / 靠右一律回落自动排（即靠左），
     * 并在交付文档写明这是降级、用户需重新拖一次。迁移完把旧键删掉，不留双份数据。
     */
    private void restore() {
        for (int which : DesignerTileCatalog.SUPPORTED_MODES) {
            for (int page : DesignerPages.allPages()) {
                tilesByMode.put(slotOf(which, page), store.loadTiles(which, page));
            }
            store.dropLegacyAlign(which);
        }
        currentMode = MODE_WALLPAPER;
        currentPage = DesignerPages.PAGE_FIRST;
    }

    private void notifyEnter() {
        for (Listener l : listeners) {
            l.onEnterEditMode();
        }
    }

    private void notifyExit(boolean saved) {
        for (Listener l : listeners) {
            l.onExitEditMode(saved);
        }
    }

    private void notifyTiles() {
        List<TileConfig> snapshot = tiles();
        for (Listener l : listeners) {
            l.onTileChanged(snapshot);
        }
    }
}
