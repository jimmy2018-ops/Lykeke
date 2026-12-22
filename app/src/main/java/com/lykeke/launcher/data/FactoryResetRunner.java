package com.lykeke.launcher.data;

import android.content.Context;

import com.lykeke.launcher.domain.FactoryResetPlan;
import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.storage.StorageRepository;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 「恢复出厂设置」的执行器（data 层）：写标记 → 逐键删 → 清标记。
 *
 * <p><b>为什么要三步而不是一步 {@code clear()}</b>：
 * <ol>
 *   <li>{@code clear()} 会把云盘密码一起删掉——那是用户敏感数据，重填要重新找回地址与密码；
 *       也会删掉安全模式计数，等于给崩溃循环开后门。所以只删
 *       {@link FactoryResetPlan#resets(String)} 认的键，清单外的键一个不动；</li>
 *   <li><b>熄火即断电</b>：删到一半断电会留下一半新一半旧的状态。写一个标记键再删，
 *       下次启动 {@link #pending()} 就能认出「上次没做完」，补完剩余清理并如实告诉用户，
 *       而不是让用户面对一个既不像出厂、也不像他自己配置的桌面。</li>
 * </ol>
 *
 * <p><b>标记必须先落盘、最后清除</b>：两处都是 {@code commit()} 同步写。标记写失败时
 * <b>一步都不删</b>——否则会出现「标记没写上却已经把配置删了」这种断电后无从判断的状态。
 *
 * <p><b>为什么在这里读全量键名</b>：{@link FactoryResetPlan} 给的是一份可判定的清单，
 * 而「现在盘上到底有哪些键」只有存储实现知道（按前缀的键族条数随用户操作增长）。
 * 本类把两者一对，只删交集；这也保证了即使键表里混进云盘键，云盘也不会被删。
 */
public final class FactoryResetRunner {

    private static final String TAG = "FactoryReset";

    /** 盘上现存键名的来源。生产实现读 {@code SharedPreferences}，单测传一份假表。 */
    public interface KeyLister {
        /** @return 现存全部键名；可以为 null，按「没有前缀族要删」处理 */
        List<String> all();
    }

    /** 一次重置的结果。 */
    public static final class Report {

        /** 真的删掉的键数。 */
        public final int removed;

        /** 本来就不存在的键数。 */
        public final int absent;

        /** 删不掉的键（存储写失败）；非空时标记保留，下次启动接着清。 */
        public final int failed;

        /** 标记写没写上。false 表示这次一步都没动。 */
        public final boolean started;

        Report(int removed, int absent, int failed, boolean started) {
            this.removed = removed;
            this.absent = absent;
            this.failed = failed;
            this.started = started;
        }

        /** 这次重置是否完整成功（标记已清）。 */
        public boolean completed() {
            return started && failed == 0;
        }
    }

    private final ISettingsStore storage;
    private final KeyLister lister;

    /**
     * @param storage 配置存取口；null 时所有写失败、读默认，{@link #perform()} 如实报「没开始」
     * @param lister  现存键名来源；null 时只删整键清单（前缀族那几项删不到）
     */
    public FactoryResetRunner(ISettingsStore storage, KeyLister lister) {
        this.storage = storage;
        this.lister = lister;
    }

    /**
     * 生产装配：落盘走数据层的同步写，键名从同一个 {@link StorageRepository} 枚举。
     *
     * @param context 任意 Context；null 时退化成「读默认、写失败」，页面上会如实报没做成
     */
    public static FactoryResetRunner create(Context context) {
        if (context == null) {
            return new FactoryResetRunner(SettingsStores.adapt(null), null);
        }
        Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        final StorageRepository repository = StorageRepository.getInstance(app);
        return new FactoryResetRunner(SettingsStores.get(app), new KeyLister() {
            @Override
            public List<String> all() {
                return repository.keys();
            }
        });
    }

    /** 有没有未完成的重置（上次断电 / 中途被杀）。 */
    public boolean pending() {
        return storage != null && storage.getBoolean(FactoryResetPlan.MARKER_KEY, false);
    }

    /**
     * 执行一次恢复出厂设置。
     *
     * <p><b>调用方必须先拿到用户的二次确认</b>——本类不弹窗、不判定，它只负责删。
     * 「先说清会重置什么、再要求二次确认」在 {@code ui/FactoryResetPage}。
     *
     * @return 本次结果，永不为 null
     */
    public Report perform() {
        if (storage == null) {
            return new Report(0, 0, 0, false);
        }
        if (!storage.putBoolean(FactoryResetPlan.MARKER_KEY, true)) {
            // 标记没写上就绝不开始删：否则断电后无从判断「删到了哪里」
            AppLog.w(TAG, "重置标记写入失败，本次不做任何改动");
            return new Report(0, 0, 0, false);
        }
        int[] counts = deleteAll(lister == null ? null : lister.all());
        if (counts[1] > 0) {
            // 有键没删掉：留着标记，下次启动 pending() 认出来接着清
            AppLog.w(TAG, "有 " + counts[1] + " 个键没删掉，标记保留");
            return new Report(counts[0], counts[2], counts[1], true);
        }
        storage.remove(FactoryResetPlan.MARKER_KEY);
        AppLog.w(TAG, "恢复出厂完成：删掉 " + counts[0] + " 项");
        return new Report(counts[0], counts[2], 0, true);
    }

    /**
     * 上次未完成时补完（启动路径调用）。
     *
     * @return true 表示这次真的补完了一次未完成的重置（界面该给一句提示）
     */
    public boolean finishPending() {
        if (!pending()) {
            return false;
        }
        AppLog.w(TAG, "发现未完成的恢复出厂，继续清理");
        return perform().completed();
    }

    /**
     * 逐键删除，返回 {@code [删掉数, 失败数, 本来就没有数]}。
     *
     * <p>先把「要删的」筛出来再删：筛选那一步就是「清单外一个不动」的唯一判据。
     * 「本来就没有」按键表判定，不靠「读出来是不是空」——值恰好等于默认值的键
     * 照样读得出来，用读值判断会把它们误报成不存在。
     */
    private int[] deleteAll(List<String> keys) {
        Set<String> existing = existingKeys(keys);
        int removed = 0;
        int failed = 0;
        int absent = 0;
        for (String key : targets(keys)) {
            if (!existing.contains(key)) {
                absent++;
                continue;
            }
            if (storage.remove(key)) {
                removed++;
            } else {
                failed++;
            }
        }
        return new int[]{removed, failed, absent};
    }

    /**
     * 现存键集合。
     *
     * <p>有 {@link KeyLister} 就以它为准（这才含前缀族）；没有时退化成「整键清单里
     * 读得出字符串的算存在」——那种装配下前缀族本来就删不到，报多报少都不该让流程停。
     */
    private Set<String> existingKeys(List<String> keys) {
        Set<String> existing = new HashSet<String>();
        if (keys != null) {
            existing.addAll(keys);
            return existing;
        }
        for (String key : FactoryResetPlan.exactKeys()) {
            if (storage.getString(key, null) != null) {
                existing.add(key);
            }
        }
        return existing;
    }

    /**
     * 从现存键里挑出「该重置的」，并补上清单里的整键名。
     *
     * <p>为什么两种都要：按前缀的键族只能从现存键里挑（条数不定）；
     * 而整键里可能有「值恰好是空串、读起来像不存在」的项——一并交出去让
     * {@link #deleteAll} 判存在与否，结果更稳。
     */
    private static List<String> targets(List<String> keys) {
        List<String> out = new ArrayList<String>();
        if (keys != null) {
            for (String key : keys) {
                if (FactoryResetPlan.resets(key) && !out.contains(key)) {
                    out.add(key);
                }
            }
        }
        for (String key : FactoryResetPlan.exactKeys()) {
            if (!out.contains(key)) {
                out.add(key);
            }
        }
        return out;
    }
}
