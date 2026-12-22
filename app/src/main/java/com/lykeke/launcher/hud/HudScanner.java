package com.lykeke.launcher.hud;

/**
 *
 * <p>为什么接口放在 {@code hud} 而不是 {@code ui}：契约的两头分别是
 * 「设置页的弹层」（{@code ui/HudScanPage}）与「蓝牙扫描」（{@code hud/HudBleScanner}）。
 * 接口若留在 {@code ui} 包，domain 层就要 {@code import com.lykeke.launcher.ui.*}，
 * 依赖方向反过来 —— 与 {@code IHudController} / {@code IHudSettings} 同一口径：
 * 契约在里层、实现在里层、界面在外层引用。
 */
public interface HudScanner {

    /**
     * 开始扫描。
     *
     * <p>实现方要保证回调发生在主线程（界面直接改控件）。
     *
     * @param callback 结果回调，非 null
     */
    void start(Callback callback);

    /** 停止扫描；必须幂等，且停止之后不再回调。 */
    void stop();

    /** 扫描回调。 */
    interface Callback {
        /**
         * 扫到一台设备。
         *
         * @param address 蓝牙地址（连接用）
         * @param name    设备名，可能为空（4.4 的广播里经常没有）
         */
        void onDevice(String address, String name);

        /**
         * 扫描失败。
         *
         * @param reason 可以直接展示给人看的原因
         */
        void onFailed(String reason);
    }
}
