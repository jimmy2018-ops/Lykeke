package com.lykeke.launcher.drive;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.ui.FocusChain;
import com.lykeke.launcher.ui.FrostedPageChrome;
import com.lykeke.launcher.ui.PageGlassBinder;
import com.lykeke.launcher.ui.PageNightMode;

/**
 * 驾驶模式页（UI 层，P7）。
 *
 * <p>上半区是驾驶模式开关，状态与行为说明全部走 {@link DriveModeController}；
 * 下半区三条行车告警阈值走 {@link DriveWarnSettings}。本页不读写
 * SharedPreferences，也不自己判定告警条件，只做「控件 ↔ domain」。
 *
 * <p>本页不直接调任何厂商 SDK；下发车辆控制指令只经 {@link DriveModeController} 一条口
 */
public class DriveModePageView extends LinearLayout implements DriveModeController.DriveModeListener {

    private final DriveModeController driveMode;
    private final DriveWarnSettings warnSettings;

    private Switch driveSwitch;
    private TextView stateText;
    private SeekBar speedBar;
    private TextView speedValue;
    private Switch doorSwitch;
    private SeekBar batteryBar;
    private TextView batteryValue;
    /**
     *
     * <p>原来布局根写死 {@code @color/bg}（100% 不透明深黑），玻璃出不来——
     * 并且跟着日夜档重铺（用户切时段时这一页还开着）。
     */
    private PageGlassBinder glass;

    public DriveModePageView(Context context, View.OnClickListener onClose) {
        super(context);
        setOrientation(VERTICAL);
        LayoutInflater.from(context).inflate(R.layout.page_drive_mode, this, true);
        driveMode = DriveModeController.getInstance(context);
        warnSettings = DriveWarnSettings.getInstance(context);
        collectViews();
        makeContentScrollable();
        bindClose(onClose);
        bindDriveMode();
        bindWarnings();
        bindFocusChain();
        glass = new PageGlassBinder(this, R.id.drive_mode_root)
                .withFrostedGlass()
                .withAfterApply(new Runnable() {
                    @Override
                    public void run() {
                        applyChromeTheme();
                    }
                });
        glass.bind();
        driveMode.addListener(this);
    }

    private void applyChromeTheme() {
        boolean night = PageNightMode.isNight();
        FrostedPageChrome.refreshFrostedTree(this, night);
        FrostedPageChrome.styleGlassButtons(this, night, R.id.btn_drive_mode_close);
        View content = findViewById(R.id.ll_drive_mode_content);
        if (content instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) content;
            for (int i = 1; i < group.getChildCount(); i++) {
                FrostedPageChrome.applySectionGlass(group.getChildAt(i), night);
            }
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        // 进程里所有早就关掉的页面都被翻一遍配色。
        if (glass != null) {
            glass.unbind();
        }
        super.onDetachedFromWindow();
        driveMode.removeListener(this);
    }

    /**
     * 把 XML 那两个满屏根套进一个滚动容器，让超出面板高度的内容能被看到、也能被聚焦到。
     *
     * <p><b>为什么必须套</b>：本页内容实测约 770px 高，而弹层窗口只有 511px。
     * 原来的根是 {@code match_parent} 的 {@code LinearLayout}，超出的部分不是「滚出去」，
     * 只布下「行车告警」标题与超速那一行，{@code sw_warn_door}、{@code sb_warn_battery}
     * 因为高度变成 0 <b>根本不在 View 树里</b>（uiautomator dump 里零命中，
     * 触摸也点不到）。这不是焦点链条的问题，光接 {@code FocusChain} 治不好：
     * 子控件不存在，就没有可聚焦的落点。
     *
     * <p><b>为什么在 Java 里套而不是改 XML</b>：本轮红线要求 {@code res/**} 零 diff。
     * 套法是把 {@code page_drive_mode.xml} 的两个根（外层 + 它内层那个真正装内容的
     * 子布局）整体塞进 {@link ScrollView}，XML 一行不动。
     *
     * <p><b>滚动容器不吃方向键</b>：{@link FocusChain} 内部把 {@code ScrollView}
     * 判定为「会吞方向键」的容器并跳过它（见该类 {@code isScrollContainer}），
     * 所以套上之后链条照样按几何位置穿过内容区，不会停在滚动容器上。
     */
    private void makeContentScrollable() {
        if (getChildCount() != 1) {
            return;
        }
        View content = getChildAt(0);
        removeViewAt(0);
        ScrollView scroller = new ScrollView(getContext());
        scroller.setFillViewport(true);
        scroller.addView(content, new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addView(scroller, new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    /**
     * 接方向键链条：返回 → 驾驶模式开关 → 超速阈值 → 车门开关 → 电量阈值。
     *
     * 页面没有任何 {@code nextFocus*}，全靠几何焦点搜索；链条把五站按几何顺序钉死后，
     * DOWN / UP 双向都走得通，不依赖几何搜索对「视口外控件」的处理。
     *
     * <p><b>挂接时机</b>：必须在 {@link #makeContentScrollable()} 之后。
     * 接链按「几何位置」排序，套容器之前内容还是被压扁的状态，那时排出来的顺序是错的。
     */
    private void bindFocusChain() {
        FocusChain.link(this, findViewById(R.id.btn_drive_mode_close), null);
    }

    @Override
    public void onDriveModeChanged(boolean enabled) {
        stateText.setText(enabled ? R.string.drive_mode_on_state : R.string.drive_mode_off_state);
        if (driveSwitch.isChecked() != enabled) {
            driveSwitch.setChecked(enabled);
        }
    }

    private void collectViews() {
        driveSwitch = (Switch) findViewById(R.id.sw_drive_mode);
        stateText = (TextView) findViewById(R.id.tv_drive_mode_state);
        speedBar = (SeekBar) findViewById(R.id.sb_warn_speed);
        speedValue = (TextView) findViewById(R.id.tv_warn_speed_value);
        doorSwitch = (Switch) findViewById(R.id.sw_warn_door);
        batteryBar = (SeekBar) findViewById(R.id.sb_warn_battery);
        batteryValue = (TextView) findViewById(R.id.tv_warn_battery_value);
    }

    private void bindClose(View.OnClickListener onClose) {
        View close = findViewById(R.id.btn_drive_mode_close);
        if (onClose == null) {
            close.setVisibility(GONE);
            return;
        }
        close.setOnClickListener(onClose);
    }

    /**
     * 接驾驶模式开关。
     *
     * 现在只要有车控通路、写车控失败就会返 false 并留下人话原因（{@code lastError()}）；
     * 那种情况下开关必须<b>拨回去</b>、状态文字改成原因，不能让用户看着开关到“已开”
     * 而车其实没改（假成功）。
     */
    private void bindDriveMode() {
        driveSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                boolean changed = isChecked ? driveMode.enable() : driveMode.disable();
                if (!changed && driveMode.lastError() != null) {
                    rollbackSwitch();
                }
            }
        });
    }

    /** 写车控失败：把开关拨回控制器当前态，并把状态文字换成失败原因。 */
    private void rollbackSwitch() {
        boolean actual = driveMode.isEnabled();
        if (driveSwitch.isChecked() != actual) {
            driveSwitch.setChecked(actual);
        }
        String err = driveMode.lastError();
        if (err != null) {
            stateText.setText(failReasonRes(err));
        }
    }

    private void bindWarnings() {
        speedBar.setMax(DriveWarnSettings.SPEED_MAX);
        speedBar.setProgress(warnSettings.getSpeedLimit());
        speedValue.setText(getResources().getString(R.string.warn_speed_default,
                warnSettings.getSpeedLimit()));
        // 本机没有车速信号源：滑条如实置灰（不可拖、不可聚焦、半透明），
        // 阈值仍按既有口径读写落盘，等拿到数据源再放开这一处。
        speedBar.setEnabled(false);
        speedBar.setFocusable(false);
        speedBar.setAlpha(0.5f);
        speedBar.setOnSeekBarChangeListener(new ThresholdBar(DriveWarnSettings.SPEED_MAX) {
            @Override
            void onPreview(int value) {
                speedValue.setText(getResources().getString(R.string.warn_speed_default, value));
            }

            @Override
            void onCommit(int value) {
                warnSettings.setSpeedLimit(value);
            }
        });

        doorSwitch.setChecked(warnSettings.isDoorEnabled());
        doorSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                warnSettings.setDoorEnabled(isChecked);
            }
        });

        batteryBar.setMax(DriveWarnSettings.BATTERY_MAX);
        batteryBar.setProgress(warnSettings.getBatteryLimit());
        batteryValue.setText(getResources().getString(R.string.warn_battery_default,
                warnSettings.getBatteryLimit()));
        // 本机没有电量百分比信号源：同样如实置灰，阈值读写保留给有信号的车型。
        batteryBar.setEnabled(false);
        batteryBar.setFocusable(false);
        batteryBar.setAlpha(0.5f);
        batteryBar.setOnSeekBarChangeListener(new ThresholdBar(DriveWarnSettings.BATTERY_MAX) {
            @Override
            void onPreview(int value) {
                batteryValue.setText(getResources().getString(R.string.warn_battery_default, value));
            }

            @Override
            void onCommit(int value) {
                warnSettings.setBatteryLimit(value);
            }
        });
    }

    /**
     * 阈值滑条：拖动过程只刷文字，松手才落盘一次。
     *
     * <p>{@link StorageRepository} 的写是同步 commit()，老车机上一次拖动
     * 写几十次存储会直接卡住界面，所以这里把「预览」和「提交」拆开。
     */
    private abstract static class ThresholdBar implements SeekBar.OnSeekBarChangeListener {
        private final int max;
        private int pending;

        ThresholdBar(int max) {
            this.max = max;
        }

        abstract void onPreview(int value);

        abstract void onCommit(int value);

        @Override
        public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
            if (fromUser) {
                pending = DriveWarnSettings.clamp(progress, max);
                onPreview(pending);
            }
        }

        @Override
        public void onStartTrackingTouch(SeekBar bar) {
        }

        @Override
        public void onStopTrackingTouch(SeekBar bar) {
            onCommit(pending);
        }
    }

    /** 把驾驶模式写失败码串映射为 strings.xml 文案资源，避免界面直接展示裸中文常量。 */
    static int failReasonRes(String err) {
        if (DriveSceneWriter.REASON_CHANNEL_CLOSED.equals(err)) {
            return R.string.drive_mode_fail_channel_closed;
        }
        if (DriveSceneWriter.REASON_CALL_FAILED.equals(err)) {
            return R.string.drive_mode_fail_call_failed;
        }
        if (DriveSceneWriter.REASON_REJECTED.equals(err)) {
            return R.string.drive_mode_fail_rejected;
        }
        if (DriveSceneWriter.REASON_BAD_SCENE.equals(err)) {
            return R.string.drive_mode_fail_bad_scene;
        }
        return R.string.drive_mode_fail_generic;
    }
}
