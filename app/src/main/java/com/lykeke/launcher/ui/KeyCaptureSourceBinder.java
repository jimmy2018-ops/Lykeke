package com.lykeke.launcher.ui;

import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.IKeyCaptureSource;
import com.lykeke.launcher.domain.KeyCaptureSourceRegistry;

/**
 * 方控诊断页的「来源选优 + 状态行」（UI 表现层）。
 *
 * 改版前先拆）。选优顺序与降级策略的唯一真相在 {@link KeyCaptureSourceRegistry}；
 * 本类只做两件事：把页面挂载/摘挂的生命周期接到 registry 上，
 * 以及把「当前走哪条通道、要不要引导授权」刷到状态行。</p>
 *
 * <p><b>不落盘、不判平台版本</b>：通道可用性全部由 domain 层的 Registry 回答，
 * 本类只读结果。所有文案仍从 {@code strings.xml} 取，不内联字符串。</p>
 */
final class KeyCaptureSourceBinder {

    /** 收到一个键时的出口（由页面注入，通常就是 {@code KeyCapturePage.record}）。 */
    interface KeySink {
        void onKeyCaptured(int keyCode);
    }

    private final TextView sourceText;
    private final View grantRow;

    private KeyCaptureSourceRegistry registry;
    private IKeyCaptureSource.Listener listener;

    /**
     * @param sourceText 状态行：当前来源名
     * @param grantRow   未授权时的「去开启」引导条；可为 null
     */
    KeyCaptureSourceBinder(TextView sourceText, View grantRow) {
        this.sourceText = sourceText;
        this.grantRow = grantRow;
    }

    /**
     * 选优并启动唯一来源。
     *
     * <p>选优只发生这一次：之后缓存，不随按键重算——中途换源会让记录断层。
     * 两条后台通道都不可用时 Registry 返回 {@code FOREGROUND}，页面沿用
     * Dialog 键转发，功能不退化。
     *
     * @param context 宿主；为 null（纯 JVM 单测）时什么都不做
     * @param sink    键出口
     */
    void start(Context context, final KeySink sink) {
        if (context == null) {
            return;                                  // 单测无 Context：不碰系统、不启来源
        }
        if (registry == null) {
            registry = KeyCaptureSourceRegistry.getInstance(context);
        }
        if (listener == null) {
            listener = new IKeyCaptureSource.Listener() {
                @Override
                public void onKey(int keyCode) {
                    sink.onKeyCaptured(keyCode);
                }
            };
        }
        registry.startBest(listener);
        refresh(context);
    }

    /** 停当前来源；可重复调用。 */
    void stop() {
        if (registry != null) {
            registry.stop();
        }
    }

    /** 当前来源类型；未绑定过来源时为 {@code FOREGROUND}。 */
    KeyCaptureSourceRegistry.SourceType currentType() {
        return registry == null ? KeyCaptureSourceRegistry.SourceType.FOREGROUND
                : registry.getCurrentSource();
    }

    /** 无障碍授权是否已给（未绑定过 registry 时按未授权处理）。 */
    boolean accessibilityGranted() {
        return registry != null && registry.accessibilityGranted();
    }

    /**
     * 状态行：来源名 + 未授权时露出「去开启」引导（厂商通道可用时不打扰用户）。
     *
     * @param context 宿主；为 null 时只更新引导条可见性
     */
    void refresh(Context context) {
        KeyCaptureSourceRegistry.SourceType type = currentType();
        if (sourceText != null && context != null) {
            sourceText.setText(context.getString(R.string.key_capture_source_line,
                    context.getString(sourceNameRes(type))));
        }
        boolean needGrant = type != KeyCaptureSourceRegistry.SourceType.VENDOR
                && type != KeyCaptureSourceRegistry.SourceType.HARDKEY_MANAGER
                && registry != null && !registry.accessibilityGranted();
        if (grantRow != null) {
            grantRow.setVisibility(needGrant ? View.VISIBLE : View.GONE);
        }
    }

    /** 来源名文案资源：与 {@link KeyCaptureSourceRegistry.SourceType} 四档一一对应。 */
    static int sourceNameRes(KeyCaptureSourceRegistry.SourceType type) {
        switch (type) {
            case HARDKEY_MANAGER:
                // 车控层 HardKeyManager 通道，与 XUI 厂商通道同属厂商通道族，共用文案
                return R.string.key_capture_source_vendor;
            case VENDOR:
                return R.string.key_capture_source_vendor;
            case ACCESSIBILITY:
                return R.string.key_capture_source_accessibility;
            default:
                return R.string.key_capture_source_foreground;
        }
    }

    /**
     * 跳系统无障碍设置；ROM 裁剪了入口时回落普通设置页并说明。
     *
     * @param context 宿主；为 null 时什么都不做
     * @return true 已拉起某个设置页
     */
    boolean openAccessibilitySettings(Context context) {
        if (context == null) {
            return false;
        }
        if (startSettings(context, Settings.ACTION_ACCESSIBILITY_SETTINGS)
                || startSettings(context, Settings.ACTION_SETTINGS)) {
            toast(context, R.string.key_capture_grant_opened);
            return true;
        }
        toast(context, R.string.key_capture_grant_unavailable);
        return false;
    }

    /** 起系统设置页；Activity 缺失等异常一律吞掉返回 false，由调用方回落。 */
    private static boolean startSettings(Context context, String action) {
        try {
            Intent intent = new Intent(action);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static void toast(Context context, int resId) {
        Toast.makeText(context, resId, Toast.LENGTH_SHORT).show();
    }
}
