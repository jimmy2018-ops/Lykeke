package com.lykeke.launcher.camera360;

import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ResolveInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 *
 * 在「什么都没找到」时仍然返回 true、并把 {@code isCameraOpen} 置真——于是
 * {@code Camera360ControllerTest} / {@code CustomKeyManagerTest} 里那些「挂 R 档就当成开了」
 * 的断言，靠的正是这个 bug 才成立。判据改对之后这些断言必须跟着改成「先有可用入口、
 * 才谈开没开」，而它们原来跑在 {@code null} Context 上（JVM 上没有包管理器，
 * 真判据必然判不可用）。
 *
 * <p>本类给它们一份显式的假环境：<b>默认什么都不通</b>（与真机模拟器同口径），
 * 需要「能用」的用例自己调 {@link #withLaunchableAvm()}。
 */
public class FakeAvmEnv implements AvmEntryResolver.AvmEnv {

    private final List<String> launchable = new ArrayList<String>();
    private final List<String> receiverOwners = new ArrayList<String>();

    @Override
    public Intent launchIntentOf(String packageName) {
        return launchable.contains(packageName) ? new Intent() : null;
    }

    @Override
    public List<ResolveInfo> receiversOf(String action) {
        if (receiverOwners.isEmpty()) {
            return Collections.emptyList();
        }
        List<ResolveInfo> list = new ArrayList<ResolveInfo>();
        for (String owner : receiverOwners) {
            ResolveInfo info = new ResolveInfo();
            info.activityInfo = new ActivityInfo();
            info.activityInfo.packageName = owner;
            list.add(info);
        }
        return list;
    }

    @Override
    public String selfPackage() {
        return "com.lykeke.launcher";
    }

    /** 让某个候选包能被拉起（走线索层）。返回 this，便于链式调用。 */
    public FakeAvmEnv withLaunchableAvm() {
        launchable.add(Camera360Controller.AVM_PACKAGES[0]);
        return this;
    }

    /** 让某个外部包声明接收 {@code OPEN_AVM}（走协议层）。返回 this。 */
    public FakeAvmEnv withExternalReceiver(String ownerPackage) {
        receiverOwners.add(ownerPackage);
        return this;
    }

    /** 装上本环境并返回它，配合 try/finally 的 {@code resetForTest()} 使用。 */
    public FakeAvmEnv install() {
        AvmEntryResolver.setEnvForTest(this);
        return this;
    }
}
