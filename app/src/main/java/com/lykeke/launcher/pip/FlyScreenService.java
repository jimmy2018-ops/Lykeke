package com.lykeke.launcher.pip;

import android.app.Presentation;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.amap.AmapBridge;
import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.ui.CardGlassBackdrop;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.GlassArea;
import com.lykeke.launcher.ui.PageNightMode;

/**
 * 飞屏服务（副屏 Presentation）：把导航信息投到连接的副屏上（UI 表现层）。
 *
 * <p><b>触发路径</b>：由 {@link NavMiniWindowTrigger} 或 {@link LauncherApp} 的
 * {@code syncFlyScreenLater()} 拉起，检测到副屏后自动显示，副屏断开或关闭时自杀。
 *
 * <p><b>能力降级</b>：无副屏时立刻 stopSelf，不报错，不崩。副屏移除时也 stopSelf。
 *
 * <p><b>Presentation API 要求 API 17+</b>，本工程 minSdk = 19，可直接使用。
 * 不需要 SYSTEM_ALERT_WINDOW 权限——Presentation 在系统分配的次级 Display 上显示，
 * 不走 WindowManager overlay 路径。
 *
 * <p><b>内容</b>：导航下一路名 + 剩余距离（同 {@link NavMiniCardView}），
 * 视觉规格见 {@code 界面规范.md} §15.3 / §16.4。
 */
public class FlyScreenService extends Service {

    private static final String TAG = "FlyScreen";

    private FlyScreenController controller;
    private FlyScreenSettings settings;
    private DisplayManager displayManager;
    private NavBridgeSubscriber subscriber;
    private NavPresentation presentation;
    private Handler handler;

    /** 副屏连接/断开监听（API 17+）。 */
    private final DisplayManager.DisplayListener displayListener =
            new DisplayManager.DisplayListener() {
                @Override
                public void onDisplayAdded(int displayId) {
                    checkDisplay(displayId);
                }

                @Override
                public void onDisplayRemoved(int displayId) {
                    if (controller != null) {
                        controller.onDisplayDisconnected(displayId);
                    }
                    if (presentation != null && !controller.isShowing()) {
                        stopSelf();
                    }
                }

                @Override
                public void onDisplayChanged(int displayId) { /* 不处理 */ }
            };

    // ---- 静态入口 ----

    /**
     * 按落盘开关启停服务；用户开关或副屏连接变化时调。
     *
     * @param context 任意 Context；null 时空操作
     */
    public static void sync(Context context) {
        if (context == null) {
            return;
        }
        boolean wanted = isEnabled(context);
        Intent intent = new Intent(context, FlyScreenService.class);
        try {
            if (wanted) {
                context.startService(intent);
            } else {
                context.stopService(intent);
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "sync failed: " + e.getClass().getSimpleName());
        }
    }

    /** 用户是否开启了飞屏。 */
    public static boolean isEnabled(Context context) {
        if (context == null) {
            return FlyScreenSettings.DEFAULT_ENABLED;
        }
        return new FlyScreenSettings(SettingsStores.get(context)).isEnabled();
    }

    /**
     * 用户开关：先落盘再启停。
     *
     * @param context 任意 Context；null 时空操作
     * @param enabled true 表示要投副屏
     */
    public static void setEnabled(Context context, boolean enabled) {
        if (context == null) {
            return;
        }
        ISettingsStore store = SettingsStores.get(context);
        new FlyScreenSettings(store).setEnabled(enabled);
        sync(context);
    }

    // ---- 生命周期 ----

    @Override
    public void onCreate() {
        super.onCreate();
        handler = new Handler(Looper.getMainLooper());
        settings = new FlyScreenSettings(SettingsStores.get(this));
        if (!settings.isEnabled()) {
            stopSelf();
            return;
        }
        displayManager = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        controller = new FlyScreenController(presenterImpl);
        controller.setEnabled(true);
        displayManager.registerDisplayListener(displayListener, handler);
        // 检查当前已连接的副屏（DISPLAY_CATEGORY_PRESENTATION API 17+）
        Display[] displays = displayManager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
        if (displays != null && displays.length > 0) {
            checkDisplay(displays[0].getDisplayId());
        } else if (!controller.isShowing()) {
            // 没有副屏：等待 onDisplayAdded，不立刻退出
            Log.d(TAG, "no secondary display now, waiting for connection");
        }
        subscriber = new NavBridgeSubscriber(AmapBridge.getInstance(this));
        subscriber.setCallback(navCallback);
        subscriber.attach();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        if (subscriber != null) {
            subscriber.detach();
        }
        if (displayManager != null) {
            displayManager.unregisterDisplayListener(displayListener);
        }
        dismissPresentation();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ---- 内部 ----

    /** 检查某个 displayId 是否是 PRESENTATION 类副屏，若是则通知控制器。 */
    private void checkDisplay(int displayId) {
        Display d = displayManager.getDisplay(displayId);
        if (d == null) {
            return;
        }
        // DISPLAY_CATEGORY_PRESENTATION 副屏的标志：FLAG_PRESENTATION
        boolean isPresentation = (d.getFlags() & Display.FLAG_PRESENTATION) != 0;
        if (isPresentation && controller != null) {
            controller.onDisplayConnected(displayId);
        }
    }

    private void dismissPresentation() {
        if (presentation != null) {
            try {
                presentation.dismiss();
            } catch (RuntimeException ignored) {
                // 副屏已移除时 dismiss 会抛，安全忽略
            }
            presentation = null;
        }
    }

    /** FlyScreenController.Presenter 实现：在指定副屏开 / 关 Presentation。 */
    private final FlyScreenController.Presenter presenterImpl = new FlyScreenController.Presenter() {
        @Override
        public void show(int displayId) {
            dismissPresentation();
            Display display = displayManager.getDisplay(displayId);
            if (display == null) {
                Log.w(TAG, "display gone before show");
                stopSelf();
                return;
            }
            settings.setDisplayId(displayId);
            presentation = new NavPresentation(FlyScreenService.this, display);
            try {
                presentation.show();
                Log.d(TAG, "presentation shown on display " + displayId);
            } catch (RuntimeException e) {
                Log.w(TAG, "presentation show failed: " + e.getClass().getSimpleName());
                presentation = null;
                stopSelf();
            }
        }

        @Override
        public void hide() {
            settings.setDisplayId(FlyScreenSettings.NO_DISPLAY);
            dismissPresentation();
        }
    };

    /** 导航状态回调：有内容时更新 Presentation，停止导航时隐藏。 */
    private final NavBridgeSubscriber.Callback navCallback = new NavBridgeSubscriber.Callback() {
        @Override
        public void onNavStarted(NavBridgeSubscriber.NavState state) {
            if (presentation != null) {
                presentation.update(state);
            }
        }

        @Override
        public void onNavUpdated(NavBridgeSubscriber.NavState state) {
            if (presentation != null) {
                presentation.update(state);
            }
        }

        @Override
        public void onNavStopped() {
            if (presentation != null) {
                presentation.showIdle();
            }
        }
    };

    // ---- 副屏内容 Presentation ----

    /**
     * 副屏显示内容（UI 层内部类，遵循纯黑白双档 + MAIN 区液态玻璃内卡）。
     */
    static class NavPresentation extends Presentation {

        private ImageView turnIcon;
        private TextView roadText;
        private TextView distText;

        NavPresentation(Context context, Display display) {
            super(context, display);
        }

        @Override
        protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            Resources res = getContext().getResources();
            boolean night = PageNightMode.isNight();
            int mode = night ? 1 : 0;
            int primary = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
            int secondary = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_SECONDARY, mode);

            LinearLayout root = new LinearLayout(getContext());
            root.setOrientation(LinearLayout.VERTICAL);
            root.setGravity(Gravity.CENTER);
            int pagePad = res.getDimensionPixelSize(R.dimen.page_inset);
            root.setPadding(pagePad, pagePad, pagePad, pagePad);
            root.setBackgroundColor(SoftGlassScheme.color(res, SoftGlassScheme.ROLE_PAGE_BG, mode));

            LinearLayout card = buildGlassCard(res, night, primary, secondary);
            root.addView(card, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            setContentView(root);
        }

        private LinearLayout buildGlassCard(Resources res, boolean night, int primary, int secondary) {
            LinearLayout card = new LinearLayout(getContext());
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            int pad = res.getDimensionPixelSize(R.dimen.card_padding);
            card.setPadding(pad, pad, pad, pad);
            int fill = GlassArea.fillColor(res, GlassArea.MAIN, night ? 1 : 0, GlassArea.MAX_FILL_ALPHA);
            card.setBackground(CardGlassBackdrop.plate(res, night, fill, null, GlassArea.MAIN));

            int iconSize = res.getDimensionPixelSize(R.dimen.nav_turn_icon_size);
            turnIcon = new ImageView(getContext());
            turnIcon.setImageResource(R.drawable.ic_nav_turn_big);
            turnIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            turnIcon.setContentDescription(res.getString(R.string.fly_screen_turn_desc));
            turnIcon.setColorFilter(primary);
            card.addView(turnIcon, new LinearLayout.LayoutParams(iconSize, iconSize));

            LinearLayout textCol = new LinearLayout(getContext());
            textCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            colLp.leftMargin = pad;
            card.addView(textCol, colLp);

            roadText = new TextView(getContext());
            roadText.setTextColor(primary);
            roadText.setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.text_card_title));
            roadText.setSingleLine(true);
            roadText.setEllipsize(TextUtils.TruncateAt.END);
            roadText.setText(R.string.fly_screen_idle);
            textCol.addView(roadText);

            distText = new TextView(getContext());
            distText.setTextColor(secondary);
            distText.setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.text_number_main));
            distText.setText(R.string.fly_screen_idle_dist);
            textCol.addView(distText);
            return card;
        }

        /** 更新导航内容。 */
        void update(NavBridgeSubscriber.NavState state) {
            if (state == null) {
                return;
            }
            if (roadText != null) {
                String road = state.nextRoad != null && !state.nextRoad.isEmpty()
                        ? state.nextRoad : getContext().getString(R.string.fly_screen_idle);
                roadText.setText(road);
            }
            if (distText != null) {
                String dist = formatDist(state.remainDist);
                if (dist.isEmpty()) {
                    distText.setText(R.string.fly_screen_idle_dist);
                } else {
                    distText.setText(dist);
                }
            }
        }

        private static String formatDist(int meters) {
            if (meters <= 0) {
                return "";
            }
            if (meters >= 1000) {
                return (meters / 1000) + "." + ((meters % 1000) / 100) + " km";
            }
            return meters + " m";
        }

        /** 导航结束时显示待机状态。 */
        void showIdle() {
            if (roadText != null) {
                roadText.setText(R.string.fly_screen_idle);
            }
            if (distText != null) {
                distText.setText(R.string.fly_screen_idle_dist);
            }
        }
    }
}
