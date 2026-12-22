package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

/**
 *
 * <p>「外部音乐」来源片只有一个行为契约：<b>按固定顺序找第一个已安装且能拉起的音乐 App</b>，
 * 一个都没装就返回 null（界面据此提示，不切空白页）。这里把顺序、兜底与边界三条都钉死，
 * 全部走 {@link MusicApps.InstalledQuery} 桩，不碰真机、不需要 {@code PackageManager}。
 */
public class MusicAppsTest {

    /** 只认给定集合的桩：集合外一律「没装」。 */
    private static MusicApps.InstalledQuery installed(final String... packages) {
        final List<String> set = Arrays.asList(packages);
        return new MusicApps.InstalledQuery() {
            @Override
            public boolean canLaunch(String packageName) {
                return set.contains(packageName);
            }
        };
    }

    /** 记录被问过哪些包名的桩，用来证明「短路」——找到第一个就不再往下问。 */
    private static final class RecordingQuery implements MusicApps.InstalledQuery {
        private final List<String> installedPkgs;
        private final StringBuilder asked = new StringBuilder();

        RecordingQuery(String... packages) {
            this.installedPkgs = Arrays.asList(packages);
        }

        @Override
        public boolean canLaunch(String packageName) {
            asked.append(packageName).append(';');
            return installedPkgs.contains(packageName);
        }

        String asked() {
            return asked.toString();
        }
    }

    @Test
    public void whitelistOrderIsFixed() {
        assertEquals("白名单顺序即优先级，改动要同步 PRODUCT/README",
                Arrays.asList(
                        "com.tencent.qqmusic",
                        "com.netease.cloudmusic",
                        "com.kugou.android",
                        "com.ecarx.media",
                        "com.android.music"),
                MusicApps.externalPackages());
    }

    @Test
    public void whitelistIsReadOnly() {
        List<String> list = MusicApps.externalPackages();
        try {
            list.add("com.example.other");
        } catch (UnsupportedOperationException expected) {
            return;                       // 期望行为：外部改不动这份顺序
        }
        throw new AssertionError("白名单副本必须只读，否则顺序可被就地篡改");
    }

    @Test
    public void firstInstalledFollowsWhitelistOrderNotQueryOrder() {
        MusicApps.InstalledQuery query = installed("com.android.music", "com.kugou.android");
        assertEquals("酷狗排在系统音乐之前，必须选酷狗",
                "com.kugou.android", MusicApps.firstInstalled(query));
    }

    @Test
    public void firstInstalledPicksQQWhenAllInstalled() {
        MusicApps.InstalledQuery query = installed(
                "com.tencent.qqmusic", "com.netease.cloudmusic", "com.kugou.android",
                "com.ecarx.media", "com.android.music");
        assertEquals("com.tencent.qqmusic", MusicApps.firstInstalled(query));
    }

    @Test
    public void firstInstalledReturnsNullWhenNothingInstalled() {
        assertNull("一个都没装必须返回 null，界面据此提示，不许切空白页",
                MusicApps.firstInstalled(installed()));
    }

    @Test
    public void nullQueryIsTreatedAsNothingInstalled() {
        assertNull(MusicApps.firstInstalled(null));
    }

    @Test
    public void firstInstalledStopsAtTheFirstHit() {
        RecordingQuery query = new RecordingQuery("com.netease.cloudmusic");
        assertEquals("com.netease.cloudmusic", MusicApps.firstInstalled(query));
        assertEquals("命中后不得继续往下问：",
                "com.tencent.qqmusic;com.netease.cloudmusic;", query.asked());
    }

    @Test
    public void firstInstalledAsksTheWholeWhitelistWhenEmpty() {
        RecordingQuery query = new RecordingQuery();
        assertNull(MusicApps.firstInstalled(query));
        assertEquals("一个都没装时要把白名单问遍（否则会漏掉排在后面的车机播放器）",
                "com.tencent.qqmusic;com.netease.cloudmusic;com.kugou.android;"
                        + "com.ecarx.media;com.android.music;", query.asked());
    }

    @Test
    public void installedMusicAppWithoutContextReturnsNullInsteadOfThrowing() {
        assertNull("Context 为 null 按「一个都没装」收口，不抛异常",
                MusicApps.installedMusicApp(null));
    }

    @Test
    public void displayNameToleratesNullAndBlankPackage() {
        assertNull(MusicApps.displayName(null, "com.tencent.qqmusic"));
        assertNull(MusicApps.displayName(null, null));
    }

    @Test
    public void everyWhitelistedPackageLooksLikeAFullPackageName() {
        for (String pkg : MusicApps.externalPackages()) {
            assertNotNull(pkg);
            assertTrue("白名单里不许有空串 / 首尾空白 / 大小写混杂的包名：" + pkg,
                    pkg.equals(pkg.trim()) && pkg.equals(pkg.toLowerCase()));
            assertTrue("必须是至少两段点分包名：" + pkg, pkg.indexOf('.') > 0);
            assertTrue("必须是至少两段点分包名：" + pkg, pkg.indexOf('.') < pkg.length() - 1);
        }
    }
}
