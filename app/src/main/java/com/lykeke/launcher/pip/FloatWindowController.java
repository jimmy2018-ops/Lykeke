package com.lykeke.launcher.pip;

import android.util.Log;
import android.view.MotionEvent;
import android.view.View;

import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.OverlayWindowType;
import com.lykeke.launcher.storage.StorageRepository;

/**
 * 导航悬浮小窗生命周期控制器（domain 层）。
 *
 * <p><b>为什么不用系统画中画</b>：{@code PictureInPictureMode} 只能让本应用自己的
 * Activity 进入画中画，无法「在别的应用上层悬浮显示导航信息」。本工程统一用
 * {@code WindowManager} 悬浮小窗，API 19 起全档通用。
 * {@link ICapabilityGate#FEATURE_PICTURE_IN_PICTURE} 只当「小窗能力」的语义标记，
 * 用来决定要不要向宿主说「按应用覆盖层走」——<b>具体是哪个窗口类型不在这里算</b>：
 * 全程不调用系统画中画 API。
 *
 * <p><b>分档</b>：悬浮窗权限按能力门判——{@link ICapabilityGate#FEATURE_RUNTIME_PERM}
 * 为 true（API 23+）时才需要 {@code SYSTEM_ALERT_WINDOW}，此时向 {@link WindowHost}
 * 追问授权；API 19~22 是安装时授权，直接显示。本类不 import {@code android.os.Build}。
 *
 * <p><b>熄火断电</b>：小窗位置每次变化都经 {@link StorageRepository} 同步 {@code commit()}
 * 落盘，下次导航恢复上次位置。
 *
 * <p><b>分层与可测</b>：真正碰 {@code WindowManager} / 屏幕尺寸 / 权限的是平台适配器
 * {@link AndroidWindowHost}，通过 {@link WindowHost} 注入，因此本类可在 JVM 单测里跑通，
 * 不需要真窗口与真车机。本类不做 View 渲染，只管理窗口与坐标。
 */
public final class FloatWindowController implements IFloatWindowController {

    private static final String TAG = "FloatWindow";

    /** 落盘 key：小窗左上角 X 坐标（px）。 */
    public static final String KEY_X = "float_window_x";

    /** 落盘 key：小窗左上角 Y 坐标（px）。 */
    public static final String KEY_Y = "float_window_y";

    private static final String REASON_NO_CAPABILITY = "本车机不支持悬浮小窗";
    private static final String REASON_NO_CONTENT = "悬浮小窗内容为空";
    private static final String REASON_NO_PERMISSION = "未授予悬浮窗权限，悬浮小窗已关闭";
    private static final String REASON_ADD_FAILED = "悬浮小窗添加失败";

    /** 平台窗口出口：把 WindowManager / 屏幕尺寸 / 悬浮窗权限挡在 domain 层外。 */
    public interface WindowHost {
        /** API 23+ 是否已授予 {@code SYSTEM_ALERT_WINDOW}；只在能力门判定需要时调用。 */
        boolean canDrawOverlays();

        int screenWidth();

        int screenHeight();

        int cardWidth();

        int cardHeight();

        /** 加窗；{@code applicationOverlay} 为 true 走 API 26+ 的应用覆盖层窗口类型。 */
        void addView(View content, boolean applicationOverlay);

        void moveView(View content, int x, int y);

        void removeView(View content);
    }

    private final WindowHost host;
    private final StorageRepository storage;
    private final ICapabilityGate gate;

    private View content;
    private Listener listener;
    private boolean showing;
    private boolean draggable = true;
    private int posX;
    private int posY;
    private float downRawX;
    private float downRawY;
    private int dragStartX;
    private int dragStartY;
    private boolean dragging;

    public FloatWindowController(WindowHost host, StorageRepository storage, ICapabilityGate gate) {
        this.host = host;
        this.storage = storage;
        this.gate = gate;
        restorePosition();
    }

    @Override
    public void show(View content, Listener l) {
        this.listener = l;
        if (gate == null || !gate.can(ICapabilityGate.FEATURE_BASE)) {
            fail(REASON_NO_CAPABILITY);
            return;
        }
        if (content == null) {
            fail(REASON_NO_CONTENT);
            return;
        }
        if (showing) {
            return;
        }
        if (needsOverlayPermission() && !host.canDrawOverlays()) {
            fail(REASON_NO_PERMISSION);
            return;
        }
        this.content = content;
        clampPosition();
        bindDrag(content);
        try {
            host.addView(content, gate.can(ICapabilityGate.FEATURE_PICTURE_IN_PICTURE));
        } catch (Exception e) {
            Log.w(TAG, "addView failed", e);
            this.content = null;
            fail(REASON_ADD_FAILED);
            return;
        }
        showing = true;
        if (listener != null) {
            listener.onShown();
        }
    }

    @Override
    public void hide() {
        if (!showing || content == null) {
            return;
        }
        try {
            host.removeView(content);
        } catch (Exception e) {
            Log.w(TAG, "removeView failed", e);
        }
        showing = false;
        content = null;
        if (listener != null) {
            listener.onHidden();
        }
    }

    @Override
    public boolean isShowing() {
        return showing;
    }

    @Override
    public void setPosition(int x, int y) {
        applyPosition(x, y, true);
    }

    @Override
    public int[] position() {
        return new int[]{posX, posY};
    }

    @Override
    public void setDraggable(boolean draggable) {
        this.draggable = draggable;
    }

    // ---------------- 坐标与落盘 ----------------

    /**
     * API 23+ 才需要 {@code SYSTEM_ALERT_WINDOW}：能力门里
     * {@link ICapabilityGate#FEATURE_RUNTIME_PERM} 的版本门槛正好是 23。
     * API 19~22 是安装时授权，返回 false，不查授权直接显示。
     */
    private boolean needsOverlayPermission() {
        return gate.can(ICapabilityGate.FEATURE_RUNTIME_PERM);
    }

    /** 统一的位置变更出口：夹取 → 挪窗 → （可选）落盘 → 回调。 */
    private void applyPosition(int x, int y, boolean persist) {
        posX = x;
        posY = y;
        clampPosition();
        if (showing && content != null) {
            try {
                host.moveView(content, posX, posY);
            } catch (Exception e) {
                Log.w(TAG, "moveView failed", e);
            }
        }
        if (persist) {
            persistPosition();
        }
        if (listener != null) {
            listener.onPositionChanged(posX, posY);
        }
    }

    private void clampPosition() {
        posX = clamp(posX, 0, host.screenWidth() - host.cardWidth());
        posY = clamp(posY, 0, host.screenHeight() - host.cardHeight());
    }

    private static int clamp(int value, int min, int max) {
        if (max < min) {
            return min;
        }
        if (value < min) {
            return min;
        }
        return value > max ? max : value;
    }

    /** 构造时恢复上次位置；没有记录时给一个不挡导航主体的默认落点。 */
    private void restorePosition() {
        posX = storage != null ? storage.getInt(KEY_X, defaultX()) : defaultX();
        posY = storage != null ? storage.getInt(KEY_Y, defaultY()) : defaultY();
        clampPosition();
    }

    private int defaultX() {
        return Math.max(0, host.screenWidth() / 12);
    }

    private int defaultY() {
        return Math.max(0, host.screenHeight() / 3);
    }

    private void persistPosition() {
        if (storage == null) {
            return;
        }
        storage.putInt(KEY_X, posX);
        storage.putInt(KEY_Y, posY);
    }

    // ---------------- 触摸拖动 ----------------

    private void bindDrag(View view) {
        view.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                return handleTouch(event);
            }
        });
    }

    /**
     * 拖动处理。挂在窗身根视图上：ViewGroup 先给子视图（关闭按钮）派发，
     * 子视图没消费才轮到本方法，因此拖窗与点关闭互不抢事件。
     */
    private boolean handleTouch(MotionEvent event) {
        if (!draggable) {
            return false;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                downRawX = event.getRawX();
                downRawY = event.getRawY();
                dragStartX = posX;
                dragStartY = posY;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging) {
                    applyPosition(dragStartX + (int) (event.getRawX() - downRawX),
                            dragStartY + (int) (event.getRawY() - downRawY), false);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                endDrag();
                return true;
            default:
                return false;
        }
    }

    /** 松手才落盘：拖动过程中每帧写闪存会拖慢跟手，且熄火瞬间的最终位置仍会落盘。 */
    private void endDrag() {
        if (dragging) {
            dragging = false;
            persistPosition();
        }
    }

    private void fail(String reason) {
        showing = false;
        Log.w(TAG, reason);
        if (listener != null) {
            listener.onError(reason);
        }
    }
}
