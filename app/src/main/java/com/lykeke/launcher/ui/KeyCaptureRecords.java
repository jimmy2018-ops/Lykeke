package com.lykeke.launcher.ui;

import com.lykeke.launcher.domain.KeyCodeFormatter;

import java.util.ArrayList;
import java.util.List;

/**
 * 方控诊断页的记录缓冲区（纯 Java，零 android import，可单测）。
 *
 * 改版前先拆）。只干三件事：置顶插入并按上限丢最旧、拼记录正文、拼剪贴板正文。</p>
 *
 * <p>为什么值得单独一个类：这部分全是「字符串与列表」的判定，与 View 一点关系没有；
 * 留在页面里就只能靠造一个 View 才测得到，而造 View 又测不了真机布局，两头不讨好。</p>
 *
 * <p><b>只读映射</b>：映射值由调用方查好传进来，本类不认识 {@code ICustomKeyManager}，
 * 一次都不写表——诊断工具不修改配置。</p>
 *
 * <p>记录条目直接复用 {@link KeyCapturePage.CaptureRecord}：那是这一页对外暴露的
 * 唯一记录形态，另立一个同构的类只会让「界面显示的字段」和「单测断言的字段」分家。</p>
 */
final class KeyCaptureRecords {

    private final KeyCodeFormatter formatter;
    private final List<KeyCapturePage.CaptureRecord> records =
            new ArrayList<KeyCapturePage.CaptureRecord>();
    /** 记录正文缓存：界面与剪贴板共用同一份文本，避免两处各拼一遍。 */
    private final List<String> lines = new ArrayList<String>();

    /** @param formatter 键名与行文本的唯一格式化口径 */
    KeyCaptureRecords(KeyCodeFormatter formatter) {
        this.formatter = formatter;
    }

    /**
     * 记一条：置顶插入，超过上限丢最旧。
     *
     * @param keyCode  原始键码
     * @param offsetMs 相对页面打开的毫秒偏移
     * @param actionId 当前映射动作（只读查来的）
     */
    void add(int keyCode, long offsetMs, int actionId) {
        addGesture(keyCode, true, offsetMs, actionId, 0, null);
    }

    /**
     *
     * @param keyCode  原始键码
     * @param down     true 表示按下
     * @param offsetMs 相对页面打开的毫秒偏移
     * @param actionId 单击档的动作号（只读查来的）
     * @param modes    该键配了哪几档（位掩码）
     * @param decision 判定结果人话名；null 表示还在等窗口
     */
    void addGesture(int keyCode, boolean down, long offsetMs, int actionId, int modes,
                    String decision) {
        records.add(0, new KeyCapturePage.CaptureRecord(
                keyCode, formatter.displayName(keyCode), offsetMs, actionId));
        lines.add(0, formatter.gestureRecordLine(keyCode, down, offsetMs, actionId, modes, decision));
        while (records.size() > KeyCodeFormatter.MAX_RECORDS) {
            records.remove(records.size() - 1);
            lines.remove(lines.size() - 1);
        }
    }

    /** 清空记录。 */
    void clear() {
        records.clear();
        lines.clear();
    }

    /** 当前记录条数。 */
    int size() {
        return records.size();
    }

    boolean isEmpty() {
        return records.isEmpty();
    }

    /** 第 index 条记录（0 = 最新），越界返回 null。 */
    KeyCapturePage.CaptureRecord at(int index) {
        return index >= 0 && index < records.size() ? records.get(index) : null;
    }

    /** 记录正文，界面与剪贴板共用同一份文本来源。 */
    String text() {
        return lines.isEmpty() ? "" : join(lines);
    }

    /** 剪贴板正文（最新在前，最多 {@link KeyCodeFormatter#MAX_RECORDS} 行）。 */
    String clipboardText() {
        return formatter.toClipboardText(lines);
    }

    /** 重排正文缓存；普通记录走这一条（{@link #add} 用）。 */
    private void rebuild() {
        lines.clear();
        for (KeyCapturePage.CaptureRecord record : records) {
            lines.add(formatter.recordLine(record.keyCode, record.offsetMs, record.actionId));
        }
    }
    private static String join(List<String> items) {
        StringBuilder sb = new StringBuilder(items.size() * 48);
        for (String item : items) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(item);
        }
        return sb.toString();
    }
}
