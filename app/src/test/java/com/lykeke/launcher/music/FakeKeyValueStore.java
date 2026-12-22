package com.lykeke.launcher.music;

import java.util.HashMap;
import java.util.Map;

/**
 * 内存版 {@link KeyValueStore}，供 JVM 单测当落盘介质。
 *
 * <p>三个能力缺一不可：
 * <ul>
 *   <li>{@link #raw(String)} 直接看落盘串——「收藏到底存成了什么 JSON」是协议的一部分，
 *       不能只验「读回来对不对」，否则格式偷偷变了没人发现；</li>
 *   <li>{@link #writes()} 数写盘次数——幂等要求「重复操作不重复写盘」，
 *       车机上每次写都是一次闪存擦写；</li>
 *   <li>{@link #setFailWrites(boolean)} 模拟写盘失败——熄火瞬间断电的后果是
 *       「这次没写成」，业务层必须让界面看到旧状态，而不是假装成功。</li>
 * </ul>
 */
final class FakeKeyValueStore implements KeyValueStore {

    private final Map<String, String> values = new HashMap<String, String>();
    private int writes = 0;
    private boolean failWrites = false;

    @Override
    public String get(String key, String defValue) {
        if (key == null) {
            return defValue;
        }
        String value = values.get(key);
        return value == null ? defValue : value;
    }

    @Override
    public boolean put(String key, String value) {
        if (key == null || failWrites) {
            return false;
        }
        values.put(key, value == null ? "" : value);
        writes++;
        return true;
    }

    /** 直接读落盘串（不归一化），用来核对 JSON 形状。 */
    String raw(String key) {
        return values.get(key);
    }

    /** 直接塞一段原始串，用来模拟截断 / 半行 / 历史脏数据。 */
    void setRaw(String key, String value) {
        if (value == null) {
            values.remove(key);
        } else {
            values.put(key, value);
        }
    }

    /** 累计成功写盘次数。 */
    int writes() {
        return writes;
    }

    /** 之后所有 {@link #put} 返回 false，模拟磁盘写不进去。 */
    void setFailWrites(boolean fail) {
        this.failWrites = fail;
    }
}
