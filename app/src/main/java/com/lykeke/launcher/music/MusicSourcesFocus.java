package com.lykeke.launcher.music;

import android.view.View;

/**
 *
 * <p><b>为什么必须显式接</b>：表单区在 {@code ScrollView} 里，而 ScrollView 是
 * {@code focusable=false} 的大矩形——几何焦点搜索会先命中它，
 * 于是「从类型片按 DOWN」要么丢焦点、要么跳过整片表单落到几何最远处
 * （{@code ui/FocusChain} 的类注释有实测记录）。{@code ui/FocusChain#link}
 * 能解决「一列控件」的情形，但这一页的横向片组是**代码造的**（没有 XML 里的稳定顺序），
 * 且底部三枚按钮要并排走左右键——所以这里按「站」手写一条竖链，横向那条由造片的那一侧接。
 *
 * <p><b>竖链的站序**（§8.14.6 的焦点链那一行）：
 * <pre>
 *   已添加行 → 类型三选一 → 认证方式二选一 → 名称 → 地址 → 端口 → 用户名 → 密码
 *             → 保存 ⇄ 刷新 ⇄ 测试连接
 * </pre>
 * 「认证方式」两片插在类型与名称之间——它在 XML 里就排在类型下面、字段上面，
 * 竖链必须与画面的上下顺序一致，否则焦点框会「跳」。
 *
 * <p><b>底部三枚并排走左右键</b>：保存 ⇄ 刷新 ⇄ 测试连接。
 * 它是「保存之前的一次可选自检」，放在主路径的最后一位最不打扰。
 *
 * <p><b>分层</b>：本类只 import {@code android.view.View}。
 */
final class MusicSourcesFocus {

    private MusicSourcesFocus() {
    }

    /**
     * 把这一页的竖链接上。
     *
     * @param form      表单那一半（提供各站的控件）
     * @param save      「保存」那枚
     * @param refresh   「刷新」那枚
     * @param probe     「测试连接」那枚
     * @param addedFirst 「已添加」列表的第一行（列表为空时传 {@code null}）
     */
    static void link(MusicSourcesForm form, View save, View refresh, View probe,
                     View addedFirst) {
        View lastKind = form == null ? null : form.lastKindChip();
        View firstAuth = form == null ? null : form.firstAuthChip();
        View lastAuth = form == null ? null : form.lastAuthChip();
        View name = form == null ? null : form.nameView();
        View address = form == null ? null : form.addressView();
        View port = form == null ? null : form.portView();
        View user = form == null ? null : form.userView();
        View password = form == null ? null : form.passwordView();

        // 从上到下的一串站。缺一站就把那一条边跳过（而不是连成一条断链）。
        View[] column = new View[]{
                addedFirst, lastKind, lastAuth, name, address, port, user, password,
                save, refresh, probe};
        linkDown(column);
        // 横向：类型三选一内部、认证方式二选一内部、底部三枚按钮
        linkRow(form == null ? null : form.firstKindChip(), lastKind);
        linkRow(firstAuth, lastAuth);
        linkRow(save, probe);
    }

    /**
     * 把一竖串的控件上下接起来（每一站 DOWN 到下一站、UP 回上一站）。
     *
     * <p><b>空站直接跳过</b>：列表为空时没有「已添加第一行」，
     * 那一站传 {@code null}——若照样接，链会断在半路。
     *
     * @param column 从上到下的站
     */
    private static void linkDown(View[] column) {
        View previous = null;
        for (View station : column) {
            if (station == null) {
                continue;
            }
            if (previous != null) {
                station.setNextFocusUpId(idOf(previous));
                previous.setNextFocusDownId(idOf(station));
            }
            previous = station;
        }
        if (previous != null) {
            // 末尾 DOWN 自指：不跳到几何最远处（§8.11.6 的同一口径）。
            previous.setNextFocusDownId(idOf(previous));
        }
    }

    /**
     * 一排并列的控件左右接起来。
     *
     * @param first 这一排的第一枚
     * @param last  这一排的最后一枚
     */
    private static void linkRow(View first, View last) {
        if (first == null || last == null || first == last) {
            return;
        }
        first.setNextFocusRightId(idOf(last));
        last.setNextFocusLeftId(idOf(first));
    }

    /** 控件 id，没有就补一个（与 {@code MusicLibraryTabChips#idOf} 同一口径）。 */
    private static int idOf(View view) {
        return MusicLibraryTabChips.idOf(view);
    }
}
