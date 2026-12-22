package com.lykeke.launcher.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.FeatureAccess;
import com.lykeke.launcher.domain.IPlatformProbe;
import com.lykeke.launcher.domain.KeyCodeFormatter;
import com.lykeke.launcher.domain.PlatformProbes;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.keys.GlobalKeySettings;
import com.lykeke.launcher.keys.ICustomKeyManager;
import com.lykeke.launcher.keys.KeyActionCatalog;
import com.lykeke.launcher.keys.KeyGestureDispatcher;
import com.lykeke.launcher.keys.KeyGestureGate;
import com.lykeke.launcher.keys.KeyTriggerSettings;
import com.lykeke.launcher.log.AppLog;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>补的是哪一段断链</b>：{@code ICustomKeyManager} 的契约注释写着
 * 「{@code ACTION_MAX} 已定义动作上限，用于设置页下拉列表的边界校验」，
 * 但这个设置页从来没建过——{@code setKeyAction} 全工程零调用点。
 * 用户能在「方控诊断」里看见键码，却改不了任何一个键的动作，
 * 已落盘的映射表只能靠外部预置。本页把那个写口接上。
 *
 * <p><b>分层</b>：本页只碰 {@link ICustomKeyManager} 接口，<b>不</b> import
 * {@code storage} 包、不碰 {@code SharedPreferences}——落盘走
 * {@link ICustomKeyManager#setKeyAction(int, int)}（它内部 {@code commit()} 同步写盘，
 * 熄火断电不丢）。本页也没有第二份存储逻辑。
 *
 * <p><b>为什么是「选键 → 选动作」两段而不是每行一个下拉框</b>：目标车机可能没有触摸屏，
 * {@code Spinner} 的下拉在方向键下车机上各家表现不一（部分固件弹层抢不到焦点）。
 * 两段可聚焦按钮 + {@link FocusChain} 串链是本工程九个弹层页已经验证过的那一套。
 *
 * <p><b>假可用禁令</b>：动作清单由 {@link KeyActionCatalog#configurable} 给出，
 * 只含<b>此刻真能执行</b>的动作——判据是启动时算好的平台探测结果，不是一张写死的表。
 * 探测不通过的动作<b>不入可选清单，但会以「置灰 + 具体原因」的形式显示在下方</b>：
 * 不列出来也必须给理由，而且理由要具体到「查了什么、查到什么」。
 *
 * <p><b>日夜两档</b>：根底与字色走 {@link PagePanelStyle#applyPageInset(View, boolean)} +
 * {@link PageTextPalette}，段面板走 {@link PagePanelStyle#applySection}，一个色值都不新增。
 */
public class KeyMapPage extends LinearLayout {

    private static final String TAG = "KeyMapPage";

    /** 方控码值诊断的格式化器：键名解析与本页共用一处，不另写一套「键码怎么显示成人话」。 */
    private final KeyCodeFormatter formatter = new KeyCodeFormatter();

    private final ICustomKeyManager keyManager;
    private final KeyMapDraft draft;
    private final List<Integer> actionOptions;

    private final IPlatformProbe probe;

    private LinearLayout keyRows;
    private TextView keysEmpty;
    private LinearLayout actionRows;
    private LinearLayout unavailableRows;
    /** 置灰段的小标题：有置灰动作时才显示，否则整段收起。 */
    private TextView unavailableHint;
    private TextView statusText;

    private KeyMapUnavailableSection unavailableSection;

    private KeyMapTriggerSection trigger;

    /** 触发方式的落盘口（与映射表同一份存储），惰性建一次。 */
    private KeyTriggerSettings.Store triggerSettings;

    /** 上一次落盘失败时记下的说明，供单测断言「回读不一致有被记下来」。 */
    private String lastStatus = "";

    /**
     *
     * <p>可注入是为了让单测在没有 {@code SharedPreferences} 的 JVM 上也能验
     * 「点一下翻转、再点一下翻回来」；生产传 null 时走 {@link GlobalKeySettings#real}。
     */
    private GlobalKeySettings.Store globalSettings;

    /**
     * 生产构造。
     *
     * @param context    宿主 Context
     * @param keyManager 方控映射契约；读写都只经它
     * @param onClose    关闭回调；为 null 时页内「返回」隐藏，由弹层右上角兜底
     */
    public KeyMapPage(Context context, ICustomKeyManager keyManager, View.OnClickListener onClose) {
        this(context, keyManager, onClose, null);
    }

    /**
     *
     * <p>{@code probe} 由调用方从<b>启动时算好的那份</b>传来；传 null 时本页退到
     * {@link KeyActionCatalog#configurableFromCache} 读同一份进程缓存，
     * 因此两种入口拿到的都是「启动时探一次」的结果，不会在页面构造时重探一遍。
     *
     * @param context    宿主 Context
     * @param keyManager 方控映射契约；读写都只经它
     * @param onClose    关闭回调；为 null 时页内「返回」隐藏，由弹层右上角兜底
     * @param probe      平台探测结果；null 表示用进程缓存里的那一份
     */
    public KeyMapPage(Context context, ICustomKeyManager keyManager, View.OnClickListener onClose,
                      IPlatformProbe probe) {
        this(context, keyManager, onClose, probe, null);
    }

    /**
     *
     * @param context        宿主 Context
     * @param keyManager     方控映射契约；读写都只经它
     * @param onClose        关闭回调；为 null 时页内「返回」隐藏
     * @param probe          平台探测结果；null 表示用进程缓存里的那一份
     * @param globalSettings 全局方控开关读写口；null 表示走 {@link GlobalKeySettings#real}
     */
    public KeyMapPage(Context context, ICustomKeyManager keyManager, View.OnClickListener onClose,
                      IPlatformProbe probe, GlobalKeySettings.Store globalSettings) {
        super(context);
        setOrientation(VERTICAL);
        this.keyManager = keyManager;
        this.draft = new KeyMapDraft(keyManager);
        this.probe = probe;
        this.actionOptions = probe == null
                ? KeyActionCatalog.configurableFromCache(context)
                : KeyActionCatalog.configurable(probe);
        this.globalSettings = globalSettings;
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_key_map, this, true);
        }
        collectViews();
        applyPageStyle();
        bindClose(onClose);
        renderKeys();
        renderActions();
        renderUnavailable();
        bindGlobalSection();
        bindTriggerSection();
        renderStatus(R.string.key_map_status_ready);
        bindFocusChain();
    }


    private KeyMapGlobalSection globalSection;
    /**
     *
     * <p>改前这一页只调 {@code applyPageInset}——那一条铺的是不透明实底，
     * 壁纸一点都透不出来，玻璃的模糊底 / 折射 / 发丝边一样也没有，
     */
    private PageGlassBinder glass;

    /**
     * 铺整页玻璃（页根 + 布局根两层），并跟日夜档重铺。
     *
     * <p><b>为什么是 {@link PageGlassBinder} 而不是自己调 {@code PageGlassSurface}</b>：
     * 那一支自带「布局跑完再补刷一次模糊底」与「切档重铺」——
     * 构造期页根宽高是 0，模糊底恒为 null，只自己调一次的话
     */
    private void bindGlass() {
        if (glass == null) {
            glass = new PageGlassBinder(this, R.id.key_map_root)
                    .withFrostedGlass()
                    .withAfterApply(new Runnable() {
                        @Override
                        public void run() {
                            applyChrome(PageNightMode.isNight());
                        }
                    });
        }
        glass.bind();
    }

    /** 接上全局方控段：一段自带开关与状态行的单元。 */
    private void bindGlobalSection() {
        globalSection = new KeyMapGlobalSection(this, globalSettings);
        globalSection.bind();
    }

    /**
     * 翻转全局方控开关并落盘，然后就地反馈。
     *
     * <p>落盘失败时界面不变（{@link KeyMapGlobalSection#toggle()} 内部只在写成功后重画）。
     */
    void toggleGlobal() {
        boolean before = globalSection.enabled();
        boolean applied = globalSection.toggle();
        boolean now = globalSection.enabled();
        setStatusText(label(globalSection.lastToggleStatusRes(applied, now != before && now)));
    }

    /** 当前全局方控开关（单测读它，不依赖桩 View）。 */
    boolean globalEnabled() {
        return globalSection == null ? GlobalKeySettings.DEFAULT_ENABLED : globalSection.enabled();
    }

    // ---------------- 版面（唯一真相来源：PagePanelStyle） ----------------

    /**
     * 把本页刷成全屏页统一版面：页边距 + 两段面板。
     *
     * <p>圆角 / 内边距 / 段间距 / 半透明档全部来自 {@link PagePanelStyle}，
     * 本类一个数字都不写死。没有 Context（纯 JVM 单测）时整段是空操作。
     */
    private void applyPageStyle() {
        if (getContext() == null) {
            return;
        }
        boolean night = PageNightMode.isNight();
        PagePanelStyle.applyPageInset(this);
        PagePanelStyle.applySection(findViewById(R.id.key_map_section_global), night, true);
        PagePanelStyle.applySection(findViewById(R.id.key_map_section_keys), night, false);
        PagePanelStyle.applySection(findViewById(R.id.key_map_section_trigger), night, false);
        PagePanelStyle.applySection(findViewById(R.id.key_map_section_actions), night, false);
        bindGlass();
        applyChrome(night);
    }

    private void applyChrome(boolean night) {
        if (getContext() == null) {
            return;
        }
        FrostedPageChrome.applySectionsGlass(this, night,
                R.id.key_map_section_global,
                R.id.key_map_section_keys,
                R.id.key_map_section_trigger,
                R.id.key_map_section_actions);
        FrostedPageChrome.refreshFrostedTree(this, night);
        FrostedPageChrome.styleGlassButtons(this, night, R.id.btn_key_map_close);
        if (globalSection != null) {
            globalSection.applyStyle(night);
        }
        if (trigger != null) {
            trigger.applyStyle(night);
        }
        restyleRows(keyRows, night);
        restyleRows(actionRows, night);
    }

    private static void restyleRows(LinearLayout box, boolean night) {
        if (box == null) {
            return;
        }
        for (int i = 0; i < box.getChildCount(); i++) {
            View child = box.getChildAt(i);
            FrostedPageChrome.styleGlassButton(child, night, Boolean.TRUE.equals(child.getTag()));
        }
    }

    // ---------------- 已配置的键 ----------------

    /** 重建「已配置的键」列表：一列可聚焦按钮，确认键选中该键。 */
    private void renderKeys() {
        if (keyRows != null) {
            keyRows.removeAllViews();
        }
        boolean empty = draft.isEmpty();
        if (keysEmpty != null) {
            keysEmpty.setVisibility(empty ? VISIBLE : GONE);
        }
        if (keyRows == null) {
            return;
        }
        for (Integer code : draft.visibleKeys()) {
            keyRows.addView(keyRow(code.intValue()));
        }
    }

    /** 一行键：左键名、右当前动作；可获焦，方向键可达，确认键即选中。 */
    private Button keyRow(final int keyCode) {
        Button row = styledRow(keyCode == draft.selectedKey());
        row.setText(keyLine(keyCode));
        row.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                selectKey(keyCode);
            }
        });
        return row;
    }

    /**
     * 键行与动作行共用的那一套外观（一条规则只写一处）。
     *
     * <p>两块列表的每一行是同一件事：高 44dp 级行高、可聚焦、选中态换底换字色、
     * 带行间距。分开写两份的话，改一次行高要改两处，漏一处就出现「键行和动作行不一样齐」。
     *
     * @param current 是否当前选中项
     */
    private Button styledRow(boolean current) {
        Button row = new Button(getContext());
        row.setTag(Boolean.valueOf(current));
        FrostedPageChrome.styleGlassButton(row, PageNightMode.isNight(), current);
        row.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                dimension(R.dimen.text_card_body));
        row.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        row.setPadding(PagePanelStyle.panelPaddingPx(getResources()), 0,
                PagePanelStyle.panelPaddingPx(getResources()), 0);
        makeFocusVisible(row);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, PagePanelStyle.rowHeightPx(getResources()));
        lp.bottomMargin = PagePanelStyle.rowGapPx(getResources());
        row.setLayoutParams(lp);
        return row;
    }

    /**
     * 让一行既能用方向键聚焦、也能在触摸模式下被方向键重新聚焦。
     *
     * 原注释说「不设 {@code setFocusableInTouchMode} 的控件 {@code requestFocus} 一律返回
     * false，方向键会卡住不动」—— 前提成立，但这一行同时是<b>可点条目</b>
     * （{@link #keyRow} 挂了 setOnClickListener），带上 touchFocus 之后手指第一下
     * 只会抢焦点、performClick 被跳过（framework：{@code View.onTouchEvent} 的
     * focusTaken 分支），点一行键没反应。
     *
     * <p>「touch mode 下拿不到焦点」改用平台给的正解：落焦处调
     * {@link View#requestFocusFromTouch()}（先 {@code ensureTouchMode(false)} 再请求）。
     * 方向键本身也会让窗口退出 touch mode（{@code ViewRootImpl.checkForLeavingTouchModeAndConsume}），
     * 所以方控路径不受影响。
     */
    private void makeFocusVisible(Button row) {
        row.setFocusable(true);
    }

    /** 一行键的文案：{@code KEYCODE_MEDIA_NEXT（87）  →  下一曲}；未映射的标出来。 */
    String keyLine(int keyCode) {
        String name = formatter.displayName(keyCode);
        String action = actionLabel(draft.actionOf(keyCode));
        String text = label(R.string.key_map_key_line,
                name, Integer.valueOf(keyCode), action);
        return draft.isCleared(keyCode) ? text + label(R.string.key_map_unmapped_tag) : text;
    }

    /** 选中一个键：重画两段（动作段要跟着换选中项）。 */
    void selectKey(int keyCode) {
        if (!draft.select(keyCode)) {
            return;
        }
        renderKeys();
        renderActions();
        renderTrigger();
        renderStatus(R.string.key_map_status_ready);
    }


    /**
     * 触发方式段：一个键可以同时绑单击 / 双击 / 长按三档，各自一个可聚焦按钮。
     *
     * <p>读写口直接指向 {@link ICustomKeyManager} 的三个公开方法（不 import
     * {@code CustomKeyManager}）：本页仍只认接口，与既有分层口径一致。
     */
    private void bindTriggerSection() {
        trigger = new KeyMapTriggerSection(this, new KeyMapTriggerSection.Host() {
            @Override
            public int actionOf(int keyCode, KeyGestureGate.Event event) {
                return triggerActionOf(keyCode, event);
            }

            @Override
            public boolean setAction(int keyCode, KeyGestureGate.Event event, int actionId) {
                return setTriggerAction(keyCode, event, actionId);
            }

            @Override
            public boolean immediateSingle() {
                // 必须显式写 KeyMapPage.this.——匿名 Host 自己的 immediateSingle()
                return KeyMapPage.this.immediateSingle();
            }

            @Override
            public boolean setImmediateSingle(boolean on) {
                return writeImmediateSingle(on);
            }
        });
        trigger.bind();
        renderTrigger();
    }

    /**
     * 读某一档的动作。
     *
     * <p>单击读 {@link ICustomKeyManager#getKeyAction(int)}——那才是老存档的入口（含出厂默认）；
     * 双击 / 长按读 {@link KeyTriggerSettings.Store}，两者读的是同一份 {@code SharedPreferences}。
     */
    private int triggerActionOf(int keyCode, KeyGestureGate.Event event) {
        if (event == KeyGestureGate.Event.SINGLE) {
            return keyManager == null
                    ? ICustomKeyManager.ACTION_NONE : keyManager.getKeyAction(keyCode);
        }
        return triggerStore().actionOf(keyCode, event);
    }

    /**
     * 写某一档的动作并回读核对。
     *
     * <p>单击走 {@link ICustomKeyManager#setKeyAction(int, int)}（它内部 {@code commit()}、
     * 带老 key 与退役号迁移）；双击 / 长按走 {@link KeyTriggerSettings.Store}（同一份存储、
     * 同样同步写盘）。两条路都要回读——界面上的「已保存」必须是盘上的事实。
     */
    private boolean setTriggerAction(int keyCode, KeyGestureGate.Event event, int actionId) {
        if (event == KeyGestureGate.Event.SINGLE) {
            if (keyManager == null || !keyManager.isValidAction(actionId)) {
                return false;
            }
            keyManager.setKeyAction(keyCode, actionId);
            return keyManager.getKeyAction(keyCode) == actionId;
        }
        if (keyManager != null && !keyManager.isValidAction(actionId)) {
            return false;
        }
        boolean written = triggerStore().setAction(keyCode, event, actionId);
        return written && triggerStore().actionOf(keyCode, event) == actionId;
    }

    /** 是否「单击立即响应」。 */
    private boolean immediateSingle() {
        return triggerStore().immediateSingle();
    }

    /** 写「单击立即响应」并回读核对。 */
    private boolean writeImmediateSingle(boolean on) {
        if (!triggerStore().setImmediateSingle(on)) {
            return false;
        }
        setStatusText(label(R.string.key_map_trigger_immediate_saved,
                label(on ? R.string.key_map_immediate_on : R.string.key_map_immediate_off)));
        return triggerStore().immediateSingle() == on;
    }

    /** 触发方式的落盘口：与方控映射表同一份存储，不另开文件、不另建缓存。 */
    private KeyTriggerSettings.Store triggerStore() {
        if (triggerSettings == null) {
            Context context = getContext();
            triggerSettings = KeyTriggerSettings.real(
                    context == null ? null : SettingsStores.get(context));
        }
        return triggerSettings;
    }

    /** 重画触发方式段的按钮文案与选中态。 */
    private void renderTrigger() {
        if (trigger != null && draft != null) {
            trigger.setSelectedKey(draft.selectedKey());
        }
    }

    /** 当前选中的触发方式（单测读它，不依赖桩 View）。 */
    KeyGestureGate.Event selectedTrigger() {
        return trigger == null ? KeyGestureGate.Event.SINGLE : trigger.selectedTrigger();
    }

    /**
     * 选中某一档触发方式（`Shift+方向键` 与触摸点按共用这一处）。
     *
     * @param event 触发方式
     */
    void selectTrigger(KeyGestureGate.Event event) {
        if (trigger != null) {
            trigger.selectTrigger(event);
        }
    }

    // ---------------- 可选动作 ----------------

    /** 重建「可选动作」列表：只含已接线的动作，当前值高亮。 */
    private void renderActions() {
        if (actionRows == null) {
            return;
        }
        actionRows.removeAllViews();
        int selected = draft.selectedAction();
        for (Integer option : actionOptions) {
            actionRows.addView(actionRow(option.intValue(), option.intValue() == selected));
        }
    }

    /** 一行动作：可获焦，确认键即保存。 */
    private Button actionRow(final int actionId, boolean current) {
        Button row = styledRow(current);
        row.setText(actionLabel(actionId));
        row.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseAction(actionId);
            }
        });
        return row;
    }

    /**
     * 给当前选中的键换动作：落盘 + 回读 + 就地反馈。
     *
     * {@link KeyMapDraft#apply(int)}（它带着回读核对与老 key 兼容）；双击 / 长按档
     * 走 {@link KeyMapTriggerSection}，写的是各自的新 key。
     *
     * @param actionId 目标动作
     */
    void chooseAction(int actionId) {
        int keyCode = draft.selectedKey();
        if (keyCode == KeyMapDraft.NO_SELECTION) {
            renderStatus(R.string.key_map_status_no_selection);
            return;
        }
        if (trigger != null && trigger.selectedTrigger() != KeyGestureGate.Event.SINGLE) {
            chooseTriggerAction(keyCode, actionId);
            return;
        }
        KeyMapDraft.Result result = draft.apply(actionId);
        if (result == KeyMapDraft.Result.READ_BACK_MISMATCH) {
            // 脱敏：只记键码与动作号，不带任何车辆信息
            AppLog.w(TAG, "回读不一致: keyCode=" + keyCode + " actionId=" + actionId);
            setStatusText(label(R.string.key_map_status_mismatch, formatter.displayName(keyCode)));
            return;
        }
        if (result != KeyMapDraft.Result.OK) {
            renderStatus(R.string.key_map_status_invalid);
            return;
        }
        renderKeys();
        renderActions();
        if (actionId == ICustomKeyManager.ACTION_NONE) {
            setStatusText(label(R.string.key_map_status_cleared, formatter.displayName(keyCode)));
            return;
        }
        setStatusText(label(R.string.key_map_status_saved,
                formatter.displayName(keyCode), actionLabel(actionId)));
    }

    /**
     * 双击 / 长按档的动作写入。
     *
     * <p>这两档没有「未配置」与「配成不动作」的区分（值恒为 {@code ACTION_NONE} 就是没配），
     * 所以取消时给的是「已清除」而不是「未映射」，不制造第二种空态。
     */
    private void chooseTriggerAction(int keyCode, int actionId) {
        KeyGestureGate.Event event = trigger.selectedTrigger();
        boolean written = trigger.applyAction(actionId);
        if (!written) {
            renderStatus(R.string.key_map_status_invalid);
            return;
        }
        draft.reload();
        renderKeys();
        renderActions();
        renderTrigger();
        if (actionId == ICustomKeyManager.ACTION_NONE) {
            setStatusText(label(R.string.key_map_trigger_cleared,
                    formatter.displayName(keyCode), KeyGestureDispatcher.eventName(event)));
            return;
        }
        setStatusText(label(R.string.key_map_trigger_saved, formatter.displayName(keyCode),
                KeyGestureDispatcher.eventName(event), actionLabel(actionId)));
    }

    /**
     * 探测不通过的动作：<b>以置灰行 + 具体原因</b>显示，而不是悄悄消失。
     *
     * <p>规则没变——置灰的动作仍然不进上面的可选清单（列出来就必须能执行）；
     * 但用户有权看到「这个动作本机为什么做不到」。整段的实现见
     */
    private void renderUnavailable() {
        unavailableSection = new KeyMapUnavailableSection(
                getContext(), unavailableRows, unavailableHint, probeSource());
        unavailableSection.render();
    }

    /**
     * 本页用的探测结果：注入了就用注入的，否则读<b>启动时算好的进程缓存</b>。
     *
     * <p>两条路都不会在页面构造时重新扫描系统——那正是派单明令禁止的「拖慢打开速度」。
     */
    private IPlatformProbe probeSource() {
        return probe != null ? probe : PlatformProbes.create(getContext());
    }

    /** 置灰段一行文案（单测经 {@link #unavailableLine(int)} 读，不依赖桩 View）。 */
    String unavailableLine(int actionId) {
        return unavailableSection == null
                ? label(R.string.key_map_unavailable_line, actionLabel(actionId), "")
                : unavailableSection.line(actionId);
    }

    // ---------------- 渲染 / 绑定 ----------------

    private void collectViews() {
        keyRows = (LinearLayout) findViewById(R.id.ll_key_map_keys);
        keysEmpty = (TextView) findViewById(R.id.tv_key_map_empty);
        actionRows = (LinearLayout) findViewById(R.id.ll_key_map_actions);
        unavailableRows = (LinearLayout) findViewById(R.id.ll_key_map_unavailable);
        unavailableHint = (TextView) findViewById(R.id.tv_key_map_unsupported);
        statusText = (TextView) findViewById(R.id.tv_key_map_status);
    }

    private void bindClose(View.OnClickListener onClose) {
        View close = findViewById(R.id.btn_key_map_close);
        if (close == null) {
            return;
        }
        if (onClose == null) {
            close.setVisibility(GONE);       // 弹层右上角已经有「返回」时不重复
            return;
        }
        close.setOnClickListener(onClose);
    }

    /**
     * 接方向键链条：返回 → 每个键行 → 每个动作行。
     *
     * <p><b>为什么必须接</b>：本页上下两半被一个 {@code focusable=false} 的 ScrollView
     * 隔开，两段里的行又都是运行期 {@code addView} 出来的、没有 id，
     * 几何焦点搜索在「键行 → 动作行」这道边界上会丢焦点（与 HUD 设置页同一根因）。
     * 传整页根 {@code this}：链路要跨过 ScrollView 之外的返回按钮与底部状态行。
     */
    private void bindFocusChain() {
        FocusChain.link(this, findViewById(R.id.btn_key_map_close), null);
    }

    /** 状态行：改了就地反馈，用户不用去别处确认。 */
    private void renderStatus(int resId) {
        setStatusText(label(resId));
    }

    private void setStatusText(String text) {
        lastStatus = text == null ? "" : text;
        if (statusText != null) {
            statusText.setText(lastStatus);
        }
    }

    /** 当前状态行文本（单测读它，不依赖桩 View）。 */
    String statusText() {
        return lastStatus;
    }

    /**
     * 动作 ID → 文案。
     *
     * （越界 / 退役空位统一回落「未知动作」），所以这里不需要再兜一次数字——
     * 界面上再出现「动作 #8」这种裸编号，反而会让人以为还能配。
     *
     * @param actionId 动作 ID
     */
    String actionLabel(int actionId) {
        return label(KeyActionCatalog.labelResOf(actionId));
    }

    /** 本页可选动作清单（只读，供单测核对「未支持的不在里面」）。 */
    List<Integer> actionOptions() {
        return new ArrayList<Integer>(actionOptions);
    }

    private float dimension(int resId) {
        return getResources().getDimension(resId);
    }

    private String label(int resId) {
        Context context = getContext();
        return context == null ? "" : context.getString(resId);
    }

    private String label(int resId, Object... args) {
        Context context = getContext();
        return context == null ? "" : context.getString(resId, args);
    }

    /**
     *
     * <p><b>不摘会怎样</b>：{@code ThemeApplier} 是进程单例，回调会一直指向已释放的页面——
     * 用户在设置里改一次时段，进程里所有早就关掉的页面都被翻一遍配色。
     */
    @Override
    protected void onDetachedFromWindow() {
        if (glass != null) {
            glass.unbind();
        }
        super.onDetachedFromWindow();
    }

}
