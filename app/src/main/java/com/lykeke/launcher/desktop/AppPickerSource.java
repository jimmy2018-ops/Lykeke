package com.lykeke.launcher.desktop;

import com.lykeke.launcher.R;

import java.util.Collections;
import java.util.List;

/**
 * 应用选择弹层的「清单来源」注入点（P1-2）。
 *
 * <p><b>为什么要有这一层</b>：底栏应用槽位（{@link IDockAppSlots}）与桌面快捷方式
 * （{@link IDesktopShortcuts}）是两条独立清单，落盘 key 与上限都不同，但选择弹层的交互
 * 完全一样。派单要求<b>不新建第二个弹层</b>，所以把「清单从哪来、上限多少、文案叫什么」
 * 收进这一个对象：弹层与宿主只认 {@code current() / save() / limit() / titleRes()}，
 * 不再认识具体是哪个契约。
 *
 * <p>两个 {@code of} 重载各写一次适配，其余逻辑全在弹层与宿主里，只写一处。
 * 本类不读存储、不查包管理器，是纯装配。
 */
public final class AppPickerSource {

    /** 清单读写的最小依赖面；为 null 时退化为只读空表（弹层仍能画出来）。 */
    private interface Store {
        List<AppItem> current();

        List<AppItem> save(List<AppItem> items);
    }

    /** 与清单相关的界面文案：两条清单各用各的措辞，不硬编码在弹层里。 */
    public static final class Texts {

        private final int missing;
        private final int removePrompt;
        private final int removed;

        Texts(int missing, int removePrompt, int removed) {
            this.missing = missing;
            this.removePrompt = removePrompt;
            this.removed = removed;
        }

        /** 「%1$s 未安装」。 */
        public int missing() {
            return missing;
        }

        /** 「要把它从……移除吗？」。 */
        public int removePrompt() {
            return removePrompt;
        }

        /** 「已从……移除 %1$s」。 */
        public int removed() {
            return removed;
        }
    }

    private final int limit;
    private final int titleRes;
    private final Texts texts;
    private final Store store;

    private AppPickerSource(int limit, int titleRes, Texts texts, Store store) {
        this.limit = limit;
        this.titleRes = titleRes;
        this.texts = texts;
        this.store = store;
    }

    /**
     * 底栏应用槽位作为清单来源。
     *
     * @param slots 应用槽位数据来源，可为 null（弹层只读展示）
     */
    public static AppPickerSource of(final IDockAppSlots slots) {
        return new AppPickerSource(IDockAppSlots.MAX_APP_SLOTS, R.string.dock_picker_title,
                new Texts(R.string.dock_app_missing, R.string.dock_app_remove_prompt,
                        R.string.dock_app_removed),
                slots == null ? null : new Store() {
                    @Override
                    public List<AppItem> current() {
                        return slots.getSlots();
                    }

                    @Override
                    public List<AppItem> save(List<AppItem> items) {
                        return slots.saveSlots(items);
                    }
                });
    }

    /**
     * 桌面快捷方式作为清单来源。
     *
     * @param shortcuts 快捷方式数据来源，可为 null（弹层只读展示）
     */
    public static AppPickerSource of(final IDesktopShortcuts shortcuts) {
        return new AppPickerSource(IDesktopShortcuts.MAX_SHORTCUTS, R.string.shortcut_picker_title,
                new Texts(R.string.dock_app_missing, R.string.shortcut_app_remove_prompt,
                        R.string.shortcut_app_removed),
                shortcuts == null ? null : new Store() {
                    @Override
                    public List<AppItem> current() {
                        return shortcuts.getShortcuts();
                    }

                    @Override
                    public List<AppItem> save(List<AppItem> items) {
                        return shortcuts.saveShortcuts(items);
                    }
                });
    }

    /**
     *
     * <p><b>为什么要开这个口子</b>：小窗目标只有一个包名，既不是底栏四格、也不是
     * 桌面快捷方式八格，前两个 {@code of} 都不能用。派单明令<b>不新建第二个弹层</b>，
     * 所以让弹层继续只认 {@link #limit()} / {@link #titleRes()} / {@link #current()} /
     * {@link #save(List)} 这四个出口，具体读写由调用方经 {@link Targets} 注入。
     *
     * <p>本方法不读存储、不查包管理器，纯装配——落盘键仍归调用方（
     * {@code designer/EmbedTargetStore} 只认 {@code embed_target_pkg} 一个键）。
     *
     * @param limit   上限（小窗固定传 1）
     * @param titleRes 弹层标题
     * @param targets 读写出口，可为 null（弹层只读）
     */
    public static AppPickerSource ofTargets(int limit, int titleRes, final Targets targets) {
        return new AppPickerSource(limit, titleRes,
                new Texts(R.string.dock_app_missing, R.string.dock_app_remove_prompt,
                        R.string.dock_app_removed),
                targets == null ? null : new Store() {
                    @Override
                    public List<AppItem> current() {
                        return targets.current();
                    }

                    @Override
                    public List<AppItem> save(List<AppItem> items) {
                        return targets.save(items);
                    }
                });
    }

    /** 自定义清单的最小读写面（{@link #ofTargets} 用）。 */
    public interface Targets {

        /** 当前清单快照；没有目标时返回空表。 */
        List<AppItem> current();

        /** 覆写清单并落盘（实现方负责清理与 {@code commit()}）。 */
        List<AppItem> save(List<AppItem> items);
    }

    /** 本清单最多几项（弹层据此拦勾选并显示状态行）。 */
    public int limit() {
        return limit;
    }

    /** 弹层标题的文案资源。 */
    public int titleRes() {
        return titleRes;
    }

    /** 未安装 / 移除确认 / 已移除三条文案。 */
    public Texts texts() {
        return texts;
    }

    /** 当前清单快照；来源缺失时为空表。 */
    public List<AppItem> current() {
        return store == null ? Collections.<AppItem>emptyList() : store.current();
    }

    /**
     * 覆写清单并落盘（具体实现负责清理与 {@code commit()}）。
     *
     * @return 实际落盘后的清单
     */
    public List<AppItem> save(List<AppItem> items) {
        return store == null ? Collections.<AppItem>emptyList() : store.save(items);
    }
}
