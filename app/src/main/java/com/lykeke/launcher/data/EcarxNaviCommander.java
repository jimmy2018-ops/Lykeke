package com.lykeke.launcher.data;

import android.content.Context;
import android.content.Intent;

import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.navi.INaviCommander;

/**
 * 820A 导航快捷动作实现（data 层）：把 4 个动作各翻成一条 {@code ecarx.navi.*} 广播。
 *
 * <p><b>OEM 专有标识全部收敛在本文件</b>：4 个 action 字符串是车机导航服务对外暴露的
 * 公开广播名（行为观察登记于已存档的接口实读记录），日后换平台只改这里一处。
 * 本类<b>不 import 任何 {@code com.ecarx.*} 类</b>，也不反射厂商实现。
 *
 * <p><b>单向 fire-and-forget</b>：只调一次 {@code sendBroadcast} 就返回，不等回执、
 * 不注册接收者、不读导航状态、不落盘。返回 true 只代表指令交给了系统，
 * 不代表导航 App 真的动了——这套 action 没有 ack 广播。
 *
 * <p><b>逐方法兜异常</b>：4 个方法各自 try-catch，一个动作失败不连累另外三个。
 * 个别固件给 receiver 加了权限会抛 {@link SecurityException}，系统服务异常抛
 * {@link RuntimeException}，两种情况都只记 action 名与异常类型后返回 false，绝不外抛。
 *
 * <p>日志只写 action 名，不写目的地、坐标、VIN 与账号。
 */
public final class EcarxNaviCommander implements INaviCommander {

    /** 回家。 */
    static final String ACTION_GO_HOME = "ecarx.navi.GO_HOME";

    /** 去公司。 */
    static final String ACTION_GO_COMPANY = "ecarx.navi.GO_COMPANY";

    /** 停止导航。 */
    static final String ACTION_STOP_NAVI = "ecarx.navi.STOP_NAVI";

    /**
     * 导航播报静音。
     *
     * <p>名字像状态通知，但调研看到接收端走的是 {@code switchNaviMute()}（切换）：
     * 连点两次应恢复播报。该语义待真机第 5、6 项确认，本类按 toggle 使用。
     */
    static final String ACTION_MUTE_CHANGED = "ecarx.navi.MUTE_CHANGED";

    private static final String TAG = "EcarxNavi";

    /** 发广播用的 Context；为 null 时 4 个方法一律返回 false，不构造 Intent。 */
    private final Context context;

    public EcarxNaviCommander(Context context) {
        this.context = context;
    }

    @Override
    public boolean goHome() {
        Context ctx = context;
        if (ctx == null) {
            return false;
        }
        try {
            ctx.sendBroadcast(new Intent(ACTION_GO_HOME));
            return true;
        } catch (SecurityException e) {
            AppLog.w(TAG, "广播被拒: " + ACTION_GO_HOME);
            return false;
        } catch (RuntimeException e) {
            AppLog.w(TAG, "广播失败: " + ACTION_GO_HOME);
            return false;
        }
    }

    @Override
    public boolean goCompany() {
        Context ctx = context;
        if (ctx == null) {
            return false;
        }
        try {
            ctx.sendBroadcast(new Intent(ACTION_GO_COMPANY));
            return true;
        } catch (SecurityException e) {
            AppLog.w(TAG, "广播被拒: " + ACTION_GO_COMPANY);
            return false;
        } catch (RuntimeException e) {
            AppLog.w(TAG, "广播失败: " + ACTION_GO_COMPANY);
            return false;
        }
    }

    @Override
    public boolean stopNavi() {
        Context ctx = context;
        if (ctx == null) {
            return false;
        }
        try {
            ctx.sendBroadcast(new Intent(ACTION_STOP_NAVI));
            return true;
        } catch (SecurityException e) {
            AppLog.w(TAG, "广播被拒: " + ACTION_STOP_NAVI);
            return false;
        } catch (RuntimeException e) {
            AppLog.w(TAG, "广播失败: " + ACTION_STOP_NAVI);
            return false;
        }
    }

    @Override
    public boolean toggleMute() {
        Context ctx = context;
        if (ctx == null) {
            return false;
        }
        try {
            ctx.sendBroadcast(new Intent(ACTION_MUTE_CHANGED));
            return true;
        } catch (SecurityException e) {
            AppLog.w(TAG, "广播被拒: " + ACTION_MUTE_CHANGED);
            return false;
        } catch (RuntimeException e) {
            AppLog.w(TAG, "广播失败: " + ACTION_MUTE_CHANGED);
            return false;
        }
    }
}
