package com.lykeke.launcher.domain;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 给一份落盘存储加一段键名前缀的适配层（业务领域层，纯 Java，零 android import）。
 *
 * <hr>
 * <p><b>为什么需要它</b>：{@link PolicyControlJournal} 是一个完整的「快照 → 写入 → 回读 →
 * 回滚 → 幂等恢复」状态机，它把账记在四个固定名字的键上
 * （{@code nav_policy_pending} / {@code nav_policy_original} /
 * {@code nav_policy_original_present} / {@code nav_policy_applied_candidates}）。
 *
 * {@code immersive.navigation} 与 {@code immersive.status} 是<b>两条独立的条目</b>，
 * 各自需要一份独立的账（原值不同、pending 不同、候选集合不同）。
 * 若让两个 journal 共用同一批落盘键，后写的那一份会把前一份的账覆盖掉——
 * 恢复时就会拿错误的本钱去还债，最坏的结果是状态栏或导航栏永久留在隐藏态。
 *
 * <p><b>为什么不改 journal 的键名</b>：那四个常量是既有 31 条用例的断言对象
 * （它们直接比对落盘批次里的键名）。把「一个 journal 只能有一份账」改成
 * 「一个 journal 可以有多份账」，等于让每个调用点都要重复一遍命名规则；
 * 而这里需要的东西只有一件——<b>把同一套键名挪到另一个命名空间下</b>。
 * 加一层前缀适配是最小改动，journal 一个字节都不用动，既有用例一条都不用改。
 *
 * <hr>
 * <p><b>三条实现要求</b>：
 * <ol>
 *   <li><b>每个方法都前缀</b>，包括 {@link #remove(String)} 与 {@link #clear()}——
 *       漏一条就会有一次读或写落到别人的命名空间里；</li>
 *   <li><b>{@link #putAll(Map)} 必须只转一次 {@code putAll}</b>：{@code PolicyControlJournal}
 *       靠「一次落盘写完一组键」来防断电（{@code takeSnapshot} 与 {@code clearPending} 都靠它）。
 *       这里若退化成逐个键调用，断电窗口就又回来了；</li>
 *   <li><b>前缀不许与既有键撞</b>：调用方给的前缀必须是本命名空间专属的一段
 *       （本工程目前两段：导航栏用空串＝保持原有键名，状态栏用 {@code status_}）。</li>
 * </ol>
 *
 * <p><b>委托为 null 时退化成空实现</b>：读返回默认值、写返回 false。
 * 与 {@link PolicyControlJournal} 的「没有账本就不许写」同一口径——
 * 写不进去必须让调用方<b>知道</b>，不能静默当成成功。
 */
public final class KeyPrefixedStore implements ISettingsStore {

    private final ISettingsStore delegate;

    private final String prefix;

    /**
     * @param delegate 真正的存储口；null 时本类退化成空实现（读返回默认值、写返回 false）
     * @param prefix   键名前缀；null 按空串处理（＝保持原键名）
     */
    public KeyPrefixedStore(ISettingsStore delegate, String prefix) {
        this.delegate = delegate;
        this.prefix = prefix == null ? "" : prefix;
    }

    @Override
    public boolean putString(String key, String value) {
        return delegate != null && delegate.putString(prefixed(key), value);
    }

    /**
     * 一次事务写多个键：先在<b>本地</b>把每个键加上前缀，再<b>一次</b>交给下游。
     *
     * <p>下游的 {@code putAll} 是一次 {@code commit()}；这里若逐个键转调，
     * 断电落在中间就留下半截账 —— 那正是 {@code PolicyControlJournal} 反复防的那个窗口。
     */
    @Override
    public boolean putAll(Map<String, Object> values) {
        if (delegate == null || values == null || values.isEmpty()) {
            return false;
        }
        Map<String, Object> renamed = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            if (entry == null || entry.getKey() == null) {
                continue;
            }
            renamed.put(prefixed(entry.getKey()), entry.getValue());
        }
        return delegate.putAll(renamed);
    }

    @Override
    public String getString(String key, String defaultValue) {
        return delegate == null ? defaultValue : delegate.getString(prefixed(key), defaultValue);
    }

    @Override
    public boolean putInt(String key, int value) {
        return delegate != null && delegate.putInt(prefixed(key), value);
    }

    @Override
    public int getInt(String key, int defaultValue) {
        return delegate == null ? defaultValue : delegate.getInt(prefixed(key), defaultValue);
    }

    @Override
    public boolean putBoolean(String key, boolean value) {
        return delegate != null && delegate.putBoolean(prefixed(key), value);
    }

    @Override
    public boolean getBoolean(String key, boolean defaultValue) {
        return delegate == null ? defaultValue : delegate.getBoolean(prefixed(key), defaultValue);
    }

    @Override
    public boolean putLong(String key, long value) {
        return delegate != null && delegate.putLong(prefixed(key), value);
    }

    @Override
    public long getLong(String key, long defaultValue) {
        return delegate == null ? defaultValue : delegate.getLong(prefixed(key), defaultValue);
    }

    @Override
    public boolean remove(String key) {
        return delegate != null && delegate.remove(prefixed(key));
    }

    @Override
    public boolean clear() {
        return delegate != null && delegate.clear();
    }

    /**
     * 加前缀后的实际键名。
     *
     * <p>键名为 null 时不做拼接（返回 null）——那种调用本来就是错的，
     * 拼出 {@code "status_null"} 只会在盘上留一个谁也读不到的垃圾键。
     */
    private String prefixed(String key) {
        return key == null ? null : prefix + key;
    }
}
