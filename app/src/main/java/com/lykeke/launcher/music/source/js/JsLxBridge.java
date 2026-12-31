package com.lykeke.launcher.music.source.js;

/**
 * {@code lx} 宿主桥的 JS 侧实现。
 *
 * <p><b>它是什么</b>：音源脚本一开头就检查 {@code globalThis.lx}，用它三样东西：
 * {@code lx.EVENT_NAMES}（事件名常量）、{@code lx.on}（注册取流回调）、
 * {@code lx.request}（发 HTTP），外加 {@code lx.send}（回报初始化结果）。
 * 这四样都不是 ECMAScript，必须由宿主给出。
 *
 * <p><b>{@code lx.request} 为什么同时支持 Promise 与回调</b>：两代脚本的写法不同——
 * 早的先写 {@code lx.request(url, opts, (err, resp, body) => ...)}，
 * 后来的直接 {@code await lx.request(...)}。两种调用必须同时成立，
 * 否则只认一种就会让另一种脚本永远拿不到回话。这里返回一个真正的 Promise，
 * 同时在它上面挂 {@code then/catch} 之外的第三个参数回调：谁先来都能被满足。
 *
 * <p><b>响应对象的字段</b>：脚本从 {@code resp} 上读 {@code statusCode}、
 * {@code statusMessage}、{@code headers}、{@code raw}/{@code body}/{@code bytes}。
 * 全部由宿主在 {@link JsScriptRuntime} 里按这份契约填好，本文件只做分发。
 *
 * <p><b>取流回调为什么是「一次 resolve」</b>：脚本的 {@code lx.on(EVENT_NAMES.request, fn)}
 * 里的 {@code fn} 返回 Promise。宿主触发一次取流 → 调 {@code fn(event)} →
 * 等那个 Promise settle → 把结果或者错误交回去。所以这里必须把「当前这次取流」的
 * resolve/reject 存起来，并保证：即使脚本内部又调 {@code lx.request}（异步），
 * 也不会覆盖掉这次取流的句柄——它们是两份不同的待决对象。
 */
final class JsLxBridge {

    private JsLxBridge() {
    }

    /** 返回 {@code lx} 桥的 JS 源码。注入在垫片之后、脚本之前。 */
    static String source() {
        return BRIDGE;
    }

    private static final String BRIDGE =
            "(function () {\n"
            + "  'use strict';\n"
            + "  var g = globalThis;\n"
            + "  var host = g.__lykekeHost || {};\n"
            + "\n"
            + "  var EVENT_NAMES = {\n"
            + "    request: 'request',\n"
            + "    inited: 'inited',\n"
            + "    updateAlert: 'updateAlert'\n"
            + "  };\n"
            + "\n"
            + "  // 每个平台注册的取流回调（脚本里一个 source 一个）。\n"
            + "  var handlers = {};\n"
            + "  // 当前这次取流的待决对象：宿主一次只触发一次取流（见 JsScriptSourceManager 的引擎专线）。\n"
            + "  var pending = null;\n"
            + "\n"
            + "  function makeResponse(raw) {\n"
            + "    // raw 是宿主拼好的 JSON 字符串；解析失败时给一个空壳，让脚本自己判失败。\n"
            + "    var obj = null;\n"
            + "    try { obj = JSON.parse(raw); } catch (e) { obj = null; }\n"
            + "    if (!obj) return null;\n"
            + "    var resp = {\n"
            + "      statusCode: obj.statusCode | 0,\n"
            + "      statusMessage: obj.statusMessage || '',\n"
            + "      headers: obj.headers || {},\n"
            + "      raw: obj.body || '',\n"
            + "      body: obj.body || '',\n"
            + "      bytes: obj.body || ''\n"
            + "    };\n"
            + "    if (typeof obj.bodyBytes === 'string' && obj.bodyBytes) {\n"
            + "      resp.bytes = obj.bodyBytes;\n"
            + "    }\n"
            + "    return resp;\n"
            + "  }\n"
            + "\n"
            + "  // 一次 HTTP：宿主同步阻塞取回结果（宿主内部有自己的超时与线程）。\n"
            + "  function doRequest(url, options) {\n"
            + "    var opts = options || {};\n"
            + "    var headers = opts.headers || {};\n"
            + "    var task = {\n"
            + "      url: String(url == null ? '' : url),\n"
            + "      method: opts.method || 'GET',\n"
            + "      headers: headers,\n"
            + "      body: typeof opts.body === 'string' ? opts.body : '',\n"
            + "      form: typeof opts.form === 'string' ? opts.form : '',\n"
            + "      timeout: opts.timeout | 0\n"
            + "    };\n"
            + "    var raw = host.http(JSON.stringify(task));\n"
            + "    if (!raw) throw new Error('网络请求失败');\n"
            + "    var resp = makeResponse(raw);\n"
            + "    if (!resp) throw new Error('响应无法解析');\n"
            + "    return resp;\n"
            + "  }\n"
            + "\n"
            + "  function lxRequest(url, options, callback) {\n"
            + "    var resp = null;\n"
            + "    var err = null;\n"
            + "    try { resp = doRequest(url, options); } catch (e) { err = e; }\n"
            + "    // 回调式：第三个参数存在就立刻回话（老脚本靠这个）。\n"
            + "    if (typeof callback === 'function') {\n"
            + "      try { callback(err, resp, resp ? resp.body : null); }\n"
            + "      catch (e2) { if (g.console) g.console.error(String(e2)); }\n"
            + "    }\n"
            + "    // Promise 式：同一个结果再包一层（新脚本 await 它）。\n"
            + "    if (err) return Promise.reject(err);\n"
            + "    return Promise.resolve(resp);\n"
            + "  }\n"
            + "\n"
            + "  function lxOn(eventName, handler) {\n"
            + "    if (typeof handler !== 'function') return;\n"
            + "    var key = eventName === EVENT_NAMES.request ? 'request' : String(eventName);\n"
            + "    handlers[key] = handler;\n"
            + "  }\n"
            + "\n"
            + "  // 脚本回报初始化完成；宿主把它当作「脚本已就绪」的信号。\n"
            + "  function lxSend(eventName, data) {\n"
            + "    if (eventName === EVENT_NAMES.inited) {\n"
            + "      g.__lykekeInited = true;\n"
            + "      if (typeof host.inited === 'function') {\n"
            + "        try { host.inited(JSON.stringify(data || {})); } catch (e) { void e; }\n"
            + "      }\n"
            + "    }\n"
            + "  }\n"
            + "\n"
            + "  g.lx = {\n"
            + "    EVENT_NAMES: EVENT_NAMES,\n"
            + "    request: lxRequest,\n"
            + "    on: lxOn,\n"
            + "    send: lxSend,\n"
            + "    // 真实音源脚本的 makeAttemptContext 里写的是 `utils: lx.utils`，\n"
            + "    // 然后把 ctx.utils.crypto / buffer 当宿主能力用（AES 签名请求体）。\n"
            + "    // 不挂这份对象，那边就是 utils.crypto 取 undefined → TypeError，\n"
            + "    // 表现为整段取流直接失败。垫片已经建好了 ctx.utils，直接复用同一份。\n"
            + "    utils: (g.ctx && g.ctx.utils) || undefined,\n"
            + "    // 少数脚本读这个判断宿主版本；给一个保守值即可。\n"
            + "    version: '2.0.0',\n"
            + "    env: 'mobile'\n"
            + "  };\n"
            + "\n"
            + "  // ---------- 宿主驱动取流 ----------\n"
            + "  // 宿主调 __lykekeRequest(eventJson)：触发脚本注册的回调，把结果落进 reply。\n"
            + "  // 因为 QuickJS 没有事件循环，宿主让脚本调完就立刻读 reply。\n"
            + "  g.__lykekeReply = null;\n"
            + "  g.__lykekeDone = false;\n"
            + "  g.__lykekeRequest = function (eventJson) {\n"
            + "    g.__lykekeReply = null;\n"
            + "    g.__lykekeDone = false;\n"
            + "    var event = null;\n"
            + "    try { event = JSON.parse(eventJson); } catch (e) { event = null; }\n"
            + "    var handler = handlers.request;\n"
            + "    if (!handler) {\n"
            + "      g.__lykekeReply = { error: '音源脚本没有注册取流处理器' };\n"
            + "      g.__lykekeDone = true;\n"
            + "      return;\n"
            + "    }\n"
            + "    try {\n"
            + "      Promise.resolve(handler(event)).then(function (url) {\n"
            + "        g.__lykekeReply = (typeof url === 'string') ? { url: url } : { url: String(url == null ? '' : url) };\n"
            + "        g.__lykekeDone = true;\n"
            + "      }, function (err) {\n"
            + "        g.__lykekeReply = { error: (err && err.message) ? String(err.message) : String(err) };\n"
            + "        g.__lykekeDone = true;\n"
            + "      });\n"
            + "    } catch (e) {\n"
            + "      g.__lykekeReply = { error: (e && e.message) ? String(e.message) : String(e) };\n"
            + "      g.__lykekeDone = true;\n"
            + "    }\n"
            + "  };\n"
            + "})();\n";
}
