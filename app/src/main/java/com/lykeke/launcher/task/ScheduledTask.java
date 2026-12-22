package com.lykeke.launcher.task;

import java.util.ArrayList;
import java.util.List;

/**
 * 定时任务模型（P7，对应 docs/ARCHITECTURE.md 3.4 节「定时任务（断电安全）」数据流）。
 *
 * <p>纯 POJO：只有字段、合法性判定与序列化，不持有 Context、不碰 AlarmManager、
 * 不碰 SharedPreferences，也不 import 任何 android 类型。调度与落盘由
 * {@link TaskScheduler} 负责，执行由 {@link ITaskExecutor} 的实现负责。
 *
 * <p>任务分四种（{@link #getType()}）：
 * <ul>
 *   <li>{@link #TYPE_LAUNCH_APP} 延迟启动应用：用 {@link #getTargetPackage()} / {@link #getTargetActivity()}；</li>
 *   <li>{@link #TYPE_TOGGLE_HOTSPOT} 开关 WiFi 热点：用 {@link #getAction()}，
 *       取值 {@link #ACTION_ON} / {@link #ACTION_OFF}；</li>
 *   <li>{@link #TYPE_DAYNIGHT_SWITCH} 切换日夜模式：用 {@link #getAction()}，
 *       取值 {@link #ACTION_ON}（夜间）/ {@link #ACTION_OFF}（日间），与
 *       {@code DayNightHelper.MODE_DAY}/{@code MODE_NIGHT} 的取值一致；</li>
 *   <li>{@link #TYPE_OPEN_URL} 打开网址：用 {@link #getOpenUrl()}，
 *       只允许 http / https（判定见 {@link UrlRules}）。</li>
 * </ul>
 *
 * <p><b>网址为什么独占一个字段</b>：{@code targetPackage} / {@code targetActivity} 是
 * 那种「一个字段同时指两件事」的歧义——判断「该不该 release 播放器」时就分不清了。
 *
 * <p>序列化格式（单条，v3）：{@code id|delaySeconds|pkg|activity|enabled|label|type|action|url}
 * 分隔符为 '|'，包名/类名/标签里的 '|' 在序列化时被替换为 '_'
 * （'|' 在 Android 组件名里不是合法字符，替换不会造成歧义；网址含 '|' 时
 * {@link java.net.URI} 本身就会判非法，走不到落盘这一层）。
 *
 * <p><b>旧数据兼容</b>：v1 只有前 6 个字段（{@link #FIELD_COUNT}）。反序列化时字段数
 * 达到 6 就接受，缺失的 type / action 分别取 {@link #TYPE_LAUNCH_APP} 与
 * {@link #ACTION_OFF}，老任务升级后仍是「延迟启动应用」，不会崩也不会被丢弃。
 * v2（8 字段）缺的网址取空串，同样不会崩。
 */
public class ScheduledTask {

    /** 任务类型：延迟启动目标应用（v1 老数据的默认值）。 */
    public static final int TYPE_LAUNCH_APP = 0;
    /** 任务类型：定时开关 WiFi 热点。 */
    public static final int TYPE_TOGGLE_HOTSPOT = 1;
    /** 任务类型：定时切换日夜模式。 */
    public static final int TYPE_DAYNIGHT_SWITCH = 2;
    /** 任务类型：到点用浏览器打开一个网址。 */
    public static final int TYPE_OPEN_URL = 3;

    /** 动作：关闭 / 日间（与 DayNightHelper.MODE_DAY 取值一致）。 */
    public static final int ACTION_OFF = 0;
    /** 动作：打开 / 夜间（与 DayNightHelper.MODE_NIGHT 取值一致）。 */
    public static final int ACTION_ON = 1;

    /** 序列化分隔符，非正则元字符，避免 split 转义问题。 */
    public static final String SEP = "|";
    /** v1 老格式的字段数，也是反序列化可接受的最小字段数。 */
    public static final int FIELD_COUNT = 6;
    /** v2 当前格式的字段数（含 type 与 action）。 */
    public static final int FIELD_COUNT_V2 = 8;
    /** v3 当前格式的字段数（含 type / action / url）。 */
    public static final int FIELD_COUNT_V3 = 9;
    /** 延迟秒数下限。 */
    public static final int MIN_DELAY = 0;
    /** 延迟秒数上限（SeekBar 量程同为 0~60）。 */
    public static final int MAX_DELAY = 60;

    private String id;
    private int delaySeconds;
    private String targetPackage;
    private String targetActivity;
    private boolean enabled;
    private String label;
    private int type = TYPE_LAUNCH_APP;
    private int action = ACTION_OFF;
    /** 打开网址任务的目标网址；非该类型时为空串。 */
    private String openUrl = "";

    public ScheduledTask() {
    }

    /** v1 构造：不传类型，一律按「延迟启动应用」处理。 */
    public ScheduledTask(String id, int delaySeconds, String targetPackage,
                         String targetActivity, boolean enabled, String label) {
        this(id, delaySeconds, targetPackage, targetActivity, enabled, label,
                TYPE_LAUNCH_APP, ACTION_OFF);
    }

    public ScheduledTask(String id, int delaySeconds, String targetPackage,
                         String targetActivity, boolean enabled, String label,
                         int type, int action) {
        this.id = id;
        this.delaySeconds = clampDelay(delaySeconds);
        this.targetPackage = targetPackage;
        this.targetActivity = targetActivity;
        this.enabled = enabled;
        this.label = label;
        this.type = normalizeType(type);
        this.action = action;
    }

    // ---------------- 工厂：热点 / 日夜任务没有目标包 ----------------

    /** 建一条热点任务。{@code turnOn} 为 true 表示打开热点，false 表示关闭。 */
    public static ScheduledTask hotspot(String id, int delaySeconds, boolean turnOn, String label) {
        return new ScheduledTask(id, delaySeconds, "", "", true, label,
                TYPE_TOGGLE_HOTSPOT, turnOn ? ACTION_ON : ACTION_OFF);
    }

    /** 建一条日夜切换任务。{@code night} 为 true 表示切到夜间，false 表示切到日间。 */
    public static ScheduledTask dayNight(String id, int delaySeconds, boolean night, String label) {
        return new ScheduledTask(id, delaySeconds, "", "", true, label,
                TYPE_DAYNIGHT_SWITCH, night ? ACTION_ON : ACTION_OFF);
    }

    /**
     * 建一条打开网址任务。
     *
     * <p>网址先经 {@link UrlRules#normalize} 规范化（省略协议的补 https），再原样存下；
     * 是否合法由 {@link #isValid()} 判定，本工厂不替调用方决定要不要保存。
     *
     * @param id           任务 id
     * @param delaySeconds 延迟秒数
     * @param url          目标网址，允许 null（存成空串，由 {@code isValid} 判非法）
     * @param label        自定义标签
     * @return 新任务
     */
    public static ScheduledTask openUrl(String id, int delaySeconds, String url, String label) {
        ScheduledTask task = new ScheduledTask(id, delaySeconds, "", "", true, label,
                TYPE_OPEN_URL, ACTION_OFF);
        task.setOpenUrl(url);
        return task;
    }

    // ---------------- getter / setter ----------------

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public int getDelaySeconds() {
        return delaySeconds;
    }

    public String getTargetPackage() {
        return targetPackage;
    }

    public String getTargetActivity() {
        return targetActivity;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public int getType() {
        return type;
    }

    /**
     * 设置任务类型。无法识别的取值一律收敛到 {@link #TYPE_LAUNCH_APP}，
     * 避免出现一个没有任何执行器认领的僵尸任务。
     */
    public void setType(int type) {
        this.type = normalizeType(type);
    }

    /** 动作：热点 / 日夜任务用，含义见类注释。启动应用任务忽略该字段。 */
    public int getAction() {
        return action;
    }

    public void setAction(int action) {
        this.action = action;
    }

    /**
     * 打开网址任务的目标网址；其余类型返回空串。
     *
     * @return 存下的网址（已规范化）；没有时返回空串，永不返回 null
     */
    public String getOpenUrl() {
        return openUrl == null ? "" : openUrl;
    }

    /**
     * 设置目标网址。入库时就规范化并去掉首尾空白，其余什么都不改。
     *
     * @param url 原始输入，允许 null（等价于清空）
     */
    public void setOpenUrl(String url) {
        this.openUrl = UrlRules.normalize(url);
    }

    // ---------------- 合法性判定 ----------------

    /**
     * 任务是否可调度。
     *
     * <p>「空目标应用标记非法」：启动应用任务必须有目标包名；热点与日夜任务
     * 本来就没有目标应用，只要求 id 非空。打开网址任务要求网址过
     * {@link UrlRules} 的白名单——这条是安全底线，见该类的类注释。
     * id 为空的任务一律判非法，由 {@link TaskScheduler} 拒绝 add / 拒绝调度，
     * 绝不让 AlarmManager 挂上一个到点只能崩的空任务。
     */
    public boolean isValid() {
        if (isEmpty(id) || !isValidType(type)) {
            return false;
        }
        if (type == TYPE_LAUNCH_APP) {
            return !isEmpty(targetPackage);
        }
        if (type == TYPE_OPEN_URL) {
            return UrlRules.isAllowed(openUrl);
        }
        return true;
    }

    /** 类型是否已登记（有执行器认领）。 */
    public static boolean isValidType(int type) {
        return type == TYPE_LAUNCH_APP
                || type == TYPE_TOGGLE_HOTSPOT
                || type == TYPE_DAYNIGHT_SWITCH
                || type == TYPE_OPEN_URL;
    }

    /** 把未知类型收敛到 {@link #TYPE_LAUNCH_APP}。 */
    public static int normalizeType(int type) {
        return isValidType(type) ? type : TYPE_LAUNCH_APP;
    }

    /** 可读标签，缺省回落到类型默认名。 */
    public String displayLabel() {
        if (!isEmpty(label)) {
            return label;
        }
        return defaultLabel();
    }

    /** 没有自定义标签时按类型给一个人话名字。 */
    public String defaultLabel() {
        if (type == TYPE_TOGGLE_HOTSPOT) {
            return action == ACTION_ON ? "打开热点" : "关闭热点";
        }
        if (type == TYPE_DAYNIGHT_SWITCH) {
            return action == ACTION_ON ? "切到夜间" : "切到日间";
        }
        if (type == TYPE_OPEN_URL) {
            // 标签用主机名而不是整条网址：列表一行放不下长网址，且路径可能带令牌
            String host = UrlRules.hostOf(openUrl);
            return host.isEmpty() ? "打开网址" : "打开 " + host;
        }
        return isEmpty(targetPackage) ? "未命名任务" : targetPackage;
    }

    // ---------------- 序列化 ----------------

    /**
     * 序列化为单条记录（v3，9 字段）。enabled 固定输出 "1"/"0"，
     * 反序列化只认 "1" 为 true。
     */
    public String serialize() {
        StringBuilder sb = new StringBuilder();
        sb.append(safe(id)).append(SEP);
        sb.append(clampDelay(delaySeconds)).append(SEP);
        sb.append(safe(targetPackage)).append(SEP);
        sb.append(safe(targetActivity)).append(SEP);
        sb.append(enabled ? "1" : "0").append(SEP);
        sb.append(safe(label)).append(SEP);
        sb.append(normalizeType(type)).append(SEP);
        sb.append(action).append(SEP);
        sb.append(safe(getOpenUrl()));
        return sb.toString();
    }

    /**
     * 从单条记录还原。
     *
     * <p>字段数少于 {@link #FIELD_COUNT}、数字解析失败时返回 null，由调用方决定丢弃该条，
     * 绝不因为一条脏数据让整个任务列表读取失败。字段数只有 6 的 v1 老数据照常接受，
     * type 默认 {@link #TYPE_LAUNCH_APP}；只有 8 个字段的 v2 老数据同样接受，网址为空。
     */
    public static ScheduledTask deserialize(String raw) {
        if (raw == null) {
            return null;
        }
        String[] parts = raw.split("\\|", -1);
        if (parts.length < FIELD_COUNT) {
            return null;
        }
        ScheduledTask task = new ScheduledTask(parts[0], parseIntSafe(parts[1]), parts[2],
                parts[3], "1".equals(parts[4]), parts[5]);
        if (parts.length > 6) {
            task.setType(parseIntSafe(parts[6]));
        }
        if (parts.length > 7) {
            task.setAction(parseIntSafe(parts[7]));
        }
        if (parts.length > 8) {
            task.setOpenUrl(parts[8]);
        }
        return task;
    }

    // ---------------- 纯逻辑工具（供 TaskScheduler 与单测复用） ----------------

    /** 延迟秒数钳制到 0~60，越界值不抛异常，直接收敛到边界。 */
    public static int clampDelay(int seconds) {
        if (seconds < MIN_DELAY) {
            return MIN_DELAY;
        }
        if (seconds > MAX_DELAY) {
            return MAX_DELAY;
        }
        return seconds;
    }

    /**
     * 多条任务序列化为整包字符串（行分隔 '\n'）。
     * 空列表返回空串，便于调用方直接 putString 落盘。
     */
    public static String serializeList(List<ScheduledTask> tasks) {
        if (tasks == null || tasks.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < tasks.size(); i++) {
            ScheduledTask t = tasks.get(i);
            if (t == null) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(t.serialize());
        }
        return sb.toString();
    }

    /**
     * 从整包字符串还原任务列表。
     *
     * <p>逐行解析，坏行跳过；反序列化后丢弃不合法（空 id / 启动任务缺目标包）的行，
     * 保证读出来的列表里每条都是可执行的。
     */
    public static List<ScheduledTask> deserializeList(String raw) {
        List<ScheduledTask> out = new ArrayList<ScheduledTask>();
        if (raw == null || raw.length() == 0) {
            return out;
        }
        String[] lines = raw.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            ScheduledTask t = deserialize(lines[i]);
            if (t != null && t.isValid()) {
                out.add(t);
            }
        }
        return out;
    }

    /**
     * id 冲突处理：给定候选 id 在已有列表里已存在时，追加数字后缀直到唯一。
     * 输入为 null / 空时回落到 "task"。
     */
    public static String resolveUniqueId(String candidate, List<ScheduledTask> existing) {
        String base = (candidate == null || candidate.length() == 0) ? "task" : candidate;
        if (!containsId(existing, base)) {
            return base;
        }
        for (int n = 2; n < 10000; n++) {
            String tryId = base + "_" + n;
            if (!containsId(existing, tryId)) {
                return tryId;
            }
        }
        return base + "_" + System.currentTimeMillis();
    }

    /** 列表里是否已存在该 id。 */
    public static boolean containsId(List<ScheduledTask> tasks, String id) {
        if (tasks == null || id == null) {
            return false;
        }
        for (int i = 0; i < tasks.size(); i++) {
            ScheduledTask t = tasks.get(i);
            if (t != null && id.equals(t.getId())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 开机重排筛选：只取 enabled 且合法的任务（三种类型一视同仁）。
     * 非法任务（空 id / 启动任务缺目标包）在这里被再次过滤，双保险。
     */
    public static List<ScheduledTask> filterReschedulable(List<ScheduledTask> tasks) {
        List<ScheduledTask> out = new ArrayList<ScheduledTask>();
        if (tasks == null) {
            return out;
        }
        for (int i = 0; i < tasks.size(); i++) {
            ScheduledTask t = tasks.get(i);
            if (t != null && t.isEnabled() && t.isValid()) {
                out.add(t);
            }
        }
        return out;
    }

    private static int parseIntSafe(String s) {
        if (s == null) {
            return 0;
        }
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static boolean isEmpty(String s) {
        return s == null || s.length() == 0;
    }

    private static boolean equal(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    private static String safe(String s) {
        if (s == null) {
            return "";
        }
        return s.replace('|', '_');
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ScheduledTask)) {
            return false;
        }
        ScheduledTask other = (ScheduledTask) o;
        return delaySeconds == other.delaySeconds
                && enabled == other.enabled
                && type == other.type
                && action == other.action
                && equal(id, other.id)
                && equal(targetPackage, other.targetPackage)
                && equal(targetActivity, other.targetActivity)
                && equal(label, other.label)
                && equal(getOpenUrl(), other.getOpenUrl());
    }

    @Override
    public int hashCode() {
        int result = id != null ? id.hashCode() : 0;
        result = 31 * result + delaySeconds;
        result = 31 * result + (targetPackage != null ? targetPackage.hashCode() : 0);
        result = 31 * result + (enabled ? 1 : 0);
        result = 31 * result + type;
        result = 31 * result + action;
        result = 31 * result + getOpenUrl().hashCode();
        return result;
    }

    @Override
    public String toString() {
        return "ScheduledTask{id='" + id + "', type=" + type + ", action=" + action
                + ", delay=" + delaySeconds + "s, pkg='" + targetPackage
                + "', url='" + getOpenUrl() + "', enabled=" + enabled + "}";
    }
}
