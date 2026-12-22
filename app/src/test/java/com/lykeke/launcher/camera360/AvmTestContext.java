package com.lykeke.launcher.camera360;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>为什么需要</b>：{@link Camera360Controller#launchAvmCamera} 拿到 null Context 只能返回
 * false（没有 Context 就发不了广播、起不了 Activity），而几个既有用例习惯用
 * 「无条件 return true」这个 bug。现在给它们一个显式 Context，把「开没开」与
 * 「有没有 Context」两件事分开验。
 *
 * <p>包管理器相关的一切都靠 {@link AvmEntryResolver#setEnvForTest} 注入，本类不参与判据。
 */
public class AvmTestContext extends ContextWrapper {

    /** 发出去的全部广播。 */
    public final List<Intent> broadcasts = new ArrayList<Intent>();

    /** 拉起的全部 Intent。 */
    public final List<Intent> startedActivities = new ArrayList<Intent>();

    /** 置 true 后 {@link #startActivity(Intent)} 抛异常，模拟固件拒绝。 */
    public boolean rejectStartActivity;

    public AvmTestContext() {
        super(null);
    }

    @Override
    public Context getApplicationContext() {
        return this;
    }

    @Override
    public String getPackageName() {
        return "com.lykeke.launcher";
    }

    @Override
    public void sendBroadcast(Intent intent) {
        broadcasts.add(intent);
    }

    @Override
    public void startActivity(Intent intent) {
        if (rejectStartActivity) {
            throw new SecurityException("固件拒绝了这个启动 Intent");
        }
        startedActivities.add(intent);
    }
}
