package com.lykeke.launcher.data;

import android.content.ContentResolver;
import android.content.Context;
import android.provider.Settings;

import com.lykeke.launcher.domain.INavPolicyStore;
import com.lykeke.launcher.log.AppLog;

/**
 *
 * <hr>
 * <p><b>为什么单独一个类</b>：{@code dockoverlay/} 与 {@code domain/} 都不许 import
 * {@code android.provider.Settings}（前者是接线层、后者要能在 JVM 里跑）。
 * 写系统设置这件事因此只有这一个落点，与 {@link SettingsSwitchWriter} 同一分工：
 * 那个管 ADB 开关，本类管 {@code policy_control}。
 *
 * <p><b>「读失败」与「键不存在」必须分开报</b>：{@code read()} 返回 null 时，
 * 调用方要靠 {@link #lastReadSucceeded()} 判断这是哪一种。二者后续动作完全相反——
 * 键不存在可以快照成 null（恢复时删键），读失败必须放弃本次写入。
 * 所以本类持一个 {@code volatile boolean}，每次 {@code read()} 都重写它。
 *
 * <p><b>写入不在这里确认</b>：{@code putString} 的返回值只代表「这次写被接受」。
 * 回读比对由 {@code domain/PolicyControlJournal} 统一做——那一层同时也管快照、回滚与恢复，
 * 放在一起才不会有第二套判定。
 *
 * <p><b>API 19 可用</b>：{@code Settings.Global} 自 API 17 起存在，{@code getString} /
 * {@code putString} / {@code putString(null)} 全是 API 1 的签名，没有一处在 21+ 才出现。
 * 本类因此不分版本分支。
 *
 * <p><b>不进启动路径</b>：没有静态初始化、没有监听，只在服务挂上 / 摘掉时各调几次。
 *
 * <p><b>日志脱敏</b>：只记异常类名与结局编号，不写策略串内容（那等于把用户装了什么应用写进日志）。
 */
public final class NavPolicySettings implements INavPolicyStore {

    private static final String TAG = "NavPolicy";

    /** AOSP 里这块设置的名字，写死一次；别处一律用常量引用。 */
    private static final String KEY_POLICY_CONTROL = "policy_control";

    private final Context context;

    /** 上一次 {@link #read()} 有没有真的读成功。 */
    private volatile boolean lastReadSucceeded;

    /**
     * @param context 任意 Context；内部只取 ContentResolver，null 时一切读返回 null、写返回 false
     */
    public NavPolicySettings(Context context) {
        this.context = context;
    }

    @Override
    public String read() {
        lastReadSucceeded = false;
        if (context == null) {
            return null;
        }
        try {
            ContentResolver resolver = context.getContentResolver();
            if (resolver == null) {
                return null;
            }
            String value = Settings.Global.getString(resolver, KEY_POLICY_CONTROL);
            lastReadSucceeded = true;
            return value;
        } catch (RuntimeException e) {
            logOnce("read failed:" + e.getClass().getSimpleName());
            return null;
        }
    }

    @Override
    public boolean lastReadSucceeded() {
        return lastReadSucceeded;
    }

    @Override
    public boolean write(String value) {
        if (context == null) {
            return false;
        }
        try {
            ContentResolver resolver = context.getContentResolver();
            if (resolver == null) {
                return false;
            }
            // putString 传 null 在 AOSP 里是「删掉这个键」。恢复「原来就没有」的那一档靠它，
            // 不能写空串——空串会让系统留下一个空值，与「从来没有这个键」不是一回事。
            return Settings.Global.putString(resolver, KEY_POLICY_CONTROL, value);
        } catch (SecurityException e) {
            // 没有 WRITE_SECURE_SETTINGS：系统当场拦下，一次都没有落地
            logOnce("write denied:" + e.getClass().getSimpleName());
            return false;
        } catch (RuntimeException e) {
            logOnce("write failed:" + e.getClass().getSimpleName());
            return false;
        }
    }

    /** 只记一条脱敏日志：类名 + 结局，不写键值、不写策略串。 */
    private static void logOnce(String detail) {
        AppLog.w(TAG, detail);
    }
}
