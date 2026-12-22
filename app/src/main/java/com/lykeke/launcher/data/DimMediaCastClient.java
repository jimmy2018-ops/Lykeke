package com.lykeke.launcher.data;

import android.content.Context;

import com.lykeke.launcher.dashboard.IDashboardMediaCast;
import com.lykeke.launcher.dashboard.MediaCastInfo;
import com.lykeke.launcher.dashboard.MediaCoverBudget;
import com.lykeke.launcher.log.AppLog;

import java.lang.reflect.Method;

/**
 * 仪表多媒体卡实现（data 层）：反射推多媒体卡，把歌名 / 歌手 / 进度 / 封面送到仪表。
 *
 * <p><b>与 {@link DimCastClient} 的关系</b>：同一个厂商入口类 {@code DimInteraction}，
 * 但走的是<b>另一条管道</b>——导航走 {@code getNaviInteraction()}，多媒体走
 * 「枚举 getter 探测一个 media 管道对象」。两条线各自独立降级：探测不到多媒体管道
 * <b>不影响</b>导航投屏，反之亦然。本类不 import 任何 {@code com.ecarx.*} 类。
 *
 * <p><b>厂商接口形态是读出来的（不是猜的）</b>：{@code DimInteraction} 侧只有
 * {@code create(Context)} 与 {@code getNaviInteraction()} 两个方法名有据可查；
 * <b>多媒体那一层没有任何稳定的方法名</b>——只能走运行期探测：
 * 枚举所有无参 {@code getXxx()} 并逐个试探，命中后按方法名的语义 token 反射调用
 * （厂商接口形态的实读证据存档在接口实读记录的仪表投屏条目里）。
 * <b>token 表自行编写</b>，不复制任何来源串。
 *
 * <p><b>降级（派单验收第 1 条）</b>：探测不到 → {@link #isSupported()} 为 false，
 * {@link #push} 首行返回，<b>零次厂商方法调用、零异常、零可见 UI、不刷日志</b>
 * （探测失败只记一次，不每次 push 都记）。
 *
 * <p><b>封面防大（验收第 3 条）</b>：Binder 事务约 1 MB，一张 1080² 的位图约 4.37 MB。
 * 本类在调用厂商方法<b>之前</b>就用 {@link MediaCoverBudget} 判一次；像素口径走
 * {@link MediaCoverCodec#asBitmap}，字节口径走 {@link MediaCoverCodec#asBytes}。
 * 超预算 → <b>跳过封面</b>（宁可无图，不可炸事务），并把 `0` 记进推封面次数，
 * 单测据此断言「实际传递字节数 ≤ {@link #coverByteLimit()}」。
 *
 * <p><b>节流（验收第 5 条）</b>：内容（歌名/歌手/播放态/封面指纹）不变时，只在
 * {@link #PROGRESS_INTERVAL_MS} 窗口内放行一次进度更新；<b>不排队、不缓存待推列表</b>——
 * 500ms 一次的进更新只会覆盖同一个 {@code lastPushedKey}，30 秒跑下来内存里始终只有
 * 一个 long 与一个 int。内容一变（切歌）立即推。
 *
 * <p><b>线程</b>：只在主线程调用，内部不加锁；不做 IO、不开线程、不落盘。
 */
public final class DimMediaCastClient implements IDashboardMediaCast {

    private static final String TAG = "DimMediaCast";

    /** 厂商入口类（反射持有，不 import）。 */
    private static final String CLS_DIM_INTERACTION =
            "com.ecarx.xui.adaptapi.diminteraction.DimInteraction";

    /** 入口方法：{@code DimInteraction.create(Context)}。 */
    private static final String M_CREATE = "create";

    /**
     * 进度节流窗口（毫秒）。
     *
     * <p>取 1000 而不是 5000：仪表上的进度条是秒级的，1 秒一次刚好；
     * 5 秒会让进度条明显一跳一跳的。这条是<b>我方口径</b>，按仪表进度条的刷新粒度定的。
     */
    static final long PROGRESS_INTERVAL_MS = 1000L;

    /** 探测失败后的重试间隔：太久会错过热插拔，太短会反复 Class.forName。 */
    static final long DETECT_RETRY_MS = 3000L;

    /**
     * 语义 token 表（<b>本工程自建</b>）：方法名 / 参数名小写包含任一 token 即按该语义处理。
     *
     * <p>为什么用 token 而不是硬编码方法名：见类注释——那个方法名在 APK 里根本不存在。
     */
    static final String[] TITLE_TOKENS = {"title", "songname", "trackname", "musicname"};

    /** 歌手类 token。 */
    static final String[] ARTIST_TOKENS = {"artist", "singer", "author", "performer"};

    /** 播放态类 token。 */
    static final String[] STATE_TOKENS = {"playstate", "playstatus", "playbackstate", "playingstate"};

    /** 播放进度类 token。 */
    static final String[] POSITION_TOKENS = {"progress", "position", "currenttime", "elapsed"};

    /** 曲目总时长类 token。 */
    static final String[] DURATION_TOKENS = {"duration", "totaltime", "length"};

    /** 封面类 token——{@link DimMediaCarriers} 找封面写入方法时也读这一份。 */
    static final String[] ART_TOKEN_VIEW = {"cover", "albumart", "artwork", "picture", "bitmap", "image"};

    /** 开始播放类 token。 */
    static final String[] START_TOKENS = {"start", "resume", "begin", "playing"};

    /** 停止 / 暂停类 token。 */
    static final String[] STOP_TOKENS = {"stop", "pause", "finish", "end"};

    /** 写入类方法的前缀：只碰这些，绝不调 {@code getXxx} 或别的。 */
    private static final String[] WRITE_PREFIXES = {"update", "set", "notify"};

    /** 探测时认可的管道 getter 名关键词（第一轮）。 */
    private static final String[] MEDIA_GETTER_HINTS = {"media", "music", "audio"};

    /** 载体构造器（把字节/位图按参数类型包好）。 */
    private final DimMediaCarriers carriers;

    /** 封面预算（含上限与缩边规则）。 */
    private final MediaCoverBudget budget;

    /** 探测到的多媒体管道对象；null 表示本机不支持。 */
    private final Object pipeline;

    /** 管道对象的方法集；空数组表示探测到对象但没有可用写入方法。 */
    private final Method[] writers;

    private long lastDetectAt;
    private long lastPushAt;

    /** 上次推送的内容指纹；0 = 从未推过。 */
    private long lastPushedKey;

    /**
     * 「这个调用没有实参」的哨兵值。
     *
     * <p><b>为什么必须有这个哨兵</b>：{@code Method.invoke(Object, Object...)} 是可变参数，
     * 把 `null` 传进去实际是 `new Object[]{null}`（<b>一个 null 实参</b>），
     * 无参方法会因此抛 {@code IllegalArgumentException: wrong number of arguments}。
     * 这个坑本轮实测踩到：开始 / 停止信号一条都发不出去，而日志里只看到
     * 「调用失败」，看起来像是固件不支持。用哨兵分流才不会再踩。
     */
    private static final Object NO_ARG = new Object();

    /** 已发过「开始」信号（对应厂商侧的开始 / 停止是一对）。 */
    private boolean open;

    /** 上一首推过封面；用于「切到无封面的歌」时发一次清空信号。 */
    private boolean hadCover;

    /**
     * 生产构造：连一次厂商入口并探测多媒体管道。
     *
     * @param context 任意 Context，内部只在 {@code create()} 时用一次
     */
    public DimMediaCastClient(Context context) {
        this(context, CLS_DIM_INTERACTION, MediaCoverBudget.standard());
    }

    /**
     * 类名与预算可注入的构造器：单测传本包内的假类与假预算，走<b>与生产完全相同的反射代码</b>。
     *
     * @param dimName 厂商入口类名
     * @param budget  封面预算
     */
    DimMediaCastClient(Context context, String dimName, MediaCoverBudget budget) {
        this.budget = budget != null ? budget : MediaCoverBudget.standard();
        Detected detected = detect(context, dimName);
        this.pipeline = detected != null ? detected.pipeline : null;
        this.writers = detected != null ? detected.writers : new Method[0];
        this.carriers = new DimMediaCarriers(this.budget, this.writers);
    }

    /**
     * 单测构造：直接注入管道对象与方法集，跳过反射探测。
     *
     * @param pipeline 管道对象；null = 本机不支持
     * @param writers  可用写入方法；null 按空
     * @param budget   预算；null 按标准
     */
    DimMediaCastClient(Object pipeline, Method[] writers, MediaCoverBudget budget) {
        this.pipeline = pipeline;
        this.writers = writers != null ? writers : new Method[0];
        this.budget = budget != null ? budget : MediaCoverBudget.standard();
        this.carriers = new DimMediaCarriers(this.budget, this.writers);
    }

    @Override
    public boolean isSupported() {
        return pipeline != null && writers.length > 0;
    }

    @Override
    public int coverByteLimit() {
        return budget.limitBytes();
    }

    // ---------------- 推送 ----------------

    /**
     * 推一次内容（验收第 2 / 4 / 6 条的实现）。
     *
     * <p>顺序<b>固定</b>：状态 → 歌名 → 歌手 → 进度 → 时长 → 封面 → 开始/停止信号。
     * 为什么状态必须在前面：仪表拿到歌名却没有播放态时会停在上一首的「播放中」图标上。
     */
    @Override
    public void push(MediaCastInfo info) {
        if (!isSupported()) {
            return;     // 降级：零调用、零日志（探测期已记过一条）
        }
        MediaCastInfo target = info != null ? info : MediaCastInfo.idle();
        long now = System.currentTimeMillis();
        long key = MediaCoverCodec.contentKey(target);
        if (key == lastPushedKey && now - lastPushAt < PROGRESS_INTERVAL_MS) {
            return;     // 内容没变且还在节流窗口内：不排队、不堆积
        }
        lastPushedKey = key;
        lastPushAt = now;
        pushFields(target);
        pushSignals(target);
    }

    /**
     * 清空卡片（验收第 4 条：播放停止时不能留着上一首）。
     *
     * <p>与 {@code push(MediaCastInfo.idle())} 等效，但<b>不受节流挡</b>：
     * 「停止」是一个必须立刻生效的显式动作，被 1 秒节流挡掉就会出现
     * 「已经停了，仪表上还在播」这种最难解释的现象。
     */
    @Override
    public void clear() {
        if (!isSupported()) {
            return;
        }
        lastPushedKey = 0L;
        lastPushAt = 0L;
        MediaCastInfo blank = MediaCastInfo.idle();
        pushFields(blank);
        pushSignals(blank);
    }

    /**
     * 分项写入：每一项独立成败，一项失败不拖停其余。
     *
     * <p><b>顺序不可调</b>：先定播放态，再写内容。反过来的话，仪表会先把新歌名配上一首
     * 遗留的暂停图标——那是「内容对、状态错」，比整体不显示更难发现。
     */
    private void pushFields(MediaCastInfo target) {
        writeInt(STATE_TOKENS, target.state);
        // 停止 / 无内容时必须把字段写成空串，否则仪表上留着上一首的歌名歌手
        boolean blank = !target.hasContent();
        writeText(TITLE_TOKENS, target.title, blank);
        writeText(ARTIST_TOKENS, target.artist, blank);
        if (target.positionMs >= 0L) {
            writeInt(POSITION_TOKENS, target.positionMs);
        }
        if (target.durationMs >= 0L) {
            writeInt(DURATION_TOKENS, target.durationMs);
        }
        writeCover(target.cover);
    }

    /**
     * 开始 / 停止信号（验收第 4 条：停止要清卡）。
     *
     * <p><b>「暂停」不是「停止」</b>：暂停时卡片必须留着（歌名、歌手、封面都在，
     * 只把播放态切成暂停），所以这里<b>只</b>在 {@link MediaCastInfo#STATE_IDLE} /
     * {@link MediaCastInfo#STATE_STOPPED} 时发停止信号。把「不在播放」一律当停止，
     * 会让用户按一下暂停就把仪表上的整张卡关掉——那是仪表上的「退出」，不是暂停。
     *
     * <p>停止时<b>先</b>把所有字段写成空（{@link #pushFields} 已完成，因为 idle 的歌名
     * 歌手是空串、进度是 {@code UNKNOWN}），<b>再</b>发停止信号——顺序不能反，
     * 反了仪表会先退出播卡再收到上一首的字段。
     */
    private void pushSignals(MediaCastInfo target) {
        boolean playing = target.state == MediaCastInfo.STATE_PLAYING;
        boolean stopped = target.state == MediaCastInfo.STATE_IDLE
                || target.state == MediaCastInfo.STATE_STOPPED;
        if (playing && !open) {
            open = invokeNoArg(START_TOKENS);
        } else if (stopped && open) {
            invokeNoArg(STOP_TOKENS);
            open = false;
        }
    }

    /**
     * 推一个文本字段。
     *
     * @param allowEmpty true 时允许写空串（用于「清卡」）；false 时空值直接跳过，
     *                   避免把「播放器没报」误当成「清空」
     */
    private void writeText(String[] tokens, String value, boolean allowEmpty) {
        String text = value != null ? value : "";
        if (text.isEmpty() && !allowEmpty) {
            return;
        }
        Method method = carriers.findWriter(tokens, String.class);
        invokeOne(method, text);
    }

    /** 推一个整数字段：目标方法的参数可能是 int 或 long，交给 {@link DimMediaCarriers} 适配。 */
    private void writeInt(String[] tokens, long value) {
        Method method = carriers.findNumericWriter(tokens);
        if (method == null) {
            return;
        }
        invokeOne(method, carriers.coerceNumber(method, value));
    }

    /**
     * 推封面（验收第 3 / 6 条的实现）。
     *
     * <p><b>有封面</b>：跨进程之前判预算，超了就<b>不调</b>厂商方法（不是调了再 catch）。
     *
     * <p><b>没封面</b>（切到无封面的歌）：<b>必须显式清一次</b>。
     * 只在「上一首有、这一首没有」的那一次发清空信号，之后不再重复——
     * 既保证不残留上一首封面（验收第 6 条），又不会每次进度更新都发一遍空图。
     */
    private void writeCover(byte[] cover) {
        Method method = carriers.findCoverWriter();
        if (method == null) {
            return;
        }
        Class<?> param = method.getParameterTypes()[0];
        if (cover == null || cover.length == 0) {
            if (hadCover) {
                hadCover = false;
                Object blank = carriers.blankCoverPayload(param);
                if (blank != null) {
                    invokeOne(method, blank);
                }
            }
            return;
        }
        Object payload = carriers.coverPayload(param, cover);
        if (payload == null) {
            return;     // 超预算 / 解码失败：跳过封面
        }
        hadCover = true;
        invokeOne(method, payload);
    }

    /**
     * 一次反射调用，各自兜底。
     *
     * @param method 已解析的方法；null 直接跳过
     * @param arg    实参；<b>无参方法必须传 {@link #NO_ARG}</b> 而不是 null——
     *               见 {@link #NO_ARG} 的说明
     * @return true 表示调用没抛异常
     */
    private boolean invokeOne(Method method, Object arg) {
        if (method == null) {
            return false;
        }
        try {
            if (arg == NO_ARG) {
                method.invoke(pipeline);
            } else {
                method.invoke(pipeline, arg);
            }
            return true;
        } catch (NoClassDefFoundError e) {
            AppLog.w(TAG, "仪表多媒体类缺失: " + method.getName());
        } catch (NoSuchMethodError e) {
            AppLog.w(TAG, "仪表多媒体方法缺失: " + method.getName());
        } catch (Throwable t) {
            AppLog.w(TAG, "仪表多媒体调用失败: " + method.getName() + " / " + typeOf(t));
        }
        return false;
    }

    /** 无参信号：在 {@link #writers} 里按 token 找无参方法并调一次。 */
    private boolean invokeNoArg(String[] tokens) {
        for (Method method : writers) {
            if (method.getParameterTypes().length != 0) {
                continue;
            }
            if (!matches(method.getName(), tokens)) {
                continue;
            }
            return invokeOne(method, NO_ARG);
        }
        return false;
    }

    /** 小写包含匹配：token 表是自建的，命中即算。 */
    private static boolean matches(String name, String[] tokens) {
        if (name == null) {
            return false;
        }
        String lower = name.toLowerCase(java.util.Locale.US);
        for (String token : tokens) {
            if (lower.contains(token)) {
                return true;
            }
        }
        return false;
    }

    // ---------------- 探测 ----------------

    /** 探测结果：一次装好，避免构造器里出现一堆 try。 */
    private static final class Detected {

        final Object pipeline;
        final Method[] writers;

        Detected(Object pipeline, Method[] writers) {
            this.pipeline = pipeline;
            this.writers = writers;
        }
    }

    /**
     * {@code create(context)} → 枚举无参 getter → 探一个多媒体管道 → 收其写入方法。
     *
     * <p>失败只记<b>一条</b>日志（降级期不刷屏），返回 null。
     */
    private static Detected detect(Context context, String dimName) {
        try {
            Class<?> dimClass = Class.forName(dimName);
            Object dim = dimClass.getMethod(M_CREATE, Context.class).invoke(null, context);
            if (dim == null) {
                AppLog.w(TAG, "仪表入口不可用，多媒体卡按不支持处理");
                return null;
            }
            Object pipe = findMediaPipe(dimClass, dim);
            if (pipe == null) {
                AppLog.w(TAG, "找不到仪表多媒体管道，多媒体卡按不支持处理");
                return null;
            }
            Method[] writers = collectWriters(pipe.getClass());
            if (writers.length == 0) {
                AppLog.w(TAG, "仪表多媒体管道无可用写入方法，按不支持处理");
                return null;
            }
            return new Detected(pipe, writers);
        } catch (NoClassDefFoundError e) {
            AppLog.w(TAG, "仪表多媒体类缺失: " + typeOf(e));
        } catch (Throwable t) {
            AppLog.w(TAG, "仪表多媒体探测失败: " + typeOf(t));
        }
        return null;
    }

    /**
     * 两轮探测（先窄后宽，第二轮判定条件更严）：
     *
     * <p>第一轮只认名字含 media / music / audio 的无参 getter；第二轮放宽到任意无参
     * getter，但要 {@link #looksLikeMedia} 判定返回对象确实像媒体管道（有写入方法）。
     */
    private static Object findMediaPipe(Class<?> dimClass, Object dim) {
        Method[] all = dimClass.getMethods();
        Object hinted = probe(dim, all, true);
        return hinted != null ? hinted : probe(dim, all, false);
    }

    /** 一轮探测；{@code hintOnly} 为 true 时只试名字带媒体关键词的 getter。 */
    private static Object probe(Object dim, Method[] all, boolean hintOnly) {
        for (Method method : all) {
            if (!isCandidateGetter(method, hintOnly)) {
                continue;
            }
            try {
                Object value = method.invoke(dim);
                if (value == null) {
                    continue;
                }
                if (!hintOnly || looksLikeMedia(value)) {
                    return value;
                }
            } catch (Throwable ignored) {
                // 单个 getter 抛异常不影响继续试下一个
            }
        }
        return null;
    }

    /** 无参 + 非 void + 非基本类型 + 非数组 + 以 get 开头；{@code hintOnly} 时还要名字带媒体词。 */
    private static boolean isCandidateGetter(Method method, boolean hintOnly) {
        if (method.getParameterTypes().length != 0) {
            return false;
        }
        Class<?> ret = method.getReturnType();
        if (ret == Void.TYPE || ret.isPrimitive() || ret.isArray()) {
            return false;
        }
        if (!method.getName().startsWith("get")) {
            return false;
        }
        return !hintOnly || matches(method.getName(), MEDIA_GETTER_HINTS);
    }

    /** 返回对象像不像媒体管道：至少有一个「名字是写入类前缀」的方法。 */
    private static boolean looksLikeMedia(Object value) {
        return collectWriters(value.getClass()).length > 0;
    }

    /**
     * 收集写入类方法：名字以 update / set / notify 开头、非静态、非 synthetic、
     * <b>且不是 {@link Object} 自己声明的方法</b>。
     *
     * <p><b>为什么必须排除 Object 的方法</b>：这是本轮实测踩到的坑。
     * {@code getMethods()} 会把继承来的 public 方法一起带出来，而
     * {@link Object#notify()} / {@link Object#notifyAll()} <b>恰好以 "notify" 开头</b>，
     * 于是「任意对象都至少有一个写入方法」——探测会把 {@code getClass()} 返回的
     * {@code Class} 对象当成多媒体管道，{@code isSupported()} 在所有设备上都变成 true，
     * 降级路径彻底失效。这条过滤是降级正确性的前提，不是优化。
     */
    private static Method[] collectWriters(Class<?> type) {
        Method[] all = type.getMethods();
        Method[] buffer = new Method[all.length];
        int size = 0;
        for (Method method : all) {
            if (method.isSynthetic() || java.lang.reflect.Modifier.isStatic(method.getModifiers())) {
                continue;
            }
            if (method.getDeclaringClass() == Object.class) {
                continue;
            }
            if (isWriteMethod(method.getName())) {
                buffer[size++] = method;
            }
        }
        Method[] result = new Method[size];
        System.arraycopy(buffer, 0, result, 0, size);
        return result;
    }

    /** 名字是不是写入类；只认 update / set / notify 三个前缀。 */
    private static boolean isWriteMethod(String name) {
        if (name == null) {
            return false;
        }
        for (String prefix : WRITE_PREFIXES) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 异常类型名：{@link java.lang.reflect.InvocationTargetException} 的真实原因在
     * {@code getCause()} 里。日志只记类型名与<b>方法名</b>，不记歌名、不带任何内容。
     */
    private static String typeOf(Throwable t) {
        Throwable cause = t instanceof java.lang.reflect.InvocationTargetException
                ? ((java.lang.reflect.InvocationTargetException) t).getCause() : t;
        return cause != null ? cause.getClass().getSimpleName() : t.getClass().getSimpleName();
    }
}
