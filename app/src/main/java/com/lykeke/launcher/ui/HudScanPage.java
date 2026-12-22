package com.lykeke.launcher.ui;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.hud.HudDevice;
import com.lykeke.launcher.hud.HudScanState;
import com.lykeke.launcher.hud.HudScanner;

import java.util.List;

/**
 *
 * <p><b>补的是什么</b>：{@code HudSettingsPage} 原来只列「系统已配对设备」，
 * 用户看到空列表时得不到任何解释 —— 是没配对？HUD 没上电？还是别的原因？
 * 本弹层把这件事讲清楚：<b>正在找 / 找到几台 / 没找到 / 超时了</b>，四种状态各有文案。
 *
 * <p><b>状态判定不在 View 里</b>：四态、去重、超时全部在 {@link HudScanState}
 * （纯 Java、可 JVM 单测）。本类只做三件事：把状态画成文字、把按键接上、把扫描器叫停。
 *
 * <p><b>一定会停</b>：{@link #start()} 起扫时同时挂一条计时链，到 {@code timeoutMs}
 * 无论用户点没点「停止搜索」都调 {@link #stopScanning()} 并把状态行换成
 * 「搜了 N 秒没结果，已自动停止」。BLE 扫描本身不会自己停 —— 不停就是持续耗电、
 * 界面一直转，老车机上这是实打实的毛病。
 *
 * <p><b>可取消</b>：「取消」按钮与返回键两条路都进 {@link #cancel()}，
 * 它停扫并调宿主给的关闭回调。
 *
 * <p><b>方向键可达</b>：开始/停止与取消是标准 {@code Button}，设备结果是一列可聚焦按钮，
 * 焦点链条经 {@link FocusChain#link} 串起来（结果行是动态加的，每加一批重串一次）。
 */
public class HudScanPage extends LinearLayout {

    /** 用户选中一台设备后的动作。 */
    public interface PickListener {
        /** @param device 选中的设备 */
        void onPick(HudDevice device);
    }

    /** 进度刷新间隔：1 秒。 */
    private static final long TICK_MS = 1_000L;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final HudScanner scanner;
    private final PickListener pickListener;
    private final OnClickListener onCancel;
    private final HudScanState state;

    private TextView statusText;
    private TextView hintText;
    private Button primaryButton;
    private LinearLayout resultRows;
    /** 失败态（没权限 / 蓝牙没开 / 框架报错）：进度刷新不许把它覆盖掉。 */
    private boolean failed;
    /**
     *
     * <p>{@link HudScanState} 的初始态就是 {@code SEARCHING}（单测
     * {@code freshStateIsSearchingAndEmpty} 钉的契约），所以 <b>不能</b>拿
     * {@code state.isSearching()} 当「已经在扫」的判据——那样新开的弹层第一次
     * {@link #start()} 会直接 return，扫描器与计时链都没挂，界面永远停在
     */
    private boolean scanStarted;
    /**
     *
     * <p>原来布局根写死 {@code @color/bg}（100% 不透明深黑），玻璃出不来——
     * 并且跟着日夜档重铺（用户切时段时这一页还开着）。
     */
    private PageGlassBinder glass;

    /**
     * 生产构造：默认 30 秒时限。
     *
     * @param context      宿主上下文
     * @param scanner      扫描器；null 时弹层直接显示「蓝牙不可用」，不假装在扫
     * @param pickListener 选中动作，可为 null（只关弹层）
     * @param onCancel     取消动作（关弹层），可为 null
     */
    public HudScanPage(Context context, HudScanner scanner, PickListener pickListener,
                       OnClickListener onCancel) {
        this(context, scanner, pickListener, onCancel, new HudScanState());
    }

    /**
     * 便于单测注入状态机与时限。
     *
     * @param state 状态机；null 时用默认 30 秒
     */
    HudScanPage(Context context, HudScanner scanner, PickListener pickListener,
                OnClickListener onCancel, HudScanState state) {
        super(context);
        setOrientation(VERTICAL);
        this.scanner = scanner;
        this.pickListener = pickListener;
        this.onCancel = onCancel;
        this.state = state == null ? new HudScanState() : state;
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_hud_scan, this, true);
        }
        collectViews();
        bindButtons();
        render();
        linkFocus();
        glass = new PageGlassBinder(this, R.id.hud_scan_root)
                .withFrostedGlass()
                .withAfterApply(new Runnable() {
                    @Override
                    public void run() {
                        applyChrome(PageNightMode.isNight());
                    }
                });
        glass.bind();
        applyChrome(PageNightMode.isNight());
    }

    private void applyChrome(boolean night) {
        if (getContext() == null) {
            return;
        }
        FrostedPageChrome.styleGlassButton(findViewById(R.id.btn_hud_scan_cancel), night, false);
        FrostedPageChrome.styleGlassButton(primaryButton, night, true);
        if (resultRows != null) {
            for (int i = 0; i < resultRows.getChildCount(); i++) {
                FrostedPageChrome.styleGlassButton(resultRows.getChildAt(i), night, false);
            }
        }
        FrostedPageChrome.refreshFrostedTree(this, night);
    }

    @Override
    protected void onDetachedFromWindow() {
        if (glass != null) {
            glass.unbind();
        }
        super.onDetachedFromWindow();
    }

    // ---------------- 生命周期 ----------------

    /** 起扫：幂等。没有扫描器时直接进失败态，不假装在扫。 */
    public void start() {
        if (scanner == null) {
            state.cancel();
            renderFailure(getString(R.string.hudscan_unavailable));
            return;
        }
        failed = false;
        if (scanStarted) {
            return;
        }
        state.restart();
        scanStarted = true;
        scanner.start(new HudScanner.Callback() {
            @Override
            public void onDevice(String address, String name) {
                onScannedDevice(address, name);
            }

            @Override
            public void onFailed(String reason) {
                onScanFailed(reason);
            }
        });
        scheduleTick();
        render();
    }

    /** 停扫：幂等。用户点「停止搜索」与超时两条路都走这里。 */
    public void stopScanning() {
        stopScanner();
        state.stop();
        cancelTimer();
        render();
    }

    /** 取消整个弹层：停扫 + 通知宿主关闭。 */
    public void cancel() {
        state.cancel();
        cancelTimer();
        stopScanner();
        if (onCancel != null) {
            onCancel.onClick(this);
        }
    }

    /** 当前状态机（单测与宿主读状态用）。 */
    public HudScanState stateMachine() {
        return state;
    }

    // ---------------- 扫描回调 ----------------

    private void onScannedDevice(String address, String name) {
        if (!state.add(address, name)) {
            return;
        }
        render();
        linkFocus();
    }

    /** 扫描失败：停掉计时与扫描器，把原因写成人话，不留空行。 */
    private void onScanFailed(String reason) {
        cancelTimer();
        stopScanner();
        state.cancel();
        renderFailure(reason == null || reason.trim().isEmpty()
                ? getString(R.string.hudscan_unavailable) : reason);
    }

    /** 停扫描器：失败也不该让弹层崩，它只是一个尽力而为的收尾。 */
    private void stopScanner() {
        scanStarted = false;
        if (scanner == null) {
            return;
        }
        try {
            scanner.stop();
        } catch (RuntimeException ignored) {
            // 收尾失败无处可报，界面已经不在「正在找」那一态了
        }
    }

    // ---------------- 定时器 ----------------

    /**
     * 起一条 1 秒一跳的计时链：既刷新「正在找… 已找到 N 台」的进度，
     * 又负责到点强行停扫。只挂一条，起止都在 {@link #cancelTimer()} 收口。
     */
    private void scheduleTick() {
        cancelTimer();
        final long startAt = SystemClock.elapsedRealtime();
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                tick(startAt);
            }
        }, TICK_MS);
    }

    /** 计时器一次推进：未到时限就再排一次，越线就停扫并换成超时文案。 */
    private void tick(long startAt) {
        if (!state.isSearching()) {
            return;
        }
        long elapsed = SystemClock.elapsedRealtime() - startAt;
        if (state.tick(elapsed)) {
            // tick 返回 true 表示刚越线，状态机已进 TIMEOUT，这里补上真正的停扫
            stopScanner();
            renderTimeout();
            return;
        }
        render();
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                tick(startAt);
            }
        }, TICK_MS);
    }

    /** 取消所有待执行的计时器。传 null 保证把整条链一次清干净，不留尾巴。 */
    private void cancelTimer() {
        main.removeCallbacksAndMessages(null);
    }

    // ---------------- 版面 ----------------

    private void collectViews() {
        statusText = (TextView) findViewById(R.id.tv_hud_scan_status);
        hintText = (TextView) findViewById(R.id.tv_hud_scan_hint);
        primaryButton = (Button) findViewById(R.id.btn_hud_scan_primary);
        resultRows = (LinearLayout) findViewById(R.id.ll_hud_scan_results);
    }

    private void bindButtons() {
        if (primaryButton != null) {
            primaryButton.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    onPrimary();
                }
            });
        }
        View cancelButton = findViewById(R.id.btn_hud_scan_cancel);
        if (cancelButton != null) {
            cancelButton.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    cancel();
                }
            });
        }
    }

    /** 主按钮：扫描中 = 停止；已结束 = 再搜一次。两种文案与动作都在这里收口。 */
    private void onPrimary() {
        if (state.isSearching()) {
            stopScanning();
            return;
        }
        failed = false;
        start();
    }

    /**
     * 串方向键链条：取消 → 主按钮 → 结果每一行。
     *
     * <p>结果行是动态加的，所以每次 {@code addView} 之后都要重串一次；
     * 传整页根，链才会跨过结果容器。链尾是主按钮，到底不再 LOST。
     */
    private void linkFocus() {
        FocusChain.link(this, findViewById(R.id.btn_hud_scan_cancel),
                findViewById(R.id.btn_hud_scan_primary));
    }

    // ---------------- 渲染 ----------------

    private void render() {
        paintStatus();
        paintRows(state.devices());
        paintPrimary();
        FrostedPageChrome.refreshFrostedTree(this, PageNightMode.isNight());
    }

    private void paintStatus() {
        if (statusText == null || failed) {
            return;   // 失败文案由 renderFailure 写，别被进度刷新覆盖
        }
        if (state.isSearching()) {
            int count = state.foundCount();
            statusText.setText(count == 0
                    ? getString(R.string.hudscan_searching_none)
                    : getContext().getString(R.string.hudscan_searching, count));
            return;
        }
        if (state.status() == HudScanState.FOUND) {
            statusText.setText(getContext().getString(R.string.hudscan_found, state.foundCount()));
        } else if (state.status() == HudScanState.EMPTY) {
            statusText.setText(R.string.hudscan_empty);
        }
    }

    private void paintRows(List<HudScanState.Found> devices) {
        if (resultRows == null) {
            return;
        }
        resultRows.removeAllViews();
        for (HudScanState.Found found : devices) {
            resultRows.addView(resultRow(found));
        }
        if (hintText != null) {
            boolean empty = devices.isEmpty();
            if (empty) {
                hintText.setText(R.string.hudscan_empty_hint);
            }
            hintText.setVisibility(empty ? VISIBLE : GONE);
        }
    }

    /** 一台设备一行按钮：可获焦、方向键可达，确认键即「用这一台」。 */
    private Button resultRow(final HudScanState.Found found) {
        Button row = new Button(getContext());
        row.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_card_body));
        row.setFocusable(true);
        row.setText(found.label());
        row.setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT,
                PagePanelStyle.rowHeightPx(getResources())));
        FrostedPageChrome.styleGlassButton(row, PageNightMode.isNight(), false);
        row.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pickListener != null) {
                    pickListener.onPick(new HudDevice(found.address, found.name));
                }
            }
        });
        return row;
    }

    private void paintPrimary() {
        if (primaryButton == null) {
            return;
        }
        primaryButton.setText(state.isSearching()
                ? R.string.hudscan_stop : R.string.hudscan_start);
    }

    /** 超时：状态行换成「搜了 N 秒没结果，已自动停止」+ 一句排查建议。 */
    private void renderTimeout() {
        if (statusText != null) {
            statusText.setText(getContext().getString(R.string.hudscan_timeout,
                    (int) (state.timeoutMs() / 1000L)));
        }
        if (hintText != null) {
            hintText.setText(R.string.hudscan_timeout_hint);
            hintText.setVisibility(VISIBLE);
        }
        paintPrimary();
        FrostedPageChrome.refreshFrostedTree(this, PageNightMode.isNight());
    }

    /** 失败：权限 / 蓝牙 / 框架报错，都写成人话。 */
    private void renderFailure(String reason) {
        failed = true;
        cancelTimer();
        if (statusText != null) {
            statusText.setText(getContext().getString(R.string.hudscan_failed, reason));
        }
        if (hintText != null) {
            hintText.setVisibility(GONE);
        }
        paintPrimary();
        FrostedPageChrome.refreshFrostedTree(this, PageNightMode.isNight());
    }

    private String getString(int resId) {
        return getContext() == null ? "" : getContext().getString(resId);
    }
}
