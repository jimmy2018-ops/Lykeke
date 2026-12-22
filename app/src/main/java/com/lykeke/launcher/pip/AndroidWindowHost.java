package com.lykeke.launcher.pip;

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Build;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.OverlayWindowType;

/**
 * 悬浮小窗平台适配器（平台层）。
 *
 * <p>本类是 {@code android.view.WindowManager} 与 domain 层 {@link FloatWindowController}
 * 之间唯一的桥：加窗 / 移窗 / 撤窗、屏幕尺寸、小窗尺寸、悬浮窗授权查询。
 *
 * <p><b>窗口类型分档不在本类里判</b>：窗口类型由 controller 依能力门算好的
 * {@code applicationOverlay} 布尔传入（true = API 26+）。
 *
 * <p><b>版本判定只在被调用处就地判</b>：{@link #canDrawOverlays()} 用到的
 * {@code Settings.canDrawOverlays} 是 API 23 方法，低版本车机没有这项授权检查，
 * 因此本方法内自判 {@link Build.VERSION#SDK_INT} 并返回 false，不依赖调用方先判。
 * 这样本类单独被调用也是安全的（能力门只用来决定界面是否显示入口）。
 */
public final class AndroidWindowHost implements FloatWindowController.WindowHost {

    private final Context context;
    private final WindowManager windowManager;

    /** 当前窗口参数；一次只托管一个小窗，故用单字段而非 Map。 */
    private WindowManager.LayoutParams params;

    public AndroidWindowHost(Context context) {
        Context app = context != null ? context.getApplicationContext() : null;
        this.context = app != null ? app : context;
        this.windowManager = (WindowManager) this.context.getSystemService(Context.WINDOW_SERVICE);
    }

    @Override
    public boolean canDrawOverlays() {
        // Settings.canDrawOverlays 是 API 23 新增；API 19 车机无此授权模型，
        // 悬浮窗只能靠 TYPE_SYSTEM_ALERT 装机预授权，查询结果一律视为未授权。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return Settings.canDrawOverlays(context);
        }
        return false;
    }

    @Override
    public int screenWidth() {
        return metrics().widthPixels;
    }

    @Override
    public int screenHeight() {
        return metrics().heightPixels;
    }

    @Override
    public int cardWidth() {
        return context.getResources().getDimensionPixelSize(R.dimen.nav_mini_card_width);
    }

    @Override
    public int cardHeight() {
        return context.getResources().getDimensionPixelSize(R.dimen.nav_mini_card_height);
    }

    @Override
    public void addView(View content, boolean applicationOverlay) {
        params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                OverlayWindowType.ofApplicationOverlay(applicationOverlay),
                // 不抢触摸：窗外触摸继续给下面的导航应用；不加 NOT_FOCUSABLE，
                // 让旋钮/方向键能落到小窗上完成平移与确认关闭。
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        windowManager.addView(content, params);
    }

    @Override
    public void moveView(View content, int x, int y) {
        if (params == null) {
            return;
        }
        params.x = x;
        params.y = y;
        windowManager.updateViewLayout(content, params);
    }

    @Override
    public void removeView(View content) {
        try {
            windowManager.removeView(content);
        } finally {
            params = null;
        }
    }

    private DisplayMetrics metrics() {
        DisplayMetrics dm = new DisplayMetrics();
        windowManager.getDefaultDisplay().getMetrics(dm);
        return dm;
    }
}
