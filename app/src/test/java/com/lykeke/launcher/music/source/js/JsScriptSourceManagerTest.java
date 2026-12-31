package com.lykeke.launcher.music.source.js;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.music.Song;
import com.lykeke.launcher.music.Source;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * {@link JsScriptSourceManager} 的编排逻辑：懒装载、地址变更重建、失败可重试、超时复位。
 *
 * <p><b>为什么这些必须单测</b>：它们全是「状态什么时候该丢」的判断，
 * 错了的表现是「第一次能播、换首歌就不行」或「引擎被悄悄泄漏」——
 * 在车机上跑一遍很难复现，在纯 JVM 上用假引擎却一测一个准。
 *
 * <p><b>为什么不用真 QuickJS</b>：native 库是 Android 产物，JVM 测试机上加载它只会
 * {@code UnsatisfiedLinkError}。假引擎实现了同一份 {@link JsEngineHost} 契约，
 * 于是被测的编排逻辑与生产完全一致。
 */
public class JsScriptSourceManagerTest {

    /** 按脚本记录的假引擎：记录装载次数、关闭次数与最后收到的事件。 */
    private static final class FakeHost implements JsEngineHost {
        static final List<FakeHost> ALL = new ArrayList<FakeHost>();

        final String url;
        final AtomicInteger loads = new AtomicInteger();
        volatile boolean closed;
        volatile String lastEvent = "";
        volatile String reply = "https://cdn.test/ok.mp3";
        volatile RuntimeException loadError;
        /** 模拟「卡住」：不为 true 就直接超时。 */
        volatile boolean hang;

        FakeHost(String url) {
            this.url = url;
            ALL.add(this);
        }

        @Override
        public void load() {
            loads.incrementAndGet();
            if (loadError != null) {
                throw loadError;
            }
        }

        @Override
        public String requestStream(String eventJson) {
            lastEvent = eventJson;
            if (hang) {
                try {
                    Thread.sleep(60_000L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return reply;
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    private static Song song() {
        Song song = new Song();
        song.id = "abc123";
        song.title = "歌";
        song.artist = "人";
        song.provider = Source.QQ;
        return song;
    }

    private static JsScriptSourceManager managerWith(final FakeHost[] slot) {
        FakeHost.ALL.clear();
        return new JsScriptSourceManager(new JsScriptSourceManager.Factory() {
            @Override
            public JsEngineHost create(String scriptUrl) {
                FakeHost host = new FakeHost(scriptUrl);
                slot[0] = host;
                return host;
            }
        });
    }

    /** 成功路径：拿到地址，且只装载一次。 */
    @Test
    public void resolvesStreamAndLoadsOnce() {
        FakeHost[] slot = new FakeHost[1];
        JsScriptSourceManager manager = managerWith(slot);
        String first = manager.resolveStreamUrl("https://x.test/a.js", song(), "320k");
        String second = manager.resolveStreamUrl("https://x.test/a.js", song(), "320k");
        assertEquals("https://cdn.test/ok.mp3", first);
        assertEquals("https://cdn.test/ok.mp3", second);
        assertEquals(1, slot[0].loads.get());
        manager.release();
    }

    /** 脚本收到的事件必须带平台代号与 musicInfo。 */
    @Test
    public void forwardsEventWithPlatformAndMusicInfo() {
        FakeHost[] slot = new FakeHost[1];
        JsScriptSourceManager manager = managerWith(slot);
        manager.resolveStreamUrl("https://x.test/a.js", song(), "flac");
        String event = slot[0].lastEvent;
        assertTrue(event.contains("\"tx\""));
        assertTrue(event.contains("\"musicUrl\""));
        assertTrue(event.contains("abc123"));
        assertTrue(event.contains("\"flac\""));
        manager.release();
    }

    /** 地址变了必须重建：旧脚本的逻辑与旧地址的凭据都不再适用。 */
    @Test
    public void rebuildsWhenScriptUrlChanges() {
        FakeHost[] slot = new FakeHost[1];
        JsScriptSourceManager manager = managerWith(slot);
        manager.resolveStreamUrl("https://x.test/a.js", song(), "320k");
        FakeHost first = slot[0];
        manager.resolveStreamUrl("https://x.test/b.js", song(), "320k");
        assertTrue("旧引擎应被关闭", first.closed);
        assertEquals(1, slot[0].loads.get());
        assertFalse("新引擎不该已被关", slot[0].closed);
        manager.release();
    }

    /** 装载失败要返回空串，并且下次调用重试（不能把坏状态永久缓存）。 */
    @Test
    public void retriesAfterLoadFailure() {
        FakeHost[] slot = new FakeHost[1];
        JsScriptSourceManager manager = managerWith(slot);
        FakeHost.ALL.clear();
        final boolean[] failFirst = {true};
        JsScriptSourceManager retrying = new JsScriptSourceManager(
                new JsScriptSourceManager.Factory() {
                    @Override
                    public JsEngineHost create(String scriptUrl) {
                        FakeHost host = new FakeHost(scriptUrl);
                        if (failFirst[0]) {
                            failFirst[0] = false;
                            host.loadError = new IllegalStateException("脚本语法错误");
                        }
                        slot[0] = host;
                        return host;
                    }
                });
        assertEquals("", retrying.resolveStreamUrl("https://x.test/a.js", song(), "320k"));
        assertEquals("https://cdn.test/ok.mp3",
                retrying.resolveStreamUrl("https://x.test/a.js", song(), "320k"));
        retrying.release();
        manager.release();
    }

    /** 脚本没给出地址时返回空串，不抛异常，并且同一份脚本不必重建。 */
    @Test
    public void emptyReplyYieldsEmptyStringWithoutRebuild() {
        FakeHost[] slot = new FakeHost[1];
        JsScriptSourceManager manager = managerWith(slot);
        manager.resolveStreamUrl("https://x.test/a.js", song(), "320k");
        slot[0].reply = "{\"error\":\"版权限制\"}";
        assertEquals("", manager.resolveStreamUrl("https://x.test/a.js", song(), "320k"));
        assertEquals("重试同一首歌不应重建引擎", 1, slot[0].loads.get());
        manager.release();
    }

    /** 前置条件不足（平台不支持 / 地址为空）不应碰引擎。 */
    @Test
    public void skipsEngineWhenPreconditionsMissing() {
        FakeHost[] slot = new FakeHost[1];
        JsScriptSourceManager manager = managerWith(slot);
        Song unknown = song();
        unknown.provider = null;
        assertEquals("", manager.resolveStreamUrl("https://x.test/a.js", unknown, "320k"));
        assertEquals("", manager.resolveStreamUrl("", song(), "320k"));
        assertEquals(0, FakeHost.ALL.size());
        manager.release();
    }

    /** 日志只留 host：query 里可能带 apikey / token / 签名。 */
    @Test
    public void hostOfStripsPathAndQuery() {
        assertEquals("x.test", JsScriptSourceManager.hostOf("https://x.test/a.js?k=secret"));
        assertEquals("x.test", JsScriptSourceManager.hostOf("https://x.test"));
        assertEquals("", JsScriptSourceManager.hostOf("不是地址"));
        assertEquals("", JsScriptSourceManager.hostOf(null));
    }
}
