package com.lykeke.launcher.task;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.desktop.AppItem;
import com.lykeke.launcher.desktop.LauncherManager;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.ui.FocusChain;
import com.lykeke.launcher.ui.FrostedPageChrome;
import com.lykeke.launcher.ui.PageGlassBinder;
import com.lykeke.launcher.ui.PageNightMode;

import java.util.ArrayList;
import java.util.List;

/**
 * 定时任务编辑器页（UI 层，P7，对应 ARCHITECTURE.md 3.4 节）。
 *
 * <p>把 {@code page_task_editor.xml} 接到 {@link TaskScheduler}：
 * 任务类型（打开应用 / 热点开关 / 日夜切换 / 打开网址）+ 动作 + 延迟秒数（SeekBar 0~60）
 * + 目标应用网格（来自 {@link LauncherManager}，全工程唯一一处扫盘实现，不重复写）
 * + 保存 / 删除。保存即落盘——{@link TaskScheduler#save} 内部 commit() 同步写闪存，
 * 并立即挂上闹钟，熄火断电不丢任务。
 *
 * <p>三种任务各有各的 id 前缀（{@code task-} / {@code hotspot-} / {@code daynight-}），
 * 同一个目标只留一条任务，再保存是更新而不是新增。
 * 已保存任务列在顶部，点一条就把类型、动作、延迟与应用回填进编辑区。
 *
 * <p>分层红线：本页不碰 SharedPreferences、不碰 AlarmManager、不碰 WifiManager，
 * 全部走 domain 编排；热点是否可用只问 {@link ICapabilityGate}，本页不判 SDK_INT。
 */
public class TaskEditorView extends LinearLayout {

    /** 进页默认延迟秒数：车机起来后应用通常需要几秒准备好。 */
    private static final int DEFAULT_DELAY = 10;

    private final TaskScheduler scheduler;
    private final ICapabilityGate gate;

    private SeekBar delayBar;
    private TextView delayValue;
    private GridView appGrid;
    private View emptyHint;
    private LinearLayout taskListBox;
    private View taskListScroll;
    private View actionBox;
    private View urlBox;
    private EditText urlInput;
    private Button typeLaunch;
    private Button typeHotspot;
    private Button typeDayNight;
    private Button typeOpenUrl;
    private Button actionOn;
    private Button actionOff;
    private Button triggerTimer;
    private Button triggerBoot;
    private TextView triggerHint;
    /**
     *
     * <p>原来布局根写死 {@code @color/bg}（100% 不透明深黑），玻璃出不来——
     * 并且跟着日夜档重铺（用户切时段时这一页还开着）。
     */
    private PageGlassBinder glass;

    private final List<AppItem> apps = new ArrayList<AppItem>();
    private final TaskAppAdapter adapter = new TaskAppAdapter(getContext(), apps, this::selectApp);

    private int delaySeconds = DEFAULT_DELAY;
    private int taskType = ScheduledTask.TYPE_LAUNCH_APP;
    private int taskAction = ScheduledTask.ACTION_OFF;
    private int taskTrigger = TaskTrigger.TRIGGER_TIMER;
    /** 上一次 {@link #buildTask()} 拒绝的原因（已本地化的人话）；成功时为 null。 */
    private String lastRejectMessage;

    public TaskEditorView(Context context, View.OnClickListener onClose) {
        super(context);
        setOrientation(VERTICAL);
        LayoutInflater.from(context).inflate(R.layout.page_task_editor, this, true);
        scheduler = TaskScheduler.getInstance(context);
        gate = CapabilityGate.getInstance();
        collectViews();
        bindClose(onClose);
        bindDelay();
        bindTypes();
        bindTriggers();
        bindActions();
        loadApps();
        refreshTaskList();
        bindFocusChain();
        glass = new PageGlassBinder(this, R.id.task_editor_root)
                .withFrostedGlass()
                .withAfterApply(new Runnable() {
                    @Override
                    public void run() {
                        applyChromeTheme();
                    }
                });
        glass.bind();
    }

    private void applyChromeTheme() {
        boolean night = PageNightMode.isNight();
        FrostedPageChrome.refreshFrostedTree(this, night);
        View[] sections = {
                taskListScroll,
                typeLaunch == null ? null : (View) typeLaunch.getParent(),
                urlBox,
                triggerTimer == null ? null : (View) triggerTimer.getParent(),
                delayBar == null ? null : (View) delayBar.getParent(),
                appGrid == null ? null : (View) appGrid.getParent()
        };
        for (View section : sections) {
            FrostedPageChrome.applySectionGlass(section, night);
        }
        FrostedPageChrome.styleGlassButtons(this, night,
                R.id.btn_task_editor_close, R.id.btn_task_delete);
        FrostedPageChrome.styleGlassButton(findViewById(R.id.btn_task_save), night, true);
        FrostedPageChrome.styleGlassInput(urlInput, night);
        refreshTypeButtons();
        refreshActionButtons();
        refreshTriggerButtons();
        if (taskListBox != null) {
            for (int i = 0; i < taskListBox.getChildCount(); i++) {
                FrostedPageChrome.styleGlassButton(taskListBox.getChildAt(i), night, false);
            }
        }
        adapter.notifyDataSetChanged();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (glass != null) {
            glass.unbind();
        }
        super.onDetachedFromWindow();
    }

    /**
     * 接方向键链条：返回 → 已保存任务条 → 三个类型 chip → 动作 chip → 延迟滑条
     * → 目标应用每一格 → 保存 → 删除。
     *
     * <p><b>为什么必须接</b>：本页有四个滚动 / 列表容器（任务横条、GridView），
     * 会连着五次落在无 id 的死区，然后直接掉到「删除」并卡死，
     * 7 个可聚焦控件里 5 个（含保存）一步都走不到。
     *
     * <p>传整页根（{@code this}）：链要跨过两个滚动容器与底部两个按钮。
     * 目标应用磁贴是 GridView 的 item，由 {@code link} 收进同一条链——本页不靠
     * GridView 自己的内部导航，因为它在老系统上会吞掉方向键（见 {@link #collectViews}）。
     *
     * <p>内容会变（应用清单异步加载、任务条增删），所以在这两处之后各重建一次。
     *
     * <p><b>为什么要 post 到布局之后</b>：目标应用是 {@code GridView} 的 item，
     * {@code notifyDataSetChanged()} 只是标脏，子 View 要等下一趟布局才建出来。
     * 当场接链时 {@code getChildCount()} 还是 0，15 个磁贴一个都进不了链
     */
    private void bindFocusChain() {
        post(new Runnable() {
            @Override
            public void run() {
                FocusChain.link(TaskEditorView.this, findViewById(R.id.btn_task_editor_close), null);
            }
        });
    }

    private void collectViews() {
        delayBar = (SeekBar) findViewById(R.id.sb_task_delay);
        delayValue = (TextView) findViewById(R.id.tv_task_delay_value);
        appGrid = (GridView) findViewById(R.id.gv_task_targets);
        emptyHint = findViewById(R.id.tv_task_target_empty);
        taskListBox = (LinearLayout) findViewById(R.id.task_list_box);
        taskListScroll = findViewById(R.id.task_list_scroll);
        actionBox = findViewById(R.id.task_action_box);
        urlBox = findViewById(R.id.task_url_box);
        urlInput = (EditText) findViewById(R.id.et_task_url);
        typeLaunch = (Button) findViewById(R.id.btn_task_type_launch);
        typeHotspot = (Button) findViewById(R.id.btn_task_type_hotspot);
        typeDayNight = (Button) findViewById(R.id.btn_task_type_daynight);
        typeOpenUrl = (Button) findViewById(R.id.btn_task_type_open_url);
        actionOn = (Button) findViewById(R.id.btn_task_action_on);
        actionOff = (Button) findViewById(R.id.btn_task_action_off);
        triggerTimer = (Button) findViewById(R.id.btn_task_trigger_timer);
        triggerBoot = (Button) findViewById(R.id.btn_task_trigger_boot);
        triggerHint = (TextView) findViewById(R.id.tv_task_trigger_hint);
        appGrid.setAdapter(adapter);
        // 点击挂在 item 视图自身（与壁纸页 / 抽屉页同一套路）：item 根带 focusable="true"
        // 供无屏车机 DPAD 走焦点，GridView 的 OnItemClickListener 在 AbsListView.onTouchUp 里
        // 会被 hasFocusable() 检查整块跳过，老系统（含 API 19）上永远收不到回调。
        // GridView 自身必须不可获焦（XML 声明无效：AbsListView 构造器里的
        // setFocusableInTouchMode(true) 会覆盖它，所以只能在代码里、且在 setAdapter 之后设置），
        // 否则它会抢走焦点并吞掉 DPAD 导航，焦点框和 CENTER 选中都落不到磁贴上。
        appGrid.setFocusable(false);
    }

    /** 页面自带返回按钮；没有外部关闭回调时收掉它，避免出现一个没用的按钮。 */
    private void bindClose(View.OnClickListener onClose) {
        View close = findViewById(R.id.btn_task_editor_close);
        if (onClose == null) {
            close.setVisibility(GONE);
            return;
        }
        close.setOnClickListener(onClose);
    }

    private void bindDelay() {
        delayBar.setProgress(delaySeconds);
        showDelay(delaySeconds);
        delayBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser) {
                    delaySeconds = ScheduledTask.clampDelay(progress);
                    showDelay(delaySeconds);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
            }
        });
    }

    private void showDelay(int seconds) {
        delayValue.setText(getContext().getString(R.string.task_delay_value, seconds));
    }

    /**
     * 任务类型 chip：选中态换背景，并决定目标应用区 / 动作区是否可见。
     *
     * <p>热点 chip 是否可点只问 {@link ICapabilityGate#FEATURE_HOTSPOT_TETHER}——
     * 本页不出现 {@code Build.VERSION.SDK_INT}。不支持时置灰 + 点击给提示，
     * 入口本身保留（架构 0.2 节：不允许隐藏功能）。
     */
    private void bindTypes() {
        typeLaunch.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                selectType(ScheduledTask.TYPE_LAUNCH_APP);
            }
        });
        typeHotspot.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!gate.can(ICapabilityGate.FEATURE_HOTSPOT_TETHER)) {
                    toast(gate.reasonOf(ICapabilityGate.FEATURE_HOTSPOT_TETHER));
                    return;
                }
                selectType(ScheduledTask.TYPE_TOGGLE_HOTSPOT);
            }
        });
        typeDayNight.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                selectType(ScheduledTask.TYPE_DAYNIGHT_SWITCH);
            }
        });
        typeOpenUrl.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                selectType(ScheduledTask.TYPE_OPEN_URL);
            }
        });
        actionOn.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                selectAction(ScheduledTask.ACTION_ON);
            }
        });
        actionOff.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                selectAction(ScheduledTask.ACTION_OFF);
            }
        });
        selectType(ScheduledTask.TYPE_LAUNCH_APP);
    }

    /**
     * 切类型：动作区只在热点 / 日夜任务下显示；目标应用区只在启动应用下显示；
     * 网址区只在打开网址下显示。三块互斥且都由 {@link #syncTypeVisibility} 一处决定。
     */
    private void selectType(int type) {
        taskType = ScheduledTask.normalizeType(type);
        taskAction = taskType == ScheduledTask.TYPE_LAUNCH_APP
                ? ScheduledTask.ACTION_OFF : ScheduledTask.ACTION_ON;
        syncTypeVisibility();
        refreshTypeButtons();
        refreshActionButtons();
    }

    /**
     * 按当前类型定三块的显隐。
     *
     * <p>抽出来是因为「切类型」与「点已保存任务回填」两条路都要重算同一份规则，
     */
    private void syncTypeVisibility() {
        boolean launch = taskType == ScheduledTask.TYPE_LAUNCH_APP;
        boolean url = taskType == ScheduledTask.TYPE_OPEN_URL;
        actionBox.setVisibility(launch || url ? GONE : VISIBLE);
        urlBox.setVisibility(url ? VISIBLE : GONE);
        appGrid.setVisibility(launch ? VISIBLE : GONE);
        emptyHint.setVisibility(launch && apps.isEmpty() ? VISIBLE : GONE);
    }

    private void selectAction(int action) {
        taskAction = action;
        refreshActionButtons();
    }


    /**
     * 触发时机两片：定时（出厂）/ 开机后。
     *
     * <p><b>为什么是一行 chip 而不是再加一种任务类型</b>：任务类型表达「到点什么」，
     * 触发时机表达「什么时候算到点」，两者正交——按「时机 × 类型」建类型就是 4×4=16 种
     * （见 {@link TaskTrigger} 的类注释）。抽出时机之后类型还是四种、执行器一行没改。
     *
     * <p><b>开机后档下延时滑块照旧有效</b>：复用同一个 {@code delaySeconds}，
     * 语义是「开机后等几秒」（{@code BOOT_COMPLETED} 窗口只有十秒，所以是挂成闹钟再执行）。
     * 因此本类不禁用滑条、不改滑条读数——两档共用一个数，用户不用记两套。
     */
    private void bindTriggers() {
        triggerTimer.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                selectTrigger(TaskTrigger.TRIGGER_TIMER);
            }
        });
        triggerBoot.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                selectTrigger(TaskTrigger.TRIGGER_BOOT);
            }
        });
        refreshTriggerButtons();
    }

    /**
     * 切触发时机：只改本地选择 + 重绘两片与提示，<b>不立刻落盘</b>。
     *
     * <p>落盘时机与任务类型 / 延迟一致：点「保存」时一次写进
     * {@link TaskScheduler#setTrigger(String, int)}，中途反复切不写闪存
     * （车机闪存有寿命，且用户可能切回来）。
     */
    private void selectTrigger(int trigger) {
        taskTrigger = TaskTrigger.normalize(trigger);
        refreshTriggerButtons();
    }

    /** 两片的选中态与提示语（唯一的刷新入口）。 */
    private void refreshTriggerButtons() {
        styleChip(triggerTimer, taskTrigger == TaskTrigger.TRIGGER_TIMER);
        styleChip(triggerBoot, taskTrigger == TaskTrigger.TRIGGER_BOOT);
        triggerHint.setText(taskTrigger == TaskTrigger.TRIGGER_BOOT
                ? R.string.task_trigger_boot_hint : R.string.task_trigger_timer_hint);
    }

    /** 选中的类型用主色背景，未选中用普通输入框背景，焦点态另有一层描边。 */
    private void refreshTypeButtons() {
        styleChip(typeLaunch, taskType == ScheduledTask.TYPE_LAUNCH_APP);
        styleChip(typeHotspot, taskType == ScheduledTask.TYPE_TOGGLE_HOTSPOT);
        styleChip(typeDayNight, taskType == ScheduledTask.TYPE_DAYNIGHT_SWITCH);
        styleChip(typeOpenUrl, taskType == ScheduledTask.TYPE_OPEN_URL);
        // 不支持的热点入口置灰，但仍可获焦——用户点了会看到原因
        typeHotspot.setEnabled(gate.can(ICapabilityGate.FEATURE_HOTSPOT_TETHER));
    }

    private void refreshActionButtons() {
        styleChip(actionOn, taskAction == ScheduledTask.ACTION_ON);
        styleChip(actionOff, taskAction == ScheduledTask.ACTION_OFF);
        boolean night = taskType == ScheduledTask.TYPE_DAYNIGHT_SWITCH;
        actionOn.setText(night ? R.string.task_daynight_night : R.string.task_hotspot_on);
        actionOff.setText(night ? R.string.task_daynight_day : R.string.task_hotspot_off);
    }

    private void styleChip(Button chip, boolean selected) {
        FrostedPageChrome.styleGlassButton(chip, PageNightMode.isNight(), selected);
    }

    private void bindActions() {
        findViewById(R.id.btn_task_save).setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                saveTask();
            }
        });
        findViewById(R.id.btn_task_delete).setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                deleteTask();
            }
        });
    }

    /**
     * 按当前类型组装任务并保存；四种类型共用一条落盘 + 挂闹钟路径。
     *
     * <p><b>网址在编辑时就挡住</b>：{@link #buildTask} 返回 null 有两种原因（启动应用没选目标 /
     * 网址非法），靠 {@link #lastRejectReason} 区分，把「先选一个目标应用」与
     * 「网址不合法：只支持 http 与 https…」分别说清——用户看到「请先选应用」去改网址
     * 会完全摸不着头脑。
     */
    private void saveTask() {
        ScheduledTask task = buildTask();
        if (task == null) {
            if (lastRejectMessage == null) {
                toast(R.string.task_not_selected);
            } else {
                toast(lastRejectMessage);
            }
            return;
        }
        boolean ok = scheduler.save(getContext(), task);
        // 只在这个 id 上写一条映射；任务本身（9 段定长串）一个字没改。
        // 必须在 save 之后写：新任务的 id 是 save 里才定下来的（resolveUniqueId）。
        boolean triggerOk = ok && scheduler.setTrigger(task.getId(), taskTrigger);
        toast(!ok || !triggerOk ? getContext().getString(R.string.task_save_failed)
                : savedHint(task));
        refreshTaskList();
    }

    /**
     *
     * <p>两档用两句不同的话：写成「10 秒后执行」而实际是「每次开机后 10 秒执行」，
     * 用户重启之后发现任务没在 10 秒后跑，会认为任务坏了。档位不同，回执就得不同。
     */
    private String savedHint(ScheduledTask task) {
        if (taskTrigger == TaskTrigger.TRIGGER_BOOT) {
            return getContext().getString(R.string.task_saved_boot, task.displayLabel(),
                    delaySeconds);
        }
        return getContext().getString(R.string.task_saved_action, task.displayLabel(),
                delaySeconds);
    }

    /**
     * 组装当前编辑区对应的任务；没选目标应用或网址非法时返回 null 并记下原因。
     *
     * <p>热点 / 日夜 / 网址任务没有目标应用，用 {@link ScheduledTask#hotspot} /
     * {@link ScheduledTask#dayNight} / {@link ScheduledTask#openUrl} 三个工厂建，
     * id 由动作或网址派生，同一目标只留一条。
     */
    private ScheduledTask buildTask() {
        lastRejectMessage = null;
        if (taskType == ScheduledTask.TYPE_TOGGLE_HOTSPOT) {
            boolean on = taskAction == ScheduledTask.ACTION_ON;
            return ScheduledTask.hotspot(hotspotId(on), delaySeconds, on,
                    getContext().getString(on ? R.string.task_hotspot_on : R.string.task_hotspot_off));
        }
        if (taskType == ScheduledTask.TYPE_DAYNIGHT_SWITCH) {
            boolean night = taskAction == ScheduledTask.ACTION_ON;
            return ScheduledTask.dayNight(dayNightId(night), delaySeconds, night,
                    getContext().getString(night
                            ? R.string.task_daynight_night : R.string.task_daynight_day));
        }
        if (taskType == ScheduledTask.TYPE_OPEN_URL) {
            return buildUrlTask();
        }
        AppItem app = selectedApp();
        if (app == null) {
            return null;
        }
        return new ScheduledTask(taskId(app), delaySeconds,
                app.getPackageName(), app.getActivityName(), true, app.getLabel());
    }

    /** 网址任务：不合法时把 {@link UrlRules} 的人话原因塞进模板并返回 null。 */
    private ScheduledTask buildUrlTask() {
        String raw = urlInput.getText() == null ? "" : urlInput.getText().toString();
        int verdict = UrlRules.check(raw);
        if (verdict != UrlRules.OK) {
            lastRejectMessage = getContext().getString(R.string.task_url_invalid,
                    UrlRules.describe(verdict));
            return null;
        }
        String url = UrlRules.normalize(raw);
        return ScheduledTask.openUrl(urlId(url), delaySeconds, url, urlLabelOf(url));
    }

    /** 按当前编辑区删掉对应任务：启动应用按包名，热点 / 日夜按动作。 */
    private void deleteTask() {
        String id = currentTaskId();
        if (id == null) {
            toast(R.string.task_not_selected);
            return;
        }
        if (scheduler.remove(getContext(), id)) {
            toast(getContext().getString(R.string.task_deleted, id));
        }
        refreshTaskList();
    }

    /** 当前编辑区对应的任务 id；启动应用任务没选目标、网址非法时返回 null。 */
    private String currentTaskId() {
        if (taskType == ScheduledTask.TYPE_TOGGLE_HOTSPOT) {
            return hotspotId(taskAction == ScheduledTask.ACTION_ON);
        }
        if (taskType == ScheduledTask.TYPE_DAYNIGHT_SWITCH) {
            return dayNightId(taskAction == ScheduledTask.ACTION_ON);
        }
        if (taskType == ScheduledTask.TYPE_OPEN_URL) {
            String url = UrlRules.normalize(urlInput.getText() == null
                    ? "" : urlInput.getText().toString());
            return UrlRules.isAllowed(url) ? urlId(url) : null;
        }
        AppItem app = selectedApp();
        return app == null ? null : taskId(app);
    }

    /** 任务 id 由包名派生：同一个应用只留一条任务，再保存是更新。 */
    private static String taskId(AppItem app) {
        return "task-" + app.getPackageName();
    }

    /** 热点任务 id 由动作派生：开与关是两条独立任务，互不覆盖。 */
    private static String hotspotId(boolean on) {
        return "hotspot-" + (on ? "on" : "off");
    }

    /** 日夜任务 id 由动作派生：切夜间与切日间是两条独立任务。 */
    private static String dayNightId(boolean night) {
        return "daynight-" + (night ? "night" : "day");
    }

    /**
     * 网址任务 id 由主机名派生：同一站点只留一条任务，再保存是更新。
     *
     * <p>不用整条网址做 id：路径可以很长，且 id 会落盘进 {@code task_id} extra，
     * 用它当 id 等于把一次性令牌写进另一个键。主机名足够区分常用站点，
     * 真的需要同站两条任务时用户还能改标签区分（id 冲突由
     * {@link ScheduledTask#resolveUniqueId} 自动加后缀，不会互相覆盖）。
     */
    private static String urlId(String url) {
        String host = UrlRules.hostOf(url);
        return "url-" + (host.isEmpty() ? "site" : host);
    }

    /** 任务条上显示的网址名：主机名，取不到就退回整条网址的前一截。 */
    private String urlLabelOf(String url) {
        String host = UrlRules.hostOf(url);
        return host.isEmpty() ? url : host;
    }

    private AppItem selectedApp() {
        return adapter.getItem(adapter.selectedPosition());
    }

    /** 应用清单异步加载，回到主线程再刷网格。 */
    private void loadApps() {
        LauncherManager.getInstance(getContext())
                .loadInstalledApps(new LauncherManager.AppCallback() {
                    @Override
                    public void onLoaded(List<AppItem> loaded) {
                        apps.clear();
                        if (loaded != null) {
                            apps.addAll(loaded);
                        }
                        // 只有「打开应用」类型才需要目标网格；其它类型不显示空提示
                        boolean needApps = taskType == ScheduledTask.TYPE_LAUNCH_APP;
                        emptyHint.setVisibility(needApps && apps.isEmpty() ? VISIBLE : GONE);
                        adapter.notifyDataSetChanged();
                        bindFocusChain();
                    }
                });
    }

    /** 已保存任务列在顶部横排条；点一条把延迟与应用回填进编辑区。 */
    private void refreshTaskList() {
        taskListBox.removeAllViews();
        List<ScheduledTask> tasks = scheduler.getTasks();
        if (tasks.isEmpty()) {
            taskListScroll.setVisibility(GONE);
            bindFocusChain();
            return;
        }
        taskListScroll.setVisibility(VISIBLE);
        for (int i = 0; i < tasks.size(); i++) {
            taskListBox.addView(taskRow(tasks.get(i)));
        }
        bindFocusChain();
    }

    private View taskRow(final ScheduledTask task) {
        TextView row = new TextView(getContext());
        String delayText = getContext().getString(R.string.task_delay_value, task.getDelaySeconds());
        row.setText(taskTypeName(task) + " · " + task.displayLabel() + " · " + delayText);
        row.setTextColor(getResources().getColor(R.color.fg));
        row.setTextSize(14f);
        row.setSingleLine(true);
        int h = dp(8);
        int v = dp(6);
        row.setPadding(h, v, h, v);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        row.setLayoutParams(lp);
        FrostedPageChrome.styleGlassButton(row, PageNightMode.isNight(), false);
        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                applyTaskToEditor(task);
            }
        });
        return row;
    }

    /** 任务类型的人话名字，任务条上要先说清「这条是干什么的」。 */
    private String taskTypeName(ScheduledTask task) {
        if (task.getType() == ScheduledTask.TYPE_TOGGLE_HOTSPOT) {
            return getContext().getString(R.string.task_type_hotspot);
        }
        if (task.getType() == ScheduledTask.TYPE_DAYNIGHT_SWITCH) {
            return getContext().getString(R.string.task_type_daynight);
        }
        if (task.getType() == ScheduledTask.TYPE_OPEN_URL) {
            return getContext().getString(R.string.task_type_open_url);
        }
        return getContext().getString(R.string.task_type_launch);
    }

    /** 点已保存任务：把类型、动作、延迟、目标应用整条回填进编辑区。 */
    private void applyTaskToEditor(ScheduledTask task) {
        taskType = ScheduledTask.normalizeType(task.getType());
        taskAction = task.getAction();
        syncTypeVisibility();
        refreshTypeButtons();
        refreshActionButtons();

        if (taskType == ScheduledTask.TYPE_LAUNCH_APP) {
            adapter.select(adapter.indexOfPackage(task.getTargetPackage()));
        }
        if (taskType == ScheduledTask.TYPE_OPEN_URL) {
            urlInput.setText(task.getOpenUrl());
        }
        delaySeconds = ScheduledTask.clampDelay(task.getDelaySeconds());
        delayBar.setProgress(delaySeconds);
        showDelay(delaySeconds);
        // 什么都没改直接保存」把它悄悄改回定时档——用户丢配置却没有任何提示。
        taskTrigger = TaskTrigger.normalize(scheduler.triggerOf(task.getId()));
        refreshTriggerButtons();
        bindFocusChain();
    }

    private void toast(int resId) {
        Toast.makeText(getContext(), resId, Toast.LENGTH_SHORT).show();
    }

    private void toast(String text) {
        Toast.makeText(getContext(), text, Toast.LENGTH_SHORT).show();
    }

    private int dp(int value) {
        float density = getResources().getDisplayMetrics().density;
        return (int) (value * density + 0.5f);
    }

    private void selectApp(int position) {
        adapter.select(position);
    }
}
