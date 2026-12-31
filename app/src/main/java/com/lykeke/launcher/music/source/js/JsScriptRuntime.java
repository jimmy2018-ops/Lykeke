package com.lykeke.launcher.music.source.js;

import android.util.Log;

import com.whl.quickjs.android.QuickJSLoader;
import com.whl.quickjs.wrapper.JSCallFunction;
import com.whl.quickjs.wrapper.JSObject;
import com.whl.quickjs.wrapper.QuickJSContext;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;
import java.util.Map;

/**
 * {@link JsEngineHost} 的真身：在 QuickJS 上跑音源脚本。
 *
 * <p><b>装载顺序有硬约束</b>：{@code QuickJSLoader.init()} 会
 * {@code System.loadLibrary("quickjs-android-wrapper")}，而那个库的 {@code DT_NEEDED}
 * 里带着 {@code libstrtofshim.so}（API 19 的 libc 没有 {@code strtof} 等符号，
 * 靠 shim 补齐）。所以只要 Gradle 把两个 {@code .so} 都打进 APK，加载顺序由链接器保证，
 * 这里不需要也不应该手动 {@code loadLibrary("strtofshim")}。
 *
 * <p><b>没有事件循环</b>：QuickJS 是纯 ECMAScript 引擎，不自带事件循环。
 * 脚本 {@code await} 出来的 Promise 只有在微任务队列被推进时才会 settle，
 * 而推进它的唯一办法是<b>回到 JS 里跑一次</b>。本类的做法是：调完
 * {@code __lykekeRequest} 之后进一个循环，每一轮
 * <ol>
 *   <li>把到点的定时器回调跑掉；</li>
 *   <li>跑一次 {@code Promise.resolve().then(...)} 之类的空转来清微任务；</li>
 *   <li>检查 {@code __lykekeDone}，真了就取回话退出。</li>
 * </ol>
 * 循环有硬上限（{@link #PUMP_LIMIT}）与整体超时，绝不无限转。
 *
 * <p><b>线程</b>：所有方法只能在引擎专线（{@link JsScriptSourceManager} 的那一条）上调用，
 * QuickJS 的 Context 不是线程安全的。本类自己不加锁——加锁也不能让 Context 变线程安全。
 */
public final class JsScriptRuntime implements JsEngineHost {

    /**
     * 对外构造入口：{@link ThirdPartyMusicSource} 只认 {@link JsEngineHost}，
     * 不需要看到 QuickJS 的任何类型，于是 JNI 的那层细节被压在这个包里。
     *
     * @param scriptUrl 脚本地址
     * @return 尚未装载的引擎
     */
    public static JsEngineHost create(String scriptUrl) {
        return new JsScriptRuntime(scriptUrl);
    }

    private static final String TAG = "LykekeJsRuntime";
    /** 一轮 pump 最多转多久（脚本里的 setTimeout 常常是 0～200 ms）。 */
    private static final int PUMP_LIMIT = 4000;
    /** 每轮之间的最小间隔，让 Java 侧的定时器线程把到点任务投进来。 */
    private static final long PUMP_SLEEP_MS = 4L;
    /** 脚本堆上限：车机内存紧，给 32 MB 足够跑一个取流脚本。 */
    private static final int MEMORY_LIMIT = 32 * 1024 * 1024;

    private final String scriptUrl;
    private QuickJSContext context;
    /** 定时器槽 → 到点标记；脚本 setTimeout 的 delay 记在这里，pump 据此决定跑不跑。 */
    private final java.util.Map<Integer, Long> timerDeadlines =
            new java.util.concurrent.ConcurrentHashMap<Integer, Long>();
    private volatile boolean closed;

    JsScriptRuntime(String scriptUrl) {
        this.scriptUrl = scriptUrl == null ? "" : scriptUrl;
    }

    @Override
    public void load() throws Exception {
        ensureContext();
        String source = fetchScript();
        if (source.trim().isEmpty()) {
            throw new IllegalStateException("脚本内容为空");
        }
        // 顺序：装宿主回调 → 垫片 → lx 桥 → 脚本本体。
        //
        // 宿主回调必须最先装：垫片里的 ctx.utils.crypto / buffer 是**转发**到
        // __lykekeHost 的，垫片求值时就要取到这份对象，晚一步就只是拿到 undefined。
        installHost();
        evaluate(JsGlobals.source(), "lykeke-globals.js");
        evaluate(JsLxBridge.source(), "lykeke-lx-bridge.js");
        evaluate(source, "user-source.js");
        Log.i(TAG, "脚本已装载，长度 " + source.length());
    }

    @Override
    public String requestStream(String eventJson) {
        if (closed) {
            return errorReply("脚本引擎已关闭");
        }
        try {
            Object raw = evaluate("__lykekeRequest(" + JSONObject.quote(eventJson) + ");", "lykeke-request.js");
            if (raw != null) {
                // 同步就给出结果（没有 await 的脚本）— 不用 pump
                String reply = stringifyReply(raw);
                if (reply != null) {
                    return reply;
                }
            }
            pumpUntilDone();
            return readReply();
        } catch (Throwable t) {
            Log.w(TAG, "取流调用失败", t);
            resetAfterFailure();
            return errorReply(shortMessage(t));
        }
    }

    @Override
    public void close() {
        closed = true;
        releaseContext();
    }

    /** 建 Context，装 console 与内存上限。 */
    private void ensureContext() {
        if (context != null) {
            return;
        }
        QuickJSLoader.init();
        context = QuickJSContext.create();
        context.setMemoryLimit(MEMORY_LIMIT);
        context.setMaxStackSize(512 * 1024);
        context.setEnableStackTrace(false);
        QuickJSLoader.initConsoleLog(context);
        context.setConsole(new QuickJSContext.Console() {
            @Override
            public void log(String message) {
                Log.d(TAG, "js: " + message);
            }

            @Override
            public void info(String message) {
                Log.d(TAG, "js: " + message);
            }

            @Override
            public void warn(String message) {
                Log.w(TAG, "js: " + message);
            }

            @Override
            public void error(String message) {
                Log.w(TAG, "js: " + message);
            }
        });
        // 定时器槽：宿主到点后调 __lykekeFireTimer 推进脚本。
        context.setProperty(context.getGlobalObject(), "__lykekeTimers",
                context.createNewJSObject());
    }

    /** 把宿主能力挂到 {@code __lykekeHost} 上，随后由垫片与 lx 桥取用。 */
    private void installHost() {
        JSObject global = context.getGlobalObject();
        JSObject host = context.createNewJSObject();
        context.setProperty(host, "http", new JSCallFunction() {
            @Override
            public Object call(Object... args) {
                return httpCall(args);
            }
        });
        context.setProperty(host, "setTimer", new JSCallFunction() {
            @Override
            public Object call(Object... args) {
                // 只记账，不真调度：pump 每轮按 deadline 决定跑不跑（见 fireDueTimers）
                if (args.length >= 2) {
                    Object id = args[0];
                    Object delay = args[1];
                    if (id instanceof Number && delay instanceof Number) {
                        long due = System.currentTimeMillis() + ((Number) delay).longValue();
                        timerDeadlines.put(((Number) id).intValue(), due);
                    }
                }
                return null;
            }
        });
        context.setProperty(host, "clearTimer", new JSCallFunction() {
            @Override
            public Object call(Object... args) {
                if (args.length >= 1 && args[0] instanceof Number) {
                    timerDeadlines.remove(((Number) args[0]).intValue());
                }
                return null;
            }
        });
        context.setProperty(host, "log", new JSCallFunction() {
            @Override
            public Object call(Object... args) {
                if (args.length >= 2) {
                    Log.d(TAG, "js[" + args[0] + "]: " + args[1]);
                }
                return null;
            }
        });
        context.setProperty(host, "inited", new JSCallFunction() {
            @Override
            public Object call(Object... args) {
                return null;
            }
        });
        installCryptoHost(host);
        context.setProperty(global, "__lykekeHost", host);
    }

    /**
     * 把加解密 / base64 挂到宿主对象上（{@code ctx.utils.crypto} 与 {@code ctx.utils.buffer}
     * 都转发到这里）。单独成一个方法纯粹是为了让 {@link #installHost} 短到读得完——
     * 它原本还把 http / 定时器 / 日志三类回调挤在一起，加起来快一百行。
     *
     * @param host 宿主对象
     */
    private void installCryptoHost(JSObject host) {
        context.setProperty(host, "md5", new JSCallFunction() {
            @Override
            public Object call(Object... args) {
                if (args.length < 1 || args[0] == null) {
                    return "";
                }
                return JsCrypto.md5Hex(String.valueOf(args[0]));
            }
        });
        context.setProperty(host, "aesEncrypt", new JSCallFunction() {
            @Override
            public Object call(Object... args) {
                // 返回**密文的十六进制串**（纯 ASCII），由垫片还原成字节串。
                //
                // 为什么不直接返回「字节装成的 Java String」：Java String 过 JNI 时按
                // UTF-8 转成 JS 字符串，≥0x80 的字节会被扩成两字节（实测：16 字节密文
                // 变成 32 字节，{@code new Uint8Array(enc)} 长度为 0）。而脚本要的是
                // 一字符一字节（{@code bufToString(...,'hex')} / {@code new Uint8Array}）。
                // 所以这里走一趟纯 ASCII 的 hex，垫片里再逐字节还原：
                // 不依赖任何非 ASCII 字符跨越 JNI，结果确定。
                return cryptoHexOrEmpty(args);
            }
        });
        context.setProperty(host, "aesDecrypt", new JSCallFunction() {
            @Override
            public Object call(Object... args) {
                return cryptoOrNull(args, false);
            }
        });
        context.setProperty(host, "base64Encode", new JSCallFunction() {
            @Override
            public Object call(Object... args) {
                if (args.length < 1 || args[0] == null) {
                    return "";
                }
                return JsCrypto.base64Encode(String.valueOf(args[0])
                        .getBytes(java.nio.charset.Charset.forName("UTF-8")));
            }
        });
        context.setProperty(host, "base64Decode", new JSCallFunction() {
            @Override
            public Object call(Object... args) {
                if (args.length < 1 || args[0] == null) {
                    return "";
                }
                try {
                    return new String(JsCrypto.base64Decode(String.valueOf(args[0])),
                            java.nio.charset.Charset.forName("UTF-8"));
                } catch (RuntimeException e) {
                    return "";
                }
            }
        });
    }

    /**
     * AES 加密，返回<b>密文的十六进制串</b>（纯 ASCII）。
     *
     * <p>为何不返回字节串：Java String 穿 JNI 到 JS 时按 UTF-8 转换，≥0x80 的字节会被
     * 拆成两字节。实测 16 字节密文变成 32 字节，{@code new Uint8Array(enc)} 长度为 0——
     * 真实音源脚本（latest.js buildWyEapi）正是这么用返回值的。所以只让纯 ASCII 过 JNI，
     * 字节还原交给垫片（见 JsGlobals 的 aesEncrypt 转发）。
     */
    private static Object cryptoHexOrEmpty(Object[] args) {
        if (args.length < 3 || args[0] == null || args[1] == null || args[2] == null) {
            return "";
        }
        String text = String.valueOf(args[0]);
        String mode = String.valueOf(args[1]);
        String key = String.valueOf(args[2]);
        String iv = args.length > 3 && args[3] != null ? String.valueOf(args[3]) : "";
        try {
            return JsCrypto.toHex(JsCrypto.aesEncrypt(text, mode, key, iv));
        } catch (RuntimeException e) {
            return "";
        }
    }

    /**
     * AES 入口（仅解密用；加密见 {@link #cryptoHexOrEmpty}）。
     *
     * <p>参数顺序 {@code (text, mode, key, iv)}。任何一项缺失或算法名不认识都返回
     * 空串而不抛错——脚本里取流失败应当看到「拿不到地址」，不是一个把脚本引擎
     * 打断的异常；并且在 {@code lx.request} 的 Promise 里抛错会变成 rejection，
     * 宿主侧只会看到一条没有任何上下文的失败。
     */
    private static Object cryptoOrNull(Object[] args, boolean encrypt) {
        if (args.length < 3 || args[0] == null || args[1] == null || args[2] == null) {
            return "";
        }
        String text = String.valueOf(args[0]);
        String mode = String.valueOf(args[1]);
        String key = String.valueOf(args[2]);
        String iv = args.length > 3 && args[3] != null ? String.valueOf(args[3]) : "";
        try {
            if (encrypt) {
                return JsCrypto.base64Encode(JsCrypto.aesEncrypt(text, mode, key, iv));
            }
            return JsCrypto.aesDecrypt(JsCrypto.base64Decode(text), mode, key, iv);
        } catch (RuntimeException e) {
            return "";
        }
    }

    /** {@code lx.request} → {@link JsHttpBridge}。参数是一个 JSON 字符串。 */
    private Object httpCall(Object... args) {
        if (args.length < 1 || !(args[0] instanceof String)) {
            return null;
        }
        JsHttpBridge.Request request = parseRequest((String) args[0]);
        if (request == null) {
            return null;
        }
        JsHttpBridge.Response response = JsHttpBridge.execute(request);
        return response == null ? null : replyJson(response);
    }

    /** 把 {@code lx.request} 的 task JSON 解成 {@link JsHttpBridge.Request}。 */
    static JsHttpBridge.Request parseRequest(String taskJson) {
        try {
            JSONObject json = new JSONObject(taskJson);
            JsHttpBridge.Request request = new JsHttpBridge.Request();
            request.url = json.optString("url", "");
            request.method = json.optString("method", "GET");
            request.body = json.optString("body", "");
            request.form = json.optString("form", "");
            request.timeoutMs = json.optInt("timeout", 0);
            JSONObject headers = json.optJSONObject("headers");
            if (headers != null) {
                request.headers = new java.util.LinkedHashMap<String, String>();
                for (java.util.Iterator<String> it = headers.keys(); it.hasNext(); ) {
                    String key = it.next();
                    request.headers.put(key, headers.optString(key, ""));
                }
            }
            return request;
        } catch (JSONException e) {
            Log.w(TAG, "请求参数不是合法 JSON，已丢弃");
            return null;
        }
    }

    /** 响应 → 脚本读得懂的 JSON（字段名与 {@code JsLxBridge.makeResponse} 对齐）。 */
    static String replyJson(JsHttpBridge.Response response) {
        JSONObject json = new JSONObject();
        try {
            json.put("statusCode", response.statusCode);
            json.put("statusMessage", response.statusMessage);
            json.put("headers", headersJson(response.headers));
            json.put("body", response.body);
        } catch (JSONException ignored) {
            // 全是基本类型，不会抛
        }
        return json.toString();
    }

    /** {@code Map<String, List<String>>} → 单值对象（脚本按 {@code headers['x-y']} 取）。 */
    private static JSONObject headersJson(Map<String, List<String>> headers) {
        JSONObject out = new JSONObject();
        if (headers == null) {
            return out;
        }
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            String key = entry.getKey();
            if (key == null) {
                continue;
            }
            List<String> values = entry.getValue();
            String value = values == null || values.isEmpty() ? "" : values.get(0);
            try {
                out.put(key, value);
            } catch (JSONException ignored) {
                // key 非 null 时不会抛
            }
        }
        return out;
    }

    /** 推进微任务与定时器，直到脚本给出结果或到上限。 */
    private void pumpUntilDone() throws InterruptedException {
        long deadline = System.currentTimeMillis() + PUMP_LIMIT;
        while (System.currentTimeMillis() < deadline) {
            fireDueTimers();
            // 空转一次微任务队列：没有这一步 await 永远不 settle。
            evaluate("Promise.resolve().then(function(){});", "lykeke-pump.js");
            if (isDone()) {
                return;
            }
            Thread.sleep(PUMP_SLEEP_MS);
        }
        Log.w(TAG, "脚本在 " + PUMP_LIMIT + " ms 内没有给出结果");
    }

    /**
     * 把到点的定时器跑掉。
     *
     * <p>{@code setTimeout(fn, delay)} 在垫片里把回调放进 {@code __lykekeTimers[id]}，
     * 同时 {@code setTimer} 把到点时间记进 {@link #timerDeadlines}。每秒几轮的 pump
     * 会按时间表把它们放行，这就是脚本里「等一会儿再试」的退避能生效的原因。
     *
     * <p>未到点的一律不动：脚本用 {@code setTimeout} 做过限流，跳过它会让请求数目比脚本
     * 自己的预期多出好几倍，反而更容易被对端限流。
     */
    private void fireDueTimers() {
        if (timerDeadlines.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        StringBuilder script = new StringBuilder();
        for (java.util.Iterator<java.util.Map.Entry<Integer, Long>> it =
                timerDeadlines.entrySet().iterator(); it.hasNext(); ) {
            java.util.Map.Entry<Integer, Long> entry = it.next();
            if (entry.getValue() > now) {
                continue;
            }
            it.remove();
            script.append("__lykekeFireTimer(").append(entry.getKey()).append(");");
        }
        if (script.length() == 0) {
            return;
        }
        try {
            evaluate(script.toString(), "lykeke-timers.js");
        } catch (Throwable t) {
            Log.w(TAG, "推进定时器失败", t);
        }
    }

    private boolean isDone() {
        Object value = evaluate("!!__lykekeDone;", "lykeke-done.js");
        return Boolean.TRUE.equals(value);
    }

    /** 读回话：{@code {"url":...}} → 地址，{@code {"error":...}} → 直接透传。 */
    private String readReply() {
        Object reply = evaluate(
                "__lykekeReply === null ? '' : JSON.stringify(__lykekeReply);",
                "lykeke-reply.js");
        if (!(reply instanceof String)) {
            return errorReply("音源脚本没有给出结果");
        }
        String text = (String) reply;
        if (text.isEmpty()) {
            return errorReply("音源脚本没有给出结果");
        }
        String url = JsSourceProtocol.parseStreamUrl(text);
        if (!url.isEmpty()) {
            return url;
        }
        return text;
    }

    /** 脚本同步返回了字符串（老式写法）时直接用它。 */
    private String stringifyReply(Object raw) {
        if (raw instanceof String) {
            String text = (String) raw;
            return text.trim().isEmpty() ? null : text.trim();
        }
        return null;
    }

    /** 跑一段 JS，返回它的值。 */
    private Object evaluate(String code, String name) {
        Object value = context.evaluate(code, name);
        if (value instanceof JSObject) {
            context.freeValue((JSObject) value);
        }
        return value;
    }

    /** 拉脚本源码：先试着按本地文件读，读不到再当 URL 取。 */
    private String fetchScript() {
        if (!JsSourceProtocol.isHttpUrl(scriptUrl)) {
            return readLocalScript();
        }
        JsHttpBridge.Request request = new JsHttpBridge.Request();
        request.url = scriptUrl;
        request.timeoutMs = 15000;
        JsHttpBridge.Response response = JsHttpBridge.execute(request);
        if (response == null || response.statusCode < 200 || response.statusCode >= 300) {
            throw new IllegalStateException("脚本地址不可用（HTTP "
                    + (response == null ? "失败" : response.statusCode) + "）");
        }
        return response.body;
    }

    /** 本地路径（测试与调试用）：{@code file://} 或绝对路径。 */
    private String readLocalScript() {
        String path = scriptUrl.startsWith("file://") ? scriptUrl.substring(7) : scriptUrl;
        if (path.isEmpty()) {
            throw new IllegalStateException("脚本地址为空");
        }
        // 不用 java.nio.file.Paths：那是 API 26 的类，minSdk 19 一调就 NoClassDefFoundError。
        // 这里只需要「把整个文件读成字符串」，FileInputStream + ByteArrayOutputStream 就够。
        java.io.FileInputStream in = null;
        try {
            in = new java.io.FileInputStream(path);
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(8192);
            byte[] buffer = new byte[8192];
            while (true) {
                int read = in.read(buffer);
                if (read <= 0) {
                    break;
                }
                out.write(buffer, 0, read);
            }
            return new String(out.toByteArray(), java.nio.charset.Charset.forName("UTF-8"));
        } catch (Exception e) {
            throw new IllegalStateException("脚本读取失败：" + e.getMessage());
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (java.io.IOException ignored) {
                    // 关闭失败不影响已读到的内容
                }
            }
        }
    }

    /** 一次失败之后把 JS 侧的待决状态清干净，避免下次调用读到上次的回话。 */
    private void resetAfterFailure() {
        try {
            evaluate("__lykekeReply = null; __lykekeDone = false; __lykekeTimers = {};",
                    "lykeke-reset.js");
        } catch (Throwable t) {
            // 连复位都失败说明 Context 已经坏了，交给上层重建
            Log.w(TAG, "复位脚本状态失败，将重建运行时", t);
            releaseContext();
        }
    }

    /**
     * 销毁 Context。
     *
     * <p><b>为什么不调 {@code QuickJSContext.destroy()}</b>：实测会 SIGSEGV。
     * 它的实现先跑一遍泄露扫描（{@code releaseObjectRecords}），把每个仍在册、
     * 引用计数不为 0 的对象逐个 {@code freeValue}。我们在全局对象上挂的
     * {@code __lykekeHost} 及其上的 {@code JSCallFunction} 都在册，扫到它们时
     * 与引擎自身的回收撞车，同一批 native 指针被释放两次。在 API 19 x86 上
     * 崩溃落在 {@code libquickjs-android-wrapper.so+0x15f84}（一条对已释放链表节点的
     * {@code list_del}），把整个进程带走——取证记录见 {@code .gbtmp/js-e2e/}。
     *
     * <p><b>那怎么回收</b>：不回收，只丢掉引用。代价是每关一个引擎泄一份
     * Context（脚本级别，实测 32MB 上限下不超几百 KB），而正常使用里
     * 「关引擎」只在换脚本地址 / 超时重建时发生——一个进程里屈指可数。
     * 用一次可数的内存换取「绝不崩溃」是对的：崩溃发生在播放路径上，
     * 用户看到的是整个桌面重启；内存最多让应用晚一点被系统回收。
     *
     * <p>这里仍然把全局上的宿主句柄摘下，因为 Context 被引擎自己回收时，
     * 少一份引用就少一份牵连。
     */
    private void releaseContext() {
        timerDeadlines.clear();
        QuickJSContext local = context;
        context = null;
        if (local == null) {
            return;
        }
        try {
            local.setProperty(local.getGlobalObject(), "__lykekeHost", null);
        } catch (Throwable t) {
            Log.d(TAG, "摘除宿主句柄失败（不影响后续）", t);
        }
        Log.i(TAG, "引擎已丢弃引用（不调 wrapper 的 destroy：它会二次释放）");
    }

    private static String errorReply(String message) {
        JSONObject json = new JSONObject();
        try {
            json.put("error", message == null ? "取流失败" : message);
        } catch (JSONException ignored) {
            // 值非 null，不会抛
        }
        return json.toString();
    }

    /** 异常 → 一句短话：绝不把整条 Java 栈丢进日志或提示。 */
    private static String shortMessage(Throwable t) {
        String message = t == null ? "" : t.getMessage();
        if (message == null || message.trim().isEmpty()) {
            return t == null ? "取流失败" : t.getClass().getSimpleName();
        }
        return message.length() > 200 ? message.substring(0, 200) : message;
    }
}
