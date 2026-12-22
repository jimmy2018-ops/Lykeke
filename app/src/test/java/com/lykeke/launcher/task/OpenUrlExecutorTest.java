package com.lykeke.launcher.task;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/**
 *
 * <p>派单点名的四种情形各一条，再加四条守边的：
 * <ol>
 *   <li><b>合法</b>：到点真的把网址交出去，且交出去的是规范化后的串；</li>
 *   <li><b>非法 scheme</b>：{@code file:} / {@code content:} / {@code javascript:} 一律拒绝，
 *       且<b>一次都不碰</b>跳转实现；</li>
 *   <li><b>无浏览器</b>：返回 false 不崩，也不发起跳转；</li>
 *   <li><b>空网址</b>：返回 false；</li>
 *   <li>再加：类型不匹配、系统拒绝、模型层 {@code isValid} 与序列化往返。</li>
 * </ol>
 *
 * <p>用一个假的 {@link IUrlOpener} 顶替真实浏览器，因此全部在 JVM 上跑。
 */
public class OpenUrlExecutorTest {

    /** 假跳转实现：记录调用，可配置成「没有浏览器」或「系统拒绝」。 */
    private static final class FakeOpener implements IUrlOpener {
        private boolean browser = true;
        private boolean accept = true;
        private int hasBrowserCalls;
        private int openCalls;
        private String lastUrl;

        @Override
        public boolean hasBrowser(String url) {
            hasBrowserCalls++;
            return browser;
        }

        @Override
        public boolean open(String url) {
            openCalls++;
            lastUrl = url;
            return accept;
        }
    }

    private static OpenUrlExecutor executorFor(IUrlOpener opener) {
        return new OpenUrlExecutor(opener, 0L);
    }

    private static ScheduledTask urlTask(String url) {
        // id 固定前缀：null 也要能建出任务（模型层的空网址用例正需要这一条）
        return ScheduledTask.openUrl("url-test", 5, url, "打开网页");
    }

    // ---------------- 合法 ----------------

    @Test
    public void validUrlIsOpened() {
        FakeOpener opener = new FakeOpener();
        assertTrue(executorFor(opener).execute(null, urlTask("https://www.example.com/a")));
        assertEquals(1, opener.openCalls);
        assertEquals("https://www.example.com/a", opener.lastUrl);
        assertEquals("先问有没有浏览器，再跳", 1, opener.hasBrowserCalls);
    }

    /** 省略协议的输入要补成 https 再交出去（白名单内的协议，不构成口子）。 */
    @Test
    public void missingSchemeIsCompletedBeforeOpening() {
        FakeOpener opener = new FakeOpener();
        assertTrue(executorFor(opener).execute(null, urlTask("www.example.com")));
        assertEquals("https://www.example.com", opener.lastUrl);
    }

    // ---------------- 非法 scheme（安全底线） ----------------

    @Test
    public void dangerousSchemeIsRejectedWithoutTouchingTheOpener() {
        String[] blocked = {
                "file:///etc/passwd",
                "content://com.android.providers.media/external/audio/1",
                "javascript:alert(1)",
                "intent://scan/#Intent;scheme=zxing;end",
        };
        for (String url : blocked) {
            FakeOpener opener = new FakeOpener();
            assertFalse("必须拒绝：" + url, executorFor(opener).execute(null, urlTask(url)));
            assertEquals("拒绝后一次都不该碰跳转实现：" + url, 0, opener.openCalls);
            assertEquals("拒绝后连浏览器都不该问：" + url, 0, opener.hasBrowserCalls);
        }
    }

    // ---------------- 空网址 ----------------

    @Test
    public void emptyUrlIsRejected() {
        FakeOpener opener = new FakeOpener();
        assertFalse(executorFor(opener).execute(null, urlTask("")));
        assertFalse(executorFor(opener).execute(null, urlTask(null)));
        assertFalse(executorFor(opener).execute(null, urlTask("   ")));
        assertEquals(0, opener.openCalls);
    }

    // ---------------- 无浏览器 ----------------

    @Test
    public void missingBrowserReturnsFalseWithoutThrowing() {
        FakeOpener opener = new FakeOpener();
        opener.browser = false;

        assertFalse("没有浏览器必须如实返回 false，不崩",
                executorFor(opener).execute(null, urlTask("https://www.example.com")));
        assertEquals("没浏览器就不该发起跳转", 0, opener.openCalls);
        assertEquals(1, opener.hasBrowserCalls);
    }

    // ---------------- 系统拒绝与脏输入 ----------------

    @Test
    public void systemRejectionReturnsFalse() {
        FakeOpener opener = new FakeOpener();
        opener.accept = false;

        assertFalse(executorFor(opener).execute(null, urlTask("https://www.example.com")));
        assertEquals(1, opener.openCalls);
    }

    @Test
    public void nullTaskReturnsFalse() {
        FakeOpener opener = new FakeOpener();
        assertFalse(executorFor(opener).execute(null, null));
        assertEquals(0, opener.openCalls);
    }

    /** 类型不匹配（启动应用任务误入网址执行器）时拒绝执行。 */
    @Test
    public void wrongTaskTypeReturnsFalse() {
        FakeOpener opener = new FakeOpener();
        ScheduledTask appTask = new ScheduledTask("task-app", 5, "com.a", "com.a.Main", true, "地图");

        assertFalse(executorFor(opener).execute(null, appTask));
        assertEquals(0, opener.openCalls);
    }

    /** 没有跳转实现时一律失败，不抛空指针。 */
    @Test
    public void missingOpenerReturnsFalse() {
        assertFalse(new OpenUrlExecutor((IUrlOpener) null, 0L)
                .execute(null, urlTask("https://www.example.com")));
    }

    @Test
    public void typeIsRegisteredAsOpenUrl() {
        assertEquals(ScheduledTask.TYPE_OPEN_URL, new OpenUrlExecutor(null).type());
    }

    // ---------------- 模型层：合法性 / 序列化 / 默认标签 ----------------

    /** 空网址与非法协议的任务在模型层就不合法，闹钟根本挂不上去。 */
    @Test
    public void modelRejectsIllegalUrlTasks() {
        assertFalse(ScheduledTask.openUrl("u1", 5, "", "空").isValid());
        assertFalse(ScheduledTask.openUrl("u2", 5, "file:///x", "文件").isValid());
        assertFalse(ScheduledTask.openUrl("u3", 5, "javascript:1", "脚本").isValid());
        assertTrue(ScheduledTask.openUrl("u4", 5, "https://www.example.com", "好").isValid());
    }

    /** v3 往返：网址必须原样回来。 */
    @Test
    public void urlSurvivesSerializationRoundTrip() {
        ScheduledTask original = ScheduledTask.openUrl(
                "url-www.example.com", 30, "https://www.example.com/a?b=1", "网页");
        ScheduledTask restored = ScheduledTask.deserialize(original.serialize());

        assertNotNull(restored);
        assertEquals(ScheduledTask.TYPE_OPEN_URL, restored.getType());
        assertEquals("https://www.example.com/a?b=1", restored.getOpenUrl());
        assertEquals("url-www.example.com", restored.getId());
        assertEquals(30, restored.getDelaySeconds());
        assertEquals(original, restored);
    }

    /** v2（8 字段，没有网址）的老数据照常读出来，网址为空、不会崩。 */
    @Test
    public void legacyV2RecordHasEmptyUrl() {
        ScheduledTask restored = ScheduledTask.deserialize("t-old|10|com.a|com.a.Main|1|地图|0|0");

        assertNotNull(restored);
        assertEquals(ScheduledTask.TYPE_LAUNCH_APP, restored.getType());
        assertEquals("", restored.getOpenUrl());
        assertTrue(restored.isValid());
    }

    /** 没有自定义标签时用主机名，不把整条网址（可能带令牌）写进列表。 */
    @Test
    public void defaultLabelUsesHostOnly() {
        ScheduledTask task = ScheduledTask.openUrl(
                "u", 5, "https://www.example.com/secret?token=abc", null);
        assertEquals("打开 www.example.com", task.displayLabel());

        assertEquals("打开网址", ScheduledTask.openUrl("u", 5, "", null).displayLabel());
    }

    /** 开机重排要把网址任务一并带上。 */
    @Test
    public void reschedulableIncludesUrlTasks() {
        List<ScheduledTask> pending = ScheduledTask.filterReschedulable(java.util.Arrays.asList(
                ScheduledTask.openUrl("u1", 5, "https://a.example.com", "甲"),
                ScheduledTask.openUrl("u2", 5, "file:///x", "非法"),
                ScheduledTask.hotspot("h", 5, true, "热点")));
        assertEquals("合法网址任务 + 热点任务，非法网址被过滤", 2, pending.size());
    }
}
