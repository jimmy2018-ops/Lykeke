package com.lykeke.launcher.data.test;

import android.content.Context;

import java.util.IdentityHashMap;

/**
 * 单测自造「厂商输入接口」：形状照 820A 的 {@code Input} / {@code IKeyCallback} 的
 * <b>接口签名形态</b>（登记在已存档的接口实读记录），但类名、包名、实现全部是本工程自写的。
 *
 * <p>用途只有一个：给 {@code EcarxKeyCaptureSource.ReflectionBridge} 一个
 * 开发机上真能 {@code Class.forName} 到的目标，从而让「代理实例必须复用」这条路径
 * 在没有厂商 jar 的机器上也能被用例执行到。本类不参与打包（在 {@code src/test} 下）。
 */
public final class FakeVendorInput {

    /**
     * 回调接口：与厂商 {@code IKeyCallback} 同形（两个 {@code int} 入参方法），
     * 外加一个名字对不上的 {@link #unknown(int)}，用来验证代理只派发认识的方法。
     */
    public interface Callback {
        void onKeyPressed(int keyCode);

        void onKeyReleased(int keyCode);

        /** 名字不在生产登记表里：代理应走默认值而不是误派发。 */
        int unknown(int keyCode);
    }

    private static final IdentityHashMap<Object, Boolean> SEEN_PROXIES =
            new IdentityHashMap<Object, Boolean>();

    private static int requestCount;
    private static int abandonCount;
    private static Object lastRequested;
    private static Object abandoned;

    private FakeVendorInput() {
    }

    /** 静态工厂：签名与 {@code Input.create(Context)} 对齐。 */
    public static FakeVendorInput create(Context context) {
        return new FakeVendorInput();
    }

    /** 登记接管：签名与 {@code requestKeysInterception(int[], IKeyCallback)} 对齐。 */
    public int[] requestKeysInterception(int[] keys, Callback callback) {
        requestCount++;
        lastRequested = callback;
        SEEN_PROXIES.put(callback, Boolean.TRUE);
        return keys == null ? new int[0] : keys.clone();
    }

    /** 交还控制权：签名与 {@code abandonKeysInterception(IKeyCallback)} 对齐。 */
    public void abandonKeysInterception(Callback callback) {
        abandonCount++;
        abandoned = callback;
    }

    /** 模拟厂商 binder 线程回调「按下」。 */
    public static void press(int keyCode) {
        ((Callback) lastRequested).onKeyPressed(keyCode);
    }

    /** 模拟厂商回调「抬起」。 */
    public static void release(int keyCode) {
        ((Callback) lastRequested).onKeyReleased(keyCode);
    }

    /** 模拟厂商回调一个生产侧没登记的方法名，返回值走默认值。 */
    public static int unknown(int keyCode) {
        return ((Callback) lastRequested).unknown(keyCode);
    }

    /** 收到 request 的回调对象（代理实例）。 */
    public static Object requested() {
        return lastRequested;
    }

    /** 收到 abandon 的回调对象（代理实例）。 */
    public static Object abandoned() {
        return abandoned;
    }

    public static int requestCount() {
        return requestCount;
    }

    public static int abandonCount() {
        return abandonCount;
    }

    /** 造过几个不同的代理实例（按对象身份去重）。 */
    public static int distinctProxyCount() {
        return SEEN_PROXIES.size();
    }

    /** 用例之间必须归零：全是静态状态。 */
    public static void reset() {
        SEEN_PROXIES.clear();
        requestCount = 0;
        abandonCount = 0;
        lastRequested = null;
        abandoned = null;
    }
}
