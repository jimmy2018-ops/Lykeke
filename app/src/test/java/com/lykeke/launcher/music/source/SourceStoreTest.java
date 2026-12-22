package com.lykeke.launcher.music.source;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link SourceStore} 的 JVM 单测：增删改查、坏数据、重复地址、幂等、密码形态、断电。
 */
public class SourceStoreTest {

    private static SourceConfig subsonic(String address) {
        return new SourceConfig(SourceKind.SUBSONIC, "家里NAS", address, 4040, "me", "pw");
    }

    /** 空介质：没有任何来源。 */
    @Test
    public void emptyStoreHasNoSources() {
        SourceStore store = new SourceStore(new FakeSourceStore());
        assertEquals(0, store.size());
        assertTrue(store.isEmpty());
        assertTrue(store.all().isEmpty());
    }

    /** 新增后能读回来，且字段逐项一致。 */
    @Test
    public void addAndReadBack() {
        SourceStore store = new SourceStore(new FakeSourceStore());
        assertTrue(store.add(subsonic("192.168.1.2")));
        assertEquals(1, store.size());
        SourceConfig read = store.all().get(0);
        assertEquals(SourceKind.SUBSONIC, read.kind());
        assertEquals("家里NAS", read.name());
        assertEquals("192.168.1.2", read.address());
        assertEquals(4040, read.port());
        assertEquals("me", read.user());
        assertEquals("pw", read.password());
    }

    /** 地址为空的不收（没有地址就没什么可连的）。 */
    @Test
    public void addRejectsBlankAddress() {
        SourceStore store = new SourceStore(new FakeSourceStore());
        assertFalse(store.add(subsonic("")));
        assertEquals(0, store.size());
    }

    /** null 不收。 */
    @Test
    public void addRejectsNull() {
        assertFalse(new SourceStore(new FakeSourceStore()).add(null));
    }

    /** 同一地址加两次：第二次被拒，表里仍只有一条。 */
    @Test
    public void duplicateAddressRejected() {
        SourceStore store = new SourceStore(new FakeSourceStore());
        assertTrue(store.add(subsonic("nas.local")));
        assertFalse(store.add(subsonic("nas.local")));
        assertEquals(1, store.size());
    }

    /** 同一台机器上的 Subsonic 与 Navidrome 可以并存（类型不同就不算重复）。 */
    @Test
    public void differentKindsOnSameHostCoexist() {
        SourceStore store = new SourceStore(new FakeSourceStore());
        assertTrue(store.add(subsonic("nas.local")));
        assertTrue(store.add(new SourceConfig(SourceKind.NAVIDROME, "nas", "nas.local", 4533, "u", "p")));
        assertEquals(2, store.size());
    }

    /** 端口不同就算两条（同一台机器跑两个服务是常见部署）。 */
    @Test
    public void differentPortsCoexist() {
        SourceStore store = new SourceStore(new FakeSourceStore());
        assertTrue(store.add(subsonic("nas.local")));
        assertTrue(store.add(new SourceConfig(SourceKind.SUBSONIC, "第二个", "nas.local", 4041, "u", "p")));
        assertEquals(2, store.size());
    }

    /** 按身份键找得到 / 找不到。 */
    @Test
    public void findByIdentity() {
        SourceStore store = new SourceStore(new FakeSourceStore());
        store.add(subsonic("nas.local"));
        assertNotNull(store.find(subsonic("nas.local")));
        assertNull(store.find(subsonic("other.local")));
        assertNull(store.find(null));
    }

    /** 更新：改密码 / 改用户名，地址端口不变。 */
    @Test
    public void updateReplacesInPlace() {
        SourceStore store = new SourceStore(new FakeSourceStore());
        store.add(subsonic("nas.local"));
        SourceConfig renamed = new SourceConfig(SourceKind.SUBSONIC, "新名字", "nas.local", 4040, "you", "new");
        assertTrue(store.update(renamed));
        SourceConfig read = store.all().get(0);
        assertEquals("新名字", read.name());
        assertEquals("you", read.user());
        assertEquals("new", read.password());
    }

    /** 更新一个不存在的地址：返回 false，表不变。 */
    @Test
    public void updateMissingReturnsFalse() {
        SourceStore store = new SourceStore(new FakeSourceStore());
        store.add(subsonic("nas.local"));
        assertFalse(store.update(subsonic("other.local")));
        assertEquals(1, store.size());
    }

    /** 删除一条。 */
    @Test
    public void removeByIdentity() {
        SourceStore store = new SourceStore(new FakeSourceStore());
        store.add(subsonic("nas.local"));
        store.add(new SourceConfig(SourceKind.EMBY, "emby", "emby.local", 8096, "u", "p"));
        assertTrue(store.remove(subsonic("nas.local")));
        assertEquals(1, store.size());
        assertEquals(SourceKind.EMBY, store.all().get(0).kind());
    }

    /** 删一条不存在的：返回 false。 */
    @Test
    public void removeMissingReturnsFalse() {
        SourceStore store = new SourceStore(new FakeSourceStore());
        store.add(subsonic("nas.local"));
        assertFalse(store.remove(subsonic("gone.local")));
        assertFalse(store.remove(null));
    }

    /** 清空。 */
    @Test
    public void clearEmptiesStore() {
        SourceStore store = new SourceStore(new FakeSourceStore());
        store.add(subsonic("nas.local"));
        store.clear();
        assertTrue(store.isEmpty());
    }

    /** 清空一个已经空的表：不重复写盘。 */
    @Test
    public void clearIsIdempotent() {
        FakeSourceStore media = new FakeSourceStore();
        SourceStore store = new SourceStore(media);
        store.clear();
        int afterFirst = media.writes();
        store.clear();
        assertEquals(afterFirst, media.writes());
    }

    /** 同一个 URL 重复 add 被拒时也不写盘。 */
    @Test
    public void rejectedAddDoesNotWrite() {
        FakeSourceStore media = new FakeSourceStore();
        SourceStore store = new SourceStore(media);
        store.add(subsonic("nas.local"));
        int writes = media.writes();
        store.add(subsonic("nas.local"));
        assertEquals(writes, media.writes());
    }

    /** 落盘串是 JSON 对象且带版本号与 sources 数组。 */
    @Test
    public void persistedFormIsVersionedObject() {
        FakeSourceStore media = new FakeSourceStore();
        new SourceStore(media).add(subsonic("nas.local"));
        String raw = media.raw(SourceStore.KEY);
        assertTrue(raw.startsWith("{\"version\":1,\"sources\":["));
        assertTrue(raw.endsWith("]}"));
    }

    /** 落盘串里没有明文密码。 */
    @Test
    public void persistedFormHidesPassword() {
        FakeSourceStore media = new FakeSourceStore();
        SourceConfig config = new SourceConfig(SourceKind.SUBSONIC, "nas", "nas.local", 4040, "me", "PlainTextPw");
        new SourceStore(media).add(config);
        String raw = media.raw(SourceStore.KEY);
        assertFalse("落盘串里不该有明文密码", raw.contains("PlainTextPw"));
        assertTrue(raw.contains("\"secret\":\"ob1."));
    }

    /** 落盘再读回（同一个介质、新的 Store 实例）：密码还原正确。 */
    @Test
    public void survivesReopen() {
        FakeSourceStore media = new FakeSourceStore();
        new SourceStore(media).add(
                new SourceConfig(SourceKind.EMBY, "emby", "emby.local", 8096, "u", "密码"));
        SourceStore reopened = new SourceStore(media);
        assertEquals(1, reopened.size());
        assertEquals("密码", reopened.all().get(0).password());
    }

    /** 两个 Store 指向同一介质：一边写，另一边下次读能看到（不靠构造时缓存）。 */
    @Test
    public void twoInstancesShareMedia() {
        FakeSourceStore media = new FakeSourceStore();
        SourceStore first = new SourceStore(media);
        SourceStore second = new SourceStore(media);
        first.add(subsonic("nas.local"));
        assertEquals(1, second.size());
        second.add(new SourceConfig(SourceKind.EMBY, "emby", "emby.local", 8096, "u", "p"));
        assertEquals(2, first.size());
    }

    /** 坏数据：截断的 JSON → 空表，不抛。 */
    @Test
    public void brokenJsonYieldsEmpty() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceStore.KEY, "{\"version\":1,\"sources\":[{\"kind\":\"subson");
        assertTrue(new SourceStore(media).isEmpty());
    }

    /** 坏数据：根不是对象 → 空表。 */
    @Test
    public void nonObjectRootYieldsEmpty() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceStore.KEY, "[]");
        assertTrue(new SourceStore(media).isEmpty());
    }

    /** 坏数据：没有 sources 键 → 空表。 */
    @Test
    public void missingSourcesKeyYieldsEmpty() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceStore.KEY, "{\"version\":1}");
        assertTrue(new SourceStore(media).isEmpty());
    }

    /** 坏数据：单条里类型不认识 → 只丢那一条，其余照收。 */
    @Test
    public void unknownKindDropsOnlyThatEntry() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceStore.KEY,
                "{\"version\":1,\"sources\":["
                        + "{\"kind\":\"plex\",\"address\":\"a\"},"
                        + "{\"kind\":\"emby\",\"name\":\"e\",\"address\":\"emby.local\",\"port\":8096}]}");
        SourceStore store = new SourceStore(media);
        assertEquals(1, store.size());
        assertEquals(SourceKind.EMBY, store.all().get(0).kind());
    }

    /** 坏数据：地址为空 → 丢这一条。 */
    @Test
    public void blankAddressDropsEntry() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceStore.KEY,
                "{\"version\":1,\"sources\":[{\"kind\":\"emby\",\"address\":\"  \"}]}");
        assertTrue(new SourceStore(media).isEmpty());
    }

    /** 坏数据：数组里混进非对象 → 跳过，不抛。 */
    @Test
    public void nonObjectEntrySkipped() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceStore.KEY,
                "{\"version\":1,\"sources\":[1,\"x\",null,{\"kind\":\"emby\",\"address\":\"e\"}]}");
        assertEquals(1, new SourceStore(media).size());
    }

    /** 坏数据：盘上重复地址 → 只留第一条。 */
    @Test
    public void duplicateOnDiskKeepsFirst() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceStore.KEY,
                "{\"version\":1,\"sources\":["
                        + "{\"kind\":\"emby\",\"name\":\"第一\",\"address\":\"e\"},"
                        + "{\"kind\":\"emby\",\"name\":\"第二\",\"address\":\"e\"}]}");
        SourceStore store = new SourceStore(media);
        assertEquals(1, store.size());
        assertEquals("第一", store.all().get(0).name());
    }

    /** 历史明文密码能读出来（老版本配置不失效）。 */
    @Test
    public void legacyPlaintextSecretStillWorks() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceStore.KEY,
                "{\"version\":1,\"sources\":[{\"kind\":\"emby\",\"address\":\"e\",\"secret\":\"oldPlain\"}]}");
        assertEquals("oldPlain", new SourceStore(media).all().get(0).password());
    }

    /**
     * 历史明文<b>不会被再次写回盘上</b>：下次落盘必须升级成 {@code ob1.} 形态。
     *
     * <p>这是「明文兼容路径」最容易出错的地方——读的时候原样返回是对的，
     * 但若序列化时把读到的明文直接写回去，混淆就永远只对新配置生效，
     * 老用户的密码会一直躺在偏好文件里。
     */
    @Test
    public void legacyPlaintextUpgradedOnNextWrite() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceStore.KEY,
                "{\"version\":1,\"sources\":[{\"kind\":\"emby\",\"address\":\"e\",\"secret\":\"oldPlain\"}]}");
        SourceStore store = new SourceStore(media);
        assertEquals("oldPlain", store.all().get(0).password());

        // 加一条新来源带动一次落盘（旧记录被整表重写）
        assertTrue(store.add(new SourceConfig(SourceKind.SUBSONIC, "nas", "nas.local", 4040, "u", "p")));
        String raw = media.raw(SourceStore.KEY);
        assertFalse("历史明文不该被写回盘上", raw.contains("oldPlain"));
        assertTrue(raw.contains(SecretCodec.PREFIX));
        // 升级之后仍然读得出原密码
        assertEquals("oldPlain", new SourceStore(media).all().get(0).password());
    }

    /** 名称为空时补类型显示名（界面不该出现一行空白）。 */
    @Test
    public void blankNameFallsBackToKindLabel() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceStore.KEY,
                "{\"version\":1,\"sources\":[{\"kind\":\"navidrome\",\"address\":\"n\"}]}");
        assertEquals(SourceKind.NAVIDROME.label(), new SourceStore(media).all().get(0).name());
    }

    /** 超出条数上限时不再收（防止某个逻辑把表写成几百条）。 */
    @Test
    public void respectsMaxSources() {
        SourceStore store = new SourceStore(new FakeSourceStore());
        for (int k = 0; k < SourceStore.MAX_SOURCES; k++) {
            assertTrue(store.add(subsonic("nas" + k)));
        }
        assertFalse(store.add(subsonic("one-more")));
        assertEquals(SourceStore.MAX_SOURCES, store.size());
    }

    /** 写盘失败：返回 false，内存表不更新（界面看到的与盘上一致）。 */
    @Test
    public void writeFailureKeepsMemoryUnchanged() {
        FakeSourceStore media = new FakeSourceStore();
        SourceStore store = new SourceStore(media);
        media.setFailWrites(true);
        assertFalse(store.add(subsonic("nas.local")));
        assertTrue(store.isEmpty());
    }

    /** 内容没变就不重复写盘（车机上每次写都是一次闪存擦写）。 */
    @Test
    public void unchangedContentDoesNotRewrite() {
        FakeSourceStore media = new FakeSourceStore();
        SourceStore store = new SourceStore(media);
        store.add(subsonic("nas.local"));
        int writes = media.writes();
        store.update(subsonic("nas.local"));
        assertEquals(writes, media.writes());
    }

    /** {@code all()} 返回副本：外部改它不影响内部状态。 */
    @Test
    public void allReturnsCopy() {
        SourceStore store = new SourceStore(new FakeSourceStore());
        store.add(subsonic("nas.local"));
        java.util.List<SourceConfig> copy = store.all();
        copy.clear();
        assertEquals(1, store.size());
    }

    /** {@code snapshotView()} 是不可变的。 */
    @Test
    public void snapshotViewIsUnmodifiable() {
        SourceStore store = new SourceStore(new FakeSourceStore());
        store.add(subsonic("nas.local"));
        try {
            store.snapshotView().clear();
            assertTrue("不可变视图不该允许 clear", false);
        } catch (UnsupportedOperationException expected) {
            assertTrue(true);
        }
    }

    /** 构造器要求介质非空。 */
    @Test(expected = IllegalArgumentException.class)
    public void nullMediaRejected() {
        new SourceStore(null);
    }

    /** 序列化 → 解析往返（不经介质，直接验两个静态函数互为逆）。 */
    @Test
    public void jsonRoundTrip() {
        java.util.List<SourceConfig> in = new java.util.ArrayList<SourceConfig>();
        in.add(new SourceConfig(SourceKind.SUBSONIC, "a\"b", "nas.local", 4040, "u", "p\\w"));
        in.add(new SourceConfig(SourceKind.EMBY, "带中文", "192.168.1.9", 8096, "", ""));
        java.util.List<SourceConfig> out = SourceStore.parse(SourceStore.toJson(in));
        assertEquals(2, out.size());
        assertEquals("a\"b", out.get(0).name());
        assertEquals("p\\w", out.get(0).password());
        assertEquals("带中文", out.get(1).name());
        assertEquals("", out.get(1).user());
    }

    /** 空表序列化成合法 JSON，能解析回空表。 */
    @Test
    public void emptyListRoundTrip() {
        String json = SourceStore.toJson(new java.util.ArrayList<SourceConfig>());
        assertEquals("{\"version\":1,\"sources\":[]}", json);
        assertTrue(SourceStore.parse(json).isEmpty());
    }

    /** {@code toJson(null)} 与空表等价。 */
    @Test
    public void nullListSerialisesAsEmpty() {
        assertTrue(SourceStore.parse(SourceStore.toJson(null)).isEmpty());
    }

    // ---------------- preserved（未识别 kind 透传） ----------------

    /**
     * 盘上含旧 samba 条目：{@code all()} 不包含它，且不抛异常。
     */
    @Test
    public void sambaEntryNotExposedByAll() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceStore.KEY,
                "{\"version\":1,\"sources\":["
                        + "{\"kind\":\"samba\",\"name\":\"旧NAS\",\"address\":\"\\\\\\\\192.168.1.5\\\\share\","
                        + "\"port\":445,\"user\":\"user\",\"secret\":\"pw\",\"auth\":\"\",\"enabled\":true},"
                        + "{\"kind\":\"emby\",\"name\":\"e\",\"address\":\"emby.local\",\"port\":8096}]}");
        SourceStore store = new SourceStore(media);
        assertEquals("all() 只含 emby，不含 samba", 1, store.size());
        assertEquals(SourceKind.EMBY, store.all().get(0).kind());
    }

    /**
     * add 一条新 subsonic 后，盘上仍保留旧 samba 原始片段（不被抹除）。
     */
    @Test
    public void addPreservesOldSambaOnDisk() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceStore.KEY,
                "{\"version\":1,\"sources\":["
                        + "{\"kind\":\"samba\",\"name\":\"旧NAS\",\"address\":\"nas.local\","
                        + "\"port\":445,\"user\":\"u\",\"secret\":\"s\",\"auth\":\"\",\"enabled\":true}]}");
        SourceStore store = new SourceStore(media);
        store.add(new SourceConfig(SourceKind.SUBSONIC, "sub", "sub.local", 4040, "u", "p"));
        String raw = media.raw(SourceStore.KEY);
        assertTrue("add 后 samba 条目应仍在盘上", raw.contains("\"kind\":\"samba\""));
        assertTrue("add 后 subsonic 应在盘上", raw.contains("\"kind\":\"subsonic\""));
    }

    /**
     * update 已识别来源后，旧 samba 条目在盘上仍保留。
     */
    @Test
    public void updatePreservesOldSambaOnDisk() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceStore.KEY,
                "{\"version\":1,\"sources\":["
                        + "{\"kind\":\"samba\",\"name\":\"旧NAS\",\"address\":\"nas.local\","
                        + "\"port\":445,\"user\":\"u\",\"secret\":\"s\",\"auth\":\"\",\"enabled\":true},"
                        + "{\"kind\":\"emby\",\"name\":\"e\",\"address\":\"emby.local\",\"port\":8096}]}");
        SourceStore store = new SourceStore(media);
        SourceConfig updated = new SourceConfig(SourceKind.EMBY, "e-新", "emby.local", 8096, "u2", "p2");
        assertTrue(store.update(updated));
        String raw = media.raw(SourceStore.KEY);
        assertTrue("update 后 samba 条目应仍在盘上", raw.contains("\"kind\":\"samba\""));
        assertTrue("update 后 emby 新名字应在盘上", raw.contains("e-新"));
    }

    /**
     * clear() 后旧 samba 条目消失，盘上变为空 sources 数组。
     */
    @Test
    public void clearRemovesSambaFromDisk() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceStore.KEY,
                "{\"version\":1,\"sources\":["
                        + "{\"kind\":\"samba\",\"name\":\"旧NAS\",\"address\":\"nas.local\","
                        + "\"port\":445,\"user\":\"u\",\"secret\":\"s\",\"auth\":\"\",\"enabled\":true}]}");
        SourceStore store = new SourceStore(media);
        store.clear();
        String raw = media.raw(SourceStore.KEY);
        assertFalse("clear 后 samba 条目应从盘上消失", raw.contains("samba"));
        assertTrue("clear 后 sources 为空数组", raw.contains("\"sources\":[]"));
    }

    // ---------------- preserved 原文保真（disabled / 扩展字段 / secret / guard） ----------------

    /** 旧未知条目原文（enabled:false + 未知扩展 + 嵌套对象数组 + 混淆 secret），用于逐字节比对。 */
    private static final String SAMBA_FRAGMENT =
            "{\"kind\":\"samba\",\"name\":\"旧NAS\",\"address\":\"nas.local\","
                    + "\"port\":445,\"user\":\"u\",\"secret\":\"ob1.AA==:xY\",\"auth\":\"\","
                    + "\"enabled\":false,\"domain\":\"WORK\",\"note\":{\"a\":1,\"b\":[2,3]}}";

    /** 盘串 = 前缀 + 未知条目原文 + 后缀（已识别 emby 一条）。 */
    private static String diskWithSambaFragment() {
        return "{\"version\":1,\"sources\":[" + SAMBA_FRAGMENT + ","
                + "{\"kind\":\"emby\",\"name\":\"e\",\"address\":\"emby.local\",\"port\":8096}]}";
    }

    /** 未识别条目不进 all()：已识别条数与预期一致，且没有任何 samba 暴露。 */
    private static void assertNoSambaExposed(SourceStore store, int expectedRecognized) {
        assertEquals("已识别条数应与预期一致", expectedRecognized, store.size());
        for (SourceConfig config : store.all()) {
            assertFalse("all() 不该暴露 samba 条目", "samba".equals(config.kind().id()));
        }
    }

    /**
     * add / update / remove 其他来源后，未知条目原文逐字节不变：
     * enabled:false 不被改写成 true，未知与嵌套扩展字段不丢，secret 编码形态不动。
     */
    @Test
    public void preservedFragmentStaysByteExactAcrossAddUpdateRemove() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceStore.KEY, diskWithSambaFragment());
        SourceStore store = new SourceStore(media);
        assertNoSambaExposed(store, 1);             // 初始：只有 emby

        assertTrue(store.add(subsonic("nas.local")));          // add 其他来源
        assertTrue(media.raw(SourceStore.KEY).contains(SAMBA_FRAGMENT));
        assertNoSambaExposed(store, 2);                        // emby + subsonic

        assertTrue(store.update(new SourceConfig(SourceKind.EMBY, "e-新", "emby.local", 8096, "u2", "p2")));
        assertTrue(media.raw(SourceStore.KEY).contains(SAMBA_FRAGMENT));
        assertNoSambaExposed(store, 2);

        assertTrue(store.remove(subsonic("nas.local")));        // remove 其他来源
        assertTrue(media.raw(SourceStore.KEY).contains(SAMBA_FRAGMENT));
        assertNoSambaExposed(store, 1);

        // enabled:false 没被改写：盘串里 samba 条目之外允许出现 "enabled":true（已识别条目），
        // 但未知条目原文里的 false 必须原样保留（上面 contains 已逐字节钉住）。
        assertFalse("未知条目不应被重建为八字段形态",
                media.raw(SourceStore.KEY).contains("\"kind\":\"samba\",\"enabled\":true"));
    }

    /** 未知条目的 secret 编码形态在多轮写盘后逐字节不变（不 decode / re-encode）。 */
    @Test
    public void preservedSecretEncodingSurvivesRepeatedWrites() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceStore.KEY, diskWithSambaFragment());
        SourceStore store = new SourceStore(media);
        for (int round = 0; round < 3; round++) {
            assertTrue(store.add(subsonic("host" + round)));
            assertTrue(store.remove(subsonic("host" + round)));
        }
        assertTrue(media.raw(SourceStore.KEY).contains(SAMBA_FRAGMENT));
        assertTrue(media.raw(SourceStore.KEY).contains("\"secret\":\"ob1.AA==:xY\""));
    }

    /** remove 一条已识别来源后，未知条目仍保留（原实现缺这条覆盖）。 */
    @Test
    public void removeKeepsPreservedFragmentOnDisk() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceStore.KEY, diskWithSambaFragment());
        SourceStore store = new SourceStore(media);
        assertTrue(store.remove(new SourceConfig(SourceKind.EMBY, "e", "emby.local", 8096, "u", "p")));
        assertTrue(media.raw(SourceStore.KEY).contains(SAMBA_FRAGMENT));
        assertTrue("remove 后应只剩未知条目", store.isEmpty());
    }

    /**
     * 原文截取与解析失配（盘串语法坏但可被扫描器走完）时：commit 拒写返回 false，
     * 盘串不被覆盖——显式失败，不静默丢未知条目字段。
     */
    @Test
    public void guardTrippedRefusesWritesInsteadOfDroppingFields() {
        FakeSourceStore media = new FakeSourceStore();
        // "port":01 是非法 JSON（前导零）：解析器判坏 → 空表；扫描器 lax 能走完 → 失配 → guard
        media.setRaw(SourceStore.KEY,
                "{\"version\":1,\"sources\":[{\"kind\":\"samba\",\"address\":\"nas.local\",\"port\":01}]}");
        SourceStore store = new SourceStore(media);
        assertTrue(store.isEmpty());
        assertFalse("失配时 add 必须拒写", store.add(subsonic("nas.local")));
        assertEquals("拒写后盘串保持原样", media.raw(SourceStore.KEY),
                "{\"version\":1,\"sources\":[{\"kind\":\"samba\",\"address\":\"nas.local\",\"port\":01}]}");

        // clear 是用户显式动作：仍然清空并复位 guard，之后写盘恢复
        store.clear();
        assertTrue(media.raw(SourceStore.KEY).contains("\"sources\":[]"));
        assertTrue(store.add(subsonic("nas.local")));
        assertEquals(1, store.size());
    }

}
