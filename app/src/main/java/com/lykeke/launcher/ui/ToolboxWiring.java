package com.lykeke.launcher.ui;

import android.app.Activity;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Spinner;

import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.FeatureAccess;
import com.lykeke.launcher.domain.ToolboxTiles;

import java.util.ArrayList;
import java.util.List;

/**
 * 工具箱页的装配层（UI 层）：把磁贴目录变成一屏可用的两列网格。
 *
 * <p><b>只搬视图、不碰逻辑</b>：本类不改任何 {@code OnClickListener}、不查版本号、
 * 不读写存储。它做的事只有三件——按 {@link ToolboxTiles#all()} 的顺序建磁贴、
 * 把布局里<b>既有</b>的控件容器搬进磁贴的内容区、把磁贴的确认动作接到既有控件自己的
 * {@code performClick()} 上。方向键走到磁贴按确认键，效果与直接点那个按钮完全相同。
 *
 * <p><b>为什么不直接迁就旧控件</b>：旧版面是「纵向 6 张卡 + 一整排按钮」，磁贴化后每个功能
 * 要独立成块。既有控件在 XML 里已经建好、回调也已经在 {@code MainActivity} 里绑好，
 * 把整块搬过去比重新创建一遍安全——控件 id 一个没变，能力门绑定与状态刷新照旧生效。
 *
 * <p><b>纯入口磁贴只留一个焦点落点</b>：只放一个入口按钮的磁贴（空调 / 驾驶模式 / 关于…）
 * 把按钮设为不可获焦，方向键在磁贴之间走，不会在「磁贴」与「磁贴里的按钮」之间走两步。
 * 带输入控件的磁贴（天气刷新 / 音乐检索 / HUD）保留子控件焦点，
 * 否则无触摸屏时既刷不了天气也搜不了歌。
 *
 * <p><b>分层红线</b>：本类只 import {@code domain}（磁贴目录与能力门文案），
 * 不 import {@code data} 包，也不 import {@code theme} / {@code daynight} 包。
 * 日夜档由宿主 Activity 从 {@code theme/ThemeApplier} 取来后当整数交进来，
 * 本层既不认识主题系统，也不自己判日子。
 */
public final class ToolboxWiring {

    /** 磁贴内容区与确认动作的对照表：一项 = 一块磁贴该搬哪个视图、按下时点谁。 */
    private static final Binding[] BINDINGS = createBindings();

    /**
     * 内容区里文字色已迁进日夜色板的正文控件（日间深字 / 夜间浅字）。
     *
     * <p>全部是布局里写死 {@code @color/fg} 的纯正文，业务代码从不改色，
     * 所以按档重刷不会盖掉任何运行期状态。
     */
    private static final int[] CONTENT_TEXT_IDS = {
            R.id.tvWeatherMain,
            R.id.tvDefaultModeLabel,
    };

    /** 内容区里文字色已迁进日夜色板的次文字（提示 / 明细 / 占位）。 */
    private static final int[] CONTENT_MUTED_TEXT_IDS = {
            R.id.tvWeatherSub,
            /*
             *
             * 这两行布局里写的是 @color/muted_fg（#9AA0B4，深底浅字那一套），
             * 但它们的容器垫的是日间浅面板（#F1F3F7）——真机像素实测字芯离令牌 136，
             * 对底 2.11:1，日间基本读不出来。它们本身不是语义色（业务侧只在
             * 「封面运行中」时才把 tvCover 改成绿强调，那是另一条链路），
             * 所以按档重刷是安全的：切档后业务侧会用 repaintCoverState() 再覆盖回来。
             */
            R.id.tvStatus,
            R.id.tvCover,
    };

    private ToolboxWiring() {
    }

    /**
     * 装配整页。幂等：重复调用会先清空网格再重建。
     *
     * @param activity 宿主页；为 null 或布局里没有网格落点时什么都不做
     */
    public static void install(Activity activity) {
        if (activity == null) {
            return;
        }
        collapseHiddenContents(activity);
        ViewGroup host = activity.findViewById(R.id.ll_toolbox_grid);
        if (host == null) {
            return;
        }
        List<ToolboxTiles.Tile> catalog = ToolboxTiles.all();
        List<ToolboxTileView> tiles = new ArrayList<ToolboxTileView>(catalog.size());
        for (int i = 0; i < catalog.size(); i++) {
            tiles.add(buildTile(activity, catalog.get(i)));
        }
        new ToolboxGrid().layoutTiles(host, tiles, widthDp(activity));
        // 工具箱是界面层级（整页磁贴），走玻璃质感；操作控件才用轻质感。
        new ToolboxGrid().setSoftGlassLook(host, PageNightMode.mode());
    }

    /**
     *
     * <p><b>为什么必须有这一步</b>：磁贴不建了，可它的内容源块（{@code toolbox_content_vendor_probe}）
     * 还留在 {@code activity_main.xml} 的 {@code ScrollView} 里。不处理的话，那块「接口侦察」
     * 按钮会孤零零躺在网格下方——车主照样看得见、照样点得开、方向键照样能停上去。
     * 那只是「没排进网格」，不是「藏起来了」。
     *
     * <p><b>为什么在 {@code install} 最前面做</b>：即使网格落点缺席（布局被裁），这一段也要生效；
     * 且 {@code install} 在 {@code onCreate} 里、首帧绘制之前跑，块从没被画出来过。
     *
     * <p><b>为什么查 {@link ToolboxTiles#hidden()} 而不是写死 id</b>：隐藏清单只有一份，
     * 以后再有同类入口，登记表里标一个 {@code hidden} 就够了，这里一行不用改。
     *
     * @param activity 宿主页；为 null 时什么都不做（调用点已判，这里只做防御）
     */
    private static void collapseHiddenContents(Activity activity) {
        if (activity == null) {
            return;
        }
        for (ToolboxTiles.Tile tile : ToolboxTiles.hidden()) {
            Binding binding = bindingOf(tile.id);
            View content = binding == null || binding.contentId() == 0
                    ? null : activity.findViewById(binding.contentId());
            if (content != null) {
                content.setVisibility(View.GONE);
            }
        }
    }

    /**
     * 装配顺序 = {@link ToolboxTiles#all()} 顺序。纯函数，可单测。
     *
     * <p>焦点遍历顺序就是磁贴的挂载顺序，所以这里给一条能被 JVM 单测直接核对的
     * 「本层会按什么顺序建磁贴」的证据。返回的就是磁贴 id 序列本身——
     * 本层不做任何重排，也不排序。
     *
     * @return 与 {@code ToolboxTiles.all()} 逐项相等的 id 数组
     */
    public static String[] installOrder() {
        return ToolboxTiles.ids();
    }

    /**
     * 日夜切档：把档位转发给网格里的每一块磁贴，并刷新页面根的裸文字。
     *
     * <p><b>wiring 不是 View，所以入口叫 {@code applyDayNight} 而不是 {@code setDayNightMode}</b>：
     * 本层只做「谁来接这个档」的编排，色值映射在 {@link ToolboxTileColors} 一处，
     * 磁贴的上色在 {@link ToolboxTileView#setDayNightMode(int)} 一处。
     *
     * <p><b>为什么还要刷标题栏与脚注</b>：{@code activity_main.xml} 里标题、提示、
     * 环境探测、脚注是裸 {@code TextView}（不在磁贴内），布局默认值只写了日间档的文字色。
     * 夜间档页面底翻深后深色字会糊成一片，所以它们也按同一套取色重设——取色仍然只有
     * {@link ToolboxTileColors} 一个来源，本层不写任何颜色值。
     *
     * <p><b>不改布局、不改焦点</b>：只调 {@code setTextColor} 与磁贴自己的 Paint 重设，
     * 不重建视图、不动可获焦性，方向键路径一个字都没变。
     *
     * @param activity     宿主页；为 null 时什么都不做
     * @param dayNightMode {@code 0} 日间 / {@code 1} 夜间，其余按日间处理
     * @return 实际收到档位的磁贴数量；宿主布局缺席时为 0
     */
    public static int applyDayNight(Activity activity, int dayNightMode) {
        if (activity == null) {
            return 0;
        }
        int painted = 0;
        ViewGroup host = activity.findViewById(R.id.ll_toolbox_grid);
        if (host != null) {
            painted = new ToolboxGrid().setDayNightMode(host, dayNightMode);
        }
        applyPageTextColors(activity, dayNightMode);
        return painted;
    }

    /** 页面根上的裸文字（标题 / 提示 / 环境 / 脚注）按同一套取色重设。 */
    private static void applyPageTextColors(Activity activity, int dayNightMode) {
        Resources res = activity.getResources();
        int title = ToolboxTileColors.titleColor(res, dayNightMode);
        int muted = ToolboxTileColors.statusColor(res, dayNightMode);
        setTextColor(activity.findViewById(R.id.tv_toolbox_page_title), title);
        setTextColor(activity.findViewById(R.id.tv_toolbox_page_hint), muted);
        setTextColor(activity.findViewById(R.id.tvEnv), muted);
        // 它表达的是「本机能力」而不是运行期状态，所以不跟封面服务那条语义绿走。
        setTextColor(activity.findViewById(R.id.tvHostEmbed), muted);
        setTextColor(activity.findViewById(R.id.tvFootnote), muted);
        // 封面服务状态行的完成色是语义绿，只能由业务侧按档取令牌（见宿主 setCoverState）；
        // 这里只通知它「档变了，重上一次色」，本层不认识宿主的具体类型
        if (activity instanceof CoverStateRepainter) {
            ((CoverStateRepainter) activity).repaintCoverState();
        }
        applyContentTextColors(activity, dayNightMode);
        applyInputChrome(activity, dayNightMode);
    }

    /**
     * 宿主实现它来让「封面服务状态行」在日夜档切换后重上一次色。
     *
     * <p>为什么不直接取 {@code R.id.tvCover} 刷个固定色：这一行的颜色表达的是
     * <b>运行状态</b>（运行中=绿 / 未启动=弱），不是版面色档，光换色会把「在跑」刷成
     * 「没跑」的样子。所以由持有状态的宿主自己重算，本层只负责通知。
     */
    public interface CoverStateRepainter {
        /** 按当前日夜档重刷封面服务状态行。 */
        void repaintCoverState();
    }

    /**
     * 输入框 / 下拉框的底与字按档刷。
     *
     * <p><b>为什么单独列一组</b>：{@code activity_main.xml} 里 {@code etKeyword} /
     * {@code spSource} 的 {@code android:background} 写死 {@code @drawable/input}
     * （深底 + 浅字），布局默认值只有日间一份。日间档磁贴是浅玻璃白，深底输入框
     * 嵌在里面就是一张卡里黑白混杂，用户说的「颜色不统一」指的就是这个。</p>
     *
     * <p><b>不改布局、不改焦点</b>：只换背景 drawable 与文字色，控件 id、可获焦性、
     * 尺寸全部不变，方向键路径一个字都没动。</p>
     */
    private static void applyInputChrome(Activity activity, int dayNightMode) {
        Resources res = activity.getResources();
        boolean night = ToolboxTileColors.isNight(dayNightMode);
        int fill = night ? R.drawable.input : R.drawable.input_day;
        int text = res.getColor(ToolboxTileColors.contentTextColorRes(dayNightMode));
        int hint = res.getColor(ToolboxTileColors.contentMutedTextColorRes(dayNightMode));
        applyInput(activity.findViewById(R.id.etKeyword), fill, text, hint);
        // 本页三个 Spinner 都要跟档，不是只有 spSource：日间档的底是 input_day（浅灰），
        applyInput(activity.findViewById(R.id.spSource), fill, text, hint);
        applyInput(activity.findViewById(R.id.spHudDevice), fill, text, hint);
        applyInput(activity.findViewById(R.id.spDefaultMode), fill, text, hint);
    }

    /**
     * 给 Spinner 的选中视图补一次字色。
     *
     * <p>{@code Spinner} 的显示格是 {@code ArrayAdapter} 在运行期建的子视图，
     * {@link #applyDayNight} 那一刻它还不存在（{@code childCount == 0}），一次性上色刷不到。
     * {@code onItemSelected} 是唯一保证「选中视图已就位」的时机，宿主在那里回调本方法补刷。</p>
     *
     * @param selectedView {@code onItemSelected} 给的那个子视图，可为 null
     * @param spinner      宿主 Spinner，可为 null
     * @param dayNightMode 当前档位，与 {@link #applyDayNight} 收到的同一个值
     */
    public static void applySpinnerTextColor(View selectedView, Spinner spinner, int dayNightMode) {
        if (spinner == null) {
            return;
        }
        Resources res = spinner.getResources();
        int text = res.getColor(ToolboxTileColors.contentTextColorRes(dayNightMode));
        int hint = res.getColor(ToolboxTileColors.contentMutedTextColorRes(dayNightMode));
        applyInput(selectedView, 0, text, hint);
    }

    /** 单个输入控件的底 / 文字 / 提示色；控件缺席时静默跳过。 */
    private static void applyInput(View view, int fill, int text, int hint) {
        if (view == null) {
            return;
        }
        if (fill != 0) {
            view.setBackgroundResource(fill);   // 0 表示「底不动」，不是资源 id
        }
        if (view instanceof TextView) {
            TextView tv = (TextView) view;
            tv.setTextColor(text);
            tv.setHintTextColor(hint);
        }
        // Spinner 的显示格是 adapter 在运行期建的子视图（{@code android:id/text1}），
        // 不在布局树里，首次上色时往往还没建好。{@code getSelectedView()} 在首帧
        // 也可能是 null，所以两个都试：先取选中视图，再递归子树。
        if (view instanceof Spinner) {
            applyInput(((Spinner) view).getSelectedView(), 0, text, hint);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyInput(group.getChildAt(i), 0, text, hint);
            }
        }
    }

    /**
     * 内容区里文字色<b>已迁进日夜色板</b>的那几块，按档重刷。
     *
     * <p><b>只刷非语义文字</b>：这里列的 id 全部是布局里写死 {@code @color/fg} /
     * {@code @color/muted_fg} 的纯正文与标签，业务代码从不改它们的颜色。语义色
     * （在线绿 / 失败橙 / 告警红）所在的控件（{@code tvCover} / {@code tvHud} /
     * {@code tvHud} / 歌词行 / 探测明细）<b>一个都不在此列</b>，仍然由各自业务
     * 代码运行期上色，因此它们的磁贴继续垫深色面板（见 {@code Binding.keepsPanel}）。</p>
     */
    private static void applyContentTextColors(Activity activity, int dayNightMode) {
        Resources res = activity.getResources();
        int primary = ToolboxTileColors.contentTextColorRes(dayNightMode);
        int muted = ToolboxTileColors.contentMutedTextColorRes(dayNightMode);
        for (int id : CONTENT_TEXT_IDS) {
            setTextColor(activity.findViewById(id), res.getColor(primary));
        }
        for (int id : CONTENT_MUTED_TEXT_IDS) {
            setTextColor(activity.findViewById(id), res.getColor(muted));
        }
        repaintMutedRuntimeStatus(activity, dayNightMode);
    }

    /**
     * 运行期上色的状态行里，**此刻仍是弱文字档**的那几行，跟着档位重刷。
     *
     * {@code @color/muted_fg}（#B4C0CE），而这一行的容器按档垫
     * （日间 {@code input_day} #F1F3F7 / 夜间 {@code input} #27273B）——
     * 浅底上放 #B4C0CE，实拍 <b>1.66:1</b>（日间档读数与夜间同值，说明停在那一支上没跟档）。
     *
     * <p><b>为什么只刷「仍是弱文字档」的行</b>：{@code tvHud} 在三处会被业务改成
     * 语义色（{@code accent} 绿 / {@code warn} 橙），那些颜色表达的是「成没成」。
     * 判据落在「当前色是不是两支弱文字令牌之一」——是才换，不是就原样留着。
     * 认不出的一律不动，与 {@code PageTextPalette}「认不出就原样保留」同一口径。
     *
     * @param activity     宿主页
     * @param dayNightMode 当前档位
     */
    private static void repaintMutedRuntimeStatus(Activity activity, int dayNightMode) {
        View tvHud = activity.findViewById(R.id.tvHud);
        if (!(tvHud instanceof TextView)) {
            return;
        }
        Resources res = activity.getResources();
        int current = ((TextView) tvHud).getCurrentTextColor();
        int mutedNight = res.getColor(R.color.muted_fg);
        int mutedDay = res.getColor(R.color.text_muted_light);
        if (current == mutedNight || current == mutedDay) {
            ((TextView) tvHud).setTextColor(
                    res.getColor(ToolboxTileColors.runtimeStatusTextColorRes(dayNightMode)));
        }
    }

    /** 布局缺件时静默跳过（本方法不负责报错，也不该因为少一个 id 把整页配色拖崩）。 */
    private static void setTextColor(View view, int color) {
        if (view instanceof TextView) {
            ((TextView) view).setTextColor(color);
        }
    }

    /**
     * 装定一块磁贴：绑数据、搬内容、接动作、按能力门置灰。
     *
     * <p><b>纯入口磁贴的按钮只被摘掉焦点，不摘监听</b>：{@code performClick()} 要走的就是
     * 那个原有监听，摘了等于把功能删了。摘焦点是为了让方向键在磁贴之间走一步一格，
     * 不会在「磁贴」与「磁贴里的按钮」之间走两步。
     *
     * <p><b>带输入控件的磁贴不吃整块点按</b>：磁贴里已经有搜索框、预览图这些
     * 真实控件，整块再响应点按就等于「点空白也触发搜索」。触摸只交给里面的真实控件，
     * 确认键照旧落到该磁贴的主动作上（无触摸屏时可完成）。
     *
     * <p><b>内容区面板按块决定</b>：文字色已迁进日夜色板的块不再垫面板（见
     * {@code Binding.keepsPanel}），内容里嵌着业务语义色的块继续垫。
     */
    private static ToolboxTileView buildTile(Activity activity, ToolboxTiles.Tile data) {
        ToolboxTileView tile = new ToolboxTileView(activity);
        Binding binding = bindingOf(data.id);
        int contentId = binding == null ? 0 : binding.contentId();
        int actionId = binding == null ? 0 : binding.actionId();
        View content = contentId == 0 ? null : activity.findViewById(contentId);
        // 动作要在搬家之前解析：bind() 会把 content 从 Activity 的视图树摘进磁贴，
        // 而 action 要么就是 content 自己、要么在它的子树内，摘完从 decorView 就递归查不到了。
        View action = actionId == 0 ? null : activity.findViewById(actionId);
        tile.bind(data, content);
        tile.setKeepContentSurface(binding != null && binding.keepsPanel);
        if (content != null && isEntryOnlyTile(contentId, actionId)) {
            content.setFocusable(false);       // 纯入口磁贴：磁贴本体是唯一焦点落点
            content.setFocusableInTouchMode(false);
        } else {
            tile.setTouchActivates(false);     // 内容型磁贴：触摸只走里面的真实控件
        }
        tile.setOnActivate(clickOf(action));
        tile.setAlpha(availabilityOf(data.feature));
        return tile;
    }

    /**
     * 纯判断：对照表里内容源与确认动作是不是同一个资源 id（＝纯入口磁贴）。
     *
     * <p>用 id 比而不是用 View 引用比：View 引用会受「控件已被搬进磁贴」这种装配时机影响，
     * id 不会。判断因此不依赖调用顺序，也能被 JVM 单测直接兜住。
     *
     * @param contentId 内容源视图 id；{@code 0} 表示该磁贴没登记内容源
     * @param actionId  确认动作落到的视图 id；{@code 0} 表示没登记动作
     * @return true 表示整块磁贴就是一个入口（触摸本体与确认键都该触发它的动作）
     */
    static boolean isEntryOnlyTile(int contentId, int actionId) {
        return contentId != 0 && contentId == actionId;
    }

    /**
     * 磁贴的确认动作 = 既有控件自己的点击。
     *
     * <p>用 {@code performClick()} 而不是重放回调，是为了让能力门的「不可用也要说为什么」
     * 那条路径照旧生效：入口被置灰时，点它弹出的是说明页，不是静默失灵。
     */
    private static Runnable clickOf(final View target) {
        if (target == null) {
            return null;
        }
        return new Runnable() {
            @Override
            public void run() {
                target.performClick();
            }
        };
    }

    /**
     * 磁贴透明度：能力门说不能开时置灰，但磁贴仍然可按下（按下会给出说明页）。
     *
     * <p>没有登记能力门的磁贴恒可用。判定只在 {@link FeatureAccess} 一处发生，
     * 本类不比较任何版本号。
     */
    private static float availabilityOf(int feature) {
        if (feature == ToolboxTiles.FEATURE_NONE) {
            return 1f;
        }
        return FeatureAccess.canOpen(feature, EffectiveGate.get())
                ? 1f : FeatureAccess.DISABLED_ALPHA;
    }

    /**
     * 按<b>面板</b>宽（dp）决定列数；装不下就逐级降列。
     *
     * （宽 = 屏宽 72%，§8.6），列数要按**面板里那一块**算，
     * 不是按整屏算——按整屏算得出五列，但那是碰巧对，换一块屏就错了。
     *
     * 描述与按钮都排得下；五列每格 176dp 装不下——
     * {@link ToolboxGrid#columnCount(int)}。
     *
     * @param activity 宿主页
     * @return 面板可用宽（dp）
     */
    private static int widthDp(Activity activity) {
        Configuration config = activity.getResources().getConfiguration();
        int panelPx = ToolboxPanelLayout.panelWidthPx(
                activity.getResources().getDisplayMetrics().widthPixels);
        float density = activity.getResources().getDisplayMetrics().density;
        int panelDp = density > 0 ? Math.round((float) panelPx / density) : 0;
        return panelDp > 0 ? panelDp : config.screenWidthDp;
    }

    /**
     * 按磁贴标识查对照项；未登记返回 null（该磁贴退化成纯展示块，不会崩）。
     *
     * <p>包私有而非 private：本轮缺陷的成因是「对照表里的动作找不到」，得给 JVM 单测
     * 一条核对整张表的通路（18 个 id 是否都查得到、两边的资源 id 是否都非 0）。
     * 方法体与返回值口径与改可见性之前完全一致。
     */
    static Binding bindingOf(String id) {
        if (id == null) {
            return null;
        }
        for (int i = 0; i < BINDINGS.length; i++) {
            if (id.equals(BINDINGS[i].tileId)) {
                return BINDINGS[i];
            }
        }
        return null;
    }

    /** 对照表登记条数；供单测核对「不多不少，一块磁贴一条」。 */
    static int bindingCount() {
        return BINDINGS.length;
    }

    /**
     * 出厂对照表：磁贴标识 → 内容源 / 确认动作。
     *
     * <p>对照项的顺序没有语义，真正的显示顺序只由 {@link ToolboxTiles#all()} 决定。
     * 控件 id 全部来自现有布局，一个都没有新增。
     */
    private static Binding[] createBindings() {
        return new Binding[]{
                new Binding(ToolboxTiles.ID_WEATHER, R.id.toolbox_content_weather, R.id.btnWeather,
                        false),
                // 改成「打开音乐搜索页」。原来那块磁贴本身就是页面，点它永远开不出东西——
                // 正是用户问的「为什么有个单独的音乐搜索，没有任何关联的页面」。
                new Binding(ToolboxTiles.ID_MUSIC, R.id.toolbox_content_music,
                        R.id.btnMusicSearchOpen, false),
                new Binding(ToolboxTiles.ID_PROBE, R.id.toolbox_content_probe, R.id.btnProbe, true),
                new Binding(ToolboxTiles.ID_COVER, R.id.toolbox_content_cover, R.id.btnCover, true),
                new Binding(ToolboxTiles.ID_HUD, R.id.toolbox_content_hud, R.id.btnHud, true),
                new Binding(ToolboxTiles.ID_HUD_SETTINGS, R.id.btnHudSettings,
                        R.id.btnHudSettings, false),
                new Binding(ToolboxTiles.ID_CAMERA360_SETTINGS, R.id.btnCamera360Settings,
                        R.id.btnCamera360Settings, false),
                new Binding(ToolboxTiles.ID_CLOUD_SETTINGS, R.id.btnCloudSettings,
                        R.id.btnCloudSettings, false),
                new Binding(ToolboxTiles.ID_CAR_MODEL_SETTINGS, R.id.btnCarModelSettings,
                        R.id.btnCarModelSettings, false),
                // 内容源与动作同一个 id——与上面车型设置 / 云盘设置同一写法
                new Binding(ToolboxTiles.ID_TIRE_SETTINGS, R.id.btnTireSettings,
                        R.id.btnTireSettings, false),
                new Binding(ToolboxTiles.ID_CLIMATE, R.id.btnClimate, R.id.btnClimate, false),
                new Binding(ToolboxTiles.ID_DRIVE_MODE, R.id.btnDriveMode, R.id.btnDriveMode, false),
                new Binding(ToolboxTiles.ID_TASK, R.id.btnTask, R.id.btnTask, false),
                new Binding(ToolboxTiles.ID_LAN_TRANSFER, R.id.btnLanTransfer,
                        R.id.btnLanTransfer, false),
                new Binding(ToolboxTiles.ID_UPDATE, R.id.btnUpdate, R.id.btnUpdate, false),
                new Binding(ToolboxTiles.ID_KEY_CAPTURE, R.id.btnKeyCapture,
                        R.id.btnKeyCapture, false),
                new Binding(ToolboxTiles.ID_KEY_MAP, R.id.btnKeyMap, R.id.btnKeyMap, false),
                new Binding(ToolboxTiles.ID_DAYNIGHT, R.id.btnDayNight, R.id.btnDayNight, false),
                new Binding(ToolboxTiles.ID_ABOUT, R.id.btnAbout, R.id.btnAbout, false),
                new Binding(ToolboxTiles.ID_VENDOR_PROBE, R.id.btnVendorProbe,
                        R.id.btnVendorProbe, false),
                new Binding(ToolboxTiles.ID_BUG_REPORT, R.id.btnBugReport,
                        R.id.btnBugReport, false),
                new Binding(ToolboxTiles.ID_SYSTEM_SETTINGS, R.id.toolbox_content_system,
                        R.id.btnSystemSettings, false),
                // 内容源是那一整块容器（状态行与按钮都在里面），动作落到按钮上——
                // 写成像纯入口磁贴那样「内容 = 动作 = 按钮」会把状态行留在原地、
                new Binding(ToolboxTiles.ID_FLOAT_BALL, R.id.toolbox_content_float_ball,
                        R.id.btnFloatBall, false),
                new Binding(ToolboxTiles.ID_DOCK_OVERLAY, R.id.btnDockOverlay,
                        R.id.btnDockOverlay, false),
                new Binding(ToolboxTiles.ID_SCENES, R.id.btnScenes,
                        R.id.btnScenes, false),
                new Binding(ToolboxTiles.ID_AMBIENT_LIGHT, R.id.btnAmbientLight,
                        R.id.btnAmbientLight, false),
        };
    }

    /**
     * 一块磁贴的装配对照：内容源视图 id + 确认动作落到哪个视图 id + 是否保留深色面板。
     *
     * <p>包私有而非 private：只为了让同包单测能读到 {@link #contentId()} / {@link #actionId()}，
     * 核对「对照表里两边资源 id 都有效、纯入口与内容型两类都存在」。构造器保持包私有、
     * 未对外开放，生产代码之外不会有人构造对照项。
     */
    static final class Binding {

        private final String tileId;
        private final int contentId;
        private final int actionId;

        /**
         * {@code true} = 内容区里嵌着业务代码运行期上色的控件（含在线绿 / 失败橙 / 告警红），
         * 本轮不迁那层颜色，日间档继续垫深色面板；{@code false} = 文字色已迁进日夜色板，
         * 或内容只是一个深底按钮，面板撤掉。
         */
        private final boolean keepsPanel;

        Binding(String tileId, int contentId, int actionId, boolean keepsPanel) {
            this.tileId = tileId;
            this.contentId = contentId;
            this.actionId = actionId;
            this.keepsPanel = keepsPanel;
        }

        /** 内容源视图 id（{@code 0} = 该磁贴没登记内容源）。 */
        int contentId() {
            return contentId;
        }

        /** 确认动作落到的视图 id（{@code 0} = 没登记动作）。 */
        int actionId() {
            return actionId;
        }
    }
}
