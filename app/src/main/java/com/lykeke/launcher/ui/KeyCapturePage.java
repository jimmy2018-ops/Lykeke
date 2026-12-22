package com.lykeke.launcher.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.KeyCaptureSourceRegistry;
import com.lykeke.launcher.domain.KeyCodeFormatter;
import com.lykeke.launcher.keys.ICustomKeyManager;

/**
 * 方控码值诊断页（UI 表现层，F13）。
 *
 * <p>定位是<b>诊断工具，不是配置工具</b>：只记录、只展示、只复制。
 * 全程不写 {@link ICustomKeyManager} 映射表（只调既有的 {@code getKeyAction} 读一次），
 * 也不执行任何按键动作——诊断期间按「切 360」不该把倒车影像弹出来。
 *
 * <p>接入点：本页实现 {@link PageOverlay.KeySink}，由 {@code PageOverlay} 在
 * {@code dialog.setOnKeyListener} 里把按键转发进来。四平台一套代码，零平台分支、
 * 零 {@code SDK_INT} 判定——{@code KeyEvent} / {@code Dialog} 都是 API 1 起的公开 API。
 *
 * <p>无触摸屏车机：方向键 / 确认键 / 返回键<b>记录后放行</b>给 Dialog（见
 * {@link KeyCodeFormatter#isNavigationKey}），否则焦点走不到「复制」「清空」，
 * 确认键也点不动按钮；媒体键 / 音量键 / 厂商码只记录不派发。
 *
 * <p>熄火断电：本页无状态、不落盘，没有丢失面。
 */
public class KeyCapturePage extends LinearLayout implements PageOverlay.KeySink {

    /** 双路同键去重窗口：后台通道与 Dialog 转发可能先后到达，200ms 内视为同一个键。 */
    static final long DUPLICATE_WINDOW_MS = 200L;

    /** 时间源：默认 {@link SystemClock#uptimeMillis}，单测注入假时钟。 */
    public interface Clock {
        long nowMs();
    }

    /** 单条抓取记录：码值 / 键名 / 相对页面打开的偏移 / 当前映射动作。 */
    public static final class CaptureRecord {
        public final int keyCode;
        public final String name;
        public final long offsetMs;
        public final int actionId;

        CaptureRecord(int keyCode, String name, long offsetMs, int actionId) {
            this.keyCode = keyCode;
            this.name = name;
            this.offsetMs = offsetMs;
            this.actionId = actionId;
        }
    }

    private final KeyCodeFormatter formatter = new KeyCodeFormatter();
    private final KeyCaptureRecords records = new KeyCaptureRecords(formatter);

    private final Handler handler;
    private final Clock clock;

    private ICustomKeyManager keyManager;
    private TextView countText;
    private TextView recordsText;
    private TextView idleText;
    private TextView sourceText;
    private View grantRow;
    private KeyCaptureSourceBinder binder;

    private long openedAtMs;
    private long lastKeyAtMs;
    private boolean idleHintShown;
    /** 去重用的「上一条码值 + 时刻」，只服务于后台通道与 Dialog 双路同键。 */
    private int lastRecordedCode;
    private long lastRecordedAtMs = Long.MIN_VALUE / 2;

    /** 停表任务：10 秒没有按键就把提示条显出来（只提示，不退出页面）。 */
    private final Runnable idleRunnable = this::showIdleHintIfDue;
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
            glass = new PageGlassBinder(this, R.id.key_capture_root)
                    .withFrostedGlass()
                    .withAfterApply(new Runnable() {
                        @Override
                        public void run() {
                            applyChrome(currentModeIsNight());
                        }
                    });
        }
        glass.bind();
    }

    /**
     * 生产构造。
     *
     * @param context    宿主 Context
     * @param keyManager 方控映射管理器，<b>只读</b>：用来在每条记录旁标注当前映射
     * @param onClose    关闭回调；为 null 时页内「返回」按钮隐藏，由弹层右上角兜底
     */
    public KeyCapturePage(Context context, ICustomKeyManager keyManager, View.OnClickListener onClose) {
        this(context, keyManager, onClose, new Handler(Looper.getMainLooper()), null);
    }

    /** 便于单测注入桩 Handler 与假时钟。 */
    public KeyCapturePage(Context context, ICustomKeyManager keyManager, View.OnClickListener onClose,
                          Handler handler, Clock clock) {
        super(context);
        this.keyManager = keyManager;
        this.handler = handler;
        this.clock = clock != null ? clock : new Clock() {
            @Override
            public long nowMs() {
                return SystemClock.uptimeMillis();
            }
        };
        setOrientation(VERTICAL);
        // 没有 Context 就没法 inflate：此时只保留记录能力，不碰任何 View
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_key_capture, this, true);
        }
        collectViews();
        this.binder = new KeyCaptureSourceBinder(sourceText, grantRow);
        applyPageStyle();
        bindButtons(onClose);
        openedAtMs = this.clock.nowMs();
        lastKeyAtMs = openedAtMs;
        refreshRecords();
        scheduleIdleCheck();
        bindFocusChain();
    }

    // ---------------- 来源选优（820A 厂商 > 无障碍 > 前台） ----------------

    // ---------------- 版面（唯一真相来源：PagePanelStyle） ----------------

    /**
     * 把本页刷成全屏页统一版面：页边距 + 三段面板。
     *
     * <p>圆角 / 内边距 / 段间距 / 半透明档全部来自 {@link PagePanelStyle}，
     * 本类一个数字都不写死。没有 Context（纯 JVM 单测）时整段是空操作。
     * 授权引导条本身也是一段，显隐不影响其余两段的留白。
     */
    private void applyPageStyle() {
        if (getContext() == null) {
            return;
        }
        boolean night = currentModeIsNight();
        PagePanelStyle.applyPageInset(this);
        PagePanelStyle.applySection(findViewById(R.id.key_capture_section_hint), night, true);
        applySection(R.id.ll_key_capture_grant, night, false);
        PagePanelStyle.applySection(findViewById(R.id.key_capture_section_records), night, false);
        bindGlass();
        applyChrome(night);
    }

    private void applyChrome(boolean night) {
        if (getContext() == null) {
            return;
        }
        FrostedPageChrome.applySectionsGlass(this, night,
                R.id.key_capture_section_hint,
                R.id.ll_key_capture_grant,
                R.id.key_capture_section_records);
        FrostedPageChrome.applySectionGlass(idleText, night);
        FrostedPageChrome.refreshFrostedTree(this, night);
        FrostedPageChrome.styleGlassButtons(this, night,
                R.id.btn_key_capture_close,
                R.id.btn_key_capture_grant,
                R.id.btn_key_capture_clear);
        FrostedPageChrome.styleGlassButton(findViewById(R.id.btn_key_capture_copy), night, true);
    }

    /** 授权引导条是按 id 拿的，单独一个重载避免把 findViewById 写两遍。 */
    private void applySection(int viewId, boolean night, boolean first) {
        PagePanelStyle.applySection(findViewById(viewId), night, first);
    }

    /** 本页该用夜间档还是日间档；控制器未判定时按日间档。 */
    private static boolean currentModeIsNight() {
        return PageNightMode.isNight();
    }

    /**
     * 页面挂到窗口时选优并启动唯一来源。
     *
     * <p>选优只发生这一次：之后缓存，不随按键重算——中途换源会让记录断层。
     * 两条后台通道都不可用时 Registry 返回 {@code FOREGROUND}，本页沿用 F13 的
     * Dialog 键转发，功能不退化。
     */
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        bindSource();
        // 来源选优之后「去开启」引导条可能刚从 GONE 变 VISIBLE，链必须按新的可见集重建，
        bindFocusChain();
    }

    /** 页面离开：停掉当前来源（厂商通道同时 abandon，按键控制权交还系统）。 */
    @Override
    protected void onDetachedFromWindow() {
        if (handler != null) {
            handler.removeCallbacks(idleRunnable);   // 防泄漏、防已销毁页面被回调
        }
        stopSource();
        if (glass != null) {
            glass.unbind();
        }
        keyManager = null;                           // 页面销毁即断开只读引用，不落盘
        super.onDetachedFromWindow();
    }

    /**
     * 绑定来源并刷新状态行。
     *
     * <p>可重复调用（单测与真机都走这一条路径）；未挂窗口时也允许调，便于 JVM 单测。
     */
    public void bindSource() {
        Context context = getContext();
        if (context == null) {
            return;                                  // 单测无 Context：不碰系统、不启来源
        }
        binder.start(context, this::record);
    }

    /** 当前来源类型，供状态行与单测读取；未绑定过来源时为 {@code FOREGROUND}。 */
    public KeyCaptureSourceRegistry.SourceType currentSourceType() {
        return binder.currentType();
    }

    /** 停当前来源；可重复调用。 */
    public void stopSource() {
        binder.stop();
    }

    /** 跳系统无障碍设置；ROM 裁剪了入口时回落普通设置页并说明。 */
    private void openAccessibilitySettings() {
        binder.openAccessibilitySettings(getContext());
    }

    // ---------------- PageOverlay.KeySink ----------------

    /**
     * Dialog 键转发入口。
     *
     * <p>后台通道（厂商 / 无障碍）在时，同一个物理按键会先经它记一次、再经 Dialog 到这里
     * 一次；这里按「同码值 200ms 内只记一次」去重，否则列表会出现成对重复行。
     * 去重只影响记录，不影响放行——按键照常交给 Dialog。
     *
     * @return true 表示本页已消费；BACK / 方向键 / 确认键返回 false，交还 Dialog，
     *         否则无触摸屏车机没法关闭本页、也没法走到按钮
     */
    @Override
    public boolean onKeyFromOverlay(int keyCode, KeyEvent event) {
        if (event == null || event.getAction() != KeyEvent.ACTION_DOWN) {
            return false;                        // 抬起不重复记录
        }
        if (currentSourceType() != KeyCaptureSourceRegistry.SourceType.FOREGROUND
                && isDuplicate(keyCode)) {
            return !formatter.isNavigationKey(keyCode);
        }
        return handleKeyDown(keyCode);
    }

    /** 同一码值在 {@link #DUPLICATE_WINDOW_MS} 内已记过一次？ */
    private boolean isDuplicate(int keyCode) {
        return keyCode == lastRecordedCode
                && clock.nowMs() - lastRecordedAtMs < DUPLICATE_WINDOW_MS;
    }

    /**
     * 按下键的处理：导航键记录后放行，业务键记录后消费。
     *
     * <p>与 {@code KeyEvent} 解耦（只收 int），单测不必依赖框架桩的返回值。
     *
     * @return true 表示已消费，Dialog 不再处理这个键
     */
    public boolean handleKeyDown(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            return false;                        // BACK 交给 Dialog 自己关，页面不吞
        }
        record(keyCode);
        return !formatter.isNavigationKey(keyCode);
    }

    // ---------------- 记录 ----------------

    /** 记一条：置顶插入，超过上限丢最旧，并重置空闲计时。 */
    public void record(int keyCode) {
        recordGesture(keyCode, true, null);
    }

    /**
     *
     * <p><b>为什么诊断页要看得见分档</b>：分档之后「按一下」到「执行动作」之间多了
     * 一个时间窗口。没有这一行，出问题时只能猜「是没收到按下、还是收到了但判成了双击」。
     * 所以每条记录都带：方向（按下 / 松开）、这个键配了哪几档、此刻判成了什么。
     *
     * @param keyCode  键码
     * @param down     true 表示按下，false 表示松开
     * @param decision 判定结果人话名；null 表示还在等窗口
     */
    public void recordGesture(int keyCode, boolean down, String decision) {
        long now = clock.nowMs();
        records.addGesture(keyCode, down, now - openedAtMs, readMapping(keyCode),
                readTriggerModes(keyCode), decision);
        lastKeyAtMs = now;
        lastRecordedCode = keyCode;
        lastRecordedAtMs = now;
        idleHintShown = false;
        refreshRecords();
        scheduleIdleCheck();
    }

    /** 清空记录并重新开始计时。 */
    public void clearRecords() {
        records.clear();
        lastKeyAtMs = clock.nowMs();
        idleHintShown = false;
        hideIdleHint();
        refreshRecords();
        scheduleIdleCheck();
    }

    /** 当前记录条数，供单测与界面共用同一个来源。 */
    public int recordCount() {
        return records.size();
    }

    /** 第 index 条记录（0 = 最新），越界返回 null。 */
    public CaptureRecord recordAt(int index) {
        return records.at(index);
    }

    /** 空闲提示当前是否可见（读本页自己的状态，不依赖桩 View 的可见性）。 */
    public boolean isIdleHintShown() {
        return idleHintShown;
    }

    /** 记录正文，界面与剪贴板共用同一份文本来源。 */
    public String recordsText() {
        return records.text();
    }

    /** 剪贴板正文（最新在前，最多 {@link KeyCodeFormatter#MAX_RECORDS} 行）。 */
    public String clipboardText() {
        return records.clipboardText();
    }

    // ---------------- 空闲计时 ----------------

    /** 距上次按键已过阈值 → 显示提示条；否则什么都不做。 */
    public void showIdleHintIfDue() {
        long idleMs = clock.nowMs() - lastKeyAtMs;
        String hint = formatter.idleHint(idleMs);
        if (hint == null) {
            return;
        }
        idleHintShown = true;
        if (idleText != null) {
            idleText.setText(hint);
            idleText.setVisibility(VISIBLE);
        }
    }

    private void scheduleIdleCheck() {
        if (handler == null) {
            return;
        }
        handler.removeCallbacks(idleRunnable);
        handler.postDelayed(idleRunnable, KeyCodeFormatter.IDLE_TIMEOUT_MS);
    }

    private void hideIdleHint() {
        if (idleText != null) {
            idleText.setVisibility(GONE);
        }
    }

    // ---------------- 绑定 ----------------

    private void collectViews() {
        countText = (TextView) findViewById(R.id.tv_key_capture_count);
        recordsText = (TextView) findViewById(R.id.tv_key_capture_records);
        idleText = (TextView) findViewById(R.id.tv_key_capture_idle);
        sourceText = (TextView) findViewById(R.id.tv_key_capture_source);
        grantRow = findViewById(R.id.ll_key_capture_grant);
    }

    private void bindButtons(View.OnClickListener onClose) {
        View close = findViewById(R.id.btn_key_capture_close);
        if (close != null) {
            if (onClose == null) {
                close.setVisibility(GONE);           // 页面自带返回时，弹层不再补一个
            } else {
                close.setOnClickListener(onClose);
            }
        }
        View copy = findViewById(R.id.btn_key_capture_copy);
        if (copy != null) {
            copy.setOnClickListener(v -> copyToClipboard());
        }
        View clear = findViewById(R.id.btn_key_capture_clear);
        if (clear != null) {
            clear.setOnClickListener(v -> {
                clearRecords();
                toast(label(R.string.key_capture_cleared));
            });
        }
        View grant = findViewById(R.id.btn_key_capture_grant);
        if (grant != null) {
            grant.setOnClickListener(v -> openAccessibilitySettings());
        }
    }

    /**
     * 接方向键链条：返回 → [去开启] → 复制 → 清空。
     *
     * <p><b>为什么必须接</b>：记录区是「{@code focusable=false} 的 ScrollView + 一整个
     * 只走到「去开启」，之后连按 10 次全落在无 id 的死区，「复制」「清空」一步都到不了。
     *
     * <p>传整页根（{@code this}）：复制 / 清空在 ScrollView 之外，只传记录区就接不着。
     */
    private void bindFocusChain() {
        FocusChain.link(this, findViewById(R.id.btn_key_capture_close), null);
    }

    /** 刷新记录区：条数标题 + 正文，一次 setText 完事，不建子视图。 */
    private void refreshRecords() {
        if (recordsText != null) {
            recordsText.setText(records.text());
        }
        if (countText != null) {
            countText.setText(records.isEmpty()
                    ? label(R.string.key_capture_empty)
                    : label(R.string.key_capture_count, Integer.valueOf(records.size())));
        }
    }

    private void copyToClipboard() {
        if (records.isEmpty()) {
            toast(label(R.string.key_capture_copy_empty));
            return;
        }
        Context context = getContext();
        ClipboardManager manager = context == null ? null
                : (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (manager == null) {
            return;
        }
        try {
            manager.setPrimaryClip(ClipData.newPlainText(
                    label(R.string.key_capture_title), clipboardText()));
            toast(label(R.string.key_capture_copied, Integer.valueOf(records.size())));
        } catch (RuntimeException ignored) {
            // 部分固件限制剪贴板；失败不弹异常，用户仍可手动抄下码值
        }
    }

    private String label(int resId) {
        Context context = getContext();
        return context == null ? "" : context.getString(resId);
    }

    private String label(int resId, Object... args) {
        Context context = getContext();
        return context == null ? "" : context.getString(resId, args);
    }

    private void toast(String text) {
        Context context = getContext();
        if (context != null && text != null && !text.isEmpty()) {
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show();
        }
    }

    /** 只读映射：拿不到管理器就显示「无」，绝不新建、绝不写表。 */
    private int readMapping(int keyCode) {
        if (keyManager == null) {
            return ICustomKeyManager.ACTION_NONE;
        }
        try {
            return keyManager.getKeyAction(keyCode);
        } catch (RuntimeException ignored) {
            return ICustomKeyManager.ACTION_NONE;
        }
    }

    /**
     * 只读触发方式：这个键配了哪几档（位掩码）。
     *
     * <p>同样只读、绝不写表。管理器不是 {@code CustomKeyManager} 时（单测的假实现）
     * 返回 0，界面上显示「未配置」——不猜、不编。
     */
    private int readTriggerModes(int keyCode) {
        if (!(keyManager instanceof com.lykeke.launcher.keys.CustomKeyManager)) {
            return 0;
        }
        try {
            return ((com.lykeke.launcher.keys.CustomKeyManager) keyManager).triggerModes(keyCode);
        } catch (RuntimeException ignored) {
            return 0;
        }
    }
}
