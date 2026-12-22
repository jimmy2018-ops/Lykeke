package com.lykeke.launcher.task;

import java.util.ArrayList;
import java.util.List;

/**
 * 任务触发时机的建模（纯计算，零 Android import，差距表 #130）。
 *
 * <p><b>补的是什么</b>：原来的定时任务只有「延迟 N 秒执行一次」这一种触发——任务落在
 * {@code AlarmManager} 上，<b>熄火断电后闹钟就没了</b>。开机重排
 * （{@link TaskScheduler#rescheduleAll}）虽然会把 enabled 任务重新挂上，但那只是
 * 「重新开始计时」，表达不了「每次开机都执行」这件事。所以需要一种独立的「开机任务」，
 * 本类补的正是这一段。
 *
 * <p><b>为什么不是在任务类型里再加一个 {@code TYPE_BOOT}</b>：任务类型表达「到点什么」，
 * 触发时机表达「什么时候算到点」——两者是正交的。现在有四种任务（启动应用 / 热点 /
 * 日夜 / 网址），如果按「触发时机 × 任务类型」建类型，四种触发各乘四种任务就是十六种。
 * 把时机抽出来之后：<b>类型还是四种，时机多了一个「开机」</b>，执行器完全不用改。
 *
 * <p><b>落盘格式兼容</b>：{@link ScheduledTask} 的串是定长 9 段，本类<b>不改那一段格式</b>，
 * 而是按「任务 id → 触发时机」单独存一个映射串（见 {@link #serialize}）。
 * 老存档没有这个映射，读出来一律是 {@link #TRIGGER_TIMER}（延迟到点），
 * 与升级前逐字节相同。
 *
 * <p><b>开机任务的口径</b>：开机任务<b>也</b>在 {@link #TRIGGER_TIMER} 之外单独判定——
 * 一条开机任务同时带「开机后等几秒」的延迟（复用既有 {@code delaySeconds}），
 * 于是「开机 30 秒后开热点」这种真实需求能表达，而不必拆成两条。
 */
public final class TaskTrigger {

    public static final int TRIGGER_TIMER = 0;

    /** 触发时机：每次开机（BOOT_COMPLETED 之后按延迟执行）。 */
    public static final int TRIGGER_BOOT = 1;

    private static final String SEP = ";";
    private static final String KV = ":";

    private TaskTrigger() {
    }

    /** 时机号是否已登记。 */
    public static boolean isValid(int trigger) {
        return trigger == TRIGGER_TIMER || trigger == TRIGGER_BOOT;
    }

    /**
     * 把未知时机收敛到 {@link #TRIGGER_TIMER}。
     *
     * @param trigger 原始值
     * @return 合法时机号
     */
    public static int normalize(int trigger) {
        return isValid(trigger) ? trigger : TRIGGER_TIMER;
    }

    /**
     * 这条任务该不该在这次开机时执行。
     *
     * @param trigger     任务的触发时机
     * @param enabled     任务是否启用
     * @param valid       任务自身是否合法（{@link ScheduledTask#isValid()}）
     * @return true 表示这次开机要执行它
     */
    public static boolean runsOnBoot(int trigger, boolean enabled, boolean valid) {
        return normalize(trigger) == TRIGGER_BOOT && enabled && valid;
    }

    /**
     * 这条任务该不该按「延迟到点」挂闹钟。
     *
     * <p>开机任务<b>不</b>挂常驻闹钟：它只在开机那一刻被 {@link #runsOnBoot} 挑出来，
     * 到点执行一次。挂闹钟会让它每次开机之后又响一次，一天上电十次就响十次。
     *
     * @param trigger 任务的触发时机
     * @return true 表示该挂延迟闹钟
     */
    public static boolean usesTimer(int trigger) {
        return normalize(trigger) == TRIGGER_TIMER;
    }

    /**
     * 从任务清单里挑出「这次开机该执行」的那些，保持原顺序。
     *
     * @param tasks   任务清单，允许 null
     * @param triggersAndTasks 与任务一一对应的时机数组，允许 null（null 视为全 {@link #TRIGGER_TIMER}）
     * @return 新清单，永不为 null
     */
    public static List<ScheduledTask> bootTasks(List<ScheduledTask> tasks, int[] triggersAndTasks) {
        List<ScheduledTask> out = new ArrayList<ScheduledTask>();
        if (tasks == null || tasks.isEmpty()) {
            return out;
        }
        for (int i = 0; i < tasks.size(); i++) {
            ScheduledTask task = tasks.get(i);
            int trigger = triggersAndTasks != null && i < triggersAndTasks.length
                    ? triggersAndTasks[i] : TRIGGER_TIMER;
            if (task != null && runsOnBoot(trigger, task.isEnabled(), task.isValid())) {
                out.add(task);
            }
        }
        return out;
    }

    /**
     * 序列化「任务 id → 时机」映射（{@code id:时机;id:时机}）。
     *
     * <p><b>只写非出场档</b>：时机为 {@link #TRIGGER_TIMER} 的项<b>不写</b>——
     * 用户没改过触发时机时，闪存里就该没有这个键，与升级前逐字节相同。
     *
     * @param ids      任务 id 数组
     * @param triggers 与 id 一一对应的时机数组
     * @return 序列化串；没有非出场项时返回空串
     */
    public static String serialize(String[] ids, int[] triggers) {
        if (ids == null || triggers == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        int count = Math.min(ids.length, triggers.length);
        for (int i = 0; i < count; i++) {
            String id = ids[i];
            int trigger = normalize(triggers[i]);
            if (id == null || id.length() == 0 || trigger == TRIGGER_TIMER) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(SEP);
            }
            sb.append(escape(id)).append(KV).append(trigger);
        }
        return sb.toString();
    }

    /** 序列化结果的解析形态：id → 时机。 */
    public static final class Table {

        private final List<String> ids = new ArrayList<String>();
        private final List<Integer> triggers = new ArrayList<Integer>();

        /** 条目数。 */
        public int size() {
            return ids.size();
        }

        /** 第 index 条的 id。 */
        public String idAt(int index) {
            return index >= 0 && index < ids.size() ? ids.get(index) : null;
        }

        /** 第 index 条的时机。 */
        public int triggerAt(int index) {
            return index >= 0 && index < triggers.size() ? triggers.get(index).intValue()
                    : TRIGGER_TIMER;
        }

        /**
         * 按 id 查时机。
         *
         * @param id 任务 id
         * @return 时机；表里没有该 id 时返回 {@link #TRIGGER_TIMER}（出厂档）
         */
        public int triggerOf(String id) {
            if (id == null) {
                return TRIGGER_TIMER;
            }
            for (int i = 0; i < ids.size(); i++) {
                if (id.equals(ids.get(i))) {
                    return triggers.get(i).intValue();
                }
            }
            return TRIGGER_TIMER;
        }

        /** 按任务清单顺序取时机数组（缺项补 {@link #TRIGGER_TIMER}）。 */
        public int[] triggersOf(List<ScheduledTask> tasks) {
            if (tasks == null) {
                return new int[0];
            }
            int[] out = new int[tasks.size()];
            for (int i = 0; i < tasks.size(); i++) {
                ScheduledTask task = tasks.get(i);
                out[i] = task == null ? TRIGGER_TIMER : triggerOf(task.getId());
            }
            return out;
        }
    }

    /**
     * 解析映射串。坏项按「跳过这一项」处理（不整串判坏）：
     * 触发时机只是叠加信息，坏了不该连累任务本身。
     *
     * @param raw 原始串，允许 null / 空
     * @return 解析结果，永不为 null
     */
    public static Table parse(String raw) {
        Table table = new Table();
        if (raw == null || raw.length() == 0) {
            return table;
        }
        String[] entries = raw.split(SEP, -1);
        for (String entry : entries) {
            int colon = entry.indexOf(KV);
            if (colon <= 0 || colon >= entry.length() - 1) {
                continue;
            }
            String id = unescape(entry.substring(0, colon));
            int trigger = parseIntSafe(entry.substring(colon + 1));
            if (id.length() == 0 || !isValid(trigger)) {
                continue;
            }
            table.ids.add(id);
            table.triggers.add(Integer.valueOf(trigger));
        }
        return table;
    }

    /** 时机的界面说法（任务编辑器与诊断页共用一句）。 */
    public static String describe(int trigger) {
        return normalize(trigger) == TRIGGER_BOOT ? "每次开机" : "延迟到点";
    }

    /** id 里的分隔符换成下划线：任务 id 只含字母数字与短横，替换不造成歧义。 */
    private static String escape(String id) {
        return id.replace(SEP, "_").replace(KV, "_");
    }

    /** 与 {@link #escape} 对称的读取（本类没做反转义表，下划线按原样读回）。 */
    private static String unescape(String id) {
        return id == null ? "" : id.trim();
    }

    private static int parseIntSafe(String text) {
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
