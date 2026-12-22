package com.lykeke.launcher.ui;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Intent;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

import com.lykeke.launcher.data.KeyCaptureAccessibilitySource;
import com.lykeke.launcher.keys.GlobalKeyRouter;
import com.lykeke.launcher.log.AppLog;

/**
 * 方控码值抓取的无障碍服务（UI 表现层，只做转发）。
 *
 * <p><b>零业务</b>：本类全部内容是「框架回调 → data 层静态桥 / 业务层路由」的转发，不含业务、
 * 不含 View、不落盘、不启线程。抓码、缓冲、主线程回调全在
 * {@link KeyCaptureAccessibilitySource}；全局方控的规则判定全在
 * {@link GlobalKeyRouter} → {@code keys/GlobalKeyPolicy}。
 *
 * <p><b>为什么放 ui/</b>：派单指定落点。放哪层都不越界——它不碰数据，只做一次转发。
 *
 * <p><b>static 桥豁免</b>：本类由 Android Framework 实例化（用户在系统设置里授权后由系统绑定），
 * 无法走构造注入，故经 {@code KeyCaptureAccessibilitySource.deliver(int)} 静态转发。
 * 这是 {@code 项目约定.md} §4「Framework 实例化的 Service 允许 static 桥」口径的第二处应用，
 * 与 {@code music/PlayingListener} 同型，PM 已按同一口径批准。
 *
 * 现在顺序固定为：①先无条件送诊断（缓冲与页面照旧，用户改完开关也能在诊断页看到键）；
 * ②问 {@link GlobalKeyRouter}；③只有路由说要消费才 {@code return true}。
 * 两条都不会被对方绕过：诊断在前保证「诊断页始终能抓到键」这条既有承诺不变，
 * 策略在后保证「只有被改派给本应用的键才会被吞」。
 *
 * <p><b>为什么不在这里判任何规则</b>：本类是 Framework 实例化的，无法单测；
 * 规则全在纯函数 {@code GlobalKeyPolicy} 里，JVM 上就能把每条边界跑一遍。
 */
public class KeyCaptureService extends AccessibilityService {

    private static final String TAG = "KeyCaptureService";

    /**
     * 按键回调（API 18+）。
     *
     * <p>先送诊断，再问全局方控：诊断永远拿得到键，消费与否由策略决定。
     * {@code repeatCount > 0} 是长按连发，两条路都丢弃（诊断页会被刷屏、全局方控会连执行）。
     *
     * <p><b>实测口径</b>：{@code adb shell input keyevent} 注入的键<b>不会</b>经过无障碍输入过滤器
     * （走的是 {@code injectInputEvent}，绕过 {@code AccessibilityInputFilter}），
     * 只有内核级真实按键（模拟器 {@code emu event send EV_KEY:...}）才回调本方法。
     * 因此设备验证必须用内核级注入，详见冒烟记录 §B0。
     */
    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (event == null || event.getRepeatCount() > 0) {
            return false;
        }
        if (event.getAction() != KeyEvent.ACTION_DOWN) {
            return false;
        }
        KeyCaptureAccessibilitySource.deliver(event.getKeyCode());
        return GlobalKeyRouter.onAccessibilityKey(this, event);
    }

    /**
     * 服务连接：断言能力声明在位。
     *
     * <p>{@code canRequestFilterKeyEvents} 漏写是<b>致命且静默</b>的失败——服务能起来、
     * 能授权、{@code onKeyEvent} 永不回调、无任何报错。XML 已声明，这里再做一次运行时兜底：
     * 能力不在位就地补 {@code setServiceInfo}，并把「未在位」记进日志（只记能力名，不记键序）。
     */
    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        KeyCaptureAccessibilitySource.markConnected();
        ensureFilterKeyCapability();
    }

    /** 服务被系统解绑：标记断开。缓冲与监听者保留，用户重新授权即恢复。 */
    @Override
    public boolean onUnbind(Intent intent) {
        KeyCaptureAccessibilitySource.markDisconnected();
        return super.onUnbind(intent);
    }

    /** 无障碍事件流：本服务不读界面内容，一律忽略（键过滤不依赖事件类型）。 */
    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // 单一用途：只抓按键，不读窗口内容
    }

    /** 无障碍中断：无状态可清，按键控制权本就不在我们手里。 */
    @Override
    public void onInterrupt() {
        // 只做转发与策略判定，无需处理
    }

    // ---------------- 内部 ----------------

    /**
     * 能力兜底：{@code flagRequestFilterKeyEvents} 不在位时补上。
     *
     * <p>补的是标志位，能力本身仍由 {@code res/xml/key_capture_accessibility.xml} 的
     * {@code canRequestFilterKeyEvents="true"} 提供——XML 漏写时这里补不了，
     * 所以 {@code AccessibilityConfigTest} 直接解析 XML 做静态守卫。
     */
    private void ensureFilterKeyCapability() {
        try {
            AccessibilityServiceInfo info = getServiceInfo();
            if (info == null) {
                return;
            }
            if ((info.flags & AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS) != 0) {
                return;
            }
            info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
            setServiceInfo(info);
            AppLog.w(TAG, "无障碍键过滤标志缺失，已就地补上");
        } catch (Throwable t) {
            AppLog.w(TAG, "无障碍能力声明读取失败");
        }
    }
}
