package com.lykeke.launcher.music.source;

import com.lykeke.launcher.music.KeyValueStore;

import java.util.HashMap;
import java.util.Map;

/**
 * 内存版 {@link KeyValueStore}，供 {@code music/source} 的 JVM 单测当落盘介质。
 *
 * <p>与 {@code music} 包里那份同名类不能复用：那个是包级可见，跨包拿不到。
 * 两份实现都很短，而「测试替身跨包共享」会把两个包的测试耦在一起。
 *
 * <p>三个能力缺一不可：
 * <ul>
 *   <li>{@link #raw(String)}：直接看落盘串——「密码到底存成什么样」是验收条款，
 *       不能只验「读回来对不对」；</li>
 *   <li>{@link #writes()}：数写盘次数——幂等要求「内容没变就不擦闪存」；</li>
 *   <li>{@link #setFailWrites(boolean)}：模拟写盘失败（熄火瞬间断电），
 *       业务层必须让界面看到旧状态，而不是假装成功。</li>
 * </ul>
 */
final class FakeSourceStore implements KeyValueStore {

    private final Map<String, String> values = new HashMap<String, String>();
    private int writes;
    private boolean failWrites;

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

    /** 直接读落盘串（不归一化），用来核对 JSON 形状与密码形态。 */
    String raw(String key) {
        return values.get(key);
    }

    /** 直接塞一段原始串，用来模拟截断 / 历史脏数据。 */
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
