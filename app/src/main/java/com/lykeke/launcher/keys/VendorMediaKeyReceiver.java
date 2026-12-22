package com.lykeke.launcher.keys;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.KeyEvent;

import com.lykeke.launcher.domain.MediaKeys;

/**
 * 厂商方控媒体键通道（data 层，manifest 注册）：接厂商原生方控广播，交唯一判定处。
 *
 * <p><b>为什么要单独一个接收器</b>：本工程的 {@link GlobalKeyReceiver} 只接标准
 * {@code android.intent.action.MEDIA_BUTTON}。车机上另有一条<b>厂商私有</b>广播把方控按键
 * 直接投给应用，action 与载荷都和标准那条不同——它不遵守 {@code EXTRA_KEY_EVENT} 约定，
 * 而是一个整数 extra。不接这条，很多车上的「上一首 / 下一首」根本到不了我方。
 *
 * <p><b>action 的来源</b>：`hozon.intent.action.SWC_MEDIA_KEY`，从厂商方控接收器的
 * manifest 与代码里实读（B 类口径：读方法体确定接口形态，样本登记见
 * 已存档的接口实读记录 §4）。
 * 这是<b>接口事实</b>，不是复制代码——我方只用一个 action 字符串与一个 extra 键名。
 *
 * <p><b>载荷两种都认</b>：
 * <ol>
 *   <li>{@code KEY_EVENT} 里带完整 {@link KeyEvent} → 直接交给唯一的判定处；</li>
 *   <li>只有一个 {@code KeyEvent.keyCode} 整数 → <b>合成一次按下</b>再交给判定处。
 *       合成的原因：厂商广播只在按下时发一次（没有配对的抬起），
 *       而转发路径本来就只认 {@code ACTION_DOWN}，合成 DOWN 正好对上。</li>
 * </ol>
 *
 * <p><b>不做任何判定</b>：与 {@link GlobalKeyReceiver} 同一范式——本类只把
 * {@link Intent} 变成可判定的原始值，取不消费由 {@link GlobalKeyRouter} 决定。
 * 两条通道（标准 + 厂商）走<b>同一个</b> {@link GlobalKeyRouter}，不可能各有一套规则。
 *
 * <p><b>冷启动零贡献</b>：构造与 {@code onReceive} 都不初始化任何单例，
 * 只在真正要消费时才走到 {@code CustomKeyManager}（与 {@link GlobalKeyReceiver} 同口径）。
 */
public class VendorMediaKeyReceiver extends BroadcastReceiver {

    /**
     * 厂商方控广播 action。
     *
     * <p>值是读出来的，不是猜的。为什么还要抽成常量：单测与 manifest 要用同一份，
     * 且它只该在 data 层出现一次。
     *
     * <p><b>出处</b>：厂商方控接收器的 manifest 给出两条 intent-filter，其中一条逐字写着
     * {@code hozon.intent.action.SWC_MEDIA_KEY}；载荷形态由该方法体确定
     * （厂商分支从整数 extra {@code "KeyEvent.keyCode"} 取键码）。
     *
     * <p><b>这是协议 action，非复制实现</b>：广播 action 名与 extra 键名是收发两端必须逐字一致的
     * <b>通信协议标识</b>，不是可改写的实现代码、也不是可自拟的文案——它本身就是收到这条键的前提，
     * 运行期发现不了（发现之前根本收不到）。本工程只取这一条 action 与一个 extra 键名，
     * 不取任何方法体、类结构、常量表或字符串文案；与
     * {@code com.ecarx.action.OPEN_AVM} / {@code com.geely.action.GEAR_*} 属同一类既有先例。
     */
    public static final String ACTION_SWC_MEDIA_KEY = "hozon.intent.action.SWC_MEDIA_KEY";

    /** 厂商广播里承载键码的整数 extra 名。 */
    static final String EXTRA_KEY_CODE = "KeyEvent.keyCode";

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
            // 厂商广播的载荷形态在不同固件上不一致：解析失败一律静默放行，绝不崩
        }
    }

    /**
     * 从厂商广播里取按键事件。
     *
     * <p>先认标准 {@code EXTRA_KEY_EVENT}（有的固件两条通道用同一个 schema），
     * 没有就按整数 extra 合成一次按下。
     *
     * @param intent 收到的广播
     * @return 按键事件；取不到返回 null
     */
    static KeyEvent eventOf(Intent intent) {
        if (intent == null) {
            return null;
        }
        Object raw = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
        if (raw instanceof KeyEvent) {
            return (KeyEvent) raw;
        }
        int keyCode = intent.getIntExtra(EXTRA_KEY_CODE, -1);
        // 键码 0 是 KEYCODE_UNKNOWN，等于「没给键」；负数更不可能。
        // 判 <= 0 而不是 < 0：缺 extra 时系统给的是 0，若只判 < 0 就会合成一个键码 0 的
        // 假事件——它一路走到转发白名单才被挡下，中间白跑一遍映射查询。
        if (keyCode <= 0) {
            return null;
        }
        long now = SystemClock.uptimeMillis();
        return new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0);
    }

    /**
     * 把「事件 + 原广播」包成一个 {@link Intent} 交给统一入口。
     *
     * <p>为什么不直接调 {@code GlobalKeyRouter} 的更细的入口：那两个入口都收
     * {@link Intent}（要读自家标记），复用同一个入口意味着两条通道的去重、开关、
     * 前台判定<b>完全同一份代码</b>，不会漂。
     *
     * @param event  按键事件
     * @param origin 原始广播（只用来判「是不是自家发的」）
     * @return 包好的广播；永不为 null
     */
    private static Intent wrap(KeyEvent event, Intent origin) {
        Intent carrier = new Intent(Intent.ACTION_MEDIA_BUTTON);
        carrier.putExtra(Intent.EXTRA_KEY_EVENT, event);
        if (MediaKeys.isSelfIntent(origin)) {
            // 自家标记要透传：否则厂商通道会把本应用自己发的键当成用户按键再转一次
            carrier.putExtra(MediaKeys.EXTRA_FROM_LAUNCHER, true);
        }
        return carrier;
    }

    /** 只有决策为消费时才 abort；非有序广播上 abort 会抛，静默即可。 */
    private void abortOrdered() {
        try {
            abortBroadcast();
        } catch (RuntimeException notOrdered) {
            // 厂商广播常是普通广播：动作已经执行，abort 失败无副作用
        }
    }
}
