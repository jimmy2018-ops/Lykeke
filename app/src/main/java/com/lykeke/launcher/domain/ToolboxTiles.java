package com.lykeke.launcher.domain;

import com.lykeke.launcher.R;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 工具箱磁贴目录（domain 层，纯数据）。
 *
 * <p><b>唯一真相来源</b>：工具箱页上有哪些磁贴、叫什么名字、说什么状态、画什么图标、
 * 属于哪个能力门，全部只在这里登记一次。布局 {@code activity_main.xml} 里不许写磁贴名，
 * 装配层 {@code ui/ToolboxWiring} 只按本清单的顺序把磁贴摆出来。
 *
 * <p><b>顺序就是焦点顺序</b>：{@link #all()} 的返回顺序即方向键 / 旋钮的遍历顺序，
 * 因此这里是 {@code Collections.unmodifiableList} 的定稿表，任何调用方都改不动。
 *
 * <p><b>零 android 依赖</b>：本类只 import {@code R}（资源 id 是 int）与 {@code java.util}，
 * 不 import 任何 {@code android.view.*} / {@code android.content.*}，可在 JVM 单测里直验。
 *
 * <p><b>{@link Tile#feature} 取值口径</b>：填 {@link FeatureFlags} 的业务功能点常量表示
 * 「该磁贴对应的页面受能力门约束」；填 {@link #FEATURE_NONE} 表示这台车机上没有版本门槛，
 * 磁贴永远可用。能力判定本身仍由 {@code FeatureAccess} / {@code CapabilityGate} 负责，
 * 本类不比较任何版本号。
 */
public final class ToolboxTiles {

    /** 表示该磁贴没有能力门约束（任何车机都可用）。 */
    public static final int FEATURE_NONE = 0;

    // ---- 磁贴稳定标识：装配层用它把磁贴与既有控件对上，也是焦点记忆的键 ----

    public static final String ID_WEATHER = "weather";
    public static final String ID_MUSIC = "music";
    public static final String ID_PROBE = "probe";
    public static final String ID_COVER = "cover";
    public static final String ID_HUD = "hud";
    public static final String ID_HUD_SETTINGS = "hud_settings";
    public static final String ID_CAMERA360_SETTINGS = "camera360_settings";
    public static final String ID_CLIMATE = "climate";
    public static final String ID_DRIVE_MODE = "drive_mode";
    public static final String ID_TASK = "task";
    public static final String ID_LAN_TRANSFER = "lan_transfer";
    public static final String ID_UPDATE = "update";
    public static final String ID_KEY_CAPTURE = "key_capture";
    public static final String ID_KEY_MAP = "key_map";
    public static final String ID_DAYNIGHT = "daynight";
    public static final String ID_ABOUT = "about";
    /**
     *
     * 两次快照对比），车主用不上；自动探测已在后台跑完，不需要用户手动点「采集快照」。
     * 磁贴仍在 {@link #createAll()} 里登记（带 {@code hidden = true}），入口改为
     * 关于页版本行的隐藏连击门。标识与文案资源全部保留，不做重编号。
     */
    public static final String ID_VENDOR_PROBE = "vendor_probe";
    public static final String ID_BUG_REPORT = "bug_report";
    public static final String ID_SYSTEM_SETTINGS = "system_settings";
    /**
     *
     * <p>这项功能默认<b>关</b>，磁贴是它唯一的开关入口：点开进设置页，在页里打开。
     */
    public static final String ID_DOCK_OVERLAY = "dock_overlay";
    /**
     *
     * <p>补的是「云盘凭据能落盘、但全仓没有一处 UI 调用它」这个洞：车主装上包必须先在这一页
     * 填过地址，音乐页的云盘态才可能列出目录。
     */
    public static final String ID_CLOUD_SETTINGS = "cloud_settings";
    /**
     *
     * <p>补的是差距表 #164「车型设置 → 无对应类」：工程早有四车机分档，
     * 但全仓没有一处让用户能说自己装在哪台车上。本磁贴就是那个入口。
     */
    public static final String ID_CAR_MODEL_SETTINGS = "car_model_settings";
    /**
     *
     * <p>补的是差距表 #92 留下的那一半：{@code tire/TireSettings} 的
     * {@code setObdAddress} / {@code setThresholds} 全仓零 UI 调用方，
     * 用户接第三方胎压模块时填不进 OBD 盒子地址、也调不了报警阈值。
     *
     * <p>与 {@link #ID_CAR_MODEL_SETTINGS} 相邻：两者都是「告诉本机它装在哪台车 /
     * 接了哪个胎压盒子」这类本机装置配置，放在一起方向键走过去是同一类事。
     */
    public static final String ID_TIRE_SETTINGS = "tire_settings";
    /**
     *
     * <p><b>补的是「找不到开关」这个洞</b>：球与桌宠共用一个服务，Android 6+ 新装默认
     * 没有「显示在其他应用上层」，服务静默自杀，两样一起消失——而全工程此前没有一个
     *
     * <p>放在 {@link #ID_DOCK_OVERLAY} 之前：两者都是「桌面上的常驻浮层」，
     * 方向键走过去是同一类事；球比那条 Dock 更常被用到，排前面。
     */
    public static final String ID_FLOAT_BALL = "float_ball";
    /**
     *
     * <p>一键触发预设场景（如「我上车」、「夜间巡航」），调用现有空调/日夜/音乐等接口。
     */
    public static final String ID_SCENES = "scenes";
    /**
     *
     * <p>唯一主入口是工具箱网格：点开经 {@code PageOverlay} 方角满屏展示待适配信息页，
     * 返回回到工具箱宿主页。磁贴能力门填 {@link FeatureFlags#FEATURE_AMBIENT_LIGHT}
     * （已登记业务号，映射到 {@code FEATURE_BASE}）。
     *
     * <p>排序依据：贴近同属「座舱氛围」的 {@link #ID_DAYNIGHT}，方向键走过去是同一类事。
     */
    public static final String ID_AMBIENT_LIGHT = "ambient_light";

    /** 一块磁贴的全部静态数据。 */
    public static final class Tile {

        /** 稳定标识，取值见本类的 {@code ID_*} 常量。 */
        public final String id;

        /** 磁贴名字（18sp 标题）。 */
        public final int titleRes;

        /** 一句话状态（16sp 副行）；动态状态仍由磁贴内的既有控件自己刷新。 */
        public final int statusRes;

        /** 自绘矢量图标，必须是 {@code res/drawable/ic_*} 下本工程自己画的。 */
        public final int iconRes;

        /** 能力门映射：{@link FeatureFlags} 业务功能点常量，或 {@link #FEATURE_NONE}。 */
        public final int feature;

        /**
         * 是否不进 toolbox 网格（隐藏磁贴）。
         *
         * <p><b>为什么留字段而不是直接把登记项删掉</b>：
         * <ul>
         *   <li>{@link #ids()} / {@link #indexOf(String)} 是装配层与单测核对「第几块磁贴」的依据，
         *       删条目会让「这块磁贴曾经存在、现在只是不对车主露出」这个意图从代码里消失，
         *       以后没人知道它去哪了；</li>
         *   <li>隐藏磁贴的内容源块还躺在 {@code activity_main.xml} 里，装配层要靠
         *       {@code hidden == true} 认出「这一块不用搬进磁贴、必须收起来」，
         *       否则它会留在网格下方变成一枚仍在焦点链里的孤立按钮；</li>
         *   <li>以后再要藏同类入口，{@code hidden} 就是现成的先例，不必各写一套。</li>
         * </ul>
         */
        public final boolean hidden;

        Tile(String id, int titleRes, int statusRes, int iconRes, int feature) {
            this(id, titleRes, statusRes, iconRes, feature, false);
        }

        Tile(String id, int titleRes, int statusRes, int iconRes, int feature, boolean hidden) {
            this.id = id;
            this.titleRes = titleRes;
            this.statusRes = statusRes;
            this.iconRes = iconRes;
            this.feature = feature;
            this.hidden = hidden;
        }

        @Override
        public String toString() {
            return id;
        }
    }

    /** 出厂登记表（含隐藏项），只供 {@link #all()} 与 {@link #hidden()} 各自切一份视图。 */
    private static final List<Tile> REGISTERED = createAll();

    /** 工具箱真正会摆出来的磁贴：登记表去掉 {@code hidden == true} 的项。 */
    private static final List<Tile> ALL = visibleOnly(REGISTERED);

    /** 登记了但不进网格的磁贴。 */
    private static final List<Tile> HIDDEN = hiddenOnly(REGISTERED);

    private ToolboxTiles() {
    }

    /** 全部磁贴，顺序即焦点遍历顺序；返回不可修改视图。<b>隐藏项不在其中。</b> */
    public static List<Tile> all() {
        return ALL;
    }

    /**
     * 登记了但不进工具箱网格的磁贴。
     *
     * <p>装配层据此把留在布局里的内容源块收起来；页面入口由各自的隐藏门负责（如
     * {@code ID_VENDOR_PROBE} 走关于页版本行连击），本清单只表达「这一块不摆出来」。
     *
     * @return 不可修改视图；当前只有 {@link #ID_VENDOR_PROBE} 一项
     */
    public static List<Tile> hidden() {
        return HIDDEN;
    }

    /**
     * 按标识查磁贴下标（只认会摆出来的磁贴）。
     *
     * @param id 稳定标识，取值见本类 {@code ID_*} 常量
     * @return 下标；未登记或已被隐藏返回 -1
     */
    public static int indexOf(String id) {
        if (id == null) {
            return -1;
        }
        for (int i = 0; i < ALL.size(); i++) {
            if (id.equals(ALL.get(i).id)) {
                return i;
            }
        }
        return -1;
    }

    /** 全部磁贴标识（不含隐藏项），顺序同 {@link #all()}，供装配层逐项核对「每个磁贴都挂上了控件」。 */
    public static String[] ids() {
        String[] ids = new String[ALL.size()];
        for (int i = 0; i < ALL.size(); i++) {
            ids[i] = ALL.get(i).id;
        }
        return ids;
    }

    /** 按 {@code hidden} 切出「会摆出来」的那一份，保持登记顺序。 */
    private static List<Tile> visibleOnly(List<Tile> registered) {
        List<Tile> list = new ArrayList<Tile>();
        for (Tile tile : registered) {
            if (!tile.hidden) {
                list.add(tile);
            }
        }
        return Collections.unmodifiableList(list);
    }

    /** 按 {@code hidden} 切出「不摆出来」的那一份，保持登记顺序。 */
    private static List<Tile> hiddenOnly(List<Tile> registered) {
        List<Tile> list = new ArrayList<Tile>();
        for (Tile tile : registered) {
            if (tile.hidden) {
                list.add(tile);
            }
        }
        return Collections.unmodifiableList(list);
    }

    /**
     * 出厂磁贴表。
     *
     * <p>顺序沿用改版前页面的自上而下顺序（天气 → 音乐 → 探测 → 封面 → HUD → 座舱各页），
     * 老用户的方向键肌肉记忆不用重学。
     *
     * 只为守住单函数 50 行门槛：<b>两段首尾相接、拼出来的顺序与拆之前逐项一致</b>，
     * 对调用方完全透明。
     */
    private static List<Tile> createAll() {
        List<Tile> list = new ArrayList<Tile>();
        addCore(list);
        addCabin(list);
        return Collections.unmodifiableList(list);
    }

    /** 前段：桌面核心与 HUD（天气 → 音乐 → 探测 → 封面 → HUD → HUD 设置 → 360 环影 → 云盘设置）。 */
    private static void addCore(List<Tile> list) {
        list.add(new Tile(ID_WEATHER, R.string.toolbox_tile_weather,
                R.string.toolbox_tile_weather_state, R.drawable.ic_toolbox_weather, FEATURE_NONE));
        list.add(new Tile(ID_MUSIC, R.string.toolbox_tile_music,
                R.string.toolbox_tile_music_state, R.drawable.ic_toolbox_music, FEATURE_NONE));
        list.add(new Tile(ID_PROBE, R.string.toolbox_tile_probe,
                R.string.toolbox_tile_probe_state, R.drawable.ic_toolbox_probe, FEATURE_NONE));
        list.add(new Tile(ID_COVER, R.string.toolbox_tile_cover,
                R.string.toolbox_tile_cover_state, R.drawable.ic_toolbox_cover, FEATURE_NONE));
        list.add(new Tile(ID_HUD, R.string.toolbox_tile_hud,
                R.string.toolbox_tile_hud_state, R.drawable.ic_toolbox_hud, FEATURE_NONE));
        list.add(new Tile(ID_HUD_SETTINGS, R.string.toolbox_tile_hud_settings,
                R.string.toolbox_tile_hud_settings_state, R.drawable.ic_toolbox_hud_settings,
                FeatureFlags.FEATURE_HUD_SETTINGS));
        list.add(new Tile(ID_CAMERA360_SETTINGS, R.string.toolbox_tile_camera360,
                R.string.toolbox_tile_camera360_state, R.drawable.ic_camera_360,
                FeatureFlags.FEATURE_CAMERA360_SETTINGS));
        // ic_toolbox_cloud_settings——不复用音乐那枚，否则两块磁贴长得一样、方向键走过去分不清
        list.add(new Tile(ID_CLOUD_SETTINGS, R.string.toolbox_tile_cloud_settings,
                R.string.toolbox_tile_cloud_settings_state, R.drawable.ic_toolbox_cloud_settings,
                FeatureFlags.FEATURE_CLOUD_SETTINGS));
        // 不复用「关于」那枚，否则两块磁贴长得一样、方向键走过去分不清
        list.add(new Tile(ID_CAR_MODEL_SETTINGS, R.string.toolbox_tile_car_model,
                R.string.toolbox_tile_car_model_state, R.drawable.ic_toolbox_car_model,
                FeatureFlags.FEATURE_CAR_MODEL_SETTINGS));
        // 两者都是「告诉本机它接的是什么」这一类本机装置配置。
        list.add(new Tile(ID_TIRE_SETTINGS, R.string.toolbox_tile_tire_settings,
                R.string.toolbox_tile_tire_settings_state, R.drawable.ic_toolbox_tire_settings,
                FeatureFlags.FEATURE_TIRE_SETTINGS));
    }

    /** 后段：座舱各页 → 关于 → 系统设置。 */
    private static void addCabin(List<Tile> list) {
        list.add(new Tile(ID_CLIMATE, R.string.toolbox_tile_climate,
                R.string.toolbox_tile_climate_state, R.drawable.ic_toolbox_climate,
                FeatureFlags.FEATURE_CLIMATE_PANEL));
        list.add(new Tile(ID_DRIVE_MODE, R.string.toolbox_tile_drive_mode,
                R.string.toolbox_tile_drive_mode_state, R.drawable.ic_toolbox_drive_mode,
                FeatureFlags.FEATURE_DRIVE_MODE_PAGE));
        list.add(new Tile(ID_TASK, R.string.toolbox_tile_task,
                R.string.toolbox_tile_task_state, R.drawable.ic_toolbox_task,
                FeatureFlags.FEATURE_TASK_SCHEDULER));
        list.add(new Tile(ID_LAN_TRANSFER, R.string.toolbox_tile_lan_transfer,
                R.string.toolbox_tile_lan_transfer_state, R.drawable.ic_toolbox_lan_transfer,
                FeatureFlags.FEATURE_LAN_TRANSFER));
        list.add(new Tile(ID_UPDATE, R.string.toolbox_tile_update,
                R.string.toolbox_tile_update_state, R.drawable.ic_toolbox_update,
                FeatureFlags.FEATURE_APP_UPDATE));
        list.add(new Tile(ID_KEY_CAPTURE, R.string.toolbox_tile_key_capture,
                R.string.toolbox_tile_key_capture_state, R.drawable.ic_toolbox_key_capture,
                FeatureFlags.FEATURE_CUSTOM_KEY_MAP));
        // 两者都是「方控按键」这一件事的两半，版本门槛完全一致（FEATURE_BASE，API 19 全档可用）。
        list.add(new Tile(ID_KEY_MAP, R.string.toolbox_tile_key_map,
                R.string.toolbox_tile_key_map_state, R.drawable.ic_toolbox_key_map,
                FeatureFlags.FEATURE_CUSTOM_KEY_MAP));
        list.add(new Tile(ID_DAYNIGHT, R.string.toolbox_tile_daynight,
                R.string.toolbox_tile_daynight_state, R.drawable.ic_toolbox_daynight,
                FeatureFlags.FEATURE_DAYNIGHT_LIGHT));
        // ic_toolbox_ambient_light / toolbox_tile_ambient_light / toolbox_tile_ambient_light_state。
        list.add(new Tile(ID_AMBIENT_LIGHT, R.string.toolbox_tile_ambient_light,
                R.string.toolbox_tile_ambient_light_state, R.drawable.ic_toolbox_ambient_light,
                FeatureFlags.FEATURE_AMBIENT_LIGHT));
        list.add(new Tile(ID_ABOUT, R.string.toolbox_tile_about,
                R.string.toolbox_tile_about_state, R.drawable.ic_toolbox_about,
                FeatureFlags.FEATURE_ABOUT_PAGE));
        addSystem(list);
    }

    /**
     * 尾段：诊断与系统（接口侦察 → 故障汇报 → 系统设置 → 悬浮 Dock）。
     *
     * 三段首尾相接、拼出来的顺序与拆之前逐项一致，对调用方完全透明。
     */
    private static void addSystem(List<Tile> list) {
        // （见 ID_VENDOR_PROBE 注释）。登记项保留、不进 all()，装配层据此收起它的内容源块。
        list.add(new Tile(ID_VENDOR_PROBE, R.string.toolbox_tile_vendor_probe,
                R.string.toolbox_tile_vendor_probe_state, R.drawable.ic_nav_arrow,
                FeatureFlags.FEATURE_VENDOR_PROBE, true));
        // 它此前只出现在导航引导卡里，磁贴目录里没有第二块用它，零新增 drawable
        list.add(new Tile(ID_BUG_REPORT, R.string.toolbox_tile_bug_report,
                R.string.toolbox_tile_bug_report_state, R.drawable.ic_nav_turn_big,
                FeatureFlags.FEATURE_DIAGNOSTIC_REPORT));
        list.add(new Tile(ID_SYSTEM_SETTINGS, R.string.toolbox_tile_system_settings,
                R.string.toolbox_tile_system_settings_state,
                R.drawable.ic_toolbox_system_settings, FEATURE_NONE));
        // （一颗半透明小圆点 + 一只圆身小宠物），不复用其它磁贴的图标——
        // 它是唯一一个「开关 + 授权」两种结局共存的磁贴，长得跟别人不一样才认得出。
        list.add(new Tile(ID_FLOAT_BALL, R.string.float_ball_title,
                R.string.float_ball_tile_state, R.drawable.ic_toolbox_float_ball,
                FEATURE_NONE));
        list.add(new Tile(ID_SCENES, R.string.toolbox_tile_scenes,
                R.string.toolbox_tile_scenes_state, R.drawable.ic_toolbox_scenes,
                FeatureFlags.FEATURE_MOTION_SCENES));
        // ic_toolbox_dock_overlay，不复用 HUD 那枚——两者是完全不同的功能，
        // 复用会让两块磁贴长得一样、方向键走过去分不清。
        list.add(new Tile(ID_DOCK_OVERLAY, R.string.toolbox_tile_dock_overlay,
                R.string.toolbox_tile_dock_overlay_state, R.drawable.ic_toolbox_dock_overlay,
                FEATURE_NONE));
    }
}
