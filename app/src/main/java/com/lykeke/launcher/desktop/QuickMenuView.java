package com.lykeke.launcher.desktop;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.motion.OverlayRevealMotion;
import com.lykeke.launcher.navi.NaviCommand;

import java.util.ArrayList;
import java.util.List;

/**
 * 桌面快捷菜单（ui 层）：半透明遮罩 + 居中卡片，4 行单列 + 4 个导航快捷入口（2×2）。
 *
 * <p>只留桌面功能入口：不再做切模式行（边缘滑切已有）与
 * 磁贴显隐行（编辑布局里已能隐藏），只留桌面功能入口——应用抽屉 / 编辑布局 /
 * 导航重排 / 底栏应用 / 桌面快捷方式 / 设置。所有动作经 {@link OnQuickMenuListener} 交给
 * {@link LauncherActivity} 执行；本类不碰 {@link LauncherManager}，不落盘、不读存储。</p>
 *
 * <p>导航快捷（回家 / 去公司 / 停止导航 / 导航静音）是另一组出口：本类只把点击翻成
 * {@link NaviCommand} 交给 {@link OnNaviAction}，<b>不判能力、不认识 Commander、
 * 不拼 action 字符串</b>。能力门与下发由 {@code NaviQuickHost} 负责；不支持时整组
 * {@code GONE}（{@link #setNaviEnabled(boolean)}），不出现死按钮。</p>
 *
 * <p>面板底色按日夜切（日间 bg_card_light_selector / 夜间 bg_card_night_selector），
 * 由宿主在日夜切换时调 {@link #setDayNightMode(int)} 推下来；遮罩与点击关菜单在本类内部。</p>
 *
 * <p><b>无触摸屏</b>：每行 focusable，方向键在行间与两列间遍历，显示时焦点落首行。</p>
 */
public class QuickMenuView extends FrameLayout {

    /** 菜单动作出口，全部由宿主实现（落盘 / 跳转都在宿主）。 */
    public interface OnQuickMenuListener {
        /** 应用抽屉。 */
        void onAppDrawerPicked();

        /** 进入桌面布局编辑态（磁贴排序与显隐）。 */
        void onDesignPicked();

        /** 进入导航栏槽位重排模式（无触摸屏时这是唯一入口）。 */
        void onNavReorderPicked();

        void onDockDesignPicked();

        /**
         *
         * <p>与 {@link #onDockDesignPicked()} 的区别：那个进「内联编辑」，焦点落在底栏上
         * 盲按方向键，屏幕上只有一行提示；本法打开一个真弹层——四个格子列出来、
         * 选中哪格改哪格。两者共用同一份槽位事务，不会「对话框里改了、底栏没跟上」。
         */
        void onDockReorderPicked();

        /** 选择底栏应用槽位（打开应用选择弹层）。 */
        void onDockAppsPicked();

        /** 选择桌面快捷方式（复用同一个应用选择弹层，换清单来源与上限）。 */
        void onShortcutsPicked();

        void onWidgetsPicked();

        void onRecentTasksPicked();

        /** 系统设置入口。 */
        void onSettingsPicked();

        void onDayNightPicked();

        void onCloudSettingsPicked();

        /**
         *
         * <p>为什么挂在菜单里而不是底栏：底栏音量格的单击已是「媒体流静音开关」，
         * 长按又被重排拖拽占着；菜单可以 MENU 键一键唤出、方向键全程可达，
         * 无触摸屏也走得通，且零新增槽位 token。
         */
        void onVolumePicked();

        void onUsageGuidePicked();
    }

    /** 导航快捷动作出口：只有能力门已过时才接得上。 */
    public interface OnNaviAction {
        /** 用户选了某个导航动作。 */
        void onNaviAction(NaviCommand command);
    }

    /** 与 {@link NaviCommand} 逐项对应的文案资源，顺序即界面顺序（回家 / 去公司 / 停止 / 静音）。 */
    private static final int[] NAVI_LABELS = {
            R.string.quick_menu_navi_home,
            R.string.quick_menu_navi_company,
            R.string.quick_menu_navi_stop,
            R.string.quick_menu_navi_mute,
    };

    /** 与 {@link NaviCommand} 逐项对应的布局行 id，顺序同上（2×2 网格从左到右、从上到下）。 */
    private static final int[] NAVI_ROW_IDS = {
            R.id.qm_row_navi_home,
            R.id.qm_row_navi_company,
            R.id.qm_row_navi_stop,
            R.id.qm_row_navi_mute,
    };

    private View panel;
    private MaxHeightScrollView scroll;
    /** 入口清单的根容器：焦点封口要按它的子项顺序接链。 */
    private LinearLayout scrollContent;
    private LinearLayout naviGroup;
    private View scrim;
    private TextView rowDrawer;
    private TextView rowDesign;
    private TextView rowNavReorder;
    private TextView rowDockDesign;
    private TextView rowDockApps;
    private TextView rowDockReorder;
    private TextView rowShortcuts;
    private TextView rowWidgets;
    private TextView rowRecent;
    private TextView rowSettings;
    private TextView rowDayNight;
    private TextView rowCloud;
    private TextView rowVolume;
    private TextView rowGuide;

    /** 按 {@link NaviCommand#ordinal()} 排的 4 个入口行。 */
    private final TextView[] naviRows = new TextView[NaviCommand.values().length];

    private OnQuickMenuListener listener;
    private OnNaviAction naviAction;
    private int currentDayNightMode = DayNightHelper.MODE_DAY;

    public QuickMenuView(Context context) {
        this(context, null);
    }

    public QuickMenuView(Context context, AttributeSet attrs) {
        super(context, attrs);
        inflate(context, R.layout.view_quick_menu, this);
        bindViews();
        bindRows();
        bindNaviRows();
        bindScrim();
        bindScrimToPanelLayout();
        sealFocusLoop();
        // 原来 onCreate 里 updateDayNightTheme() 先跑、initViews() 后跑，
        // 那次 quickMenu 还是 null，setDayNightMode 根本没执行——菜单第一次打开没有底色。
        applyDefaultBackground();
    }

    /**
     * 落一个「当前日夜档」的面板底色。
     *
     * <p>先按系统时钟算一次，不假设白天还是夜间；随后的 {@link #setDayNightMode(int)}
     * 会用广播来的真档覆盖。XML 里也写了夜间档做兜底，两层都在，漏一层也不会露白。
     */
    private void applyDefaultBackground() {
        setDayNightMode(DayNightHelper.resolveMode(DayNightHelper.MODE_UNSET));
    }

    private void bindViews() {
        panel = findViewById(R.id.qm_panel);
        scroll = (MaxHeightScrollView) findViewById(R.id.qm_scroll);
        if (scroll != null) {
            // 内容 13 行约 890dp，不夹住就会把面板撑出屏幕、把「设置」行顶到屏外。
            scroll.setMaxHeight(
                    getResources().getDimensionPixelSize(R.dimen.quick_menu_scroll_max_height));
        }
        if (panel instanceof MaxHeightLinearLayout) {
            // 面板整体也夹一道：屏幕比 346dp 矮时（1080×600 那档不算，但更小的屏会）
            // 不能让面板贴满整屏，否则上下两条常驻行会顶到系统栏。
            ((MaxHeightLinearLayout) panel).setMaxHeight(
                    getResources().getDimensionPixelSize(R.dimen.quick_menu_max_height));
        }
        View content = findViewById(R.id.qm_scroll_content);
        scrollContent = content instanceof LinearLayout ? (LinearLayout) content : null;
        naviGroup = (LinearLayout) findViewById(R.id.qm_navi_group);
        scrim = findViewById(R.id.qm_scrim);
        rowDrawer = (TextView) findViewById(R.id.qm_row_drawer);
        rowDesign = (TextView) findViewById(R.id.qm_row_design);
        rowNavReorder = (TextView) findViewById(R.id.qm_row_nav_reorder);
        rowDockDesign = (TextView) findViewById(R.id.qm_row_dock_design);
        rowDockApps = (TextView) findViewById(R.id.qm_row_dock_apps);
        rowDockReorder = (TextView) findViewById(R.id.qm_row_dock_reorder);
        rowShortcuts = (TextView) findViewById(R.id.qm_row_shortcuts);
        rowWidgets = (TextView) findViewById(R.id.qm_row_widgets);
        rowRecent = (TextView) findViewById(R.id.qm_row_recent);
        rowSettings = (TextView) findViewById(R.id.qm_row_settings);
        rowDayNight = (TextView) findViewById(R.id.qm_row_daynight);
        rowCloud = (TextView) findViewById(R.id.qm_row_cloud);
        rowVolume = (TextView) findViewById(R.id.qm_row_volume);
        rowGuide = (TextView) findViewById(R.id.qm_row_guide);
        for (int i = 0; i < naviRows.length; i++) {
            naviRows[i] = (TextView) findViewById(NAVI_ROW_IDS[i]);
        }
    }

    /**
     * 逐行绑监听：每行只报自己那一个动作。
     *
     * <p>拆成 {@link #bindPrimaryRows()} 与 {@link #bindExtraRows()} 两个方法只为行数门槛
     * （单函数 ≤50 行）；顺序仍是布局里的从上到下，读起来是一条直路。
     */
    private void bindRows() {
        bindCommonRows();
        bindPrimaryRows();
        bindExtraRows();
    }

    /**
     *
     * <p>为什么单独一组：它们与其余行不是同一类事——那几行是「改桌面长什么样」，
     * 这三行是「改整机偏好 / 看说明」。分组也让「这三项不在诊断页里」这件事在代码上看得见。
     */
    private void bindCommonRows() {
        bindRow(rowDayNight, new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onDayNightPicked();
                }
            }
        });
        bindRow(rowCloud, new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onCloudSettingsPicked();
                }
            }
        });
        bindRow(rowVolume, new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onVolumePicked();
                }
            }
        });
        bindRow(rowGuide, new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onUsageGuidePicked();
                }
            }
        });
    }

    /** 上半组：应用抽屉 / 编辑布局 / 导航重排。 */
    private void bindPrimaryRows() {
        bindRow(rowDrawer, new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onAppDrawerPicked();
                }
            }
        });
        bindRow(rowDesign, new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onDesignPicked();
                }
            }
        });
        bindRow(rowNavReorder, new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onNavReorderPicked();
                }
            }
        });
        bindRow(rowDockDesign, new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onDockDesignPicked();
                }
            }
        });
    }

    /** 下半组：底栏应用 / 底栏格子重排 / 桌面快捷方式 / 最近任务 / 设置。 */
    private void bindExtraRows() {
        bindRow(rowDockApps, new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onDockAppsPicked();
                }
            }
        });
        bindRow(rowDockReorder, new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onDockReorderPicked();
                }
            }
        });
        bindRow(rowShortcuts, new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onShortcutsPicked();
                }
            }
        });
        bindRow(rowWidgets, new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onWidgetsPicked();
                }
            }
        });
        bindRow(rowRecent, new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onRecentTasksPicked();
                }
            }
        });
        bindRow(rowSettings, new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onSettingsPicked();
                }
            }
        });
    }

    /**
     * 按 {@link NaviCommand} 的顺序逐行绑文案与监听：第 i 行只显示、只报第 i 个动作。
     *
     * <p>顺序与数量只在 {@link NaviCommand} 写一处，本方法按 ordinal 遍历，
     * 不硬编码「回家 / 去公司 / …」的顺序，避免两处清单错位。文案也从
     * {@link #NAVI_LABELS} 推下来，布局里不再写死文字（单一真相）。
     */
    private void bindNaviRows() {
        final NaviCommand[] commands = NaviCommand.values();
        for (int i = 0; i < naviRows.length; i++) {
            final NaviCommand command = commands[i];
            naviRows[i].setText(NAVI_LABELS[i]);
            bindRow(naviRows[i], new OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (naviAction != null) {
                        naviAction.onNaviAction(command);
                    }
                }
            });
        }
    }

    /** 遮罩点击关菜单。 */
    private void bindScrim() {
        if (scrim != null) {
            scrim.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    hide();
                }
            });
        }
    }

    /**
     *
     * <p><b>改前</b>：{@code qm_scrim} 在布局里是 {@code match_parent} ×
     * {@code match_parent}，<b>铺满整屏</b>，70% 黑把整块桌面都压暗了
     * （实测：同一块桌面区域，开菜单前均值 rgb(51,34,48) → 开菜单后 rgb(16,9,15)，
     * 整屏压掉约 2/3 亮度）。这与 §12A.6「遮罩缩到页面那么大，只压背后那一层；
     * 页面以外的桌面原样透出」**不符**。
     *
     * <p><b>改后</b>：遮罩与面板<b>同尺寸同位置</b>——
     * 只压面板背后那一块壁纸，桌面其余部分原样透出。
     * 面板本身是「规范底 + 玻璃」（{@link com.lykeke.launcher.ui.PagePanelStyle#
     * 所以面板里的字<b>不靠遮罩</b>才读得清——遮罩只负责把面板「托起来」。
     *
     * <p><b>为什么遮罩仍然要留</b>：遮罩的作用不是「压暗整屏」，
     * 而是「交代面板背后还有东西」；缩到面板那么大之后它只压住面板那块壁纸。
     *
     * <p><b>点击关菜单怎么办</b>：遮罩缩到面板那么大以后，
     * <b>面板以外点不到遮罩</b>了——但面板<b>自己</b>是包在
     * {@code qm_root}（{@code match_parent}）里的，根节点可以接点击。
     * 所以这里把「点空白处关菜单」接到 {@code qm_root} 上，
     * 遮罩本身改成不可点（它被面板盖住，点不到）。
     *
     * <p><b>为什么不在布局里改尺寸</b>：面板的尺寸是<b>运行期</b>算出来的
     * （宽度固定 320dp、高度随内容自适应、上限 {@code quick_menu_max_height}），
     * XML 里写不出「与面板同尺寸」。只能在布局回来之后按面板的实际矩形摆。
     */
    private void layoutScrimToPanel() {
        if (scrim == null || panel == null) {
            return;
        }
        int panelWidth = panel.getWidth();
        int panelHeight = panel.getHeight();
        if (panelWidth <= 0 || panelHeight <= 0) {
            // 面板还没量出尺寸（首次打开前）：先按布局里的声明摆，
            // 布局回来后由 onLayoutChanged 补一次。
            applyScrimBounds(0, 0);
            return;
        }
        applyScrimBounds(panelWidth, panelHeight);
    }

    /**
     * 按面板的尺寸与位置摆遮罩。
     *
     * @param width  面板宽（px）
     * @param height 面板高（px）
     */
    private void applyScrimBounds(int width, int height) {
        if (scrim == null || panel == null) {
            return;
        }
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(width, height);
        params.gravity = android.view.Gravity.CENTER;
        scrim.setLayoutParams(params);
        android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
        shape.setColor(getResources().getColor(R.color.sg_scrim_night));
        shape.setCornerRadius(getResources().getDimension(R.dimen.card_radius));
        scrim.setBackground(shape);
        scrim.setClickable(false);
        scrim.setFocusable(false);
    }

    /**
     * 面板布局回来后把遮罩摆到与它同尺寸同位置。
     *
     * <p><b>为什么挂在布局回调上</b>：面板高度是<b>内容自适应</b>的
     * （入口清单多一行少一行，高度就差一截），
     * 构造期拿不到最终高度——只能在布局跑完之后按实际矩形摆。
     */
    private void bindScrimToPanelLayout() {
        if (panel == null) {
            return;
        }
        panel.addOnLayoutChangeListener(new OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                layoutScrimToPanel();
            }
        });
        // 点空白处关菜单：根节点（qm_root）铺满整屏，面板以外的点击都落在它身上。
        setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                hide();
            }
        });
        setClickable(true);
    }

    private void bindRow(TextView row, OnClickListener l) {
        row.setOnClickListener(l);
    }

    /**
     *
     * <p><b>为什么必须显式封口</b>：菜单是最后一个盖在桌面上的浮层，但它<b>不是</b>
     * 独立的焦点域。方向键走到链尾之后，焦点搜索会退回几何最近邻，而那可能是桌面上的
     * 控件——实测把焦点交给了右上角返回钮（{@code view_back_button}）与一块无 id 的
     * {@code FrameLayout}。菜单还开着、焦点已经不在菜单里，无触摸屏车机上这就是
     * 「方向键失灵」，而用户没有任何办法把焦点找回来。
     *
     * <p><b>链条怎么接</b>：清单里的可聚焦行按布局顺序串成一条竖链，
     * 入口是清单第一行、出口是底部常驻的「设置」行；清单末行的 DOWN 接到「设置」、
     * 「设置」的 UP 回到清单末行，两端各自封口（首行 UP 自指、设置行 DOWN 自指）。
     * 这样向下走到设置就停住，不会漏到桌面上。
     *
     * <p>为什么不复用 {@code ui/FocusChain}：那个工具按<b>屏幕几何</b>排序，
     * 而这里的内容在一个可滚动的清单里——滚动后「屏幕坐标」会变，接出来的链会随滚动
     * 位置漂移。菜单的行顺序就是布局顺序（一列直排，永远是自上而下），
     * 直接按 {@code getChildAt} 顺序接，滚动多少都不影响链条。
     */
    private void sealFocusLoop() {
        List<TextView> order = focusOrder();
        if (order.isEmpty()) {
            return;
        }
        for (int i = 0; i + 1 < order.size(); i++) {
            order.get(i).setNextFocusDownId(order.get(i + 1).getId());
            order.get(i + 1).setNextFocusUpId(order.get(i).getId());
        }
        TextView head = order.get(0);
        TextView tail = order.get(order.size() - 1);
        head.setNextFocusUpId(head.getId());
        tail.setNextFocusDownId(tail.getId());
        // 左右不出菜单：一列直排，LEFT / RIGHT 没有合适落点，几何搜索会跳到桌面控件。
        for (TextView row : order) {
            row.setNextFocusLeftId(row.getId());
            row.setNextFocusRightId(row.getId());
        }
        if (rowSettings != null && order.contains(rowSettings)) {
            rowSettings.setNextFocusDownId(rowSettings.getId());
        }
    }

    /**
     * 菜单里「方向键该走的行」，按自上而下的可见顺序。
     *
     * <p>清单内的行按 {@link #scrollContent} 的子项顺序收集（跳过 GONE 的导航组与分组标题），
     * 末尾补上常驻的「设置」行——它是面板上的最后一条，所以链条也在这里收口。
     *
     * <p>用子项顺序而不是 {@code FocusChain} 的几何排序，理由见 {@link #sealFocusLoop()}。
     */
    private List<TextView> focusOrder() {
        List<TextView> order = new ArrayList<TextView>();
        collectRows(scrollContent, order);
        if (rowSettings != null) {
            order.add(rowSettings);
        }
        return order;
    }

    /** 深度优先收集可聚焦的 {@link TextView} 行，按布局顺序；GONE 子树整棵跳过。 */
    private static void collectRows(View view, List<TextView> out) {
        if (!(view instanceof ViewGroup)) {
            return;
        }
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == null || child.getVisibility() != View.VISIBLE) {
                continue;
            }
            if (child instanceof TextView && child.isFocusable()) {
                out.add((TextView) child);
            } else {
                collectRows(child, out);
            }
        }
    }

    // ---------------- 宿主接口 ----------------

    public void setOnQuickMenuListener(OnQuickMenuListener listener) {
        this.listener = listener;
    }

    /**
     * 接导航快捷回调；传 null 即摘掉（能力门不过时 {@code NaviQuickHost} 会传 null）。
     *
     * <p>只存引用，不改可见性——显隐归 {@link #setNaviEnabled(boolean)} 管。
     */
    public void setOnNaviAction(OnNaviAction action) {
        this.naviAction = action;
    }

    /**
     * 导航快捷整组显隐。
     *
     * <p>false 时整组 {@code GONE}（不是置灰）：入口不可见、焦点遍历跳过，
     * 不会停在看不见的死按钮上。true 时恢复可见。
     */
    public void setNaviEnabled(boolean enabled) {
        if (naviGroup != null) {
            naviGroup.setVisibility(enabled ? View.VISIBLE : View.GONE);
            // 导航组进出会改变链条长度（多 4 格 / 少 4 格），焦点链要跟着重接，
            // 否则「最近任务 → 设置」这段会断在 GONE 的导航格上。
            sealFocusLoop();
        }
    }

    /**
     * 第 index 个导航入口的文案资源 id（顺序同 {@link NaviCommand}）。
     *
     * <p>纯函数，供单测锁住「枚举顺序 ↔ 界面文案」不错位；越界返回 0 由调用方忽略。
     */
    public static int naviLabelResOf(int index) {
        if (index < 0 || index >= NAVI_LABELS.length) {
            return 0;
        }
        return NAVI_LABELS[index];
    }

    /**
     * 显示菜单并把焦点落在首行（无触摸屏时方向键有落点）。
     *
     * <p>显隐走 {@link OverlayRevealMotion}：遮罩淡入、面板上浮 6dp；
     * 焦点在动画开始前就给到本层，1 帧内按方向键也有反应。
     *
     * 菜单加了常用设置组之后，落点仍钉在<b>面板里的第一行</b>——
     * 从上面开始往下走，比从中间某行开始更符合「打开菜单先看有什么」的直觉。
     *
     * 「最近任务」），再次打开若还停在那个位置，用户第一眼看到的是半截清单，
     * 而焦点却落在首行——落点在屏幕外，按 DOWN 反而往下走，看着像「卡住了」。
     * 滚回顶部后落点必然可见。
     */
    public void show() {
        if (scroll != null) {
            scroll.scrollTo(0, 0);
        }
        // 每次打开都摆一次：面板高度随入口清单那一列的行数变
        // （清单里多一行 / 少一行，导航快捷那一组显不显），摆一次最保险。
        layoutScrimToPanel();
        setDayNightMode(currentDayNightMode);
        OverlayRevealMotion.reveal(this, scrim, panel);
        if (rowDayNight != null) {
            rowDayNight.requestFocus();
        } else if (rowDrawer != null) {
            rowDrawer.requestFocus();
        }
    }

    /**
     * 收起菜单：面板等动画结束后才置 GONE，不留半透明遮罩。
     *
     * （遮罩的 OnClickListener 就在本类里），宿主 {@code LauncherActivity} 完全不知情，
     * 于是它那句「按层清单刷新右上角返回钮」不会被调用，返回钮就留在了屏上。
     * 修法不是让宿主去猜，而是收起这种「本类自己发起的状态变化」必须回报给宿主。
     */
    public void hide() {
        OverlayRevealMotion.conceal(this, scrim, panel, new Runnable() {
            @Override
            public void run() {
                if (hideListener != null) {
                    hideListener.run();
                }
            }
        });
    }

    /**
     *
     * <p>只在「真的收起了」之后回调一次——{@link OverlayRevealMotion} 会等动画结束再跑回调，
     * 此刻 {@link #isShowing()} 已经是 false，读到的状态与界面一致。
     *
     * @param listener 回调；null 表示不关心
     */
    public void setOnHideListener(Runnable listener) {
        this.hideListener = listener;
    }

    /** 收起完成回调，由 {@link #setOnHideListener} 注入。 */
    private Runnable hideListener;

    public boolean isShowing() {
        return getVisibility() == View.VISIBLE;
    }

    /**
     * 日夜切换：面板底色在日间浅色与夜间深色间切。
     *
     * （桌面磁贴的玻璃底，55% 不透明），压在菜单遮罩上时底下卡片的文字会与本菜单的
     * 行标题串在一起，读不清。菜单是<b>浮层面板</b>，该用与应用抽屉同一个
     * {@code bg_drawer_panel}（95% 不透明）。磁贴要透出壁纸才好看，浮层要压住底下才读得清。
     */
    public void setDayNightMode(int dayNightMode) {
        this.currentDayNightMode = dayNightMode;
        if (panel == null) {
            return;
        }
        boolean day = DayNightHelper.isDayMode(dayNightMode);
        int primary = com.lykeke.launcher.ui.SoftGlassScheme.color(getResources(),
                com.lykeke.launcher.ui.SoftGlassScheme.ROLE_TEXT_PRIMARY, day ? 0 : 1);
        int muted = com.lykeke.launcher.ui.SoftGlassScheme.color(getResources(),
                com.lykeke.launcher.ui.SoftGlassScheme.ROLE_TEXT_MUTED, day ? 0 : 1);
        applyTextColor(primary, muted);
        applyFocusBackground(day);
        com.lykeke.launcher.ui.LocalTextBackdrop.applyFrostedGlass(panel, !day, false, null);
    }

    /**
     *
     * <p>日间档 = {@code bg_item_selector}（焦点支：黑 20% 反向内侧底 + 纯黑 2dp 环）；
     * 夜间档 = {@code bg_item_selector_night}（黑 20% 反向内侧底 + 纯白 2dp 环）。
     *
     * <p><b>为什么按「可聚焦」筛而不是逐个字段改</b>：菜单有 20 多行，
     * 逐个字段改就是 20 多处重复；「可聚焦的行」这一条判据天然只命中行
     * （标题与分组标题都不可聚焦），遍历一次将来加一行也自动覆盖。
     *
     * @param day true 表示日间档
     */
    private void applyFocusBackground(boolean day) {
        if (panel == null) {
            return;
        }
        int res = day ? R.drawable.bg_item_selector : R.drawable.bg_item_selector_night;
        applyRowBackground(panel, res);
    }

    /** 递归刷行底：只碰可聚焦的行（标题与分组标题不可聚焦，自动跳过）。 */
    private static void applyRowBackground(android.view.View view, int res) {
        if (view instanceof android.widget.TextView && view.isFocusable()) {
            view.setBackgroundResource(res);
        }
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyRowBackground(group.getChildAt(i), res);
            }
        }
    }

    /**
     * 把面板里所有文字颜色刷一遍。
     *
     * <p><b>为什么遍历整棵视图树而不是逐个字段 setTextColor</b>：菜单有 20 多个行，
     * 逐个写就是 20 多处会走样的重复代码；将来加一行忘了刷，又是一个「日间看不见」。
     * 遍历一次把所有 TextView 按「分组标题 / 其余」两档刷掉，新加的行自动覆盖。
     *
     * @param primary 主文字色（行标题）
     * @param muted   弱文字色（分组标题）
     */
    private void applyTextColor(int primary, int muted) {
        if (panel == null) {
            return;
        }
        applyTextColor(panel, primary, muted);
    }

    /** 递归刷色；分组标题（id 以 qm_group_ 开头的那些）用弱文字档。 */
    private void applyTextColor(android.view.View view, int primary, int muted) {
        if (view instanceof TextView) {
            boolean isGroupTitle = view.getId() == R.id.qm_group_common
                    || view.getId() == R.id.qm_group_desktop;
            ((TextView) view).setTextColor(isGroupTitle ? muted : primary);
        }
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyTextColor(group.getChildAt(i), primary, muted);
            }
        }
    }
}
