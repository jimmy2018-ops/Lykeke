package com.lykeke.launcher.domain;

/**
 * 方控按键来源契约（业务领域层）。
 *
 * <p><b>本批只落契约，不实现具体。</b>四平台统一走 {@code Dialog.setOnKeyListener}
 * 前台抓取即可覆盖 F13 的诊断诉求；820A 的 ECARX 输入拦截接口
 * （{@code com.ecarx.xui.adaptapi.input.Input#requestKeysInterception}）属厂商私有 API，
 * 未在真机验证前不接主链路。
 *
 * <p>第二批落地时的硬约束（届时实现放 data 层，与 {@code PlatformProbeImpl}
 * 「反射隔离在 data 层」的既有先例一致）：
 * <ol>
 *   <li>只 {@code Class.forName} + 反射，不 import 厂商类、不落 vendor jar/aar，
 *       工程不需要自备厂商 SDK 就能编译；</li>
 *   <li>探测必须短路：类不存在即刻返回 {@link #available()} false，不给
 *       CS11 / E01 / E03 增加任何启动开销；</li>
 *   <li>反射链上任何 {@code Throwable} 一律吞掉转 false，绝不因探测把诊断页弄崩。</li>
 * </ol>
 *
 * <p>调用方口径：{@code available()} 为 false 时静默降级到统一的前台键转发路径，
 * 界面不提示、不置灰——诊断页对用户永远只有一个样子。
 */
public interface IKeyCaptureSource {

    /**
     * 厂商拦截通道是否可用。
     *
     * @return true 表示可以走 SDK 抓取（能拿到被系统先消费的键）；false 一律走统一路径
     */
    boolean available();

    /**
     * 开始接管按键。重复调用幂等，不叠加回调。
     *
     * @param listener 码值回调；为 null 时等价于 {@link #stop()}
     */
    void start(Listener listener);

    /** 停止接管。未 {@code start} 过时调用不抛异常。 */
    void stop();

    /** 码值回调。实现类保证在主线程回调。 */
    interface Listener {
        /**
         * @param keyCode 物理按键键码，可能是厂商自定义码（不小于
         *                {@link KeyCodeFormatter#VENDOR_CODE_BASE}）
         */
        void onKey(int keyCode);
    }
}
