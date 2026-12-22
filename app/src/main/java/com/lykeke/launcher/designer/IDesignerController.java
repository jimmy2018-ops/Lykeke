package com.lykeke.launcher.designer;

import java.util.List;

/**
 * 桌面设计器契约（磁贴画布编排 + 设计器设置，对应差距表 §2.10）。
 *
 * <p>设计器管的是**桌面磁贴清单**：哪些磁贴显示、按什么顺序排。用户可以进入编辑态，
 * 在真实桌面上（所见即所得）改顺序与显隐，退出时统一落盘或整体回滚。
 * 本接口是这条能力的唯一出口，上层只关心「有几块磁贴、顺序怎么排、显隐怎么切」，
 * 不关心底下存到哪、存成什么格式。
 *
 * <p>实现方 {@link DesignerController} 在 domain 层，只管磁贴数据与落盘，不碰任何 View；
 * 编辑态界面在 ui 层的 {@link com.lykeke.launcher.desktop.DesignerOverlayView}。
 *
 * <p><b>重排范式与导航栏一致</b>（见 {@link com.lykeke.launcher.desktop.NavBarController}）：
 * 不在编辑态时，每次改动都立即 {@code commit()} 落盘（车机熄火即断电，配置不能攒着）；
 * 进入编辑态后只改内存工作副本，由 {@link #exitEditMode(boolean)} 统一决定确认落盘还是回滚。
 * 这样连续按方向键换位不会每按一次就写一次闪存。
 *
 * <p><b>无触摸屏</b>：本接口不做拖拽，只提供「按下标移动 / 切换显隐 / 选中」三种原语，
 * 方向键选择与确认键的组合由 ui 层拼装后落到这几个方法上。触摸点选只是加分项。
 *
 * <p><b>尺寸档</b>：每块磁贴带一个尺寸档（{@link #SIZE_SMALL} 1×1 / {@link #SIZE_WIDE} 2×1 /
 * {@link #SIZE_LARGE} 2×2），大小可混排。ui 层引用本接口的尺寸常量，
 * domain 层的 {@link TileConfig} 只是把同一份数字转手出去，不另立一套。
 *
 * 每块磁贴有起始格号 {@link TileConfig#col()} 与占几格 {@link TileConfig#span()}。
 * 位置与大小<b>都由用户自己定</b>，程序不替他排。老的三档尺寸没有删，只是按
 * 2 倍比例换算成格数（见 {@link TileConfig#spanOfSize(int)}），老配置因此宽度一分不差。
 *
 * 两套并存只会让用户困惑。旧配置里的对齐值在读取时翻译成起始格号，读完即删。
 *
 * <p><b>多模式</b>：桌面有壁纸 / 车辆 / 地图三种模式，设计器只管前两种——壁纸模式是
 * 播放 / 天气 / 胎压 / 迷你时钟 / 里程 / 能量 / 第三方小部件 / 组合卡八块磁贴，车辆模式是
 * 两套清单各存各的键，同一 token（如 {@link #TILE_TIRE}）在两个模式里可以同时存在、互不影响。
 * 地图模式只有一块导航卡，不做设计器：{@link #setMode(int)} 拒绝切过去，
 * 界面层据此提示「地图模式不支持编辑」。
 *
 * <p><b>分档</b>：磁贴编排属 {@link com.lykeke.launcher.domain.ICapabilityGate#FEATURE_BASE}，
 * API 19 起全档通用，不按车机型号或系统版本另开分支。
 */
public interface IDesignerController {

    /** 壁纸模式的编辑档位（与 {@code LauncherMode.MODE_WALLPAPER} 同值，domain 层不反向依赖 ui 包）。 */
    int MODE_WALLPAPER = 0;

    /** 车辆模式的编辑档位（与 {@code LauncherMode.MODE_VEHICLE} 同值）。 */
    int MODE_VEHICLE = 1;

    /** 地图模式的编辑档位（与 {@code LauncherMode.MODE_MAP} 同值）。地图模式不支持设计器。 */
    int MODE_MAP = 2;

    /** 播放磁贴：只在有歌可播时出现在桌面上（壁纸模式）。 */
    String TILE_MUSIC = "music";

    /** 天气磁贴（壁纸模式）。 */
    String TILE_WEATHER = "weather";

    /** 胎压磁贴。壁纸模式与车辆模式共用同一 token，各模式清单独立存。 */
    String TILE_TIRE = "tire";

    /** 迷你时钟小磁贴（壁纸模式）：出厂隐藏，用户可在编辑态开启。 */
    String TILE_CLOCK = "clock";

    /** 车辆状态卡（车辆模式）。 */
    String TILE_VEHICLE = "vehicle";

    /** 里程磁贴（壁纸模式）：出厂隐藏，用户可在编辑态加。 */
    String TILE_MILEAGE = "mileage";

    /** 能量磁贴（壁纸模式）：出厂隐藏，用户可在编辑态加。 */
    String TILE_ENERGY = "energy";

    /**
     *
     * <p><b>必须追加在末尾</b>：磁贴 token 的注册表顺序就是出厂的显示顺序，
     * 往前插会把用户已保存的布局串解析成另一种排列。老用户第一次升级时它不存在，
     * 由 {@code DesignerTileCatalog.ModeSpec#appendMissing} 补到末尾并保持出厂隐藏，
     * 已有磁贴的顺序一个字都不动。
     *
     * <p>内容是<b>别的 App 提供的</b>标准 {@code android.appwidget} 视图，
     * 与既有八块自绘卡片不同；本工程只负责把视图嵌进磁贴，不复制对方任何资源。
     */
    String TILE_WIDGET = "widget";

    /**
     *
     * <p>与 {@link #TILE_WIDGET} 一样<b>追加在末尾</b>，老用户的车辆模式串
     * {@code "tire:1:3,vehicle:1:3"} 照旧解析，缺的两项由
     * {@code DesignerTileCatalog.ModeSpec#appendMissing} 补到末尾并保持出厂隐藏。
     *
     * <p>内容是<b>另一个 App 的窗口</b>，用公开接口 {@code ActivityOptions.setLaunchBounds}
     * 把它起成自由窗口落在卡片矩形上；低版本车机置灰并给理由。
     */
    String TILE_EMBED = "embed";

    /**
     *
     * <p><b>为什么也追加在末尾</b>：与 {@link #TILE_WIDGET} / {@link #TILE_EMBED} 同一条理由——
     * 注册表顺序就是出厂顺序，往前插会让老用户的版式解读出另一种排列；缺项由
     * {@code DesignerTileCatalog.ModeSpec#appendMissing} 补到末尾并保持出厂隐藏。
     *
     * <p><b>为什么出厂隐藏</b>：组合卡把「时间 + 天气 + 里程」三段并进一张卡，
     * 而这三样在出厂版式里已经各有一处（顶部大字时钟、天气卡、里程小卡）。
     * 出厂就铺出来等于同一屏把同一件事说两遍，违反既有的「信息只说一次」口径
     * （与迷你时钟出厂隐藏同一条依据）。用户在编辑态打开后即进下排大卡行。
     *
     * <p><b>内容态由卡片自决</b>：段数少于两段时整卡 {@code GONE}（见
     * {@code desktop/CombinedCardSegments#isCombined}），所以即使打开它，
     * 读不到天气与里程的车机上也不会留一块半空的卡。
     */
    String TILE_COMBINED = "combined";

    /** 尺寸档 1×1：进小磁贴行。 */
    int SIZE_SMALL = 1;

    /** 尺寸档 2×1：横向两格，进小磁贴行。 */
    int SIZE_WIDE = 2;

    /** 尺寸档 2×2：出厂三块卡所在的大卡档，也是旧配置的默认档。 */
    int SIZE_LARGE = 3;

    /**
     *
     * <p><b>为什么是 6</b>：1024×600 屏、两侧 {@code mode_content_padding_horizontal} 14dp、
     * 卡间距 {@code card_spacing} 10dp 下，6 格每格约 158dp。起点 6 个、跨度 1~6，
     * 分 12 格每格只有 75dp，一张卡要跨 8 格才够宽，等于没意义。
     */
    int GRID_CELLS = 6;

    /** 起始格号：自动，排在上一张卡右边（老配置与本轮出厂的默认值）。 */
    int COL_AUTO = -1;

    /** 占几格：按老尺寸档推导（见 {@link TileConfig#spanOfSize(int)}）。 */
    int SPAN_AUTO = 0;

    /**
     * 最少占几格。
     *
     * <p><b>为什么不是 1</b>：6 格网格下 1 格只有约 158dp，而车辆模式的卡片内容
     * （「传感器离线」六个 16sp 字、「本固件未开放车辆信号」十个 16sp 字）至少要 150dp
     * 再加上卡片内边距，1 格放不下——实测占 1 格时胎压卡的「左前 / 右前」压在一起、
     * 标题被挤成竖排。让用户能选一个「放进去就糊掉」的尺寸，等于把坏结果包装成选项。
     *
     * <p>2 格约 329dp，最密的一张卡也放得下，所以下限取 2。
     */
    int SPAN_MIN = 2;

    /**
     * 切换当前编辑的桌面模式。
     *
     * <p>只接受 {@link #MODE_WALLPAPER} 与 {@link #MODE_VEHICLE}：地图模式只有一块导航卡，
     * 不做设计器。传入 {@link #MODE_MAP} 或越界值时不切换、不抛异常，{@link #currentMode()} 保持原值。
     *
     * <p>编辑态下切换会被忽略（先确认或放弃本次编辑再切），避免回滚快照跨模式串味。
     * 切换成功后回调一次 {@link Listener#onTileChanged(List)}，让编辑覆盖层按新模式的清单重绘。
     *
     * @param mode 目标模式，取值见 {@link #MODE_WALLPAPER} 等
     */
    void setMode(int mode);

    /** 当前编辑模式：{@link #MODE_WALLPAPER} 或 {@link #MODE_VEHICLE}。 */
    int currentMode();

    /**
     * 指定模式是否支持设计器。
     *
     * @param mode 取值见 {@link #MODE_WALLPAPER} 等
     * @return 壁纸 / 车辆模式为 true，地图模式与越界值为 false
     */
    boolean supportsMode(int mode);

    /**
     * 进入编辑态，并记下当前模式磁贴清单作为取消时的回滚点。
     *
     * <p>已在编辑态时重复调用不会覆盖回滚点；能力门判定不可用时不进入。
     * 进入后选中下标落在首块磁贴上。
     */
    void enterEditMode();

    /**
     * 退出编辑态。
     *
     * @param save true 表示确认本次编辑并立即落盘；false 表示放弃，
     *             磁贴清单（顺序与显隐）回滚到进入编辑前的快照（不写盘）
     */
    void exitEditMode(boolean save);

    /** 当前是否处于编辑态。 */
    boolean isEditMode();

    /**
     * 当前模式的磁贴清单，顺序即桌面显示顺序。
     *
     * <p>返回的是快照，调用方不得修改；编辑态下返回的是工作副本（尚未落盘）。
     * 每项的下标即 {@link TileConfig#order()}，每项的尺寸档见 {@link TileConfig#size()}。
     */
    List<TileConfig> tiles();

    /**
     * 指定模式的磁贴清单（不论当前编辑哪个模式）。
     *
     * <p>桌面视图按自己的模式取清单，不受用户在别的模式里编辑的影响。
     * 返回的同样是快照；模式不支持或越界时返回空表，不抛异常。
     *
     * @param mode 取值见 {@link #MODE_WALLPAPER} 等
     */
    List<TileConfig> tiles(int mode);

    /**
     * 选中磁贴。
     *
     * @param index 磁贴下标，0 起；越界不生效，不抛异常
     */
    void selectTile(int index);

    /** 当前选中的磁贴下标；未选中（非编辑态 / 清单为空）返回 -1。 */
    int selectedIndex();

    /**
     * 把磁贴从 {@code fromIndex} 移到 {@code toIndex}，其余磁贴顺延。
     *
     * <p>不在编辑态时立即落盘；编辑态时只改内存工作副本，等
     * {@link #exitEditMode(boolean)} 决定是否落盘。下标越界、两个下标相同、
     * 或能力门判定不可用时静默忽略，不抛异常。若被移动的正是当前选中项，选中态跟随过去。
     *
     * <b>换行</b>过去——行号跟随目标行，尺寸档收敛成该行放得下的档位（见
     * {@link com.lykeke.launcher.desktop.TileRowRules#fitSize(int, int, int)}）。
     * 只在同一行内移动时行号不动。
     */
    void moveTile(int fromIndex, int toIndex);

    /**
     *
     * <p><b>语义</b>：{@code index} 那块磁贴落到 {@code targetRow} 的第 {@code position} 位
     * （0 起，超出该行块数就排到行末）。目标行已有磁贴时按「插入」处理，其余磁贴顺延；
     * 目标行容量为 1（壁纸模式上排、车辆模式两段）时按<b>互换</b>处理，
     * 不让原来那块凭空消失。
     *
     * <p><b>尺寸随行</b>：换行时尺寸档收敛成目标行放得下的档位，不换行则不动。
     * 别的磁贴的尺寸档一律不动。
     *
     * <p>落盘时机与下标越界 / 能力门拦截口径同 {@link #moveTile(int, int)}。
     *
     * @param index      被移动磁贴的下标，0 起
     * @param targetRow  目标行，取值见 {@link com.lykeke.launcher.desktop.TileRowRules#ROW_TOP} 等；
     *                   越界时静默忽略
     * @param position   目标行内位置，0 起；负数按 0、超出按行末处理
     * @return true 表示清单确实变了
     */
    boolean moveTileToRow(int index, int targetRow, int position);

    /**
     * 某块磁贴当前所在行。
     *
     * @param index 磁贴下标，0 起
     * @return 行号；下标越界返回 -1
     */
    int rowOf(int index);

    /**
     * 切换某块磁贴的显隐。
     *
     * <p>落盘时机同 {@link #moveTile(int, int)}。下标越界或能力门不可用时静默忽略。
     * 隐藏只是不显示，磁贴仍留在清单里，用户可以再切回来。
     */
    void toggleVisible(int index);

    /**
     * 把第 index 块磁贴的尺寸档换成 size；非法值 / 越界不抛异常，静默返回。
     *
     * <p>落盘时机同 {@link #moveTile(int, int)}：编辑态只改工作副本，退出时统一决定
     * 落盘还是回滚；非编辑态立即同步写盘。
     *
     * <p>尺寸档是混排的依据（{@link com.lykeke.launcher.desktop.DesignerTileCatalog}
     * 按档位分派进大卡行还是小磁贴行），改档等于重排，因此与换位一样走
     * {@link Listener#onTileChanged(List)} 通知。
     *
     * @param index 磁贴下标，0 起
     * @param size  尺寸档，取值见 {@link #SIZE_SMALL} 等；非法值与越界下标一律静默忽略
     */
    void setSize(int index, int size);

    /**
     *
     * <p><b>语义是「放到第几格」，不是「换到第几位」</b>：位置由用户直接定，
     * 清单顺序不再代表左右位置。某张卡与别人重叠时，排布层会把它让到空位上
     * （规则见 {@link CardGrid#resolveCols(int[], int[])}），不会出现两张卡叠住。
     *
     * <p>落盘时机同 {@link #moveTile(int, int)}：编辑态只改工作副本，退出时统一决定
     * 落盘还是回滚；非编辑态立即同步写盘（熄火即断电）。
     *
     * @param index 磁贴下标，0 起
     * @param col   起始格号，0~{@value #GRID_CELLS}-1；{@link #COL_AUTO} 表示回到自动排。
     *              越界值静默忽略
     */
    void setCol(int index, int col);

    /**
     *
     * <p>改格数的同时把老尺寸档收敛到<b>与格数等价的那一档</b>，让磁贴串里的 {@code size}
     * 与网格上的实际宽度保持同一件事（见 {@link TileConfig#sizeOfSpan(int, int)}）。
     * 不这样做的话，一个占 6 格的卡在磁贴串里还写着 {@code 1}，
     * 降级回旧版本时它的宽度会突变。
     *
     * @param index 磁贴下标，0 起
     * @param span  占几格，{@value #SPAN_MIN}~{@value #GRID_CELLS}；
     *              {@link #SPAN_AUTO} 表示回到按尺寸档推导。越界值静默忽略
     */
    void setSpan(int index, int span);

    /**
     *
     * <p>三档而不是无级：目标车机靠旋钮 / 方向键操作，档位才能「按一下走一格、看得见停在哪」。
     * 档位取值见 {@link TileTextStyle#TEXT_SMALL} 等。
     *
     * <p>落盘时机同 {@link #moveTile(int, int)}：编辑态只改工作副本，退出时统一决定
     * 落盘还是回滚；非编辑态立即同步写盘（熄火即断电）。
     *
     * @param index     磁贴下标，0 起
     * @param textStyle 字号档；非法值与越界下标一律静默忽略
     */
    void setTextStyle(int index, int textStyle);

    /**
     *
     * <p>取值见 {@link TileTextStyle#ALIGN_TOP} 等。落盘与越界口径同 {@link #setTextStyle}。
     *
     * @param index      磁贴下标，0 起
     * @param alignStyle 垂直偏移档；非法值与越界下标一律静默忽略
     */
    void setAlignStyle(int index, int alignStyle);

    /**
     *
     * <p>取值见 {@link TileTextStyle#PADDING_STANDARD} / {@link TileTextStyle#PADDING_COMPACT}。
     * 落盘与越界口径同 {@link #setTextStyle}。
     *
     * @param index        磁贴下标，0 起
     * @param paddingStyle 内边距档；非法值与越界下标一律静默忽略
     */
    void setPaddingStyle(int index, int paddingStyle);

    /**
     * 注册清单变化回调，新注册者立刻收到一次当前清单。
     *
     * <p>回调只表示「当前模式的清单」变了；切模式、编辑、显隐都会触发。
     * 桌面视图按自己的模式取清单（{@link #tiles(int)}），不靠回调里的清单认领。
     * 选中态变化不走本回调，选中由 ui 层自己重绘。
     */
    void addListener(Listener l);

    /** 注销回调。 */
    void removeListener(Listener l);

    /** 设计器状态回调，由 ui 层实现（落盘与重绘都在 ui 层）。 */
    interface Listener {

        /** 已进入编辑态。 */
        void onEnterEditMode();

        /**
         * 已退出编辑态。
         *
         * @param saved true 表示本次编辑已落盘，false 表示已回滚
         */
        void onExitEditMode(boolean saved);

        /**
         * 磁贴清单发生变化（顺序 / 显隐）。
         *
         * @param tiles 变化后的清单快照，调用方不得修改
         */
        void onTileChanged(List<TileConfig> tiles);
    }
}
