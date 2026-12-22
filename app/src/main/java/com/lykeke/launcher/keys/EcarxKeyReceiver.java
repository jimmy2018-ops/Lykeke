package com.lykeke.launcher.keys;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.KeyEvent;

import com.lykeke.launcher.log.AppLog;

/**
 * 820A 方控按键接收器（data 层，manifest 注册）。
 *
 * <p><b>它接的是哪条</b>：ECARX 的五条有序广播 —— 语音键 / 自定义键 / 音源键 /
 * 接听挂断键 / 多功能键（action 常量见 {@link EcarxKeyProtocol}）。
 * 这是<b>与 {@code hozon.intent.action.SWC_MEDIA_KEY} 并列的另一条厂商通道</b>，
 * 两者互不替代：那条是另一家 OEM 的协议，这条是 820A 的。
 *
 * <p><b>它只做一件事</b>：把「键码 + 单击/长按」翻译成一次 {@link KeyEvent}，
 * 交给唯一判定处 {@link GlobalKeyRouter}。跟 {@link VendorMediaKeyReceiver} 一模一样的
 * 范式 —— 不在这里判「该不该消费」、也不在这里挑「按下去做什么」，
 * 否则规则就有两份、迟早漂。
 *
 * <p><b>为什么合成 {@code ACTION_DOWN} 而不是配一对 DOWN/UP</b>：ECARX 的广播每条只发一次
 * （系统已经替我们分好「单击」与「长按」），而转发路径本来就只认 {@code ACTION_DOWN}。
 * 合成一次按下正好对上；长按也一样只合成一次按下 —— 长按的语义由键码与既有手势层
 * （{@code KeyGestureHub}）处理，不由本类重复实现。
 *
 * <p><b>冷启动零贡献</b>：构造与 {@code onReceive} 都不初始化任何单例。
 *
 * <p><b>来源</b>：已存档的接口实读记录第 128 条（B 类样本，只取接口参数）。
 * 本类只取 action 名与两个 extra 键名，参考工程的方法体、类结构与文案一行未取。
 */
public class EcarxKeyReceiver extends BroadcastReceiver {

    private static final String TAG = "EcarxKeyReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        try {
            KeyEvent event = eventOf(intent);
            if (event == null) {
                return;
            }
            if (GlobalKeyRouter.onMediaKeyBroadcast(context, wrap(event, intent))) {
                abortOrdered();
            }
        } catch (RuntimeException broken) {
            // 不同固件的载荷形态不一致：解析失败一律静默放行，绝不崩（同 VendorMediaKeyReceiver）
            AppLog.w(TAG, "ECARX 方控广播解析失败: " + broken.getClass().getSimpleName());
        }
    }

    /**
     * 从 ECARX 广播里取按键事件。
     *
     * <p>三条判据，缺一不可：
     * <ol>
     *   <li>action 是本协议认识的那五条之一（标准 {@code MEDIA_BUTTON} 由
     *       {@code GlobalKeyReceiver} 接，这里不抢）；</li>
     *   <li>键码 extra 存在且 &gt; 0（缺 extra 时系统给 0，那是 {@code KEYCODE_UNKNOWN}）；</li>
     *   <li>键码是本协议认识的键（语音 / 上一曲 / 下一曲）—— 不认识的键放行，
     *       不猜它是什么。</li>
     * </ol>
     *
     * @param intent 收到的广播
     * @return 按键事件；取不到返回 null
     */
    static KeyEvent eventOf(Intent intent) {
        if (intent == null || !EcarxKeyProtocol.isOemAction(intent.getAction())) {
            return null;
        }
        int keyCode = intent.getIntExtra(EcarxKeyProtocol.EXTRA_KEY_TYPE, -1);
        if (keyCode <= 0 || !EcarxKeyProtocol.isHandled(keyCode)) {
            return null;
        }
        long now = SystemClock.uptimeMillis();
        return new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0);
    }

    /**
     * 把「事件 + 原广播」包成标准 {@code MEDIA_BUTTON} 交给统一入口。
     *
     * <p>为什么复用 {@code GlobalKeyRouter.onMediaKeyBroadcast}：那条入口负责
     * 去重、开关、前台判定与手势分派，全工程只有这一份；新造一条并行入口
     * 意味着两条通道的规则会各写一遍。
     *
     * @param event  按键事件
     * @param origin 原始广播
     * @return 包好的广播；永不为 null
     */
    private static Intent wrap(KeyEvent event, Intent origin) {
        Intent carrier = new Intent(Intent.ACTION_MEDIA_BUTTON);
        carrier.putExtra(Intent.EXTRA_KEY_EVENT, event);
        return carrier;
    }

    /** 只有决策为消费时才 abort；非有序广播上 abort 会抛，静默即可。 */
    private void abortOrdered() {
        try {
            abortBroadcast();
        } catch (RuntimeException notOrdered) {
            // 普通广播上 abort 会抛：动作已经执行，失败无副作用
        }
    }
}
