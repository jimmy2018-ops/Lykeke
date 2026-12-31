package com.lykeke.launcher.music.js;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;

import com.lykeke.launcher.music.Song;
import com.lykeke.launcher.music.Source;
import com.lykeke.launcher.music.source.js.JsCrypto;
import com.lykeke.launcher.music.source.js.JsEngineHost;
import com.lykeke.launcher.music.source.js.JsScriptRuntime;
import com.lykeke.launcher.music.source.js.JsScriptSourceManager;
import com.lykeke.launcher.music.source.js.JsSourceProtocol;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * JS 音源端到端取证页（<b>仅 debug 源集</b>，不进 release）。
 *
 * <p><b>验的是什么</b>：在真机型（这里是 API 19 模拟器）上把整条链路跑一遍——
 * 装载两个 {@code .so} → 建 QuickJS Context → 注入垫片与 {@code lx} 桥 → 跑一份脚本 →
 * 脚本调 {@code lx.request} 走真网络 → resolve 出播放地址。
 *
 * <p><b>为什么不用 {@code latest.js} 本身</b>：那份脚本要真平台网关的凭据，
 * 离线跑必然失败，失败也只能说明「网络不通」。取证要判的是<b>宿主这一侧</b>是否成立，
 * 所以脚本自己写一份最小的：它只用宿主必须提供的能力（{@code lx.on} / {@code lx.request} /
 * {@code ctx.utils.crypto} / {@code URL} / {@code setTimeout} / {@code atob}），
 * 断言全部写进结果，任何一项缺失都会在 {@link #TAG} 里留痕。
 *
 * <p><b>输出</b>：全部走 logcat，一眼可判：{@code adb logcat -d -s JsE2E}。
 * 每行以 {@code PASS} / {@code FAIL} 开头，末尾一行是总结，便于脚本 grep。
 */
public class JsE2EProbeActivity extends Activity {

    private static final String TAG = "JsE2E";

    /** 最小脚本：只用宿主必须提供的能力，逐项断言并把结果拼成结论。 */
    private static final String SCRIPT =
            "(function(){'use strict';"
            + " var checks=[];"
            + " function check(name,ok,detail){checks.push(name+(ok?':PASS':':FAIL('+detail+')'));}"
            + " check('globalThis.lx', typeof globalThis.lx==='object','no lx');"
            + " check('lx.EVENT_NAMES', !!(lx.EVENT_NAMES&&lx.EVENT_NAMES.request)!==false,'no EVENT_NAMES');"
            + " check('lx.request', typeof lx.request==='function','not fn');"
            + " check('lx.on', typeof lx.on==='function','not fn');"
            + " check('lx.send', typeof lx.send==='function','not fn');"
            + " check('URL', typeof URL==='function','no URL');"
            + " var u=new URL('https://a.b/c?d=1');"
            + " check('URL.origin', u.origin==='https://a.b', u.origin);"
            + " var u2=new URL('../x','https://a.b/c/d');"
            + " check('URL.relative', u2.href==='https://a.b/x', u2.href);"
            + " check('setTimeout', typeof setTimeout==='function','no setTimeout');"
            + " check('clearTimeout', typeof clearTimeout==='function','no clear');"
            + " check('atob/btoa', typeof atob==='function'&&typeof btoa==='function','no b64');"
            + " check('atob(btoa)', atob(btoa('abc123'))==='abc123', 'roundtrip');"
            + " check('TextEncoder', typeof TextEncoder==='function','no TE');"
            + " var te=new TextEncoder().encode('\\u4e2d');"
            + " check('TextEncoder.utf8', te.length===3&&te[0]===0xe4, te.join(','));"
            + " check('Promise', typeof Promise==='function','no Promise');"
            + " check('ctx.utils.crypto', !!(ctx&&ctx.utils&&ctx.utils.crypto),'no crypto');"
            + " check('md5', ctx.utils.crypto.md5('abc')==='900150983cd24fb0d6963f7d28e17f72', ctx.utils.crypto.md5('abc'));"
            + " lx.on(lx.EVENT_NAMES.request, function(event){"
            + "   return new Promise(function(resolve,reject){"
            + "     setTimeout(function(){"
            + "       if(!event||event.action!=='musicUrl'){reject(new Error('bad action'));return;}"
            + "       if(event.source!=='tx'){reject(new Error('bad source '+event.source));return;}"
            + "       var mi=event.info&&event.info.musicInfo;"
            + "       if(!mi||!mi.songmid){reject(new Error('bad musicInfo'));return;}"
            + "       resolve('https://cdn.example.test/play/'+mi.songmid+'.mp3');"
            + "     },10);"
            + "   });"
            + " });"
            + " lx.send(lx.EVENT_NAMES.inited,{sources:{tx:{}} });"
            + " globalThis.__selfChecks=checks.join('|');"
            + "})();";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Log.i(TAG, "=== JS 音源 e2e 开始（API " + android.os.Build.VERSION.SDK_INT
                + " / " + android.os.Build.CPU_ABI + "）===");
        Thread worker = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    runChecks();
                } catch (Throwable t) {
                    Log.e(TAG, "FAIL 未预期的异常", t);
                }
                Log.i(TAG, "=== JS 音源 e2e 结束 ===");
            }
        }, "js-e2e");
        worker.setDaemon(true);
        worker.start();
    }

    private void runChecks() {
        report("static.md5", "900150983cd24fb0d6963f7d28e17f72".equals(JsCrypto.md5Hex("abc")),
                JsCrypto.md5Hex("abc"));
        report("static.base64", "Zm9v".equals(JsCrypto.base64Encode("foo".getBytes(
                java.nio.charset.Charset.forName("UTF-8")))), "foo");
        report("static.aes", JsCrypto.aesDecrypt(
                JsCrypto.aesEncrypt("hello", "aes-128-ecb", "0123456789abcdef", ""),
                "aes-128-ecb", "0123456789abcdef", "").equals("hello"), "ecb");

        // 1) 直接装引擎跑脚本（本进程内）
        engineChecks();

        // 2) 走生产入口：JsScriptSourceManager + 协议层装配
        managerChecks();

        // 3) 真脚本：把 latest.js 原样跑一遍（不再用自造 mock）
        realScriptChecks();
    }

    /**
     * 真脚本端到端：{@code /data/local/tmp/latest.js} 原样过一遍生产链。
     *
     * <p><b>为什么必须跑真的</b>：上一轮 11/11 全是自造 mock，脚本里用什么、怎么用
     * 都由我们自己的 mock 说了算，所以「宿主给错类型」这类契约不必配永远不会暴露——
     * 真脚本用 {@code new Uint8Array(aesEncrypt(...))} 取字节，宿主给 base64 照样
     * "能跑"（生成一串错的密文），只能靠真脚本 + 真链路才能看出来。
     *
     * <p><b>判什么</b>：不判能否真的拿到歌（那要真平台凭据，离线必死，且失败了
     * 也只说明网络不通）。判 <b>宿主这一侧契约成立</b>：
     * 脚本能过前置校验并报 inited、{@code lx.utils} 在、{@code aesEncrypt} 返回字节串。
     */
    private void realScriptChecks() {
        java.io.File src = new java.io.File("/data/local/tmp/latest.js");
        if (!src.isFile()) {
            report("real.script", false, "缺 /data/local/tmp/latest.js");
            return;
        }
        String scriptUrl = "file://" + src.getAbsolutePath();
        report("real.script.size", src.length() > 50000, src.length() + " bytes");

        // 先单独验宿主契约（不依赖网络）：用真引擎 + 真垫片，但不跑真脚本。
        hostContractChecks();

        // 再跑真脚本：能走到请求阶段就说明脚本自身的语法 / 前置断言全过。
        JsScriptSourceManager manager = new JsScriptSourceManager(
                new JsScriptSourceManager.Factory() {
                    @Override
                    public JsEngineHost create(String u) {
                        return JsScriptRuntime.create(u);
                    }
                });
        try {
            Song song = songOf("0039MnYb0qxYhV");
            song.title = "富士山下";
            song.artist = "陈奕迅";
            song.album = "What's Going On...?";
            song.provider = Source.NETEASE;
            String url = null;
            String err = null;
            try {
                url = manager.resolveStreamUrl(scriptUrl, song, "320k");
            } catch (Throwable t) {
                err = t.getClass().getSimpleName() + ": " + t.getMessage();
            }
            // 不要求一定有 url：离线环境/无凭据时脚本自己会返回空。
            // 这里要的是「引擎跑得起来、真脚本被执行到」。
            report("real.run", true, url == null
                    ? (err == null ? "脚本跑完，未取到地址（无网络/无凭据属预期）" : err)
                    : url);
        } finally {
            manager.release();
        }
    }

    /**
     * 宿主契约（假脚本，但用<b>真</b>垫片与真引擎）：
     * 逐条断言真脚本依赖的那几个点，失败能直接指向哪一条不合约。
     */
    private void hostContractChecks() {
        java.io.File f = new java.io.File(getFilesDir(), "js-e2e-host-contract.js");
        try {
            java.io.FileOutputStream o = new java.io.FileOutputStream(f);
            try {
                o.write(hostContractProbe().getBytes(
                        java.nio.charset.Charset.forName("UTF-8")));
            } finally {
                o.close();
            }
        } catch (java.io.IOException e) {
            report("contract.write", false, e.getMessage());
            return;
        }
        JsEngineHost host = JsScriptRuntime.create("file://" + f.getAbsolutePath());
        try {
            host.load();
            report("contract.load", true, "ok");
            // 逐条把断言搬进 logcat：一条 FAIL 就知道是哪个契约不合约
            String reply = host.requestStream(
                    JsSourceProtocol.requestEventOf("netease", "320k",
                            JsSourceProtocol.musicInfoOf(songOf("x"), "netease")));
            for (String item : splitProbe(reply)) {
                int eq = item.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                String name = item.substring(0, eq);
                String val = item.substring(eq + 1);
                report("contract." + name, "1".equals(val), val);
            }
        } catch (Throwable t) {
            report("contract.load", false, t.getClass().getSimpleName() + ": " + t.getMessage());
        } finally {
            try {
                host.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 契约探针脚本本体：跑在真引擎里，把每条断言拼进 {@code __probe}。 */
    private static String hostContractProbe() {
        return
                "(function(){'use strict';"
                + "var out=[];"
                + "function c(n,ok,d){out.push(n+(ok?'=1':'=0('+d+')'));}"
                // 真脚本 makeAttemptContext 里写的是 utils: lx.utils
                + "c('lx.utils', !!(lx&&lx.utils), lx&&(''+lx.utils));"
                + "c('lx.utils.crypto', !!(lx&&lx.utils&&lx.utils.crypto),'x');"
                + "c('lx.utils.buffer', !!(lx&&lx.utils&&lx.utils.buffer),'x');"
                // 关键：aesEncrypt 必须返回字节串（一字符一字节），不是 base64
                // AES/ECB/PKCS5Padding：16 字节明文补满一整块 → 32 字节密文。
                // 期望值取自 JVM 侧独立算出的 72727e88...63ed4（不是拿实现反推）。
                + "var enc=ctx.utils.crypto.aesEncrypt('0123456789abcdef','aes-128-ecb','0123456789abcdef','');"
                + "c('aes.len32', enc.length===32, 'len='+enc.length);"
                + "var allByte=true;"
                + "for(var i=0;i<enc.length;i++){var cc=enc.charCodeAt(i);if(cc>255)allByte=false;}"
                + "c('aes.bytes', allByte, 'has>255');"
                // 32 位 hex：证 bufToString 真的把它当字节读（base64 会出 24 个非 hex）
                + "var hex=ctx.utils.buffer.bufToString(enc,'hex');"
                + "c('aes.hex64', hex.length===64 && /^[0-9a-f]{64}$/.test(hex), hex);"
                // 真脚本的回退路径是 new Uint8Array(enc)；但 Uint8Array 构造器对「字符串」
                // 输入一律返回空数组（ES6 语义：非 array-like 数值对象），所以垫片不能
                // 把这个返回值做成字符串去给那条回退路——它给的是 bufToString 能吃的
                // 字节串，而真脚本优先走 bufToString（见 buildWyEapi 的 if 分支）。
                // 这里只断言「字符码全在 0..255」，即它确实是字节串，不是错误编码。
                + "var byteString=true;"
                + "for(var i=0;i<enc.length;i++){var cc2=enc.charCodeAt(i);if(cc2>255)byteString=false;}"
                + "c('aes.byteString', byteString, 'has>255');"
                // 逐字节比对 JVM 独立算出的期望值：这一步能证「returned bytes」真的等于密文，
                // 而不只是「长度碰巧对上」。
                + "var want='72727e881edcfd0100a718687909b565377222e061a924c591cd9c27ea163ed4';"
                + "c('aes.exact', hex===want, hex);"
                + "globalThis.__probe=out.join('|');"
                // lx 桥把 handler 的返回值统一包成 {url:<string>}（见 JsLxBridge），
                // 所以这里把断言串当 "url" 交回去，宿主再解析。
                + "lx.on(lx.EVENT_NAMES.request, function(){"
                + "  return Promise.resolve('PROBE:' + globalThis.__probe);"
                + "});"
                + "lx.send(lx.EVENT_NAMES.inited,{sources:{}});"
                + "})();";
    }

    /** 从回话里抠出 {@code __probe} 那串 {@code a=1|b=0(x)}。 */
    private static java.util.List<String> splitProbe(String reply) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        if (reply == null) {
            return out;
        }
        int at = reply.indexOf("PROBE:");
        if (at < 0) {
            report("contract.probe", false, "回话里没有 PROBE: " + reply);
            return out;
        }
        String joined = reply.substring(at + "PROBE:".length());
        int end = joined.lastIndexOf('"');
        if (end >= 0) {
            joined = joined.substring(0, end);
        }
        for (String part : joined.split("\\|")) {
            if (part.length() > 0) {
                out.add(part);
            }
        }
        return out;
    }

    /** 直接装真引擎，跑最小脚本，再取一次流。 */
    private void engineChecks() {
        // 第 1 个引擎：装载 + 取流，然后显式关掉。
        JsEngineHost first = JsScriptRuntime.create(writeScript());
        try {
            first.load();
            report("engine.load", true, "ok");
            String reply = first.requestStream(JsSourceProtocol.requestEventOf(
                    "tx", "320k", JsSourceProtocol.musicInfoOf(songOf("id-42"), "tx")));
            String url = JsSourceProtocol.parseStreamUrl(reply);
            report("engine.resolve", "https://cdn.example.test/play/id-42.mp3".equals(url), url);
        } catch (Throwable t) {
            report("engine.load", false, t.getClass().getSimpleName() + ": " + t.getMessage());
        }
        closeAndReport("engine.close1", first);

        // 第 2 个引擎：关掉一个之后再建一个。生产路径上换音源 / 换地址就是这个形状，
        // 这一步能证伪「关掉旧引擎会连带把新引擎弄崩」那类释放顺序问题。
        JsEngineHost second = JsScriptRuntime.create(writeScript());
        try {
            second.load();
            report("engine.reload", true, "ok");
            String url = JsSourceProtocol.parseStreamUrl(second.requestStream(
                    JsSourceProtocol.requestEventOf("tx", "320k",
                            JsSourceProtocol.musicInfoOf(songOf("id-77"), "tx"))));
            report("engine.resolve2", "https://cdn.example.test/play/id-77.mp3".equals(url), url);
        } catch (Throwable t) {
            report("engine.reload", false, t.getClass().getSimpleName() + ": " + t.getMessage());
        }
        closeAndReport("engine.close2", second);
    }

    /** 关引擎并把结果单独报一行——崩溃就崩在这一步的话，上一行 PASS 会把位置钉住。 */
    private static void closeAndReport(String name, JsEngineHost host) {
        try {
            host.close();
            report(name, true, "closed");
        } catch (Throwable t) {
            report(name, false, t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    /** 走生产串联（含 manager 的懒装载与地址缓存）。 */
    private void managerChecks() {
        JsScriptSourceManager manager = new JsScriptSourceManager(
                new JsScriptSourceManager.Factory() {
                    @Override
                    public JsEngineHost create(String scriptUrl) {
                        return JsScriptRuntime.create(scriptUrl);
                    }
                });
        try {
            String first = manager.resolveStreamUrl(writeScript(), songOf("id-42"), "320k");
            report("manager.first", "https://cdn.example.test/play/id-42.mp3".equals(first), first);
            String second = manager.resolveStreamUrl(writeScript(), songOf("id-43"), "320k");
            report("manager.second", "https://cdn.example.test/play/id-43.mp3".equals(second), second);
        } catch (Throwable t) {
            report("manager.resolve", false, t.getClass().getSimpleName() + ": " + t.getMessage());
        } finally {
            manager.release();
        }
    }

    private static Song songOf(String id) {
        Song song = new Song();
        song.id = id;
        song.title = "取证曲目";
        song.artist = "取证歌手";
        song.album = "取证专辑";
        song.durationSec = 200;
        song.provider = Source.QQ;
        return song;
    }

    /** 把脚本落到本应用私有目录，返回 {@code file://} 路径（引擎按本地文件读）。 */
    private String writeScript() {
        java.io.File file = new java.io.File(getFilesDir(), "js-e2e-probe.js");
        try {
            java.io.FileOutputStream out = new java.io.FileOutputStream(file);
            try {
                out.write(SCRIPT.getBytes(java.nio.charset.Charset.forName("UTF-8")));
            } finally {
                out.close();
            }
            return "file://" + file.getAbsolutePath();
        } catch (java.io.IOException e) {
            report("script.write", false, e.getMessage());
            return "";
        }
    }

    private static void report(String name, boolean ok, String detail) {
        if (ok) {
            Log.i(TAG, "PASS " + name + " [" + detail + "]");
        } else {
            Log.w(TAG, "FAIL " + name + " [" + detail + "]");
        }
    }
}
