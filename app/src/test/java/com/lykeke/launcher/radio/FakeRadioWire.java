package com.lykeke.launcher.radio;

import java.util.ArrayList;
import java.util.List;

/**
 * 收音机测试共用的假线缆：记下每次调用，按脚本回包。
 *
 * <p><b>为什么单独一个类而不是各测试各写一份</b>：{@link RadioWire} 现在有三条路
 * （普通 int 回包 / 带回调位 / 站点表），三个测试类（协议、搜台与站点、会话边界）
 * 都要用同一份行为。抄三份的话「列表码该走哪条路」这条口径会有三处可能写错，
 * 而它恰好是最容易写错的一条（走错就把条目数当成了返回值）。
 *
 * <p>非 final：几个用例要按码分流回包（码 12 回波段、码 13 回频率），
 * 覆盖 {@link #transact} 比在假件里塞一层「接口 → 回包」映射表更直白。
 */
class FakeRadioWire implements RadioWire {

    /** 走 {@link #transact} 的调用（普通码）。 */
    final List<RadioCall> calls = new ArrayList<RadioCall>();

    /** 走 {@link #transactWithCallback} 的码（码 1 / 2）。 */
    final List<Integer> callbackCalls = new ArrayList<Integer>();

    /** 走 {@link #transactStations} 的调用（码 14 / 15 / 16）。 */
    final List<RadioCall> listCalls = new ArrayList<RadioCall>();

    /** 普通码的默认回包；null 表示「没有响应」。 */
    Integer nextReply = Integer.valueOf(1);

    /** 列表码的默认回包；null 表示「这个码没有响应」。 */
    List<RadioStation> nextStations = new ArrayList<RadioStation>();

    /** 描述符查询的默认结果。 */
    boolean descriptorOk = true;

    @Override
    public RadioReply transact(RadioCall call) {
        calls.add(call);
        return nextReply == null ? null : RadioReply.of(nextReply.intValue());
    }

    @Override
    public boolean descriptorMatches() {
        return descriptorOk;
    }

    @Override
    public RadioReply transactWithCallback(int code) {
        callbackCalls.add(Integer.valueOf(code));
        return nextReply == null ? null : RadioReply.of(nextReply.intValue());
    }

    @Override
    public List<RadioStation> transactStations(RadioCall call) {
        listCalls.add(call);
        return nextStations;
    }

    /** 最后一次普通调用的码；没有调用返回 -1。 */
    int lastCode() {
        return calls.isEmpty() ? -1 : calls.get(calls.size() - 1).code;
    }

    /** 最后一次普通调用的形参个数；没有调用返回 -1。 */
    int lastArgCount() {
        return calls.isEmpty() ? -1 : calls.get(calls.size() - 1).argCount();
    }

    /** 最后一次普通调用的第一个 int（无参调用返回 0）。 */
    int lastArg() {
        return calls.isEmpty() ? 0 : calls.get(calls.size() - 1).arg();
    }

    /** 最后一次普通调用的第二个 int（不足两个返回 0）。 */
    int lastArg2() {
        return calls.isEmpty() ? 0 : calls.get(calls.size() - 1).arg2();
    }

    /** 某个码被调过几次（只数普通调用）。 */
    int countOf(int code) {
        int n = 0;
        for (RadioCall call : calls) {
            if (call.code == code) {
                n++;
            }
        }
        return n;
    }
}
